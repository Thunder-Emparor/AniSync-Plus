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

    /** Caches AniList fuzzy resolution so repeat taps on the same card open instantaneously. */
    private val aniListMatchCache = ConcurrentHashMap<String, ExtensionMatchResolution>()

    private val _repos = MutableStateFlow(loadRepos())
    val repos: StateFlow<List<ExtensionRepo>> = _repos.asStateFlow()

    private val _extensions = MutableStateFlow(mergeWithSystemInstalled(loadExtensions()))
    val extensions: StateFlow<List<ExtensionItem>> = _extensions.asStateFlow()

    private val _autoSelectSource = MutableStateFlow(prefs.getBoolean(KEY_AUTO_SELECT, true))
    val autoSelectSource: StateFlow<Boolean> = _autoSelectSource.asStateFlow()

    private val _sandboxMode = MutableStateFlow(prefs.getBoolean(KEY_SANDBOX_MODE, true))
    val sandboxMode: StateFlow<Boolean> = _sandboxMode.asStateFlow()

    fun setAutoSelectSource(enabled: Boolean) {
        _autoSelectSource.value = enabled
        prefs.edit().putBoolean(KEY_AUTO_SELECT, enabled).apply()
    }

    fun setSandboxMode(enabled: Boolean) {
        _sandboxMode.value = enabled
        prefs.edit().putBoolean(KEY_SANDBOX_MODE, enabled).apply()
    }

    fun rememberShowUrl(extensionId: String, anilistMediaId: Int, url: String) {
        resolvedShowUrls["$extensionId|$anilistMediaId"] = url
    }

    fun getSavedShowUrl(extensionId: String, anilistMediaId: Int): String? =
        resolvedShowUrls["$extensionId|$anilistMediaId"]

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
        ExtensionEngine.CLOUDSTREAM -> cloudStreamEngine.getDetailsAndEpisodes(extension, itemUrl, fallbackTitle, fallbackCover)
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
            Result.success(bestCard?.url)
        }
        rememberShowUrl(source.id, anilistMediaId, winner.url)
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
    ): Result<List<ExtensionMediaItem>> = mihonEngine.getChapterList(extension, mangaUrl)

    suspend fun getEpisodesForShow(
        extension: ExtensionItem,
        showUrl: String
    ): Result<List<ExtensionMediaItem>> = cloudStreamEngine.getEpisodes(extension, showUrl)

    suspend fun getPagesForChapter(
        extension: ExtensionItem,
        chapterUrl: String
    ): Result<List<ExtensionPage>> = mihonEngine.getPageList(extension, chapterUrl)

    suspend fun loadStreamLinks(
        extension: ExtensionItem,
        episodeUrl: String
    ): Result<List<ExtensionStreamLink>> = cloudStreamEngine.loadLinks(extension, episodeUrl)

    suspend fun loadPageBitmap(
        url: String,
        referer: String = "",
        userAgent: String = ExtensionMediaItem.DEFAULT_USER_AGENT
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (url.isBlank()) return@withContext null
        val key = sha256(url)
        memoryCache.get(key)?.let { return@withContext it }

        val diskFile = File(pageCacheDir, "$key.img")
        if (diskFile.exists()) {
            BitmapFactory.decodeFile(diskFile.absolutePath)?.let { bmp ->
                memoryCache.put(key, bmp)
                return@withContext bmp
            }
        }

        runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .apply {
                    if (referer.isNotBlank()) header("Referer", referer)
                }
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val bytes = resp.body.bytes()
                diskFile.writeBytes(bytes)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.also { bmp ->
                    memoryCache.put(key, bmp)
                }
            }
        }.getOrNull()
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

    private companion object {
        const val KEY_REPOS = "repos_json"
        const val KEY_EXTS = "exts_json"
        const val KEY_AUTO_SELECT = "auto_select_source"
        const val KEY_SANDBOX_MODE = "mihon_sandbox_mode"
    }
}
