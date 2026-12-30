package com.anisync.android.extension

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.os.Build
import android.util.LruCache
import com.anisync.android.data.AppSettings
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
import java.io.ByteArrayInputStream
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
    @ApplicationContext private val context: Context,
    val appSettings: AppSettings
) {
    private val prefs = context.getSharedPreferences("extensions_store_v2", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(AniSyncInjektBridge.sharedCookieJar)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val mihonEngine = MihonExtensionEngine(context, httpClient, json)
    val cloudStreamEngine = CloudStreamExtensionEngine(context, httpClient, json)
    val gopeedEngine = GopeedDownloadEngine(context, json)

    private val pageCacheDir = File(context.cacheDir, "manga_page_cache").apply { mkdirs() }
    private val memoryCache = object : LruCache<String, Bitmap>(
        ((Runtime.getRuntime().maxMemory() / 1024) / 10).toInt().coerceIn(4096, 48 * 1024)
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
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

    /** Sandbox Mode is enabled automatically in the background for Mihon extensions. */
    private val _sandboxMode = MutableStateFlow(true)
    val sandboxMode: StateFlow<Boolean> = _sandboxMode.asStateFlow()

    /** NSFW (18+) extensions visibility bound directly to AniList Settings -> Show adult content (18+). */
    val showNsfwExtensions: StateFlow<Boolean> = appSettings.showAdultContent

    fun setShowNsfwExtensions(show: Boolean) {
        appSettings.setShowAdultContent(show)
    }

    fun setCloudStreamCategory(item: ExtensionItem, category: ExtensionStreamCategory) {
        if (item.engine != ExtensionEngine.CLOUDSTREAM) return
        val map = loadCategoryOverrides().toMutableMap()
        map[item.id] = category.name
        prefs.edit().putString(KEY_CS_CATEGORY_OVERRIDES, json.encodeToString(map)).apply()
        val updated = _extensions.value.map { ext ->
            if (ext.id == item.id) ext.copy(streamCategory = category) else ext
        }
        _extensions.value = updated
        saveExtensions(updated)
    }

    private fun loadCategoryOverrides(): Map<String, String> {
        val raw = prefs.getString(KEY_CS_CATEGORY_OVERRIDES, null) ?: return emptyMap()
        return runCatching { json.decodeFromString<Map<String, String>>(raw) }.getOrDefault(emptyMap())
    }

    private fun applyCategoryOverride(
        item: ExtensionItem,
        overrides: Map<String, String> = loadCategoryOverrides(),
    ): ExtensionItem {
        if (item.engine != ExtensionEngine.CLOUDSTREAM) return item
        val overrideName = overrides[item.id] ?: return item
        val cat = runCatching { ExtensionStreamCategory.valueOf(overrideName) }.getOrNull() ?: return item
        return item.copy(streamCategory = cat)
    }

    private val _downloadRootPath = MutableStateFlow(
        prefs.getString(KEY_DOWNLOAD_ROOT, null)?.takeIf { it.isNotBlank() }
            ?: GopeedDownloadEngine.defaultDownloadRoot(context).absolutePath
    )
    val downloadRootPath: StateFlow<String> = _downloadRootPath.asStateFlow()

    private val _hasDownloadFolderConfigured = MutableStateFlow(
        prefs.getBoolean(KEY_DOWNLOAD_FOLDER_CONFIGURED, false)
    )
    val hasDownloadFolderConfigured: StateFlow<Boolean> = _hasDownloadFolderConfigured.asStateFlow()

    fun setDownloadRootPath(path: String) {
        val clean = path.trim()
        if (clean.isBlank()) return
        val dir = File(clean)
        GopeedDownloadEngine.ensureDownloadSubfolders(dir)
        _downloadRootPath.value = dir.absolutePath
        _hasDownloadFolderConfigured.value = true
        prefs.edit()
            .putString(KEY_DOWNLOAD_ROOT, dir.absolutePath)
            .putBoolean(KEY_DOWNLOAD_FOLDER_CONFIGURED, true)
            .apply()
    }

    fun ensureDefaultDownloadFolder(): String {
        val dir = GopeedDownloadEngine.defaultDownloadRoot(context)
        setDownloadRootPath(dir.absolutePath)
        return dir.absolutePath
    }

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

    fun setSandboxMode(@Suppress("UNUSED_PARAMETER") enabled: Boolean) {
        _sandboxMode.value = true
        prefs.edit().putBoolean(KEY_SANDBOX_MODE, true).apply()
    }

    fun rememberShowUrl(extensionId: String, anilistMediaId: Int, url: String, matchedTitle: String? = null) {
        val key = "$extensionId|$anilistMediaId"
        if (resolvedShowUrls.size > 400) resolvedShowUrls.clear()
        resolvedShowUrls[key] = url
        if (!matchedTitle.isNullOrBlank()) {
            if (resolvedShowTitles.size > 400) resolvedShowTitles.clear()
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

    fun getInstalledFor(type: ExtensionType): List<ExtensionItem> {
        val allowNsfw = showNsfwExtensions.value
        return _extensions.value
            .filter {
                it.type == type &&
                    it.status != ExtensionStatus.AVAILABLE &&
                    (allowNsfw || !it.isNsfw) &&
                    (type != ExtensionType.ANIME ||
                        it.engine != ExtensionEngine.CLOUDSTREAM ||
                        it.streamCategory == ExtensionStreamCategory.ANIME)
            }
            .sortedWith(compareByDescending<ExtensionItem> { it.recommended }.thenBy { it.name })
    }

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
            if (recentChapterLists.size > 40) recentChapterLists.clear()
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

    fun getRememberedDownloadServer(extensionId: String, mediaKey: String): String? =
        prefs.getString("remember_dl_srv_${extensionId}_$mediaKey", null)?.takeIf { it.isNotBlank() }

    fun setRememberedDownloadServer(extensionId: String, mediaKey: String, serverName: String?) {
        val key = "remember_dl_srv_${extensionId}_$mediaKey"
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

    /**
     * Fetches icon bytes for Coil `ExtensionIconRequest`: tries repo `iconUrl` first, then falls back
     * to extracting the native launcher icon from installed/sandboxed Mihon APKs (`PackageManager`).
     */
    suspend fun loadExtensionIconBytes(extensionId: String, iconUrl: String?): ByteArray? = withContext(Dispatchers.IO) {
        if (!iconUrl.isNullOrBlank()) {
            runCatching {
                val req = Request.Builder()
                    .url(iconUrl)
                    .header("User-Agent", ExtensionMediaItem.DEFAULT_USER_AGENT)
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) resp.body.bytes() else null
                }
            }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
        }
        val ext = _extensions.value.find { it.id == extensionId } ?: return@withContext null
        if (ext.engine == ExtensionEngine.MIHON) {
            mihonEngine.loadExtensionIconBytes(ext)
        } else null
    }

    suspend fun getExtensionPreferences(item: ExtensionItem): List<ExtensionPreferenceItem> = when (item.engine) {
        ExtensionEngine.MIHON -> mihonEngine.readPreferences(item)
        ExtensionEngine.CLOUDSTREAM -> listOf(
            ExtensionPreferenceItem.Category("cs_source", "CloudStream Source"),
            ExtensionPreferenceItem.TextValue(
                key = "main_url",
                title = "Source Domain / Mirror URL",
                summary = "Override base domain if mirror changed",
                value = cloudStreamEngine.getCustomBaseUrl(item)
                    ?: cloudStreamEngine.getBaseUrl(item).orEmpty(),
            ),
        )
    }

    suspend fun updateExtensionPreference(item: ExtensionItem, prefKey: String, newValue: Any) {
        when (item.engine) {
            ExtensionEngine.MIHON -> mihonEngine.updatePreference(item, prefKey, newValue)
            ExtensionEngine.CLOUDSTREAM -> {
                if (prefKey == "main_url") {
                    cloudStreamEngine.setCustomBaseUrl(item, newValue.toString())
                }
            }
        }
    }

    fun openExtensionNativeSettings(item: ExtensionItem, activityContext: Context? = null): Boolean =
        when (item.engine) {
            ExtensionEngine.CLOUDSTREAM -> cloudStreamEngine.openPluginSettings(item, activityContext)
            ExtensionEngine.MIHON -> false
        }

    fun hasExtensionNativeSettings(item: ExtensionItem): Boolean =
        when (item.engine) {
            ExtensionEngine.CLOUDSTREAM -> cloudStreamEngine.hasPluginNativeSettings(item)
            ExtensionEngine.MIHON -> false
        }

    fun clearExtensionData(item: ExtensionItem, clearPrefs: Boolean = false) {
        when (item.engine) {
            ExtensionEngine.MIHON -> mihonEngine.clearSourceCookiesAndPrefs(item, clearPrefs)
            ExtensionEngine.CLOUDSTREAM -> {
                if (clearPrefs) cloudStreamEngine.setCustomBaseUrl(item, null)
            }
        }
    }

    /**
     * Decodes a manga page into one or more bounded [Bitmap] tiles, slicing tall webtoon strips
     * via [BitmapRegionDecoder] with RGB_565 so strips like 800x11400 render crisply without
     * holding single ~35 MB bitmap allocations in Compose state.
     */
    suspend fun loadPageTiles(
        page: ExtensionPage,
        chapterUrl: String = "",
        maxWidth: Int = 1440,
        tileMaxHeight: Int = 2200,
    ): List<Bitmap> = withContext(Dispatchers.IO) {
        val url = page.imageUrl
        if (url.isBlank()) return@withContext emptyList()
        if (url.startsWith("/") || url.startsWith("file://")) {
            val localFile = File(url.removePrefix("file://"))
            if (localFile.isFile) {
                return@withContext decodeTiledFile(localFile, sha256("file|${localFile.absolutePath}"), maxWidth, tileMaxHeight)
            }
        }
        val baseKey = sha256("${page.extensionId}|$url")
        val cachedZero = memoryCache.get("${baseKey}_t0")
        if (cachedZero != null) {
            val tiles = mutableListOf(cachedZero)
            var idx = 1
            while (true) {
                val t = memoryCache.get("${baseKey}_t$idx") ?: break
                tiles += t
                idx++
            }
            return@withContext tiles
        }
        memoryCache.get(baseKey)?.let { return@withContext listOf(it) }

        val diskFile = File(pageCacheDir, "$baseKey.img")
        if (diskFile.exists()) {
            diskFile.setLastModified(System.currentTimeMillis())
            val decoded = decodeTiledFile(diskFile, baseKey, maxWidth, tileMaxHeight)
            if (decoded.isNotEmpty()) return@withContext decoded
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
            runCatching {
                diskFile.writeBytes(resolvedBytes)
                prunePageCacheIfNeeded()
            }
            if (diskFile.isFile) {
                val decoded = decodeTiledFile(diskFile, baseKey, maxWidth, tileMaxHeight)
                if (decoded.isNotEmpty()) return@withContext decoded
            }
            decodeSampledBytes(resolvedBytes, maxWidth, 3600)?.let { bmp ->
                memoryCache.put(baseKey, bmp)
                return@withContext listOf(bmp)
            }
        }
        emptyList()
    }

    suspend fun loadPageBitmap(
        page: ExtensionPage,
        chapterUrl: String = ""
    ): Bitmap? = loadPageTiles(page, chapterUrl, maxWidth = 1440, tileMaxHeight = 3600).firstOrNull()

    suspend fun loadPageBitmap(
        url: String,
        referer: String = "",
        userAgent: String = ExtensionMediaItem.DEFAULT_USER_AGENT
    ): Bitmap? = loadPageBitmap(
        ExtensionPage(index = 0, imageUrl = url, referer = referer, userAgent = userAgent)
    )

    private fun decodeTiledFile(
        file: File,
        cacheKey: String,
        maxWidth: Int,
        tileMaxHeight: Int,
    ): List<Bitmap> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return emptyList()

        val sample = computeInSampleSize(w, maxWidth)
        val scaledH = h / sample
        if (scaledH <= tileMaxHeight) {
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                if (h > 2400) inPreferredConfig = Bitmap.Config.RGB_565
            }
            val bmp = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return emptyList()
            memoryCache.put(cacheKey, bmp)
            return listOf(bmp)
        }

        // Tall webtoon strip: slice with BitmapRegionDecoder into crisp tiles
        val tiles = mutableListOf<Bitmap>()
        val decoder = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                BitmapRegionDecoder.newInstance(file.absolutePath)
            } else {
                @Suppress("DEPRECATION")
                BitmapRegionDecoder.newInstance(file.absolutePath, false)
            }
        }.getOrNull()

        if (decoder != null) {
            try {
                val srcSliceH = (tileMaxHeight * sample).coerceAtLeast(1024)
                var top = 0
                var idx = 0
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                while (top < h) {
                    val bottom = (top + srcSliceH).coerceAtMost(h)
                    val tile = decoder.decodeRegion(Rect(0, top, w, bottom), opts)
                    if (tile != null) {
                        memoryCache.put("${cacheKey}_t$idx", tile)
                        tiles += tile
                        idx++
                    }
                    top = bottom
                }
                if (tiles.isNotEmpty()) return tiles
            } catch (_: Throwable) {
                tiles.clear()
            } finally {
                runCatching { decoder.recycle() }
            }
        }

        val fallbackSample = maxOf(sample, computeInSampleSize(h, 4096))
        val opts = BitmapFactory.Options().apply {
            inSampleSize = fallbackSample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val bmp = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return emptyList()
        memoryCache.put(cacheKey, bmp)
        return listOf(bmp)
    }

    private fun decodeSampledBytes(bytes: ByteArray, maxWidth: Int, maxHeight: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sample = maxOf(
            computeInSampleSize(bounds.outWidth, maxWidth),
            computeInSampleSize(bounds.outHeight, maxHeight)
        )
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            if (bounds.outHeight > 2400) inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun computeInSampleSize(actual: Int, targetMax: Int): Int {
        var sample = 1
        while (actual / sample > targetMax) sample *= 2
        return sample
    }

    private fun prunePageCacheIfNeeded(maxBytes: Long = 220L * 1024L * 1024L) {
        val files = pageCacheDir.listFiles() ?: return
        var total = files.sumOf { it.length() }
        if (total <= maxBytes) return
        files.sortBy { it.lastModified() }
        for (f in files) {
            if (total <= maxBytes * 3 / 4) break
            val len = f.length()
            if (f.delete()) total -= len
        }
    }

    fun buildDownloadKey(extensionId: String, mediaKey: String, isAnime: Boolean, itemUrl: String, number: Int): String =
        sha256("$extensionId|$mediaKey|$isAnime|$number|$itemUrl")

    fun enqueueDownload(
        extension: ExtensionItem,
        mediaKey: String,
        mediaTitle: String,
        item: ExtensionMediaItem,
        isAnime: Boolean,
        posterUrl: String? = null,
        preferredLink: ExtensionStreamLink? = null,
        preferredServerName: String? = null,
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
                extensionName = extension.name,
                mediaKey = mediaKey,
                mediaTitle = mediaTitle,
                itemTitle = item.title,
                itemNumber = item.number,
                itemUrl = item.url,
                isAnime = isAnime,
                thumbnailUrl = posterUrl ?: item.thumbnailUrl,
                progress = 0f,
                status = ExtensionDownloadStatus.QUEUED
            )
        )
        GopeedDownloadService.start(context)
        downloadScope.launch {
            if (isAnime) {
                downloadAnimeEpisode(
                    key = key,
                    extension = extension,
                    item = item,
                    mediaTitle = mediaTitle,
                    preferredLink = preferredLink,
                    preferredServerName = preferredServerName,
                )
            } else {
                downloadMangaChapter(key, extension, item, mediaTitle)
            }
        }
    }

    private fun effectiveDownloadRoot(): File {
        val dir = File(_downloadRootPath.value)
        GopeedDownloadEngine.ensureDownloadSubfolders(dir)
        return dir
    }

    private suspend fun downloadMangaChapter(
        key: String,
        extension: ExtensionItem,
        item: ExtensionMediaItem,
        mediaTitle: String,
    ) {
        val entry = _downloads.value[key] ?: return
        updateDownload(entry.copy(status = ExtensionDownloadStatus.DOWNLOADING, error = null))
        val rootDir = effectiveDownloadRoot()
        val seriesSlug = GopeedDownloadEngine.sanitizePathSegment(mediaTitle)
        val chSlug = "Ch_${item.number}_${GopeedDownloadEngine.sanitizePathSegment(item.title, 36)}"
        val targetDir = File(rootDir, "Manga/$seriesSlug/$chSlug").apply { mkdirs() }
        runCatching {
            val pages = getPagesForChapter(extension, item.url).getOrThrow()
            check(pages.isNotEmpty()) { "Chapter returned 0 pages" }
            val localPages = mutableListOf<ExtensionPage>()
            pages.forEachIndexed { idx, page ->
                val cur = _downloads.value[key] ?: error("Download removed")
                while (_downloads.value[key]?.status == ExtensionDownloadStatus.PAUSED) {
                    kotlinx.coroutines.delay(500L)
                }
                if (_downloads.value[key] == null) error("Download cancelled")

                val fileName = "page_${"%03d".format(idx + 1)}.img"
                val file = File(targetDir, fileName)
                val headers = buildMap {
                    put("User-Agent", page.userAgent)
                    if (page.referer.isNotBlank()) put("Referer", page.referer)
                }

                // Prefer direct Gopeed task for standard HTTP page URLs; fallback to HttpSource.getImage
                // for Mihon extensions that decrypt/descramble images via custom interceptors.
                val usedGopeed = if (page.imageUrl.startsWith("http", ignoreCase = true)) {
                    runCatching {
                        val taskId = gopeedEngine.createHttpTask(
                            url = page.imageUrl,
                            targetDir = targetDir,
                            fileName = fileName,
                            headers = headers,
                            downloadRoot = rootDir,
                            connections = 4,
                        )
                        updateDownload((_downloads.value[key] ?: cur).copy(gopeedTaskId = taskId))
                        gopeedEngine.awaitTaskCompletion(taskId) { snap ->
                            val baseFrac = idx.toFloat() / pages.size.toFloat()
                            val stepFrac = if (snap.totalBytes > 0L) {
                                (snap.downloadedBytes.toFloat() / snap.totalBytes.toFloat()).coerceIn(0f, 1f) / pages.size.toFloat()
                            } else 0f
                            updateDownload(
                                (_downloads.value[key] ?: cur).copy(
                                    status = if (snap.status == "pause") ExtensionDownloadStatus.PAUSED else ExtensionDownloadStatus.DOWNLOADING,
                                    progress = (baseFrac + stepFrac).coerceIn(0f, 0.99f),
                                    downloadedBytes = snap.downloadedBytes,
                                    totalBytes = snap.totalBytes,
                                    speedBytesPerSec = snap.speedBytesPerSec,
                                )
                            )
                        }
                        file.isFile && file.length() > 0L
                    }.getOrDefault(false)
                } else false

                if (!usedGopeed) {
                    val bytes = if (extension.engine == ExtensionEngine.MIHON) {
                        mihonEngine.loadPageBytes(extension, page, item.url)
                    } else null
                    if (bytes != null && bytes.isNotEmpty()) {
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
                }
                localPages += page.copy(imageUrl = file.absolutePath)
                updateDownload(
                    (_downloads.value[key] ?: cur).copy(
                        status = ExtensionDownloadStatus.DOWNLOADING,
                        progress = (idx + 1).toFloat() / pages.size.toFloat(),
                    )
                )
            }
            val pageUrls = localPages.map { it.imageUrl }
            File(targetDir, "pages.json").writeText(json.encodeToString(pageUrls))
            updateDownload(
                (_downloads.value[key] ?: entry).copy(
                    localPath = targetDir.absolutePath,
                    progress = 1f,
                    speedBytesPerSec = 0L,
                    status = ExtensionDownloadStatus.COMPLETED,
                    error = null
                )
            )
        }.onFailure { err ->
            targetDir.deleteRecursively()
            if (_downloads.value.containsKey(key)) {
                updateDownload(
                    (_downloads.value[key] ?: entry).copy(
                        status = ExtensionDownloadStatus.FAILED,
                        speedBytesPerSec = 0L,
                        error = err.message ?: "Download failed"
                    )
                )
            }
        }
    }

    private suspend fun downloadAnimeEpisode(
        key: String,
        extension: ExtensionItem,
        item: ExtensionMediaItem,
        mediaTitle: String,
        preferredLink: ExtensionStreamLink? = null,
        preferredServerName: String? = null,
    ) {
        val entry = _downloads.value[key] ?: return
        updateDownload(entry.copy(status = ExtensionDownloadStatus.DOWNLOADING, error = null))
        val rootDir = effectiveDownloadRoot()
        val seriesSlug = GopeedDownloadEngine.sanitizePathSegment(mediaTitle)
        val targetDir = File(rootDir, "Anime/$seriesSlug").apply { mkdirs() }
        val baseFileName = "Ep_${item.number}_${GopeedDownloadEngine.sanitizePathSegment(item.title, 36)}"
        var targetFile = File(targetDir, "$baseFileName.mp4")
        runCatching {
            val chosen = preferredLink ?: run {
                val links = loadStreamLinks(extension, item.url).getOrThrow()
                preferredServerName?.let { wanted ->
                    links.firstOrNull { it.name.equals(wanted, ignoreCase = true) }
                } ?: links.firstOrNull { !it.isHls && !it.url.contains(".m3u8", ignoreCase = true) }
                ?: links.firstOrNull()
                ?: error("No stream link available for ${item.title}")
            }

            val headers = LinkedHashMap<String, String>().apply {
                chosen.headers.forEach { (k, v) -> if (v.isNotBlank()) put(k, v) }
                if (chosen.userAgent.isNotBlank() && keys.none { it.equals("User-Agent", true) }) {
                    put("User-Agent", chosen.userAgent)
                }
                if (chosen.referer.isNotBlank() && keys.none { it.equals("Referer", true) }) {
                    put("Referer", chosen.referer)
                }
                if (chosen.origin.isNotBlank() && keys.none { it.equals("Origin", true) }) {
                    put("Origin", chosen.origin)
                }
            }

            val probe = AnimeStreamProbe.probeUrl(
                client = httpClient,
                url = chosen.url,
                headers = okhttp3.Headers.Builder().apply {
                    headers.forEach { (k, v) -> runCatching { add(k, v) } }
                }.build(),
                hintKind = chosen.streamKind,
            )

            if (probe.kind == StreamKind.HLS || chosen.isHls || chosen.url.contains(".m3u8", ignoreCase = true)) {
                targetFile = File(targetDir, "$baseFileName.ts")
                val downloadedTotal = downloadHlsSegmentsToFile(
                    playlistUrl = chosen.url,
                    headers = headers,
                    outFile = targetFile,
                    isCancelledOrPaused = {
                        while (_downloads.value[key]?.status == ExtensionDownloadStatus.PAUSED) {
                            kotlinx.coroutines.delay(500L)
                        }
                        !_downloads.value.containsKey(key)
                    },
                    onProgress = { progress, bytesDone, speed ->
                        val cur = _downloads.value[key] ?: return@downloadHlsSegmentsToFile
                        updateDownload(
                            cur.copy(
                                status = ExtensionDownloadStatus.DOWNLOADING,
                                progress = progress,
                                downloadedBytes = bytesDone,
                                speedBytesPerSec = speed,
                            )
                        )
                    },
                )
                updateDownload(
                    (_downloads.value[key] ?: entry).copy(
                        localPath = targetFile.absolutePath,
                        progress = 1f,
                        downloadedBytes = downloadedTotal,
                        totalBytes = downloadedTotal,
                        speedBytesPerSec = 0L,
                        status = ExtensionDownloadStatus.COMPLETED,
                        error = null,
                    )
                )
            } else {
                val taskId = gopeedEngine.createHttpTask(
                    url = chosen.url,
                    targetDir = targetDir,
                    fileName = "$baseFileName.mp4",
                    headers = headers,
                    downloadRoot = rootDir,
                    connections = 8,
                )
                updateDownload((_downloads.value[key] ?: entry).copy(gopeedTaskId = taskId))

                val finalSnap = gopeedEngine.awaitTaskCompletion(taskId) { snap ->
                    val cur = _downloads.value[key] ?: return@awaitTaskCompletion
                    val progress = if (snap.totalBytes > 0L) {
                        (snap.downloadedBytes.toFloat() / snap.totalBytes.toFloat()).coerceIn(0f, 0.99f)
                    } else cur.progress
                    updateDownload(
                        cur.copy(
                            status = if (snap.status == "pause") ExtensionDownloadStatus.PAUSED else ExtensionDownloadStatus.DOWNLOADING,
                            progress = progress,
                            downloadedBytes = snap.downloadedBytes,
                            totalBytes = snap.totalBytes,
                            speedBytesPerSec = snap.speedBytesPerSec,
                        )
                    )
                }
                val finalPath = finalSnap.outputFilePath?.takeIf { File(it).exists() }
                    ?: targetFile.absolutePath
                updateDownload(
                    (_downloads.value[key] ?: entry).copy(
                        localPath = finalPath,
                        progress = 1f,
                        downloadedBytes = finalSnap.totalBytes.coerceAtLeast(finalSnap.downloadedBytes),
                        totalBytes = finalSnap.totalBytes.coerceAtLeast(finalSnap.downloadedBytes),
                        speedBytesPerSec = 0L,
                        status = ExtensionDownloadStatus.COMPLETED,
                        error = null,
                    )
                )
            }
        }.onFailure { err ->
            targetFile.delete()
            if (_downloads.value.containsKey(key)) {
                updateDownload(
                    (_downloads.value[key] ?: entry).copy(
                        status = ExtensionDownloadStatus.FAILED,
                        speedBytesPerSec = 0L,
                        error = err.message ?: "Download failed"
                    )
                )
            }
        }
    }

    private suspend fun downloadHlsSegmentsToFile(
        playlistUrl: String,
        headers: Map<String, String>,
        outFile: File,
        isCancelledOrPaused: suspend () -> Boolean,
        onProgress: (Float, Long, Long) -> Unit,
    ): Long {
        fun fetchText(url: String): String {
            val req = Request.Builder().url(url).apply {
                headers.forEach { (k, v) -> if (v.isNotBlank()) header(k, v) }
            }.build()
            return httpClient.newCall(req).execute().use { resp ->
                check(resp.isSuccessful) { "HTTP ${resp.code} reading HLS playlist" }
                resp.body.string()
            }
        }

        fun resolveRelative(base: String, ref: String): String = when {
            ref.startsWith("http://") || ref.startsWith("https://") -> ref
            ref.startsWith("//") -> "https:$ref"
            ref.startsWith("/") -> {
                val schemeHost = base.substringBefore("://") + "://" +
                    base.substringAfter("://").substringBefore('/')
                schemeHost + ref
            }
            else -> base.substringBefore('?').substringBeforeLast('/') + "/" + ref
        }

        var mediaUrl = playlistUrl
        var manifest = fetchText(mediaUrl)
        if (manifest.contains("#EXT-X-STREAM-INF")) {
            val lines = manifest.lines()
            var bestBw = -1L
            var bestUri: String? = null
            for (i in lines.indices) {
                val l = lines[i]
                if (l.startsWith("#EXT-X-STREAM-INF")) {
                    val bw = Regex("""BANDWIDTH=(\d+)""").find(l)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                    val nextLine = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                    if (!nextLine.isNullOrBlank() && bw >= bestBw) {
                        bestBw = bw
                        bestUri = resolveRelative(mediaUrl, nextLine.trim())
                    }
                }
            }
            if (!bestUri.isNullOrBlank()) {
                mediaUrl = bestUri
                manifest = fetchText(mediaUrl)
            }
        }

        val segmentUrls = manifest.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { resolveRelative(mediaUrl, it) }
        check(segmentUrls.isNotEmpty()) { "HLS playlist has no downloadable segments" }

        outFile.parentFile?.mkdirs()
        var written = 0L
        outFile.outputStream().buffered().use { output ->
            segmentUrls.forEachIndexed { idx, segUrl ->
                if (isCancelledOrPaused()) error("Download cancelled")
                val startNs = System.nanoTime()
                val req = Request.Builder().url(segUrl).apply {
                    headers.forEach { (k, v) -> if (v.isNotBlank()) header(k, v) }
                }.build()
                httpClient.newCall(req).execute().use { resp ->
                    check(resp.isSuccessful) { "HTTP ${resp.code} on HLS segment ${idx + 1}" }
                    val bytes = resp.body.bytes()
                    output.write(bytes)
                    written += bytes.size
                    val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                    val speed = (bytes.size / elapsedSec).toLong()
                    onProgress(((idx + 1).toFloat() / segmentUrls.size.toFloat()).coerceIn(0f, 0.99f), written, speed)
                }
            }
        }
        return written
    }

    fun pauseDownload(key: String) {
        val entry = _downloads.value[key] ?: return
        downloadScope.launch {
            entry.gopeedTaskId?.let { gopeedEngine.pauseTask(it) }
            updateDownload(entry.copy(status = ExtensionDownloadStatus.PAUSED, speedBytesPerSec = 0L))
        }
    }

    fun resumeDownload(key: String) {
        val entry = _downloads.value[key] ?: return
        downloadScope.launch {
            if (!entry.gopeedTaskId.isNullOrBlank()) {
                gopeedEngine.continueTask(entry.gopeedTaskId)
                updateDownload(entry.copy(status = ExtensionDownloadStatus.DOWNLOADING))
                GopeedDownloadService.start(context)
            } else {
                val ext = _extensions.value.find { it.id == entry.extensionId } ?: return@launch
                enqueueDownload(
                    extension = ext,
                    mediaKey = entry.mediaKey,
                    mediaTitle = entry.mediaTitle,
                    item = ExtensionMediaItem(
                        number = entry.itemNumber,
                        title = entry.itemTitle,
                        subtitle = ext.name,
                        url = entry.itemUrl,
                        thumbnailUrl = entry.thumbnailUrl,
                    ),
                    isAnime = entry.isAnime,
                    posterUrl = entry.thumbnailUrl,
                )
            }
        }
    }

    fun retryDownload(key: String) {
        val entry = _downloads.value[key] ?: return
        val ext = _extensions.value.find { it.id == entry.extensionId } ?: return
        deleteDownload(key)
        enqueueDownload(
            extension = ext,
            mediaKey = entry.mediaKey,
            mediaTitle = entry.mediaTitle,
            item = ExtensionMediaItem(
                number = entry.itemNumber,
                title = entry.itemTitle,
                subtitle = ext.name,
                url = entry.itemUrl,
                thumbnailUrl = entry.thumbnailUrl,
            ),
            isAnime = entry.isAnime,
            posterUrl = entry.thumbnailUrl,
        )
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
        entry.gopeedTaskId?.let { tid ->
            downloadScope.launch { gopeedEngine.deleteTask(tid, force = true) }
        }
        if (entry.localPath.isNotBlank()) {
            val file = File(entry.localPath)
            if (file.isDirectory) file.deleteRecursively() else file.delete()
        }
        val next = _downloads.value.toMutableMap().apply { remove(key) }
        _downloads.value = next
        saveDownloads(next)
    }

    fun deleteMediaDownloads(mediaKey: String, isAnime: Boolean) {
        _downloads.value.values
            .filter { it.mediaKey == mediaKey && it.isAnime == isAnime }
            .forEach { deleteDownload(it.key) }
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
                .map { entry ->
                    when (entry.status) {
                        ExtensionDownloadStatus.DOWNLOADING, ExtensionDownloadStatus.QUEUED ->
                            if (!entry.gopeedTaskId.isNullOrBlank()) {
                                entry.copy(status = ExtensionDownloadStatus.PAUSED, speedBytesPerSec = 0L)
                            } else {
                                entry.copy(
                                    status = ExtensionDownloadStatus.FAILED,
                                    speedBytesPerSec = 0L,
                                    error = "Interrupted when app closed"
                                )
                            }
                        else -> entry
                    }
                }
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
        val overrides = loadCategoryOverrides()
        discovered.forEach { rawItem ->
            val item = applyCategoryOverride(rawItem, overrides)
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
                        status = ExtensionStatus.UPDATE_AVAILABLE,
                        streamCategory = applyCategoryOverride(item, overrides).streamCategory
                    )
                }
                else -> byId[item.id] = current.copy(
                    downloadUrl = item.downloadUrl,
                    iconUrl = item.iconUrl ?: current.iconUrl,
                    isNsfw = item.isNsfw || current.isNsfw,
                    streamCategory = applyCategoryOverride(item, overrides).streamCategory,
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
        val overrides = loadCategoryOverrides()
        return runCatching {
            json.decodeFromString<List<ExtensionItem>>(saved).map { applyCategoryOverride(it, overrides) }
        }.getOrDefault(emptyList())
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
        const val KEY_DOWNLOAD_ROOT = "download_root_path"
        const val KEY_DOWNLOAD_FOLDER_CONFIGURED = "download_folder_configured"
        const val KEY_CS_CATEGORY_OVERRIDES = "cs_category_overrides_json"
    }
}
