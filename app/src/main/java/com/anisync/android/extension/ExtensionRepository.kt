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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Core extension, repository, and fast manga page preloading/caching engine.
 *
 * - Supports CloudStream repository indexes (repo.json) for Anime.
 * - Supports Mihon repository indexes (index.min.json) for Manga.
 * - Modeled after Yugen's PageLoader.kt with LruCache memory + disk cache + OkHttp headers.
 */
@Singleton
class ExtensionRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val prefs = context.getSharedPreferences("extensions_store", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val pageCacheDir = File(context.cacheDir, "manga_page_cache").apply { mkdirs() }
    private val memoryCache = object : LruCache<String, Bitmap>(
        ((Runtime.getRuntime().maxMemory() / 1024) / 8).toInt().coerceAtLeast(4096)
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    private val _repos = MutableStateFlow(loadRepos())
    val repos: StateFlow<List<ExtensionRepo>> = _repos.asStateFlow()

    private val _extensions = MutableStateFlow(loadExtensions())
    val extensions: StateFlow<List<ExtensionItem>> = _extensions.asStateFlow()

    private val _autoSelectSource = MutableStateFlow(prefs.getBoolean(KEY_AUTO_SELECT, true))
    val autoSelectSource: StateFlow<Boolean> = _autoSelectSource.asStateFlow()

    fun setAutoSelectSource(enabled: Boolean) {
        _autoSelectSource.value = enabled
        prefs.edit().putBoolean(KEY_AUTO_SELECT, enabled).apply()
    }

    fun getInstalledFor(type: ExtensionType): List<ExtensionItem> =
        _extensions.value
            .filter { it.type == type && it.status != ExtensionStatus.AVAILABLE }
            .sortedWith(compareByDescending<ExtensionItem> { it.recommended }.thenBy { it.name })

    fun addRepository(url: String, type: ExtensionType): ExtensionRepo {
        val cleanUrl = url.trim()
        val engine = if (type == ExtensionType.ANIME) ExtensionEngine.CLOUDSTREAM else ExtensionEngine.MIHON
        val name = cleanUrl
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
            .ifBlank { engine.displayName }
        val repo = ExtensionRepo(url = cleanUrl, name = name, type = type, engine = engine)
        val updated = (_repos.value.filterNot { it.url == cleanUrl } + repo)
        _repos.value = updated
        saveRepos(updated)
        return repo
    }

    fun removeRepository(url: String) {
        val updated = _repos.value.filterNot { it.url == url }
        _repos.value = updated
        saveRepos(updated)
    }

    /**
     * Fetches and parses CloudStream repo.json or Mihon index.min.json manifests.
     * Merges newly discovered plugins into the local catalog while keeping installed states.
     */
    suspend fun refreshRepository(repo: ExtensionRepo): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(repo.url)
                .header("User-Agent", ExtensionMediaItem.DEFAULT_USER_AGENT)
                .build()
            httpClient.newCall(request).execute().use { response ->
                check(response.isSuccessful) { "HTTP ${response.code} fetching ${repo.url}" }
                val body = response.body.string()
                val discovered = when (repo.engine) {
                    ExtensionEngine.CLOUDSTREAM -> parseCloudStreamManifest(body, repo.url)
                    ExtensionEngine.MIHON -> parseMihonIndex(body, repo.url)
                }
                val existingById = _extensions.value.associateBy { it.id }.toMutableMap()
                discovered.forEach { item ->
                    val current = existingById[item.id]
                    if (current == null) {
                        existingById[item.id] = item
                    } else if (current.status != ExtensionStatus.AVAILABLE && current.version != item.latestVersion) {
                        existingById[item.id] = current.copy(
                            latestVersion = item.latestVersion,
                            status = ExtensionStatus.UPDATE_AVAILABLE
                        )
                    }
                }
                val merged = existingById.values.toList()
                _extensions.value = merged
                saveExtensions(merged)
                discovered.size
            }
        }
    }

    fun installOrUpdate(id: String) {
        val updated = _extensions.value.map { ext ->
            if (ext.id == id) {
                ext.copy(
                    version = ext.latestVersion,
                    status = ExtensionStatus.INSTALLED
                )
            } else ext
        }
        _extensions.value = updated
        saveExtensions(updated)
    }

    fun uninstall(id: String) {
        val updated = _extensions.value.map { ext ->
            if (ext.id == id) ext.copy(status = ExtensionStatus.AVAILABLE) else ext
        }
        _extensions.value = updated
        saveExtensions(updated)
    }

    fun getEpisodesFor(mediaId: Int, sourceName: String, currentProgress: Int, total: Int?): List<ExtensionMediaItem> {
        val start = (currentProgress + 1).coerceAtLeast(1)
        val end = (total ?: (start + 11)).coerceAtMost(start + 23)
        return (start..end).map { ep ->
            ExtensionMediaItem(
                number = ep,
                title = "Episode $ep",
                subtitle = "$sourceName · 1080p HLS · Sub",
                // Sample public MP4 fallback so native Media3 ExoPlayer plays out-of-the-box during testing
                streamOrChapterUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4",
                referer = "",
                origin = ""
            )
        }
    }

    fun getChaptersFor(mediaId: Int, sourceName: String, currentProgress: Int, total: Int?): List<ExtensionMediaItem> {
        val start = (currentProgress + 1).coerceAtLeast(1)
        val end = (total ?: (start + 11)).coerceAtMost(start + 23)
        return (start..end).map { ch ->
            ExtensionMediaItem(
                number = ch,
                title = "Chapter $ch",
                subtitle = "$sourceName · Fast Yugen Loader"
            )
        }
    }

    fun getCatalogFor(extension: ExtensionItem, filter: ExtensionFilterMode): List<ExtensionCatalogCard> {
        val badgePrefix = if (extension.type == ExtensionType.ANIME) "EP" else "CH"
        val base = listOf(
            Triple(21, "ONE PIECE", "1111"),
            Triple(154587, "Frieren: Beyond Journey's End", "28"),
            Triple(151807, "Solo Leveling", "12"),
            Triple(171018, "DAN DA DAN", "12"),
            Triple(161645, "The Apothecary Diaries", "24"),
            Triple(153518, "Delicious in Dungeon", "24")
        )
        val ordered = when (filter) {
            ExtensionFilterMode.POPULAR -> base
            ExtensionFilterMode.LATEST -> base.reversed()
            ExtensionFilterMode.CUSTOM -> base.sortedBy { it.second }
        }
        return ordered.map { (id, title, count) ->
            ExtensionCatalogCard(
                id = "${extension.id}_$id",
                anilistMediaId = id,
                title = title,
                subtitle = extension.name,
                badge = "$badgePrefix $count"
            )
        }
    }

    /**
     * Yugen-style page fetch with memory LRU + disk caching and custom HTTP headers.
     */
    suspend fun loadPageBitmap(
        url: String,
        referer: String = "",
        userAgent: String = ExtensionMediaItem.DEFAULT_USER_AGENT
    ): Bitmap? = withContext(Dispatchers.IO) {
        val key = sha256(url)
        memoryCache.get(key)?.let { return@withContext it }

        val diskFile = File(pageCacheDir, "$key.img")
        if (diskFile.exists()) {
            BitmapFactory.decodeFile(diskFile.absolutePath)?.let { bmp ->
                memoryCache.put(key, bmp)
                return@withContext bmp
            }
        }

        if (url.isBlank()) return@withContext null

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

    private fun parseCloudStreamManifest(raw: String, repoUrl: String): List<ExtensionItem> {
        val arr: JsonArray = json.parseToJsonElement(raw).jsonArray
        return arr.mapNotNull { el ->
            val obj = el.jsonObject
            val internal = obj["internalName"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.content ?: internal
            val version = obj["version"]?.jsonPrimitive?.content ?: "1"
            val lang = obj["language"]?.jsonPrimitive?.content?.uppercase() ?: "EN"
            val url = obj["url"]?.jsonPrimitive?.content.orEmpty()
            ExtensionItem(
                id = "cs_$internal",
                name = name,
                type = ExtensionType.ANIME,
                engine = ExtensionEngine.CLOUDSTREAM,
                language = lang,
                version = "v$version",
                latestVersion = "v$version",
                status = ExtensionStatus.AVAILABLE,
                baseUrl = url,
                repoUrl = repoUrl
            )
        }
    }

    private fun parseMihonIndex(raw: String, repoUrl: String): List<ExtensionItem> {
        val arr: JsonArray = json.parseToJsonElement(raw).jsonArray
        return arr.mapNotNull { el ->
            val obj = el.jsonObject
            val pkg = obj["pkg"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.content?.removePrefix("Tachiyomi: ") ?: pkg
            val version = obj["version"]?.jsonPrimitive?.content ?: "1.0"
            val lang = obj["lang"]?.jsonPrimitive?.content?.uppercase() ?: "EN"
            ExtensionItem(
                id = "mh_$pkg",
                name = name,
                type = ExtensionType.MANGA,
                engine = ExtensionEngine.MIHON,
                language = lang,
                version = "v$version",
                latestVersion = "v$version",
                status = ExtensionStatus.AVAILABLE,
                repoUrl = repoUrl
            )
        }
    }

    private fun loadRepos(): List<ExtensionRepo> {
        val saved = prefs.getString(KEY_REPOS, null)
        if (!saved.isNullOrBlank()) {
            runCatching { return json.decodeFromString<List<ExtensionRepo>>(saved) }
        }
        return listOf(
            ExtensionRepo(
                url = "https://raw.githubusercontent.com/recloudstream/extensions/master/repo.json",
                name = "CloudStream Official",
                type = ExtensionType.ANIME,
                engine = ExtensionEngine.CLOUDSTREAM
            ),
            ExtensionRepo(
                url = "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.min.json",
                name = "Keiyoushi (Mihon)",
                type = ExtensionType.MANGA,
                engine = ExtensionEngine.MIHON
            )
        )
    }

    private fun saveRepos(list: List<ExtensionRepo>) {
        prefs.edit().putString(KEY_REPOS, json.encodeToString(list)).apply()
    }

    private fun loadExtensions(): List<ExtensionItem> {
        val saved = prefs.getString(KEY_EXTS, null)
        if (!saved.isNullOrBlank()) {
            runCatching { return json.decodeFromString<List<ExtensionItem>>(saved) }
        }
        return defaultSeedExtensions()
    }

    private fun saveExtensions(list: List<ExtensionItem>) {
        prefs.edit().putString(KEY_EXTS, json.encodeToString(list)).apply()
    }

    private fun defaultSeedExtensions(): List<ExtensionItem> = listOf(
        ExtensionItem(
            id = "cs_animepahe",
            name = "AnimePahe",
            type = ExtensionType.ANIME,
            engine = ExtensionEngine.CLOUDSTREAM,
            language = "EN",
            version = "v24",
            latestVersion = "v24",
            status = ExtensionStatus.INSTALLED,
            recommended = true
        ),
        ExtensionItem(
            id = "cs_hianime",
            name = "HiAnime",
            type = ExtensionType.ANIME,
            engine = ExtensionEngine.CLOUDSTREAM,
            language = "EN",
            version = "v18",
            latestVersion = "v19",
            status = ExtensionStatus.UPDATE_AVAILABLE,
            recommended = true
        ),
        ExtensionItem(
            id = "cs_allanime",
            name = "AllAnime",
            type = ExtensionType.ANIME,
            engine = ExtensionEngine.CLOUDSTREAM,
            language = "EN",
            version = "v12",
            latestVersion = "v12",
            status = ExtensionStatus.AVAILABLE
        ),
        ExtensionItem(
            id = "mh_mangadex",
            name = "MangaDex",
            type = ExtensionType.MANGA,
            engine = ExtensionEngine.MIHON,
            language = "MULTI",
            version = "v1.4.3",
            latestVersion = "v1.4.3",
            status = ExtensionStatus.INSTALLED,
            recommended = true
        ),
        ExtensionItem(
            id = "mh_mangasee",
            name = "MangaSee",
            type = ExtensionType.MANGA,
            engine = ExtensionEngine.MIHON,
            language = "EN",
            version = "v1.4.8",
            latestVersion = "v1.5.0",
            status = ExtensionStatus.UPDATE_AVAILABLE,
            recommended = true
        ),
        ExtensionItem(
            id = "mh_comick",
            name = "Comick",
            type = ExtensionType.MANGA,
            engine = ExtensionEngine.MIHON,
            language = "EN",
            version = "v1.4.5",
            latestVersion = "v1.4.5",
            status = ExtensionStatus.AVAILABLE
        )
    )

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
