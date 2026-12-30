package com.anisync.android.extension

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.kanade.tachiyomi.source.model.FilterList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Production extension repository & Yugen-style fast manga page cache.
 * - Zero hardcoded/dummy repositories or pre-installed placeholder extensions.
 * - Internal Sandbox Mode (default ON): saves Mihon `.apk` files privately inside app storage (`filesDir/extensions/mihon`)
 *   without cluttering the phone app drawer, while still detecting system-installed `tachiyomi.extension` APKs.
 * - Delegates CloudStream (Anime) `repo.json -> plugins.json`, `.cs3` downloads, `MainAPI` lifecycle, and
 *   `loadLinks` to [CloudStreamExtensionEngine].
 */
@Singleton
class ExtensionRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val prefs = context.getSharedPreferences("extensions_store_v2", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val mihonEngine = MihonExtensionEngine(context, httpClient, json)
    val cloudStreamEngine = CloudStreamExtensionEngine(context, httpClient, json)

    private val pageCacheDir = File(context.cacheDir, "manga_page_cache").apply { mkdirs() }
    private val memoryCache = object : LruCache<String, Bitmap>(
        ((Runtime.getRuntime().maxMemory() / 1024) / 8).toInt().coerceAtLeast(4096)
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    /** Maps `extensionId|anilistMediaId -> exact extension show/manga URL` when tapped from Extension Browse. */
    private val resolvedShowUrls = ConcurrentHashMap<String, String>()

    /** Maps `extensionId|anilistMediaId -> matched catalog title` for display on the source card. */
    private val resolvedShowTitles = ConcurrentHashMap<String, String>()

    /** Caches AniList fuzzy resolution so repeat taps on the same card open instantaneously. */
    private val aniListMatchCache = ConcurrentHashMap<String, ExtensionMatchResolution>()

    private val downloadsRootDir = File(context.filesDir, "downloads").apply { mkdirs() }
    private val downloadsIndexFile = File(downloadsRootDir, "downloads_index.json")
    private val downloadScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() +
            Dispatchers.IO +
            kotlinx.coroutines.CoroutineExceptionHandler { _, _ -> }
    )
    private val _downloads = MutableStateFlow(loadDownloads())
    val downloads: StateFlow<Map<String, ExtensionDownloadEntry>> = _downloads.asStateFlow()

    private val _repos = MutableStateFlow(loadRepos())
    val repos: StateFlow<List<ExtensionRepo>> = _repos.asStateFlow()

    private val _extensions = MutableStateFlow(mergeWithSystemInstalled(loadExtensions()))
    val extensions: StateFlow<List<ExtensionItem>> = _extensions.asStateFlow()

    private val _autoSelectSource = MutableStateFlow(prefs.getBoolean(KEY_AUTO_SELECT, true))
    val autoSelectSource: StateFlow<Boolean> = _autoSelectSource.asStateFlow()

    private val _sandboxMode = MutableStateFlow(prefs.getBoolean(KEY_SANDBOX_MODE, true))
    val sandboxMode: StateFlow<Boolean> = _sandboxMode.asStateFlow()

    private val _playerSettings = MutableStateFlow(loadPlayerSettings())
    val playerSettings: StateFlow<PlayerSettingsConfig> = _playerSettings.asStateFlow()

    private val _readerSettings = MutableStateFlow(loadReaderSettings())
    val readerSettings: StateFlow<ReaderSettingsConfig> = _readerSettings.asStateFlow()

    private val _episodeSession = MutableStateFlow(PlayerEpisodeSession())
    val episodeSession: StateFlow<PlayerEpisodeSession> = _episodeSession.asStateFlow()

    fun updatePlayerSettings(transform: (PlayerSettingsConfig) -> PlayerSettingsConfig) {
        val updated = transform(_playerSettings.value)
        _playerSettings.value = updated
        prefs.edit().putString(KEY_PLAYER_SETTINGS, json.encodeToString(updated)).apply()
    }

    fun updateReaderSettings(transform: (ReaderSettingsConfig) -> ReaderSettingsConfig) {
        val updated = transform(_readerSettings.value)
        _readerSettings.value = updated
        prefs.edit().putString(KEY_READER_SETTINGS, json.encodeToString(updated)).apply()
    }

    fun setAutoSelectSource(enabled: Boolean) {
        _autoSelectSource.value = enabled
        prefs.edit().putBoolean(KEY_AUTO_SELECT, enabled).apply()
    }

    fun setSandboxMode(enabled: Boolean) {
        _sandboxMode.value = enabled
        prefs.edit().putBoolean(KEY_SANDBOX_MODE, enabled).apply()
    }

    fun rememberShowUrl(extensionId: String, anilistMediaId: Int, url: String, matchedTitle: String? = null) {
        val key = "$extensionId|$anilistMediaId"
        resolvedShowUrls[key] = url
        if (!matchedTitle.isNullOrBlank()) {
            resolvedShowTitles[key] = matchedTitle
        }
    }

    fun getSavedShowUrl(extensionId: String, anilistMediaId: Int): String? =
        resolvedShowUrls["$extensionId|$anilistMediaId"]

    fun getSavedShowTitle(extensionId: String, anilistMediaId: Int): String? =
        resolvedShowTitles["$extensionId|$anilistMediaId"]

    fun getSourceBaseUrl(extension: ExtensionItem): String? = when (extension.engine) {
        ExtensionEngine.MIHON -> mihonEngine.getBaseUrl(extension)
        ExtensionEngine.CLOUDSTREAM -> cloudStreamEngine.getBaseUrl(extension)
    }

    fun getCachedAniListMatch(title: String, isAnime: Boolean): ExtensionMatchResolution? =
        aniListMatchCache["$isAnime|${TitleFuzzyMatcher.normalize(title)}"]

    fun cacheAniListMatch(title: String, isAnime: Boolean, result: ExtensionMatchResolution) {
        val key = "$isAnime|${TitleFuzzyMatcher.normalize(title)}"
        aniListMatchCache[key] = result
        if (aniListMatchCache.size > 200) {
            aniListMatchCache.keys.firstOrNull()?.let { aniListMatchCache.remove(it) }
        }
    }

    suspend fun getDetailsFromExtension(
        extension: ExtensionItem,
        itemUrl: String,
        fallbackTitle: String,
        fallbackCover: String?
    ): Result<ExtensionFallbackDetail> = when (extension.engine) {
        ExtensionEngine.MIHON -> mihonEngine.getDetailsAndChapters(extension, itemUrl, fallbackTitle, fallbackCover)
            .also { res -> res.getOrNull()?.items?.let { rememberChapterSequence(extension.name, it) } }
        ExtensionEngine.CLOUDSTREAM -> cloudStreamEngine.getDetailsAndEpisodes(extension, itemUrl, fallbackTitle, fallbackCover)
            .also { res -> res.getOrNull()?.items?.let { rememberEpisodeSequence(extension, fallbackTitle, it) } }
    }

    /**
     * Searches an extension using progressive title variants across all AniList names (English, Romaji,
     * UserPreferred, Native, Synonyms) and picks the highest-scoring fuzzy match.
     */
    suspend fun findBestCatalogMatchUrl(
        source: ExtensionItem,
        anilistMediaId: Int,
        titleVariants: List<String>
    ): Result<String?> {
        getSavedShowUrl(source.id, anilistMediaId)?.let { return Result.success(it) }
        val queries = titleVariants
            .flatMap { TitleFuzzyMatcher.searchVariants(it) }
            .distinct()
            .take(5)
        var bestCard: ExtensionCatalogCard? = null
        var bestScore = 0f
        var lastError: Throwable? = null

        for (q in queries) {
            val res = getCatalog(source, ExtensionFilterMode.CUSTOM, query = q)
            res.onFailure { lastError = it }
            val cards = res.getOrNull().orEmpty()
            for (card in cards) {
                val score = TitleFuzzyMatcher.bestScore(titleVariants, listOf(card.title))
                if (score > bestScore) {
                    bestScore = score
                    bestCard = card
                }
            }
            if (bestScore >= 0.88f) break
        }
        val winner = bestCard?.takeIf { bestScore >= 0.40f } ?: return if (lastError != null && bestCard == null) {
            Result.failure(lastError!!)
        } else {
            bestCard?.let { rememberShowUrl(source.id, anilistMediaId, it.url, it.title) }
            Result.success(bestCard?.url)
        }
        rememberShowUrl(source.id, anilistMediaId, winner.url, winner.title)
        return Result.success(winner.url)
    }

    fun rescanInstalledPackages() {
        val installedMihon = mihonEngine.getInstalledExtensions()
        mihonEngine.evictUninstalled(installedMihon.map { it.pkgName }.toSet())
        val merged = mergeWithSystemInstalled(_extensions.value)
        _extensions.value = merged
        saveExtensions(merged)
    }

    fun getInstalledFor(type: ExtensionType): List<ExtensionItem> =
        _extensions.value
            .filter { it.type == type && it.status != ExtensionStatus.AVAILABLE }
            .sortedWith(compareByDescending<ExtensionItem> { it.recommended }.thenBy { it.name })

    suspend fun addAndSyncRepository(url: String, type: ExtensionType): Result<Int> {
        val cleanUrl = url.trim()
        val engine = if (type == ExtensionType.ANIME) ExtensionEngine.CLOUDSTREAM else ExtensionEngine.MIHON
        val placeholderRepo = ExtensionRepo(
            url = cleanUrl,
            name = cleanUrl.removePrefix("https://").removePrefix("http://").substringBefore("/"),
            type = type,
            engine = engine
        )
        return when (engine) {
            ExtensionEngine.CLOUDSTREAM -> {
                cloudStreamEngine.fetchRepository(cleanUrl).map { (resolvedRepo, items) ->
                    saveRepoList((_repos.value.filterNot { it.url == cleanUrl } + resolvedRepo))
                    mergeDiscovered(items)
                    items.size
                }
            }
            ExtensionEngine.MIHON -> {
                mihonEngine.fetchRepository(cleanUrl).map { items ->
                    saveRepoList((_repos.value.filterNot { it.url == cleanUrl } + placeholderRepo))
                    mergeDiscovered(items)
                    items.size
                }
            }
        }
    }

    suspend fun refreshRepository(repo: ExtensionRepo): Result<Int> =
        addAndSyncRepository(repo.url, repo.type)

    fun removeRepository(url: String) {
        saveRepoList(_repos.value.filterNot { it.url == url })
        val pruned = _extensions.value.filterNot { it.repoUrl == url && it.status == ExtensionStatus.AVAILABLE }
        _extensions.value = pruned
        saveExtensions(pruned)
    }

    suspend fun installOrUpdate(item: ExtensionItem): Result<String> {
        return when (item.engine) {
            ExtensionEngine.MIHON -> {
                val useSandbox = _sandboxMode.value
                mihonEngine.installExtension(item, sandboxMode = useSandbox).map { installedItem ->
                    if (useSandbox) {
                        val updated = _extensions.value.map { ext ->
                            if (ext.id == item.id) installedItem else ext
                        }
                        _extensions.value = updated
                        saveExtensions(updated)
                        "Sandboxed ${installedItem.name} (${installedItem.version})"
                    } else {
                        "Downloaded ${item.name}. Complete installation in Android prompt."
                    }
                }
            }
            ExtensionEngine.CLOUDSTREAM -> {
                cloudStreamEngine.downloadPlugin(item).map { file ->
                    val updated = _extensions.value.map { ext ->
                        if (ext.id == item.id) {
                            ext.copy(
                                version = ext.latestVersion,
                                status = ExtensionStatus.INSTALLED,
                                installMode = ExtensionInstallMode.SANDBOXED,
                                localPath = file.absolutePath
                            )
                        } else ext
                    }
                    _extensions.value = updated
                    saveExtensions(updated)
                    "Installed ${item.name} (${item.latestVersion})"
                }
            }
        }
    }

    fun uninstall(item: ExtensionItem) {
        when (item.engine) {
            ExtensionEngine.MIHON -> {
                val removed = mihonEngine.uninstallExtension(item)
                if (removed && item.installMode == ExtensionInstallMode.SANDBOXED) {
                    val updated = _extensions.value.map { ext ->
                        if (ext.id == item.id) {
                            ext.copy(
                                status = ExtensionStatus.AVAILABLE,
                                installMode = ExtensionInstallMode.NONE,
                                localPath = ""
                            )
                        } else ext
                    }
                    _extensions.value = updated
                    saveExtensions(updated)
                }
            }
            ExtensionEngine.CLOUDSTREAM -> {
                cloudStreamEngine.deletePlugin(item)
                val updated = _extensions.value.map { ext ->
                    if (ext.id == item.id) {
                        ext.copy(
                            status = ExtensionStatus.AVAILABLE,
                            installMode = ExtensionInstallMode.NONE,
                            localPath = ""
                        )
                    } else ext
                }
                _extensions.value = updated
                saveExtensions(updated)
            }
        }
    }

    fun getMihonFilterList(extension: ExtensionItem): FilterList =
        if (extension.engine == ExtensionEngine.MIHON) mihonEngine.getFilterList(extension) else FilterList()

    fun getCloudStreamSections(extension: ExtensionItem): List<String> =
        if (extension.engine == ExtensionEngine.CLOUDSTREAM) cloudStreamEngine.getSectionNames(extension) else emptyList()

    suspend fun getCatalog(
        extension: ExtensionItem,
        filter: ExtensionFilterMode,
        query: String = "",
        mihonFilters: FilterList? = null,
        cloudStreamSectionIndex: Int? = null,
        page: Int = 1
    ): Result<List<ExtensionCatalogCard>> {
        return when (extension.engine) {
            ExtensionEngine.MIHON -> mihonEngine.getCatalog(extension, filter, query, mihonFilters, page)
            ExtensionEngine.CLOUDSTREAM -> cloudStreamEngine.getCatalog(extension, filter, query, cloudStreamSectionIndex, page)
        }
    }

    suspend fun getChaptersForManga(
        extension: ExtensionItem,
        mangaUrl: String
    ): Result<List<ExtensionMediaItem>> = mihonEngine.getChapterList(extension, mangaUrl).also { res ->
        res.getOrNull()?.let { list ->
            rememberChapterSequence(extension.name, list)
        }
    }

    suspend fun getEpisodesForShow(
        extension: ExtensionItem,
        showUrl: String
    ): Result<List<ExtensionMediaItem>> = cloudStreamEngine.getEpisodes(extension, showUrl).also { res ->
        res.getOrNull()?.let { list ->
            rememberEpisodeSequence(extension, "", list)
        }
    }

    suspend fun getPagesForChapter(
        extension: ExtensionItem,
        chapterUrl: String
    ): Result<List<ExtensionPage>> = mihonEngine.getPageList(extension, chapterUrl)

    suspend fun loadStreamLinks(
        extension: ExtensionItem,
        episodeUrl: String
    ): Result<List<ExtensionStreamLink>> = cloudStreamEngine.loadLinks(extension, episodeUrl).also { res ->
        res.getOrNull()?.let { links ->
            val current = _episodeSession.value
            val matchedEp = current.episodes.find { it.url == episodeUrl }
            _episodeSession.value = current.copy(
                extension = extension,
                currentEpisodeUrl = episodeUrl,
                currentEpisodeNumber = matchedEp?.number ?: current.currentEpisodeNumber,
                currentEpisodeTitle = matchedEp?.title ?: current.currentEpisodeTitle,
                links = links
            )
        }
    }

    private val recentChapterLists = ConcurrentHashMap<String, List<ExtensionMediaItem>>()

    fun rememberEpisodeSequence(
        extension: ExtensionItem,
        seriesTitle: String,
        episodes: List<ExtensionMediaItem>
    ) {
        if (episodes.isEmpty()) return
        val current = _episodeSession.value
        _episodeSession.value = current.copy(
            extension = extension,
            seriesTitle = seriesTitle.ifBlank { current.seriesTitle },
            episodes = episodes
        )
    }

    fun markActivePlayback(
        extension: ExtensionItem,
        seriesTitle: String,
        episode: ExtensionMediaItem,
        links: List<ExtensionStreamLink>
    ) {
        val current = _episodeSession.value
        _episodeSession.value = current.copy(
            extension = extension,
            seriesTitle = seriesTitle.ifBlank { current.seriesTitle },
            currentEpisodeNumber = episode.number,
            currentEpisodeTitle = episode.title,
            currentEpisodeUrl = episode.url,
            links = links
        )
    }

    fun findAdjacentEpisode(currentNumber: Int, delta: Int): ExtensionMediaItem? {
        val list = _episodeSession.value.episodes
        if (list.isEmpty()) return null
        val idx = list.indexOfFirst { it.number == currentNumber }
        if (idx < 0) return null
        return list.getOrNull(idx + delta)
    }

    fun rememberChapterSequence(sourceName: String, chapters: List<ExtensionMediaItem>) {
        if (sourceName.isNotBlank() && chapters.isNotEmpty()) {
            recentChapterLists[sourceName] = chapters
        }
    }

    fun getChapterSequence(sourceName: String): List<ExtensionMediaItem> =
        recentChapterLists[sourceName].orEmpty()

    fun findExtensionByName(sourceName: String): ExtensionItem? =
        _extensions.value.find { it.name == sourceName }

    fun findAdjacentChapter(sourceName: String, currentChapterUrl: String, currentNumber: Int, delta: Int): ExtensionMediaItem? {
        val list = recentChapterLists[sourceName] ?: return null
        val curIdx = list.indexOfFirst { it.url == currentChapterUrl && it.number == currentNumber }
            .takeIf { it >= 0 }
            ?: list.indexOfFirst { it.url == currentChapterUrl }
            .takeIf { it >= 0 }
            ?: list.indexOfFirst { it.number == currentNumber }
        if (curIdx < 0) return null
        val nextIdx = curIdx + delta
        return list.getOrNull(nextIdx)
    }

    fun getRememberedServer(extensionId: String, mediaKey: String): String? =
        prefs.getString("remember_srv_${extensionId}_$mediaKey", null)?.takeIf { it.isNotBlank() }

    fun setRememberedServer(extensionId: String, mediaKey: String, serverName: String?) {
        val key = "remember_srv_${extensionId}_$mediaKey"
        if (serverName.isNullOrBlank()) prefs.edit().remove(key).apply()
        else prefs.edit().putString(key, serverName).apply()
    }

    /**
     * Fetches cover/thumbnail bytes for Coil `ExtensionImageRequest` using the extension's own
     * OkHttpClient + headers (Yugen MihonImageFetcher parity) before falling back to shared client.
     */
    suspend fun loadExtensionImageBytes(extensionId: String, imageUrl: String): ByteArray? = withContext(Dispatchers.IO) {
        if (imageUrl.isBlank()) return@withContext null
        val ext = _extensions.value.find { it.id == extensionId }
        if (ext?.engine == ExtensionEngine.MIHON) {
            mihonEngine.loadCoverBytes(ext, imageUrl)?.let { return@withContext it }
        }
        runCatching {
            val req = Request.Builder()
                .url(imageUrl)
                .header("User-Agent", ExtensionMediaItem.DEFAULT_USER_AGENT)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body.bytes() else null
            }
        }.getOrNull()
    }

    suspend fun loadPageBitmap(
        page: ExtensionPage,
        chapterUrl: String = ""
    ): Bitmap? = withContext(Dispatchers.IO) {
        val url = page.imageUrl
        if (url.isBlank()) return@withContext null
        if (url.startsWith("/") || url.startsWith("file://")) {
            val localFile = File(url.removePrefix("file://"))
            if (localFile.isFile) {
                return@withContext BitmapFactory.decodeFile(localFile.absolutePath)
            }
        }
        val key = sha256("${page.extensionId}|$url")
        memoryCache.get(key)?.let { return@withContext it }

        val diskFile = File(pageCacheDir, "$key.img")
        if (diskFile.exists()) {
            BitmapFactory.decodeFile(diskFile.absolutePath)?.let { bmp ->
                memoryCache.put(key, bmp)
                return@withContext bmp
            }
        }

        val ext = page.extensionId.takeIf { it.isNotBlank() }?.let { id ->
            _extensions.value.find { it.id == id }
        }
        val bytes = if (ext?.engine == ExtensionEngine.MIHON) {
            mihonEngine.loadPageBytes(ext, page, chapterUrl)
        } else null

        val resolvedBytes = bytes ?: runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", page.userAgent)
                .apply {
                    if (page.referer.isNotBlank()) header("Referer", page.referer)
                }
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body.bytes() else null
            }
        }.getOrNull()

        if (resolvedBytes != null && resolvedBytes.isNotEmpty()) {
            runCatching { diskFile.writeBytes(resolvedBytes) }
            BitmapFactory.decodeByteArray(resolvedBytes, 0, resolvedBytes.size)?.also { bmp ->
                memoryCache.put(key, bmp)
            }
        } else {
            null
        }
    }

    suspend fun loadPageBitmap(
        url: String,
        referer: String = "",
        userAgent: String = ExtensionMediaItem.DEFAULT_USER_AGENT
    ): Bitmap? = loadPageBitmap(
        ExtensionPage(index = 0, imageUrl = url, referer = referer, userAgent = userAgent)
    )

    fun buildDownloadKey(extensionId: String, mediaKey: String, isAnime: Boolean, itemUrl: String, number: Int): String =
        sha256("$extensionId|$mediaKey|$isAnime|$number|$itemUrl")

    fun enqueueDownload(
        extension: ExtensionItem,
        mediaKey: String,
        mediaTitle: String,
        item: ExtensionMediaItem,
        isAnime: Boolean
    ) {
        val key = buildDownloadKey(extension.id, mediaKey, isAnime, item.url, item.number)
        val current = _downloads.value[key]
        if (current?.status == ExtensionDownloadStatus.DOWNLOADING ||
            current?.status == ExtensionDownloadStatus.QUEUED
        ) {
            return
        }
        updateDownload(
            ExtensionDownloadEntry(
                key = key,
                extensionId = extension.id,
                mediaKey = mediaKey,
                mediaTitle = mediaTitle,
                itemTitle = item.title,
                itemNumber = item.number,
                itemUrl = item.url,
                isAnime = isAnime,
                thumbnailUrl = item.thumbnailUrl,
                progress = 0f,
                status = ExtensionDownloadStatus.QUEUED
            )
        )
        downloadScope.launch {
            if (isAnime) {
                downloadAnimeEpisode(key, extension, item)
            } else {
                downloadMangaChapter(key, extension, item)
            }
        }
    }

    private suspend fun downloadMangaChapter(
        key: String,
        extension: ExtensionItem,
        item: ExtensionMediaItem
    ) {
        val entry = _downloads.value[key] ?: return
        updateDownload(entry.copy(status = ExtensionDownloadStatus.DOWNLOADING, error = null))
        val targetDir = File(downloadsRootDir, "manga/$key").apply { mkdirs() }
        runCatching {
            val pages = getPagesForChapter(extension, item.url).getOrThrow()
            check(pages.isNotEmpty()) { "Chapter returned 0 pages" }
            val localPages = mutableListOf<ExtensionPage>()
            pages.forEachIndexed { idx, page ->
                val file = File(targetDir, "page_${"%03d".format(idx + 1)}.img")
                val bytes = if (extension.engine == ExtensionEngine.MIHON) {
                    mihonEngine.loadPageBytes(extension, page, item.url)
                } else null
                if (bytes != null) {
                    file.writeBytes(bytes)
                } else {
                    val req = Request.Builder()
                        .url(page.imageUrl)
                        .header("User-Agent", page.userAgent)
                        .apply { if (page.referer.isNotBlank()) header("Referer", page.referer) }
                        .build()
                    httpClient.newCall(req).execute().use { resp ->
                        check(resp.isSuccessful) { "HTTP ${resp.code} on page ${idx + 1}" }
                        file.outputStream().use { out -> resp.body.byteStream().copyTo(out) }
                    }
                }
                localPages += page.copy(imageUrl = file.absolutePath)
                updateDownload(
                    entry.copy(
                        status = ExtensionDownloadStatus.DOWNLOADING,
                        progress = (idx + 1).toFloat() / pages.size.toFloat()
                    )
                )
            }
            val pageUrls = localPages.map { it.imageUrl }
            File(targetDir, "pages.json").writeText(json.encodeToString(pageUrls))
            updateDownload(
                entry.copy(
                    localPath = targetDir.absolutePath,
                    progress = 1f,
                    status = ExtensionDownloadStatus.COMPLETED,
                    error = null
                )
            )
        }.onFailure { err ->
            targetDir.deleteRecursively()
            updateDownload(
                entry.copy(
                    status = ExtensionDownloadStatus.FAILED,
                    error = err.message ?: "Download failed"
                )
            )
        }
    }

    private suspend fun downloadAnimeEpisode(
        key: String,
        extension: ExtensionItem,
        item: ExtensionMediaItem
    ) {
        val entry = _downloads.value[key] ?: return
        updateDownload(entry.copy(status = ExtensionDownloadStatus.DOWNLOADING, error = null))
        val targetDir = File(downloadsRootDir, "anime").apply { mkdirs() }
        val targetFile = File(targetDir, "$key.mp4")
        runCatching {
            val links = loadStreamLinks(extension, item.url).getOrThrow()
            val direct = links.firstOrNull { !it.isHls && !it.url.contains(".m3u8", ignoreCase = true) }
                ?: error("HLS (.m3u8) streams require online playback")
            val req = Request.Builder()
                .url(direct.url)
                .header("User-Agent", direct.userAgent)
                .apply {
                    if (direct.referer.isNotBlank()) header("Referer", direct.referer)
                    if (direct.origin.isNotBlank()) header("Origin", direct.origin)
                }
                .build()
            httpClient.newCall(req).execute().use { resp ->
                check(resp.isSuccessful) { "HTTP ${resp.code} downloading stream" }
                val totalBytes = resp.body.contentLength().coerceAtLeast(1L)
                var copied = 0L
                val buf = ByteArray(16 * 1024)
                resp.body.byteStream().use { input ->
                    targetFile.outputStream().use { out ->
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            out.write(buf, 0, read)
                            copied += read
                            updateDownload(
                                entry.copy(
                                    status = ExtensionDownloadStatus.DOWNLOADING,
                                    progress = (copied.toFloat() / totalBytes.toFloat()).coerceIn(0f, 0.99f)
                                )
                            )
                        }
                    }
                }
            }
            updateDownload(
                entry.copy(
                    localPath = targetFile.absolutePath,
                    progress = 1f,
                    status = ExtensionDownloadStatus.COMPLETED,
                    error = null
                )
            )
        }.onFailure { err ->
            targetFile.delete()
            updateDownload(
                entry.copy(
                    status = ExtensionDownloadStatus.FAILED,
                    error = err.message ?: "Download failed"
                )
            )
        }
    }

    fun getLocalChapterPages(localDirPath: String): List<ExtensionPage> {
        val dir = File(localDirPath)
        val manifest = File(dir, "pages.json")
        if (manifest.isFile) {
            val urls = runCatching { json.decodeFromString<List<String>>(manifest.readText()) }.getOrNull().orEmpty()
            if (urls.isNotEmpty()) {
                return urls.mapIndexed { idx, path -> ExtensionPage(index = idx + 1, imageUrl = path) }
            }
        }
        return dir.listFiles()
            ?.filter { it.isFile && it.extension == "img" }
            ?.sortedBy { it.name }
            ?.mapIndexed { idx, file -> ExtensionPage(index = idx + 1, imageUrl = file.absolutePath) }
            .orEmpty()
    }

    fun deleteDownload(key: String) {
        val entry = _downloads.value[key] ?: return
        if (entry.localPath.isNotBlank()) {
            val file = File(entry.localPath)
            if (file.isDirectory) file.deleteRecursively() else file.delete()
        }
        val next = _downloads.value.toMutableMap().apply { remove(key) }
        _downloads.value = next
        saveDownloads(next)
    }

    private fun updateDownload(entry: ExtensionDownloadEntry) {
        synchronized(downloadsRootDir) {
            val next = _downloads.value.toMutableMap().apply { put(entry.key, entry) }
            _downloads.value = next
            saveDownloads(next)
        }
    }

    private fun loadDownloads(): Map<String, ExtensionDownloadEntry> {
        if (!downloadsIndexFile.isFile) return emptyMap()
        return runCatching {
            val list = json.decodeFromString<List<ExtensionDownloadEntry>>(downloadsIndexFile.readText())
            list.associateBy { it.key }
        }.getOrDefault(emptyMap())
    }

    private fun saveDownloads(map: Map<String, ExtensionDownloadEntry>) {
        runCatching {
            downloadsIndexFile.writeText(json.encodeToString(map.values.toList()))
        }
    }

    private fun mergeDiscovered(discovered: List<ExtensionItem>) {
        val installedPkgs = mihonEngine.getInstalledExtensions().associateBy { it.pkgName }
        val byId = _extensions.value.associateBy { it.id }.toMutableMap()
        discovered.forEach { item ->
            val current = byId[item.id]
            val systemOrSandbox = if (item.engine == ExtensionEngine.MIHON) installedPkgs[item.pkgName] else null
            when {
                systemOrSandbox != null -> {
                    val hasUpdate = item.versionCode > systemOrSandbox.versionCode
                    byId[item.id] = systemOrSandbox.copy(
                        latestVersion = item.latestVersion,
                        downloadUrl = item.downloadUrl,
                        iconUrl = item.iconUrl,
                        repoUrl = item.repoUrl,
                        language = item.language,
                        status = if (hasUpdate) ExtensionStatus.UPDATE_AVAILABLE else ExtensionStatus.INSTALLED
                    )
                }
                current == null -> byId[item.id] = item
                current.status != ExtensionStatus.AVAILABLE && item.versionCode > current.versionCode -> {
                    byId[item.id] = current.copy(
                        latestVersion = item.latestVersion,
                        downloadUrl = item.downloadUrl,
                        status = ExtensionStatus.UPDATE_AVAILABLE
                    )
                }
                else -> byId[item.id] = current.copy(
                    downloadUrl = item.downloadUrl,
                    iconUrl = item.iconUrl ?: current.iconUrl
                )
            }
        }
        val merged = byId.values.toList()
        _extensions.value = merged
        saveExtensions(merged)
    }

    private fun mergeWithSystemInstalled(saved: List<ExtensionItem>): List<ExtensionItem> {
        val byId = saved.associateBy { it.id }.toMutableMap()
        val systemMihon = mihonEngine.getInstalledExtensions().associateBy { it.id }
        byId.keys.toList().forEach { id ->
            val existing = byId[id] ?: return@forEach
            if (existing.engine == ExtensionEngine.MIHON &&
                existing.status != ExtensionStatus.AVAILABLE &&
                !systemMihon.containsKey(id)
            ) {
                byId[id] = existing.copy(
                    status = ExtensionStatus.AVAILABLE,
                    installMode = ExtensionInstallMode.NONE
                )
            }
        }
        systemMihon.forEach { (id, pkgItem) ->
            val existing = byId[id]
            byId[id] = if (existing == null) {
                pkgItem
            } else {
                existing.copy(
                    version = pkgItem.version,
                    versionCode = pkgItem.versionCode,
                    installMode = pkgItem.installMode,
                    localPath = pkgItem.localPath,
                    sourceClass = pkgItem.sourceClass,
                    status = if (existing.versionCode > pkgItem.versionCode && existing.downloadUrl.isNotBlank()) {
                        ExtensionStatus.UPDATE_AVAILABLE
                    } else {
                        ExtensionStatus.INSTALLED
                    }
                )
            }
        }
        return byId.values.toList()
    }

    private fun saveRepoList(list: List<ExtensionRepo>) {
        _repos.value = list
        prefs.edit().putString(KEY_REPOS, json.encodeToString(list)).apply()
    }

    private fun loadRepos(): List<ExtensionRepo> {
        val saved = prefs.getString(KEY_REPOS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<ExtensionRepo>>(saved) }.getOrDefault(emptyList())
    }

    private fun loadExtensions(): List<ExtensionItem> {
        val saved = prefs.getString(KEY_EXTS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<ExtensionItem>>(saved) }.getOrDefault(emptyList())
    }

    private fun saveExtensions(list: List<ExtensionItem>) {
        prefs.edit().putString(KEY_EXTS, json.encodeToString(list)).apply()
    }

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    private fun loadPlayerSettings(): PlayerSettingsConfig {
        val saved = prefs.getString(KEY_PLAYER_SETTINGS, null) ?: return PlayerSettingsConfig()
        return runCatching { json.decodeFromString<PlayerSettingsConfig>(saved) }
            .getOrDefault(PlayerSettingsConfig())
    }

    private fun loadReaderSettings(): ReaderSettingsConfig {
        val saved = prefs.getString(KEY_READER_SETTINGS, null) ?: return ReaderSettingsConfig()
        return runCatching { json.decodeFromString<ReaderSettingsConfig>(saved) }
            .getOrDefault(ReaderSettingsConfig())
    }

    private companion object {
        const val KEY_REPOS = "repos_json"
        const val KEY_EXTS = "exts_json"
        const val KEY_AUTO_SELECT = "auto_select_source"
        const val KEY_SANDBOX_MODE = "mihon_sandbox_mode"
        const val KEY_PLAYER_SETTINGS = "player_settings_json"
        const val KEY_READER_SETTINGS = "reader_settings_json"
    }
}
