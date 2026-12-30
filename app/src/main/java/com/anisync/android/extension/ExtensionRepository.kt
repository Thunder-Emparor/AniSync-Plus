package com.anisync.android.extension

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import dagger.hilt.android.qualifiers.ApplicationContext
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
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Production extension repository & Yugen-style fast manga page cache.
 * - Zero hardcoded/dummy repositories or pre-installed placeholder extensions.
 * - Delegates Mihon (Manga) repos, APK install/uninstall, and PathClassLoader calls to [MihonExtensionEngine].
 * - Delegates CloudStream (Anime) `repo.json -> plugins.json`, `.cs3` downloads, and DexClassLoader calls to [CloudStreamExtensionEngine].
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

    private val _repos = MutableStateFlow(loadRepos())
    val repos: StateFlow<List<ExtensionRepo>> = _repos.asStateFlow()

    private val _extensions = MutableStateFlow(mergeWithSystemInstalled(loadExtensions()))
    val extensions: StateFlow<List<ExtensionItem>> = _extensions.asStateFlow()

    private val _autoSelectSource = MutableStateFlow(prefs.getBoolean(KEY_AUTO_SELECT, true))
    val autoSelectSource: StateFlow<Boolean> = _autoSelectSource.asStateFlow()

    fun setAutoSelectSource(enabled: Boolean) {
        _autoSelectSource.value = enabled
        prefs.edit().putBoolean(KEY_AUTO_SELECT, enabled).apply()
    }

    /**
     * Re-scans PackageManager for newly installed or uninstalled Mihon `tachiyomi.extension` APKs.
     */
    fun rescanInstalledPackages() {
        val systemMihon = mihonEngine.getInstalledExtensions()
        mihonEngine.evictUninstalled(systemMihon.map { it.pkgName }.toSet())
        val merged = mergeWithSystemInstalled(_extensions.value)
        _extensions.value = merged
        saveExtensions(merged)
    }

    fun getInstalledFor(type: ExtensionType): List<ExtensionItem> =
        _extensions.value
            .filter { it.type == type && it.status != ExtensionStatus.AVAILABLE }
            .sortedWith(compareByDescending<ExtensionItem> { it.recommended }.thenBy { it.name })

    /**
     * Adds a repository URL, fetches its live manifest (`repo.json -> plugins.json` or `index.min.json`),
     * and merges discovered extensions into the local catalog.
     */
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

    /**
     * Real install/update:
     * - Mihon: downloads the real `.apk` and launches Android's Package Installer via FileProvider.
     * - CloudStream: downloads the real `.cs3` plugin file into internal app storage.
     */
    suspend fun installOrUpdate(item: ExtensionItem): Result<String> {
        return when (item.engine) {
            ExtensionEngine.MIHON -> {
                mihonEngine.downloadAndPromptInstall(item).map {
                    "Downloaded ${item.name}. Complete installation in Android prompt."
                }
            }
            ExtensionEngine.CLOUDSTREAM -> {
                cloudStreamEngine.downloadPlugin(item).map { file ->
                    val updated = _extensions.value.map { ext ->
                        if (ext.id == item.id) {
                            ext.copy(
                                version = ext.latestVersion,
                                status = ExtensionStatus.INSTALLED,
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

    /**
     * Real uninstall:
     * - Mihon: triggers Android `ACTION_DELETE` uninstall prompt.
     * - CloudStream: deletes local `.cs3` file and marks AVAILABLE.
     */
    fun uninstall(item: ExtensionItem) {
        when (item.engine) {
            ExtensionEngine.MIHON -> mihonEngine.promptUninstall(item.pkgName)
            ExtensionEngine.CLOUDSTREAM -> {
                cloudStreamEngine.deletePlugin(item)
                val updated = _extensions.value.map { ext ->
                    if (ext.id == item.id) ext.copy(status = ExtensionStatus.AVAILABLE, localPath = "") else ext
                }
                _extensions.value = updated
                saveExtensions(updated)
            }
        }
    }

    suspend fun getCatalog(
        extension: ExtensionItem,
        filter: ExtensionFilterMode,
        query: String = "",
        page: Int = 1
    ): Result<List<ExtensionCatalogCard>> {
        return when (extension.engine) {
            ExtensionEngine.MIHON -> mihonEngine.getCatalog(extension, filter, query, page)
            ExtensionEngine.CLOUDSTREAM -> cloudStreamEngine.getCatalog(extension, filter, query)
        }
    }

    suspend fun getChaptersForManga(
        extension: ExtensionItem,
        mangaUrl: String
    ): Result<List<ExtensionMediaItem>> = mihonEngine.getChapterList(extension, mangaUrl)

    suspend fun getPagesForChapter(
        extension: ExtensionItem,
        chapterUrl: String
    ): Result<List<ExtensionPage>> = mihonEngine.getPageList(extension, chapterUrl)

    suspend fun loadStreamLinks(
        extension: ExtensionItem,
        episodeUrl: String
    ): Result<List<ExtensionStreamLink>> = cloudStreamEngine.loadLinks(extension, episodeUrl)

    /**
     * Yugen-style page fetch with LruCache memory + disk caching and custom HTTP headers.
     */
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
            val systemInstalled = if (item.engine == ExtensionEngine.MIHON) installedPkgs[item.pkgName] else null
            when {
                systemInstalled != null -> {
                    val hasUpdate = item.versionCode > systemInstalled.versionCode
                    byId[item.id] = systemInstalled.copy(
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
        // Reset any stale Mihon INSTALLED entry if package was uninstalled on device
        val systemMihon = mihonEngine.getInstalledExtensions().associateBy { it.id }
        byId.keys.toList().forEach { id ->
            val existing = byId[id] ?: return@forEach
            if (existing.engine == ExtensionEngine.MIHON &&
                existing.status != ExtensionStatus.AVAILABLE &&
                !systemMihon.containsKey(id)
            ) {
                byId[id] = existing.copy(status = ExtensionStatus.AVAILABLE)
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
    }
}
