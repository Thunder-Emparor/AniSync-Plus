package com.anisync.android.extension

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.os.Build
import android.os.Environment
import android.util.LruCache
import com.anisync.android.data.AppSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.source.model.FilterList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One-tap suggested third-party repositories for the add-repo UI, surfaced
 * as suggestions only (nothing is added until the user taps).
 * NovelSourcery's catalogue URL is `index.pb` (its legacy index is an
 * outdated-app stub and must never be used).
 *
 * No Aniyomi repo is suggested (removed at the user's request): Aniyomi
 * support stays, and users add their own Aniyomi repo URL manually.
 */
object SuggestedExtensionRepos {
    val TSUNDOKU_NOVELSOURCERY = ExtensionRepo(
        url = "https://raw.githubusercontent.com/NovelSourcery/extensions/repo/index.pb",
        name = "NovelSourcery (Tsundoku)",
        type = ExtensionType.NOVEL,
        engine = ExtensionEngine.TSUNDOKU,
        description = "Third-party Tsundoku novel extension catalogue",
    )
    val all: List<ExtensionRepo> = listOf(TSUNDOKU_NOVELSOURCERY)
}

/** One installed extension's results from [ExtensionRepository.searchInstalledExtensions]. */
data class ExtensionSearchGroup(
    val extension: ExtensionItem,
    val cards: List<ExtensionCatalogCard> = emptyList(),
    /** User-actionable failure for this source, or null when it answered. */
    val error: String? = null,
)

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
        .dispatcher(
            Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 16
            }
        )
        .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
        .cookieJar(AniSyncInjektBridge.sharedCookieJar)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val mihonEngine = MihonExtensionEngine(context, httpClient, json)
    val tsundokuEngine = MihonExtensionEngine(context, httpClient, json, ApkExtensionConfig.TSUNDOKU)
    val aniyomiEngine = AniyomiExtensionEngine(context, httpClient, json)
    val cloudStreamEngine = CloudStreamExtensionEngine(context, httpClient, json)
    val lnReaderEngine = LnReaderEngine(context, httpClient, json)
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

    /** Outcome of the last shared-storage download scan (auto-detect). */
    data class DownloadScanState(
        val scanning: Boolean = false,
        val foundCount: Int = 0,
        val addedCount: Int = 0,
        val prunedCount: Int = 0,
        val permissionNeeded: Boolean = false,
        val rootPath: String = "",
        val lastScanAtMs: Long = 0L,
    )

    private val _downloadScanState = MutableStateFlow(DownloadScanState())
    val downloadScanState: StateFlow<DownloadScanState> = _downloadScanState.asStateFlow()
    private val scanLock = Any()
    @Volatile private var lastScanStartedMs = 0L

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
        downloadScope.launch { rescanDownloads(force = true) }
    }

    fun ensureDefaultDownloadFolder(): String {
        val dir = GopeedDownloadEngine.defaultDownloadRoot(context)
        setDownloadRootPath(dir.absolutePath)
        return dir.absolutePath
    }

    init {
        // Auto-detect downloads already in shared storage (e.g. after an
        // uninstall + reinstall wiped the index but not the files).
        downloadScope.launch { rescanDownloads(force = true) }
    }

    private val _playerSettings = MutableStateFlow(loadPlayerSettings())
    val playerSettings: StateFlow<PlayerSettingsConfig> = _playerSettings.asStateFlow()

    private val _readerSettings = MutableStateFlow(loadReaderSettings())
    val readerSettings: StateFlow<ReaderSettingsConfig> = _readerSettings.asStateFlow()

    private val _novelSettings = MutableStateFlow(loadNovelSettings())
    val novelSettings: StateFlow<NovelSettingsConfig> = _novelSettings.asStateFlow()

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

    fun updateNovelSettings(transform: (NovelSettingsConfig) -> NovelSettingsConfig) {
        val updated = transform(_novelSettings.value)
        _novelSettings.value = updated
        prefs.edit().putString(KEY_NOVEL_SETTINGS, json.encodeToString(updated)).apply()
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
        ExtensionEngine.TSUNDOKU -> tsundokuEngine.getBaseUrl(extension)
        ExtensionEngine.ANIYOMI -> aniyomiEngine.getBaseUrl(extension)
        ExtensionEngine.CLOUDSTREAM -> cloudStreamEngine.getBaseUrl(extension)
        ExtensionEngine.LNREADER -> lnReaderEngine.getBaseUrl(extension)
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
        ExtensionEngine.LNREADER -> lnReaderEngine.getDetailsAndChapters(extension, itemUrl, fallbackTitle, fallbackCover)
            .also { res -> res.getOrNull()?.items?.let { rememberChapterSequence(extension.name, it) } }
        ExtensionEngine.TSUNDOKU -> tsundokuEngine.getDetailsAndChapters(extension, itemUrl, fallbackTitle, fallbackCover)
            .also { res -> res.getOrNull()?.items?.let { rememberChapterSequence(extension.name, it) } }
        ExtensionEngine.ANIYOMI -> aniyomiEngine.getDetailsAndEpisodes(extension, itemUrl, fallbackTitle, fallbackCover)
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
        val installedMihon = mihonEngine.getInstalledExtensions(forceRescanSystem = true)
        mihonEngine.evictUninstalled(installedMihon.map { it.pkgName }.toSet())
        tsundokuEngine.evictUninstalled(
            tsundokuEngine.getInstalledExtensions().map { it.pkgName }.toSet()
        )
        aniyomiEngine.evictUninstalled(
            aniyomiEngine.getInstalledExtensions().map { it.pkgName }.toSet()
        )
        val merged = mergeWithSystemInstalled(_extensions.value)
        _extensions.value = merged
        saveExtensions(merged)
    }

    fun getInstalledFor(type: ExtensionType): List<ExtensionItem> {
        val allowNsfw = showNsfwExtensions.value
        return _extensions.value
            .filter {
                // No stream-category clause: Anime search must also cover
                // TV/movie-tagged CloudStream plugins (they are what TV mode
                // shows), otherwise TV-mode search finds the wrong sources.
                it.type == type &&
                    it.status != ExtensionStatus.AVAILABLE &&
                    (allowNsfw || !it.isNsfw)
            }
            .sortedWith(compareByDescending<ExtensionItem> { it.recommended }.thenBy { it.name })
    }

    /**
     * Adds (or re-syncs) a repository, engine-first.
     *
     * When [engine] is given it wins and [type] is derived from it. When it
     * is null, store-index URLs (`index.pb` / `index.json` / `index.min.json`)
     * are sniffed: the index is fetched once and the majority ecosystem of
     * its entries (`.animeextension.` -> Aniyomi, `.novelextension.`/`isNovel`
     * -> Tsundoku, otherwise Mihon) decides the engine, so pasting the Yuzono
     * or NovelSourcery URL under the Anime/Novel tab just works. Non-index
     * URLs (CloudStream `repo.json`, LNReader `plugins.min.json`) keep the
     * historical type -> engine default. A failed sniff falls back to that
     * default too, preserving the old error surface.
     */
    suspend fun addAndSyncRepository(
        url: String,
        type: ExtensionType,
        engine: ExtensionEngine? = null,
    ): Result<Int> {
        val cleanUrl = url.trim()
        if (engine == null && looksLikeStoreIndexUrl(cleanUrl)) {
            val sniffed = mihonEngine.fetchRepository(cleanUrl)
            val items = sniffed.getOrNull()
            if (!items.isNullOrEmpty()) {
                val sniffedEngine = items.groupingBy { it.engine }.eachCount()
                    .maxByOrNull { it.value }?.key
                if (sniffedEngine != null &&
                    sniffedEngine in setOf(
                        ExtensionEngine.MIHON,
                        ExtensionEngine.TSUNDOKU,
                        ExtensionEngine.ANIYOMI,
                    )
                ) {
                    val repo = ExtensionRepo(
                        url = cleanUrl,
                        name = repoDisplayName(cleanUrl),
                        type = typeForEngine(sniffedEngine),
                        engine = sniffedEngine,
                    )
                    saveRepoList((_repos.value.filterNot { it.url == cleanUrl } + repo))
                    mergeDiscovered(items)
                    return Result.success(items.size)
                }
            }
            // The outdated-app placeholder stub is a definitive answer, not a
            // sniff miss: surface it instead of falling through to a
            // wrong-engine fetch with a confusing error.
            (sniffed.exceptionOrNull() as? ExtensionActionException)
                ?.takeIf { it.message?.contains("placeholder", ignoreCase = true) == true }
                ?.let { return Result.failure(it) }
            // Sniff failed/empty: fall through to the type default below.
        }

        val resolvedEngine = engine ?: when (type) {
            ExtensionType.ANIME -> ExtensionEngine.CLOUDSTREAM
            ExtensionType.MANGA -> ExtensionEngine.MIHON
            ExtensionType.NOVEL -> ExtensionEngine.LNREADER
        }
        val placeholderRepo = ExtensionRepo(
            url = cleanUrl,
            name = repoDisplayName(cleanUrl),
            type = typeForEngine(resolvedEngine),
            engine = resolvedEngine,
        )
        return when (resolvedEngine) {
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
            ExtensionEngine.TSUNDOKU -> {
                tsundokuEngine.fetchRepository(cleanUrl).map { items ->
                    saveRepoList((_repos.value.filterNot { it.url == cleanUrl } + placeholderRepo))
                    mergeDiscovered(items)
                    items.size
                }
            }
            ExtensionEngine.ANIYOMI -> {
                aniyomiEngine.fetchRepository(cleanUrl).map { items ->
                    saveRepoList((_repos.value.filterNot { it.url == cleanUrl } + placeholderRepo))
                    mergeDiscovered(items)
                    items.size
                }
            }
            ExtensionEngine.LNREADER -> {
                lnReaderEngine.fetchRepository(cleanUrl).map { items ->
                    saveRepoList((_repos.value.filterNot { it.url == cleanUrl } + placeholderRepo))
                    mergeDiscovered(items)
                    items.size
                }
            }
        }
    }

    private fun looksLikeStoreIndexUrl(url: String): Boolean {
        val clean = url.trim().trimEnd('/').substringBefore('?').lowercase()
        return clean.endsWith("index.pb") ||
            clean.endsWith("index.json") ||
            clean.endsWith("index.min.json")
    }

    private fun typeForEngine(engine: ExtensionEngine): ExtensionType = when (engine) {
        ExtensionEngine.CLOUDSTREAM, ExtensionEngine.ANIYOMI -> ExtensionType.ANIME
        ExtensionEngine.MIHON -> ExtensionType.MANGA
        ExtensionEngine.LNREADER, ExtensionEngine.TSUNDOKU -> ExtensionType.NOVEL
    }

    private fun repoDisplayName(url: String): String =
        url.removePrefix("https://").removePrefix("http://").substringBefore("/")

    /** Refreshes by the repo's stored engine (not re-derived from type). */
    suspend fun refreshRepository(repo: ExtensionRepo): Result<Int> =
        addAndSyncRepository(repo.url, repo.type, repo.engine)

    fun removeRepository(url: String) {
        saveRepoList(_repos.value.filterNot { it.url == url })
        val pruned = _extensions.value.filterNot { it.repoUrl == url && it.status == ExtensionStatus.AVAILABLE }
        _extensions.value = pruned
        saveExtensions(pruned)
    }

    suspend fun installOrUpdate(item: ExtensionItem): Result<String> {
        val result = when (item.engine) {
            ExtensionEngine.MIHON -> installApkExtension(item) { sandbox ->
                mihonEngine.installExtension(item, sandboxMode = sandbox)
            }
            ExtensionEngine.TSUNDOKU -> installApkExtension(item) { sandbox ->
                tsundokuEngine.installExtension(item, sandboxMode = sandbox)
            }
            ExtensionEngine.ANIYOMI -> installApkExtension(item) { sandbox ->
                aniyomiEngine.installExtension(item, sandboxMode = sandbox)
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
            ExtensionEngine.LNREADER -> {
                lnReaderEngine.installPlugin(item).map { installedItem ->
                    val updated = _extensions.value.map { ext ->
                        if (ext.id == item.id) installedItem.copy(repoUrl = item.repoUrl) else ext
                    }
                    _extensions.value = updated
                    saveExtensions(updated)
                    "Installed ${installedItem.name} (${installedItem.version})"
                }
            }
        }
        // UI shows failure messages directly: keep them actionable, never raw
        // exception text (e.g. a DNS hostname error from the download client).
        return result.recoverCatching { err ->
            if (err is ExtensionActionException) throw err
            throw ExtensionActionException(
                friendlyExtensionError(err, "install ${item.name}"),
                retryable = isRetryableNetworkFailure(err),
                cause = err,
            )
        }
    }

    /** Shared Mihon/Tsundoku/Aniyomi APK install (sandbox or system installer). */
    private suspend fun installApkExtension(
        item: ExtensionItem,
        install: suspend (sandboxMode: Boolean) -> Result<ExtensionItem>,
    ): Result<String> {
        val useSandbox = _sandboxMode.value
        return install(useSandbox).map { installedItem ->
            if (useSandbox) {
                val updated = _extensions.value.map { ext ->
                    if (ext.id == item.id) installedItem.copy(repoUrl = item.repoUrl) else ext
                }
                _extensions.value = updated
                saveExtensions(updated)
                "Sandboxed ${installedItem.name} (${installedItem.version})"
            } else {
                "Downloaded ${item.name}. Complete installation in Android prompt."
            }
        }
    }

    fun uninstall(item: ExtensionItem) {
        when (item.engine) {
            ExtensionEngine.MIHON -> uninstallApkExtension(item) { mihonEngine.uninstallExtension(item) }
            ExtensionEngine.TSUNDOKU -> uninstallApkExtension(item) { tsundokuEngine.uninstallExtension(item) }
            ExtensionEngine.ANIYOMI -> uninstallApkExtension(item) { aniyomiEngine.uninstallExtension(item) }
            ExtensionEngine.CLOUDSTREAM -> {
                cloudStreamEngine.deletePlugin(item)
                markExtensionAvailable(item)
            }
            ExtensionEngine.LNREADER -> {
                lnReaderEngine.uninstallPlugin(item)
                markExtensionAvailable(item)
            }
        }
    }

    private fun uninstallApkExtension(item: ExtensionItem, uninstall: () -> Boolean) {
        val removed = uninstall()
        if (removed && item.installMode == ExtensionInstallMode.SANDBOXED) {
            markExtensionAvailable(item)
        }
    }

    private fun markExtensionAvailable(item: ExtensionItem) {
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

    /**
     * Filters in the manga [FilterList] shape the browse UI already renders.
     * Aniyomi's [AnimeFilterList] is adapted (states sync back on catalog
     * calls); use [getAnimeFilterList] for the native anime shape.
     */
    fun getMihonFilterList(extension: ExtensionItem): FilterList = when (extension.engine) {
        ExtensionEngine.MIHON -> mihonEngine.getFilterList(extension)
        ExtensionEngine.TSUNDOKU -> tsundokuEngine.getFilterList(extension)
        ExtensionEngine.ANIYOMI -> aniyomiEngine.getFilterListAsMangaFilters(extension)
        ExtensionEngine.LNREADER -> lnReaderEngine.getFilterList(extension)
        ExtensionEngine.CLOUDSTREAM -> FilterList()
    }

    /** Native Aniyomi filters; empty for other engines. */
    fun getAnimeFilterList(extension: ExtensionItem): AnimeFilterList =
        if (extension.engine == ExtensionEngine.ANIYOMI) {
            aniyomiEngine.getFilterList(extension)
        } else {
            AnimeFilterList(emptyList())
        }

    fun getCloudStreamSections(extension: ExtensionItem): List<String> =
        if (extension.engine == ExtensionEngine.CLOUDSTREAM) cloudStreamEngine.getSectionNames(extension) else emptyList()

    suspend fun getCatalog(
        extension: ExtensionItem,
        filter: ExtensionFilterMode,
        query: String = "",
        mihonFilters: FilterList? = null,
        cloudStreamSectionIndex: Int? = null,
        page: Int = 1,
        animeFilters: AnimeFilterList? = null,
    ): Result<List<ExtensionCatalogCard>> {
        return when (extension.engine) {
            ExtensionEngine.MIHON -> mihonEngine.getCatalog(extension, filter, query, mihonFilters, page)
            ExtensionEngine.TSUNDOKU -> tsundokuEngine.getCatalog(extension, filter, query, mihonFilters, page)
            ExtensionEngine.ANIYOMI -> aniyomiEngine.getCatalog(
                extension,
                filter,
                query,
                animeFilters ?: mihonFilters?.let { aniyomiEngine.syncAdaptedFilters(extension, it) },
                page,
            )
            ExtensionEngine.CLOUDSTREAM -> cloudStreamEngine.getCatalog(extension, filter, query, cloudStreamSectionIndex, page)
            ExtensionEngine.LNREADER -> lnReaderEngine.getCatalog(extension, filter, query, mihonFilters, page)
        }
    }

    /**
     * Item 6 backend: searches every installed extension for [type] (all
     * engines) with one query, grouped per extension with per-source errors.
     * Fan-out mirrors the downloads page worker pool (bounded semaphore +
     * async/awaitAll). Groups keep installed order (recommended, then name);
     * empty groups are included so the UI can show "no results in X" or hide
     * them. Blank query returns no groups.
     */
    /**
     * Streaming variant: each source's group is emitted as soon as that source
     * answers, and every source is bounded by a 25s timeout, so one dead/slow
     * extension can no longer withhold all results behind an awaitAll barrier
     * (which read as "search not working").
     */
    fun searchInstalledExtensionsFlow(
        type: ExtensionType,
        query: String,
    ): Flow<ExtensionSearchGroup> = channelFlow {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return@channelFlow
        val installed = getInstalledFor(type)
        val semaphore = Semaphore(6)
        installed.forEach { extension ->
            launch(Dispatchers.IO) {
                semaphore.withPermit {
                    val result = withTimeoutOrNull(25_000L) {
                        getCatalog(extension, ExtensionFilterMode.CUSTOM, query = cleanQuery)
                    }
                    send(
                        if (result == null) {
                            ExtensionSearchGroup(
                                extension = extension,
                                error = "Timed out searching ${extension.name}. Tap Retry to try again.",
                            )
                        } else {
                            ExtensionSearchGroup(
                                extension = extension,
                                cards = result.getOrNull().orEmpty(),
                                error = result.exceptionOrNull()?.let { err ->
                                    (err as? ExtensionActionException)?.message
                                        ?: friendlyExtensionError(err, "search ${extension.name}")
                                },
                            )
                        }
                    )
                }
            }
        }
    }

    suspend fun searchInstalledExtensions(
        type: ExtensionType,
        query: String,
    ): List<ExtensionSearchGroup> {
        val groups = mutableListOf<ExtensionSearchGroup>()
        searchInstalledExtensionsFlow(type, query).collect { groups += it }
        val order = getInstalledFor(type).mapIndexed { index, ext -> ext.id to index }.toMap()
        return groups.sortedBy { order[it.extension.id] ?: Int.MAX_VALUE }
    }

    suspend fun getChaptersForManga(
        extension: ExtensionItem,
        mangaUrl: String
    ): Result<List<ExtensionMediaItem>> = when (extension.engine) {
        ExtensionEngine.LNREADER -> lnReaderEngine.getDetailsAndChapters(
            extension = extension,
            novelPath = mangaUrl,
            fallbackTitle = extension.name,
            fallbackCover = null,
        ).map { it.items }
        ExtensionEngine.MIHON -> mihonEngine.getChapterList(extension, mangaUrl)
        ExtensionEngine.TSUNDOKU -> tsundokuEngine.getChapterList(extension, mangaUrl)
        ExtensionEngine.CLOUDSTREAM, ExtensionEngine.ANIYOMI -> Result.failure(
            ExtensionActionException(
                "${extension.name} is an anime source; it has episodes, not chapters.",
                retryable = false,
            )
        )
    }.also { res ->
        res.getOrNull()?.let { list ->
            rememberChapterSequence(extension.name, list)
            // Remember WHICH extension produced this chapter list: the reader
            // route only carries the source name, and same-named sources exist
            // in both LNReader and Tsundoku, so name-only lookup can dispatch
            // a chapter URL to the wrong engine and hang.
            recentChapterSources[extension.name] = extension
        }
    }

    suspend fun getNovelChapterHtml(
        extension: ExtensionItem,
        chapterUrl: String,
    ): Result<String> =
        // Hard bound: a wedged source (JS host, Cloudflare wall, retry loop)
        // must surface error+Retry in the reader/downloads, never spin forever.
        (withTimeoutOrNull(60_000L) { getNovelChapterHtmlInternal(extension, chapterUrl) }
            ?: Result.failure(
                ExtensionActionException(
                    "Chapter timed out loading from ${extension.name}. " +
                        "Check your connection, then tap Retry.",
                    retryable = true,
                )
            ))
            // LNReader/Tsundoku bodies and older downloaded .html files may
            // be JSON-wrapped or HTML-escaped; unwrap once here so the
            // reader, downloads (saved .html), and offline open all see
            // real HTML/plain text. See NovelChapterContent.kt.
            .map { unwrapNovelChapterContent(it) }

    private suspend fun getNovelChapterHtmlInternal(
        extension: ExtensionItem,
        chapterUrl: String,
    ): Result<String> = when {
        chapterUrl.startsWith("local_novel://") ||
            chapterUrl.startsWith("file://") ||
            chapterUrl.startsWith("/") -> withContext(Dispatchers.IO) {
            runCatching {
                val path = chapterUrl
                    .removePrefix("local_novel://")
                    .removePrefix("file://")
                val file = File(path)
                check(file.isFile && file.length() > 0L) { "Offline novel chapter missing: $path" }
                file.readText()
            }
        }
        extension.engine == ExtensionEngine.TSUNDOKU ->
            tsundokuEngine.getChapterText(extension, chapterUrl)
        extension.engine == ExtensionEngine.LNREADER ->
            lnReaderEngine.getChapterHtml(extension, chapterUrl)
        else -> Result.failure(
            ExtensionActionException(
                "${extension.name} is not a novel source, so it has no chapter text.",
                retryable = false,
            )
        )
    }

    suspend fun getEpisodesForShow(
        extension: ExtensionItem,
        showUrl: String
    ): Result<List<ExtensionMediaItem>> = when (extension.engine) {
        ExtensionEngine.CLOUDSTREAM -> cloudStreamEngine.getEpisodes(extension, showUrl)
        ExtensionEngine.ANIYOMI -> aniyomiEngine.getEpisodes(extension, showUrl)
        ExtensionEngine.MIHON, ExtensionEngine.TSUNDOKU, ExtensionEngine.LNREADER -> Result.failure(
            ExtensionActionException(
                "${extension.name} is not an anime source; it has chapters, not episodes.",
                retryable = false,
            )
        )
    }.also { res ->
        res.getOrNull()?.let { list ->
            rememberEpisodeSequence(extension, "", list)
        }
    }

    suspend fun getPagesForChapter(
        extension: ExtensionItem,
        chapterUrl: String
    ): Result<List<ExtensionPage>> = when (extension.engine) {
        ExtensionEngine.MIHON -> mihonEngine.getPageList(extension, chapterUrl)
        ExtensionEngine.TSUNDOKU, ExtensionEngine.LNREADER -> Result.failure(
            ExtensionActionException(
                "${extension.name} is a novel source; its chapters open in the novel reader, not as pages.",
                retryable = false,
            )
        )
        ExtensionEngine.CLOUDSTREAM, ExtensionEngine.ANIYOMI -> Result.failure(
            ExtensionActionException(
                "${extension.name} is an anime source; it has episodes, not pages.",
                retryable = false,
            )
        )
    }

    suspend fun loadStreamLinks(
        extension: ExtensionItem,
        episodeUrl: String
    ): Result<List<ExtensionStreamLink>> = when (extension.engine) {
        ExtensionEngine.CLOUDSTREAM -> cloudStreamEngine.loadLinks(extension, episodeUrl)
        ExtensionEngine.ANIYOMI -> aniyomiEngine.loadStreamLinks(extension, episodeUrl)
        ExtensionEngine.MIHON, ExtensionEngine.TSUNDOKU, ExtensionEngine.LNREADER -> Result.failure(
            ExtensionActionException(
                "${extension.name} is not an anime source, so it has no streams.",
                retryable = false,
            )
        )
    }.also { res ->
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
    private val recentChapterSources = ConcurrentHashMap<String, ExtensionItem>()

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

    /**
     * Resolves the novel source for the reader: the exact extension that
     * produced the current chapter list wins; otherwise only installed novel
     * engines (LNReader/Tsundoku) are considered, so a same-named manga/anime
     * or merely-available entry can never shadow the real source.
     */
    fun findNovelExtension(sourceName: String): ExtensionItem? {
        val clean = sourceName.trim()
        recentChapterSources[clean]?.let { remembered ->
            _extensions.value.find { it.id == remembered.id }?.let { return it }
            return remembered
        }
        val novel = _extensions.value.filter {
            it.type == ExtensionType.NOVEL &&
                (it.engine == ExtensionEngine.LNREADER || it.engine == ExtensionEngine.TSUNDOKU)
        }
        val installed = novel.filter { it.status != ExtensionStatus.AVAILABLE }
        return installed.find { it.name.equals(clean, ignoreCase = true) }
            ?: novel.find { it.name.equals(clean, ignoreCase = true) }
            ?: installed.find { it.pkgName.equals(clean, ignoreCase = true) || it.id.equals(clean, ignoreCase = true) }
    }

    fun findExtensionByName(sourceName: String): ExtensionItem? {
        val clean = sourceName.trim()
        val list = _extensions.value
        return list.find { it.name == clean }
            ?: list.find { it.name.equals(clean, ignoreCase = true) }
            ?: list.find { it.pkgName.equals(clean, ignoreCase = true) || it.id.equals(clean, ignoreCase = true) }
    }

    fun getNovelBookmarks(bookKey: String): List<NovelTextBookmark> {
        val raw = prefs.getString("novel_marks_$bookKey", null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<NovelTextBookmark>>(raw) }.getOrDefault(emptyList())
    }

    fun saveNovelBookmark(bookKey: String, bookmark: NovelTextBookmark): List<NovelTextBookmark> {
        val current = getNovelBookmarks(bookKey).filterNot { it.id == bookmark.id }.toMutableList()
        current.add(0, bookmark)
        prefs.edit().putString("novel_marks_$bookKey", json.encodeToString(current)).apply()
        return current
    }

    fun removeNovelBookmark(bookKey: String, bookmarkId: String): List<NovelTextBookmark> {
        val next = getNovelBookmarks(bookKey).filterNot { it.id == bookmarkId }
        prefs.edit().putString("novel_marks_$bookKey", json.encodeToString(next)).apply()
        return next
    }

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
     * Fetches cover/thumbnail bytes for Coil `ExtensionImageRequest`.
     *
     * Posters were blank for CloudStream sources because this used to hand the raw
     * `posterUrl` to OkHttp with only a User-Agent: relative/protocol-relative URLs
     * throw, `http://` URLs are blocked as cleartext (targetSdk 37), and hotlink-
     * protected CDNs 403 without the source's Referer/`posterHeaders`. Now the URL is
     * absolutized against the source base, source headers + Referer are sent, an
     * HTTPS upgrade is tried for cleartext URLs, and a header-less retry covers CDNs
     * that reject a foreign Referer. Mihon still goes through its own source client
     * first (cookies/Cloudflare), with this as fallback.
     */
    suspend fun loadExtensionImageBytes(
        extensionId: String,
        imageUrl: String,
        headers: Map<String, String> = emptyMap(),
        baseUrl: String? = null,
    ): ByteArray? = withContext(Dispatchers.IO) {
        if (imageUrl.isBlank()) return@withContext null
        if (imageUrl.startsWith("data:image/", ignoreCase = true)) {
            return@withContext runCatching {
                android.util.Base64.decode(
                    imageUrl.substringAfter(',', ""),
                    android.util.Base64.DEFAULT,
                ).takeIf { it.isNotEmpty() }
            }.getOrNull()
        }
        val ext = _extensions.value.find { it.id == extensionId }
        // Only pay for a base-URL lookup when the URL actually needs resolving or a
        // Referer: catalog mapping already absolutizes and passes coverBaseUrl.
        val effectiveBase = baseUrl?.takeIf { it.isNotBlank() } ?: ext?.let { item ->
            runCatching {
                when (item.engine) {
                    ExtensionEngine.CLOUDSTREAM -> cloudStreamEngine.getBaseUrl(item)
                    ExtensionEngine.MIHON -> mihonEngine.getBaseUrl(item)
                    ExtensionEngine.TSUNDOKU -> tsundokuEngine.getBaseUrl(item)
                    ExtensionEngine.ANIYOMI -> aniyomiEngine.getBaseUrl(item)
                    ExtensionEngine.LNREADER -> lnReaderEngine.getBaseUrl(item)
                }
            }.getOrNull()
        }
        val resolved = resolveExtensionUrl(effectiveBase, imageUrl) ?: return@withContext null

        if (ext != null) {
            val sourceCoverBytes = when (ext.engine) {
                ExtensionEngine.MIHON -> mihonEngine.loadCoverBytes(ext, resolved)
                ExtensionEngine.TSUNDOKU -> tsundokuEngine.loadCoverBytes(ext, resolved)
                ExtensionEngine.ANIYOMI -> aniyomiEngine.loadCoverBytes(ext, resolved)
                ExtensionEngine.CLOUDSTREAM, ExtensionEngine.LNREADER -> null
            }
            sourceCoverBytes
                ?.takeIf { looksLikeImageBytes(it, null) }
                ?.let { return@withContext it }
        }

        val referer = headers.entries.firstOrNull { it.key.equals("Referer", true) }?.value
            ?: effectiveBase?.takeIf { it.startsWith("http") }?.trimEnd('/')?.plus("/")
        // Attempt 1: source headers + Referer (hotlink protection). Attempt 2: source
        // headers without our Referer (CDNs that reject it). Deduped when identical.
        val headerSets = listOf(
            headers + listOfNotNull(referer?.let { "Referer" to it }),
            headers,
        ).distinct()
        for (candidate in extensionImageUrlCandidates(resolved)) {
            for (headerSet in headerSets) {
                val bytes = runCatching {
                    val builder = Request.Builder().url(candidate)
                    var hasUserAgent = false
                    headerSet.forEach { (name, value) ->
                        if (name.isNotBlank() && value.isNotBlank() && '\n' !in value && '\r' !in value) {
                            builder.header(name, value)
                            if (name.equals("User-Agent", true)) hasUserAgent = true
                        }
                    }
                    if (!hasUserAgent) {
                        builder.header("User-Agent", ExtensionMediaItem.DEFAULT_USER_AGENT)
                    }
                    httpClient.newCall(builder.build()).execute().use { resp ->
                        if (!resp.isSuccessful) null
                        else resp.body.bytes().takeIf {
                            looksLikeImageBytes(it, resp.header("Content-Type"))
                        }
                    }
                }.getOrNull()
                if (bytes != null) return@withContext bytes
            }
        }
        null
    }

    /**
     * Fetches icon bytes for Coil `ExtensionIconRequest`: tries repo `iconUrl` first, then falls back
     * to extracting the native launcher icon from installed/sandboxed Mihon APKs (`PackageManager`).
     */
    suspend fun loadExtensionIconBytes(extensionId: String, iconUrl: String?): ByteArray? = withContext(Dispatchers.IO) {
        val resolvedIcon = resolveExtensionUrl(null, iconUrl)
        if (!resolvedIcon.isNullOrBlank()) {
            for (candidate in extensionImageUrlCandidates(resolvedIcon)) {
                runCatching {
                    val req = Request.Builder()
                        .url(candidate)
                        .header("User-Agent", ExtensionMediaItem.DEFAULT_USER_AGENT)
                        .build()
                    httpClient.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            resp.body.bytes().takeIf {
                                looksLikeImageBytes(it, resp.header("Content-Type"))
                            }
                        } else null
                    }
                }.getOrNull()?.let { return@withContext it }
            }
        }
        val ext = _extensions.value.find { it.id == extensionId } ?: return@withContext null
        when (ext.engine) {
            ExtensionEngine.MIHON -> mihonEngine.loadExtensionIconBytes(ext)
            ExtensionEngine.TSUNDOKU -> tsundokuEngine.loadExtensionIconBytes(ext)
            ExtensionEngine.ANIYOMI -> aniyomiEngine.loadExtensionIconBytes(ext)
            ExtensionEngine.CLOUDSTREAM, ExtensionEngine.LNREADER -> null
        }
    }

    suspend fun getExtensionPreferences(item: ExtensionItem): List<ExtensionPreferenceItem> = when (item.engine) {
        ExtensionEngine.MIHON -> mihonEngine.readPreferences(item)
        ExtensionEngine.TSUNDOKU -> tsundokuEngine.readPreferences(item)
        ExtensionEngine.ANIYOMI -> aniyomiEngine.readPreferences(item)
        ExtensionEngine.LNREADER -> lnReaderEngine.getPreferences(item)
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
            ExtensionEngine.TSUNDOKU -> tsundokuEngine.updatePreference(item, prefKey, newValue)
            ExtensionEngine.ANIYOMI -> aniyomiEngine.updatePreference(item, prefKey, newValue)
            ExtensionEngine.LNREADER -> lnReaderEngine.updatePreference(item, prefKey, newValue)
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
            ExtensionEngine.MIHON, ExtensionEngine.TSUNDOKU,
            ExtensionEngine.ANIYOMI, ExtensionEngine.LNREADER -> false
        }

    fun hasExtensionNativeSettings(item: ExtensionItem): Boolean =
        when (item.engine) {
            ExtensionEngine.CLOUDSTREAM -> cloudStreamEngine.hasPluginNativeSettings(item)
            ExtensionEngine.MIHON, ExtensionEngine.TSUNDOKU,
            ExtensionEngine.ANIYOMI, ExtensionEngine.LNREADER -> false
        }

    fun clearExtensionData(item: ExtensionItem, clearPrefs: Boolean = false) {
        when (item.engine) {
            ExtensionEngine.MIHON -> mihonEngine.clearSourceCookiesAndPrefs(item, clearPrefs)
            ExtensionEngine.TSUNDOKU -> tsundokuEngine.clearSourceCookiesAndPrefs(item, clearPrefs)
            ExtensionEngine.ANIYOMI -> aniyomiEngine.clearSourceCookiesAndPrefs(item, clearPrefs)
            ExtensionEngine.LNREADER -> lnReaderEngine.clearPluginStorage(item, clearPrefs)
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
        /** Explicit ANIME/TV/MANGA/NOVEL kind (TV details pages); null = derive. */
        mediaKind: String? = null,
    ) {
        val key = buildDownloadKey(extension.id, mediaKey, isAnime, item.url, item.number)
        val current = _downloads.value[key]
        if (current?.status == ExtensionDownloadStatus.DOWNLOADING ||
            current?.status == ExtensionDownloadStatus.QUEUED
        ) {
            return
        }
        val resolvedKind = mediaKind?.uppercase()?.takeIf { it.isNotBlank() } ?: when {
            extension.type == ExtensionType.NOVEL || extension.engine == ExtensionEngine.LNREADER -> "NOVEL"
            // TV/movie-tagged CloudStream plugins download into the TV
            // category (own folder + Downloads tab), not Anime.
            isAnime && extension.streamCategory == ExtensionStreamCategory.TV_MOVIE -> "TV"
            isAnime -> "ANIME"
            else -> "MANGA"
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
                mediaKind = resolvedKind,
                thumbnailUrl = posterUrl ?: item.thumbnailUrl,
                progress = 0f,
                status = ExtensionDownloadStatus.QUEUED
            )
        )
        GopeedDownloadService.start(context)
        downloadScope.launch {
            when (resolvedKind) {
                "ANIME", "TV" -> downloadAnimeEpisode(
                    key = key,
                    extension = extension,
                    item = item,
                    mediaTitle = mediaTitle,
                    preferredLink = preferredLink,
                    preferredServerName = preferredServerName,
                )
                "NOVEL" -> downloadNovelChapter(key, extension, item, mediaTitle)
                else -> downloadMangaChapter(key, extension, item, mediaTitle)
            }
        }
    }

    private suspend fun downloadNovelChapter(
        key: String,
        extension: ExtensionItem,
        item: ExtensionMediaItem,
        mediaTitle: String,
    ) {
        val entry = _downloads.value[key] ?: return
        updateDownload(entry.copy(status = ExtensionDownloadStatus.DOWNLOADING, error = null))
        val rootDir = effectiveDownloadRoot()
        val seriesSlug = GopeedDownloadEngine.sanitizePathSegment(mediaTitle)
        val chFileName = "Ch_${item.number}_${GopeedDownloadEngine.sanitizePathSegment(item.title, 40)}.html"
        val targetDir = File(rootDir, "Novel/$seriesSlug").apply { mkdirs() }
        val targetFile = File(targetDir, chFileName)
        runCatching {
            val html = getNovelChapterHtml(extension, item.url).getOrThrow()
            check(novelContentHasReadableText(html)) {
                "Chapter returned no readable text, so nothing was saved. Tap Retry."
            }
            targetFile.writeText(html)
            val bytes = targetFile.length()
            DownloadLibraryScanner.writeSidecar(
                json,
                entry.copy(localPath = targetFile.absolutePath, downloadedBytes = bytes, totalBytes = bytes),
            )
            updateDownload(
                (_downloads.value[key] ?: entry).copy(
                    localPath = targetFile.absolutePath,
                    progress = 1f,
                    downloadedBytes = bytes,
                    totalBytes = bytes,
                    speedBytesPerSec = 0L,
                    status = ExtensionDownloadStatus.COMPLETED,
                    error = null,
                )
            )
        }.onFailure { err ->
            targetFile.delete()
            if (_downloads.value.containsKey(key)) {
                updateDownload(
                    (_downloads.value[key] ?: entry).copy(
                        status = ExtensionDownloadStatus.FAILED,
                        speedBytesPerSec = 0L,
                        error = err.message ?: "Download failed",
                    )
                )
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

            // Bounded parallel page worker pool (~8x faster than sequential single-page fetches)
            val semaphore = Semaphore(8)
            val completedCount = AtomicInteger(0)
            val downloadedBytes = AtomicLong(0L)
            val startNs = System.nanoTime()

            val orderedFiles = coroutineScope {
                pages.mapIndexed { idx, page ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            while (_downloads.value[key]?.status == ExtensionDownloadStatus.PAUSED) {
                                kotlinx.coroutines.delay(400L)
                            }
                            if (_downloads.value[key] == null) error("Download cancelled")

                            val fileName = "page_${"%03d".format(idx + 1)}.img"
                            val file = File(targetDir, fileName)

                            val mihonBytes = if (extension.engine == ExtensionEngine.MIHON) {
                                mihonEngine.loadPageBytes(extension, page, item.url)
                            } else null
                            if (mihonBytes != null && mihonBytes.isNotEmpty()) {
                                file.writeBytes(mihonBytes)
                                downloadedBytes.addAndGet(mihonBytes.size.toLong())
                            } else {
                                val req = Request.Builder()
                                    .url(page.imageUrl)
                                    .header("User-Agent", page.userAgent)
                                    .apply {
                                        if (page.referer.isNotBlank()) header("Referer", page.referer)
                                    }
                                    .build()
                                httpClient.newCall(req).execute().use { resp ->
                                    check(resp.isSuccessful) { "HTTP ${resp.code} on page ${idx + 1}" }
                                    val bytes = resp.body.bytes()
                                    file.writeBytes(bytes)
                                    downloadedBytes.addAndGet(bytes.size.toLong())
                                }
                            }

                            val doneNow = completedCount.incrementAndGet()
                            val bytesNow = downloadedBytes.get()
                            val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.1)
                            val curEntry = _downloads.value[key]
                            if (curEntry != null) {
                                updateDownload(
                                    curEntry.copy(
                                        status = ExtensionDownloadStatus.DOWNLOADING,
                                        progress = (doneNow.toFloat() / pages.size.toFloat()).coerceIn(0f, 0.99f),
                                        downloadedBytes = bytesNow,
                                        speedBytesPerSec = (bytesNow / elapsedSec).toLong(),
                                    )
                                )
                            }
                            page.copy(imageUrl = file.absolutePath)
                        }
                    }
                }.awaitAll()
            }

            val totalBytes = downloadedBytes.get()
            val pageUrls = orderedFiles.map { it.imageUrl }
            File(targetDir, "pages.json").writeText(json.encodeToString(pageUrls))
            DownloadLibraryScanner.writeSidecar(
                json,
                entry.copy(
                    localPath = targetDir.absolutePath,
                    downloadedBytes = totalBytes,
                    totalBytes = totalBytes,
                ),
            )
            updateDownload(
                (_downloads.value[key] ?: entry).copy(
                    localPath = targetDir.absolutePath,
                    progress = 1f,
                    downloadedBytes = totalBytes,
                    totalBytes = totalBytes,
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
        val kindFolder = DownloadLibraryScanner.folderNameForKind(entry.resolvedKind)
        val targetDir = File(rootDir, "$kindFolder/$seriesSlug").apply { mkdirs() }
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
                val hlsOut = downloadHlsSegmentsToFile(
                    playlistUrl = chosen.url,
                    headers = headers,
                    outFile = targetFile,
                    isCancelledOrPaused = {
                        while (_downloads.value[key]?.status == ExtensionDownloadStatus.PAUSED) {
                            kotlinx.coroutines.delay(400L)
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
                targetFile = hlsOut.first
                val downloadedTotal = hlsOut.second
                DownloadLibraryScanner.writeSidecar(
                    json,
                    entry.copy(
                        localPath = targetFile.absolutePath,
                        downloadedBytes = downloadedTotal,
                        totalBytes = downloadedTotal,
                    ),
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
                    connections = 16,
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
                DownloadLibraryScanner.writeSidecar(
                    json,
                    entry.copy(
                        localPath = finalPath,
                        downloadedBytes = finalSnap.totalBytes.coerceAtLeast(finalSnap.downloadedBytes),
                        totalBytes = finalSnap.totalBytes.coerceAtLeast(finalSnap.downloadedBytes),
                    ),
                )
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
    ): Pair<File, Long> {
        fun fetchText(url: String): String {
            val req = Request.Builder().url(url).apply {
                headers.forEach { (k, v) -> if (v.isNotBlank()) header(k, v) }
            }.build()
            return httpClient.newCall(req).execute().use { resp ->
                check(resp.isSuccessful) { "HTTP ${resp.code} reading HLS playlist" }
                resp.body.string()
            }
        }

        fun fetchBytes(url: String): ByteArray {
            val req = Request.Builder().url(url).apply {
                headers.forEach { (k, v) -> if (v.isNotBlank()) header(k, v) }
            }.build()
            return httpClient.newCall(req).execute().use { resp ->
                check(resp.isSuccessful) { "HTTP ${resp.code} fetching HLS data" }
                resp.body.bytes()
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

        data class HlsSeg(
            val index: Int,
            val url: String,
            val keyUri: String?,
            val ivHex: String?,
        )

        var currentSeq = 0L
        var currentKeyUri: String? = null
        var currentIvHex: String? = null
        var initMapUrl: String? = null
        val segments = mutableListOf<HlsSeg>()

        manifest.lines().forEach { rawLine ->
            val line = rawLine.trim()
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    currentSeq = line.substringAfter(":").trim().toLongOrNull() ?: 0L
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    val uri = Regex("""URI="([^"]+)"""").find(line)?.groupValues?.get(1)
                    if (!uri.isNullOrBlank()) initMapUrl = resolveRelative(mediaUrl, uri)
                }
                line.startsWith("#EXT-X-KEY:") -> {
                    val method = Regex("""METHOD=([^,\s]+)""").find(line)?.groupValues?.get(1).orEmpty()
                    if (method.equals("AES-128", ignoreCase = true)) {
                        val uri = Regex("""URI="([^"]+)"""").find(line)?.groupValues?.get(1)
                        currentKeyUri = uri?.let { resolveRelative(mediaUrl, it) }
                        currentIvHex = Regex("""IV=0[xX]([0-9a-fA-F]+)""").find(line)?.groupValues?.get(1)
                    } else if (method.equals("NONE", ignoreCase = true)) {
                        currentKeyUri = null
                        currentIvHex = null
                    }
                }
                line.isNotBlank() && !line.startsWith("#") -> {
                    val segIdx = segments.size
                    val explicitIv = currentIvHex ?: "%032x".format(currentSeq + segIdx)
                    segments += HlsSeg(
                        index = segIdx,
                        url = resolveRelative(mediaUrl, line),
                        keyUri = currentKeyUri,
                        ivHex = explicitIv,
                    )
                }
            }
        }
        check(segments.isNotEmpty()) { "HLS playlist has no downloadable segments" }

        // If #EXT-X-MAP init segment exists, output container is fMP4 (.mp4); otherwise MPEG-TS (.ts)
        val actualOutFile = if (initMapUrl != null && outFile.name.endsWith(".ts", ignoreCase = true)) {
            File(outFile.parentFile, outFile.name.removeSuffix(".ts") + ".mp4")
        } else outFile
        actualOutFile.parentFile?.mkdirs()

        val keyCache = ConcurrentHashMap<String, ByteArray>()
        fun decodeAes128(raw: ByteArray, keyUrl: String?, ivHex: String?): ByteArray {
            if (keyUrl.isNullOrBlank()) return raw
            val keyBytes = keyCache.getOrPut(keyUrl) { fetchBytes(keyUrl) }
            val ivBytes = ByteArray(16).apply {
                val hex = ivHex.orEmpty().padStart(32, '0').takeLast(32)
                for (i in 0 until 16) {
                    this[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
                }
            }
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(ivBytes))
            return cipher.doFinal(raw)
        }

        val written = AtomicLong(0L)
        val startNs = System.nanoTime()
        val semaphore = Semaphore(10)

        actualOutFile.outputStream().buffered(256 * 1024).use { output ->
            if (!initMapUrl.isNullOrBlank()) {
                val initBytes = fetchBytes(initMapUrl!!)
                output.write(initBytes)
                written.addAndGet(initBytes.size.toLong())
            }

            // Download in batches of 10 concurrently, then append in strict segment sequence
            segments.chunked(10).forEach { batch ->
                if (isCancelledOrPaused()) error("Download cancelled")
                val downloadedBatch = coroutineScope {
                    batch.map { seg ->
                        async(Dispatchers.IO) {
                            semaphore.withPermit {
                                val raw = fetchBytes(seg.url)
                                decodeAes128(raw, seg.keyUri, seg.ivHex)
                            }
                        }
                    }.awaitAll()
                }
                downloadedBatch.forEachIndexed { offset, segBytes ->
                    output.write(segBytes)
                    val totalNow = written.addAndGet(segBytes.size.toLong())
                    val doneCount = batch[offset].index + 1
                    val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.1)
                    onProgress(
                        (doneCount.toFloat() / segments.size.toFloat()).coerceIn(0f, 0.99f),
                        totalNow,
                        (totalNow / elapsedSec).toLong(),
                    )
                }
            }
            output.flush()
        }
        return actualOutFile to written.get()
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
                    mediaKind = entry.resolvedKind,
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
            mediaKind = entry.resolvedKind,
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

    fun deleteDownload(key: String) = deleteDownloads(listOf(key))

    /**
     * Removes downloads (files + sidecars + index entries) in one index
     * write. Used by per-item delete, title "Remove all" and the
     * Downloads category "Remove all".
     */
    fun deleteDownloads(keys: Collection<String>) {
        if (keys.isEmpty()) return
        val keySet = keys.toSet()
        val victims = _downloads.value.values.filter { it.key in keySet }
        if (victims.isEmpty()) return
        victims.forEach { entry ->
            entry.gopeedTaskId?.let { tid ->
                downloadScope.launch { gopeedEngine.deleteTask(tid, force = true) }
            }
            if (entry.localPath.isNotBlank()) {
                DownloadLibraryScanner.deleteSidecar(entry.localPath)
                val file = File(entry.localPath)
                if (file.isDirectory) file.deleteRecursively() else file.delete()
                // Prune the now-empty title folder (never the kind folder).
                val parent = file.parentFile
                if (parent != null && parent.isDirectory &&
                    parent.listFiles().isNullOrEmpty() &&
                    parent.name !in DownloadLibraryScanner.KIND_FOLDERS.map { it.first }
                ) {
                    parent.delete()
                }
            }
        }
        synchronized(downloadsRootDir) {
            val next = _downloads.value.toMutableMap().apply {
                victims.forEach { remove(it.key) }
            }
            _downloads.value = next
            saveDownloads(next)
        }
    }

    fun deleteMediaDownloads(mediaKey: String, isAnime: Boolean) {
        deleteDownloads(
            _downloads.value.values
                .filter { it.mediaKey == mediaKey && it.isAnime == isAnime }
                .map { it.key }
        )
    }

    /** Removes every download of one category (ANIME/TV/MANGA/NOVEL). */
    fun deleteAllDownloadsOfKind(kind: String) {
        deleteDownloads(
            _downloads.value.values
                .filter { it.resolvedKind.equals(kind, ignoreCase = true) }
                .map { it.key }
        )
    }

    /**
     * Candidate download roots checked for existing downloads. The
     * configured root first, then the well-known shared-storage spots a
     * previous install may have used (`/storage/emulated/0/Anisync`,
     * `Download/AniSync`, ...), so a reinstall finds its library even
     * though preferences were wiped.
     */
    private fun downloadRootCandidates(): List<File> {
        val external = Environment.getExternalStorageDirectory()
        val publicDownloads =
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val appExternal = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        return listOfNotNull(
            File(_downloadRootPath.value),
            File(external, "Anisync"),
            File(external, "AniSync"),
            File(publicDownloads, "AniSync"),
            File(publicDownloads, "Anisync"),
            appExternal?.let { File(it, "AniSync") },
            File(context.filesDir, "downloads"),
        )
    }

    /**
     * Scans shared storage and reconciles the download index with the
     * files actually present: sidecar/filename entries are merged in,
     * moved files are re-pointed, and completed entries whose file is
     * gone are pruned — but only for roots that were readable, so a
     * missing storage permission never wipes the library. Throttled
     * unless [force] (Downloads open / folder change / app start).
     */
    suspend fun rescanDownloads(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastScanStartedMs < 30_000L) return
        lastScanStartedMs = now
        _downloadScanState.value = _downloadScanState.value.copy(scanning = true)
        try {
            withContext(Dispatchers.IO) {
                synchronized(scanLock) {
                    val hasPerm = GopeedDownloadEngine.hasStoragePermissions(context)
                    val candidates = downloadRootCandidates()
                    val outcome = DownloadLibraryScanner.scan(json, candidates)
                    val scannedPaths = outcome.scannedRoots.map {
                        runCatching { it.canonicalPath }.getOrDefault(it.absolutePath)
                    }
                    var added = 0
                    var pruned = 0
                    synchronized(downloadsRootDir) {
                        val next = _downloads.value.toMutableMap()
                        val byPath = next.values
                            .filter { it.localPath.isNotBlank() }
                            .associateBy { File(it.localPath).absolutePath }
                            .toMutableMap()
                        val byIdentity = next.values.associateBy {
                            "${it.resolvedKind}|${it.mediaTitle.lowercase()}|${it.itemNumber}"
                        }.toMutableMap()

                        for (found in outcome.entries) {
                            val samePath = byPath[found.localPath]
                            if (samePath != null) {
                                if (samePath.status != ExtensionDownloadStatus.COMPLETED ||
                                    samePath.localPath != found.localPath
                                ) {
                                    next[samePath.key] = samePath.copy(
                                        localPath = found.localPath,
                                        status = ExtensionDownloadStatus.COMPLETED,
                                        progress = 1f,
                                        error = null,
                                        downloadedBytes = found.downloadedBytes,
                                        totalBytes = found.totalBytes,
                                    )
                                }
                                continue
                            }
                            val identity =
                                "${found.resolvedKind}|${found.mediaTitle.lowercase()}|${found.itemNumber}"
                            val sameTitle = byIdentity[identity]
                            if (sameTitle != null &&
                                sameTitle.status == ExtensionDownloadStatus.COMPLETED &&
                                !File(sameTitle.localPath).exists()
                            ) {
                                // Same episode/chapter, file moved (new root
                                // after reinstall): keep the rich entry,
                                // re-point it at the found file.
                                val moved = sameTitle.copy(
                                    localPath = found.localPath,
                                    mediaKind = found.resolvedKind,
                                    downloadedBytes = found.downloadedBytes,
                                    totalBytes = found.totalBytes,
                                    error = null,
                                )
                                next[moved.key] = moved
                                byPath[found.localPath] = moved
                                DownloadLibraryScanner.writeSidecar(json, moved)
                            } else if (!next.containsKey(found.key)) {
                                next[found.key] = found
                                byPath[found.localPath] = found
                                byIdentity[identity] = found
                                added++
                                // Stabilise filename-derived entries with a
                                // sidecar so the next reinstall is exact.
                                DownloadLibraryScanner.writeSidecar(json, found)
                            }
                        }

                        // Prune completed entries whose file vanished, only
                        // when their root was actually readable this scan.
                        val foundPaths = outcome.entries.map { it.localPath }.toSet()
                        val toPrune = next.values.filter { entry ->
                            entry.status == ExtensionDownloadStatus.COMPLETED &&
                                entry.localPath.isNotBlank() &&
                                entry.localPath !in foundPaths &&
                                !File(entry.localPath).exists() &&
                                scannedPaths.any { root ->
                                    File(entry.localPath).absolutePath.startsWith(root)
                                }
                        }
                        toPrune.forEach { next.remove(it.key) }
                        pruned = toPrune.size

                        if (next != _downloads.value) {
                            _downloads.value = next
                            saveDownloads(next)
                        }
                    }

                    // Fresh install (no folder chosen yet) but downloads
                    // were found elsewhere: adopt that root so new
                    // downloads land beside the existing library.
                    if (!_hasDownloadFolderConfigured.value && outcome.entries.isNotEmpty()) {
                        val bestRoot = outcome.scannedRoots.maxByOrNull { root ->
                            outcome.entries.count {
                                it.localPath.startsWith(
                                    runCatching { root.canonicalPath }
                                        .getOrDefault(root.absolutePath)
                                )
                            }
                        }
                        if (bestRoot != null &&
                            bestRoot.absolutePath != File(_downloadRootPath.value).absolutePath
                        ) {
                            setDownloadRootPath(bestRoot.absolutePath)
                        }
                    }

                    _downloadScanState.value = DownloadScanState(
                        scanning = false,
                        foundCount = outcome.entries.size,
                        addedCount = added,
                        prunedCount = pruned,
                        permissionNeeded = !hasPerm &&
                            (outcome.unreadableRoots.isNotEmpty() ||
                                outcome.scannedRoots.none {
                                    it.absolutePath.startsWith(
                                        Environment.getExternalStorageDirectory().absolutePath
                                    ) &&
                                        !it.absolutePath.contains(context.packageName)
                                }),
                        rootPath = _downloadRootPath.value,
                        lastScanAtMs = System.currentTimeMillis(),
                    )
                }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            _downloadScanState.value = _downloadScanState.value.copy(scanning = false)
        }
    }

    /**
     * Backup restore: extension repositories + installed-extension list.
     * Extension binaries are not embedded in a backup; entries whose
     * local file is gone come back as AVAILABLE so they can be
     * reinstalled from their (restored) repository in one tap.
     */
    fun restoreExtensionData(
        repos: List<ExtensionRepo>,
        extensions: List<ExtensionItem>,
        merge: Boolean,
    ) {
        val nextRepos = if (merge) {
            val byUrl = _repos.value.associateBy { it.url }.toMutableMap()
            repos.forEach { byUrl.putIfAbsent(it.url, it) }
            byUrl.values.toList()
        } else {
            repos
        }
        saveRepoList(nextRepos)

        val restored = extensions.map { item ->
            val localExists = item.localPath.isNotBlank() && File(item.localPath).exists()
            if (localExists) {
                item
            } else {
                item.copy(
                    status = ExtensionStatus.AVAILABLE,
                    installMode = ExtensionInstallMode.NONE,
                    localPath = "",
                )
            }
        }
        val nextExtensions = if (merge) {
            val byId = _extensions.value.associateBy { it.id }.toMutableMap()
            restored.forEach { byId.putIfAbsent(it.id, it) }
            byId.values.toList()
        } else {
            // Keep catalog entries discovered from repos that are not in
            // the backup's installed list, so Browse is not emptied.
            val restoredIds = restored.map { it.id }.toSet()
            restored + _extensions.value.filter {
                it.id !in restoredIds && it.status == ExtensionStatus.AVAILABLE
            }
        }
        _extensions.value = mergeWithSystemInstalled(nextExtensions)
        saveExtensions(_extensions.value)
    }

    /** Backup restore: downloads index (media files stay in storage). */
    fun restoreDownloadsIndex(entries: List<ExtensionDownloadEntry>, merge: Boolean) {
        val cleaned = entries.map { entry ->
            when (entry.status) {
                ExtensionDownloadStatus.DOWNLOADING, ExtensionDownloadStatus.QUEUED ->
                    entry.copy(
                        status = ExtensionDownloadStatus.FAILED,
                        speedBytesPerSec = 0L,
                        gopeedTaskId = null,
                        error = "Restored from backup; tap Retry to download again",
                    )
                else -> entry.copy(speedBytesPerSec = 0L)
            }
        }
        synchronized(downloadsRootDir) {
            val next = if (merge) {
                val byKey = _downloads.value.toMutableMap()
                cleaned.forEach { byKey.putIfAbsent(it.key, it) }
                byKey
            } else {
                cleaned.associateBy { it.key }
            }
            _downloads.value = next
            saveDownloads(next)
        }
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

    /** Installed APK extensions across Mihon/Tsundoku/Aniyomi, by package name. */
    private fun installedApkExtensions(): List<ExtensionItem> =
        mihonEngine.getInstalledExtensions() +
            tsundokuEngine.getInstalledExtensions() +
            aniyomiEngine.getInstalledExtensions()

    private fun mergeDiscovered(discovered: List<ExtensionItem>) {
        val installedPkgs = installedApkExtensions().associateBy { it.pkgName }
        val installedLn = lnReaderEngine.getInstalledExtensions().associateBy { it.id }
        val byId = _extensions.value.associateBy { it.id }.toMutableMap()
        val overrides = loadCategoryOverrides()
        discovered.forEach { rawItem ->
            val item = applyCategoryOverride(rawItem, overrides)
            val current = byId[item.id]
            val systemOrSandbox = when (item.engine) {
                ExtensionEngine.MIHON, ExtensionEngine.TSUNDOKU, ExtensionEngine.ANIYOMI ->
                    installedPkgs[item.pkgName]?.takeIf { it.engine == item.engine }
                ExtensionEngine.LNREADER -> installedLn[item.id]
                ExtensionEngine.CLOUDSTREAM -> null
            }
            when {
                systemOrSandbox != null -> {
                    val hasUpdate = item.versionCode > systemOrSandbox.versionCode
                    byId[item.id] = systemOrSandbox.copy(
                        latestVersion = item.latestVersion,
                        downloadUrl = item.downloadUrl,
                        iconUrl = item.iconUrl ?: systemOrSandbox.iconUrl,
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
        val systemApk = installedApkExtensions().associateBy { it.id }
        val installedLn = lnReaderEngine.getInstalledExtensions().associateBy { it.id }
        // Migration: older builds force-typed novel/anime APKs as mh_/MANGA.
        // Drop such a saved entry when the same package is now claimed under
        // its real engine/id, so it does not linger as a duplicate.
        val claimedPkgs = systemApk.values.associateBy { it.pkgName }
        byId.keys.toList().forEach { id ->
            val existing = byId[id] ?: return@forEach
            val claimed = claimedPkgs[existing.pkgName]
            if (claimed != null && claimed.id != id &&
                existing.engine in setOf(
                    ExtensionEngine.MIHON,
                    ExtensionEngine.TSUNDOKU,
                    ExtensionEngine.ANIYOMI,
                )
            ) {
                byId.remove(id)
            }
        }
        byId.keys.toList().forEach { id ->
            val existing = byId[id] ?: return@forEach
            if ((existing.engine in setOf(
                    ExtensionEngine.MIHON,
                    ExtensionEngine.TSUNDOKU,
                    ExtensionEngine.ANIYOMI,
                ) &&
                    existing.status != ExtensionStatus.AVAILABLE &&
                    !systemApk.containsKey(id)) ||
                (existing.engine == ExtensionEngine.LNREADER &&
                    existing.status != ExtensionStatus.AVAILABLE &&
                    !installedLn.containsKey(id))
            ) {
                byId[id] = existing.copy(
                    status = ExtensionStatus.AVAILABLE,
                    installMode = ExtensionInstallMode.NONE
                )
            }
        }
        systemApk.forEach { (id, pkgItem) ->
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
        installedLn.forEach { (id, lnItem) ->
            val existing = byId[id]
            byId[id] = if (existing == null) {
                lnItem
            } else {
                existing.copy(
                    version = lnItem.version,
                    versionCode = lnItem.versionCode,
                    installMode = ExtensionInstallMode.SANDBOXED,
                    localPath = lnItem.localPath,
                    sourceClass = lnItem.sourceClass,
                    iconUrl = lnItem.iconUrl ?: existing.iconUrl,
                    status = if (existing.versionCode > lnItem.versionCode && existing.downloadUrl.isNotBlank()) {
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

    private fun loadNovelSettings(): NovelSettingsConfig {
        val saved = prefs.getString(KEY_NOVEL_SETTINGS, null) ?: return NovelSettingsConfig()
        return runCatching { json.decodeFromString<NovelSettingsConfig>(saved) }
            .getOrDefault(NovelSettingsConfig())
    }

    private companion object {
        const val KEY_REPOS = "repos_json"
        const val KEY_EXTS = "exts_json"
        const val KEY_AUTO_SELECT = "auto_select_source"
        const val KEY_SANDBOX_MODE = "mihon_sandbox_mode"
        const val KEY_PLAYER_SETTINGS = "player_settings_json"
        const val KEY_READER_SETTINGS = "reader_settings_json"
        const val KEY_NOVEL_SETTINGS = "novel_settings_json"
        const val KEY_DOWNLOAD_ROOT = "download_root_path"
        const val KEY_DOWNLOAD_FOLDER_CONFIGURED = "download_folder_configured"
        const val KEY_CS_CATEGORY_OVERRIDES = "cs_category_overrides_json"
    }
}
