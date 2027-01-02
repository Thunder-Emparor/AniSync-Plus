package com.anisync.android.extension

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.res.AssetManager
import android.content.res.Resources
import android.os.Bundle
import com.lagradost.api.setContext
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.AnimeLoadResponse
import com.lagradost.cloudstream3.CloudStreamApp
import com.lagradost.cloudstream3.CommonActivity
import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.LiveStreamLoadResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.MovieLoadResponse
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvSeriesLoadResponse
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.USER_AGENT
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.fixUrl
import com.lagradost.cloudstream3.plugins.BasePlugin
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.ui.settings.Globals
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.extractorApis
import dalvik.system.DexClassLoader
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.File
import java.security.MessageDigest
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

/**
 * Full CloudStream 3 runtime & `.cs3` engine ported from Yugen:
 * - Configures `CloudStreamApp`, `app.baseClient` (NiceHttp), `NewPipe`, and `CommonActivity`.
 * - Parses `repo.json -> pluginLists -> plugins.json` and manages read-only `.cs3` files.
 * - Executes `plugin.load(context)` -> `APIHolder.allProviders` (`MainAPI`) -> `api.init()`.
 * - Runs `api.getMainPage(page, MainPageRequest)` (flattening `HomePageResponse.items`), falls back to
 *   `api.search("a")` when `!api.hasMainPage`, runs `api.load(url)` for episodes, and runs `api.loadLinks(...)`.
 */
class CloudStreamExtensionEngine(
    private val context: Context,
    private val httpClient: OkHttpClient,
    private val json: Json
) {
    private val pluginDir = File(context.filesDir, "extensions/cloudstream").apply { mkdirs() }
    private val preparedDir = File(context.codeCacheDir, "cs3_prepared").apply { mkdirs() }
    private val dexCacheDir = File(context.codeCacheDir, "cs3_dex").apply { mkdirs() }

    private class LoadedPlugin(
        val file: File,
        val signature: String,
        val plugin: BasePlugin,
        val preparedFile: File,
        val providers: List<MainAPI>
    )

    private val loadedPlugins = ConcurrentHashMap<String, LoadedPlugin>()

    @Volatile
    private var runtimeConfigured = false

    @Synchronized
    private fun ensureRuntimeConfigured() {
        if (runtimeConfigured) return
        val appContext = context.applicationContext
        (appContext as? Application)?.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(activity: Activity) {
                    CommonActivity.INSTANCE.setActivityInstance(activity)
                }
                override fun onActivityPaused(activity: Activity) {
                    if (CommonActivity.INSTANCE.activity === activity) {
                        CommonActivity.INSTANCE.setActivityInstance(null)
                    }
                }
                override fun onActivityCreated(a: Activity, b: Bundle?) = Unit
                override fun onActivityStarted(a: Activity) = Unit
                override fun onActivityStopped(a: Activity) = Unit
                override fun onActivitySaveInstanceState(a: Activity, b: Bundle) = Unit
                override fun onActivityDestroyed(a: Activity) {
                    if (CommonActivity.INSTANCE.activity === a) {
                        CommonActivity.INSTANCE.setActivityInstance(null)
                    }
                }
            }
        )
        setContext(WeakReference(appContext as Any))
        CloudStreamApp.context = appContext
        app.baseClient = httpClient
        app.defaultHeaders = mapOf("User-Agent" to USER_AGENT)
        Globals.layoutProvider = { Globals.PHONE }
        runCatching { NewPipe.init(SimpleNewPipeDownloader(httpClient)) }
        runtimeConfigured = true
    }

    suspend fun fetchRepository(repoUrl: String): Result<Pair<ExtensionRepo, List<ExtensionItem>>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val normalized = normalizeRepoUrl(repoUrl)
                // Resilient fetch: DNS failure for raw.githubusercontent.com
                // must not kill repo sync (DoH + jsDelivr mirror fallback).
                val (_, repoBody) = fetchExtensionTextResilient(
                    httpClient,
                    listOf(normalized),
                    "CloudStream repository",
                ) { it.trimStart().startsWith("{") }
                val repoObj = json.parseToJsonElement(repoBody).jsonObject
                val repoName = repoObj["name"]?.jsonPrimitive?.content
                    ?: normalized.substringAfter("://").substringBefore("/")
                val repoDesc = repoObj["description"]?.jsonPrimitive?.content.orEmpty()
                val repoIcon = repoObj["iconUrl"]?.jsonPrimitive?.content
                val pluginLists = repoObj["pluginLists"]?.jsonArray?.mapNotNull {
                    it.jsonPrimitive.content
                }.orEmpty()
                check(pluginLists.isNotEmpty()) { "repo.json at $normalized contains no pluginLists" }

                val repo = ExtensionRepo(
                    url = normalized,
                    name = repoName,
                    type = ExtensionType.ANIME,
                    engine = ExtensionEngine.CLOUDSTREAM,
                    description = repoDesc,
                    iconUrl = repoIcon
                )

                val discovered = mutableListOf<ExtensionItem>()
                var lastListFailure: Throwable? = null
                for (listUrl in pluginLists) {
                    val listRaw = runCatching {
                        fetchExtensionTextResilient(
                            httpClient,
                            listOf(listUrl),
                            "CloudStream plugin list",
                        ) { it.trimStart().startsWith("[") }.second
                    }.getOrElse {
                        // One dead list must not hide the others, but if every
                        // list fails the sync must report it, not show empty.
                        lastListFailure = it
                        null
                    } ?: continue

                    val arr = runCatching { json.parseToJsonElement(listRaw).jsonArray }.getOrNull() ?: continue
                    arr.forEach { el ->
                        val obj = el.jsonObject
                        val internal = obj["internalName"]?.jsonPrimitive?.content ?: return@forEach
                        val name = obj["name"]?.jsonPrimitive?.content ?: internal
                        val version = obj["version"]?.jsonPrimitive?.content?.toLongOrNull() ?: 1L
                        val lang = obj["language"]?.jsonPrimitive?.content?.uppercase() ?: "EN"
                        val dlUrl = obj["url"]?.jsonPrimitive?.content.orEmpty()
                        val fileHash = obj["fileHash"]?.jsonPrimitive?.content.orEmpty()
                        val fileSize = obj["fileSize"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                        val iconUrl = obj["iconUrl"]?.jsonPrimitive?.content?.replace("%size%", "128")
                        val statusCode = obj["status"]?.jsonPrimitive?.content?.toIntOrNull() ?: 1
                        if (statusCode == 0) return@forEach
                        val tvTypes = obj["tvTypes"]?.jsonArray?.mapNotNull {
                            it.jsonPrimitive.content
                        }.orEmpty()
                        val desc = obj["description"]?.jsonPrimitive?.content.orEmpty()
                        val isNsfw = tvTypes.any { it.equals("NSFW", ignoreCase = true) } ||
                            name.contains("18+", ignoreCase = true) ||
                            name.contains("NSFW", ignoreCase = true) ||
                            desc.contains("NSFW", ignoreCase = true) ||
                            normalized.contains("nsfw", ignoreCase = true)
                        val hasAnimeType = tvTypes.any {
                            it.equals("Anime", true) ||
                                it.equals("AnimeMovie", true) ||
                                it.equals("OVA", true) ||
                                it.equals("Cartoon", true)
                        }
                        val hasTvOrMovieOnly = tvTypes.isNotEmpty() && !hasAnimeType && tvTypes.any {
                            it.equals("Movie", true) ||
                                it.equals("TvSeries", true) ||
                                it.equals("AsianDrama", true) ||
                                it.equals("Documentary", true) ||
                                it.equals("Live", true) ||
                                it.equals("Torrent", true)
                        }
                        val streamCategory = if (hasTvOrMovieOnly) {
                            ExtensionStreamCategory.TV_MOVIE
                        } else {
                            ExtensionStreamCategory.ANIME
                        }
                        val localFile = File(pluginDir, "${safeFileName(internal)}.cs3")
                        discovered += ExtensionItem(
                            id = "cs_$internal",
                            name = name,
                            pkgName = internal,
                            type = ExtensionType.ANIME,
                            engine = ExtensionEngine.CLOUDSTREAM,
                            language = lang,
                            version = "v$version",
                            latestVersion = "v$version",
                            versionCode = version,
                            status = if (localFile.exists()) ExtensionStatus.INSTALLED else ExtensionStatus.AVAILABLE,
                            installMode = if (localFile.exists()) ExtensionInstallMode.SANDBOXED else ExtensionInstallMode.NONE,
                            downloadUrl = dlUrl,
                            iconUrl = iconUrl,
                            repoUrl = normalized,
                            localPath = if (localFile.exists()) localFile.absolutePath else "",
                            isNsfw = isNsfw,
                            streamCategory = streamCategory,
                            downloadHash = fileHash,
                            downloadSize = fileSize,
                        )
                    }
                }
                if (discovered.isEmpty()) {
                    lastListFailure?.let { throw it }
                }
                repo to discovered
            }
        }

    suspend fun downloadPlugin(item: ExtensionItem): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            // Resilient download (system DNS -> DoH -> jsDelivr mirror) to a
            // staged file; the installed .cs3 is only replaced after the new
            // file verifies, so a DNS failure mid-update keeps the old copy.
            val outFile = File(pluginDir, "${safeFileName(item.pkgName.ifBlank { item.id })}.cs3")
            val staged = File(pluginDir, "${outFile.name}.part")
            try {
                downloadExtensionFileResilient(
                    httpClient,
                    item.downloadUrl,
                    item.name,
                    staged,
                ) { verifyCs3File(item, it) }
                loadedPlugins.remove(item.id)?.let { unloadPlugin(it) }
                if (outFile.exists()) {
                    outFile.setWritable(true)
                    outFile.delete()
                }
                if (!staged.renameTo(outFile)) {
                    staged.copyTo(outFile, overwrite = true)
                    staged.delete()
                }
                outFile.setReadOnly()
                outFile
            } finally {
                if (staged.exists()) staged.delete()
            }
        }
    }

    /**
     * Verifies a downloaded `.cs3` before it replaces the installed copy:
     * ZIP magic, a `manifest.json` with a plugin class, and the repo-published
     * size/SHA-256 when present (the hash also catches a stale jsDelivr mirror
     * of a mutable builds branch, making the download loop try the next
     * attempt instead of silently installing an older plugin).
     */
    private fun verifyCs3File(item: ExtensionItem, file: File) {
        fun invalid(): Nothing = throw ExtensionActionException(
            "The downloaded file for ${item.name} isn't a valid CloudStream plugin. " +
                "Tap Retry to download it again.",
            retryable = true,
        )
        val head = ByteArray(4)
        val read = runCatching { file.inputStream().use { it.read(head) } }.getOrDefault(0)
        if (file.length() < 1024 || read < 4 || !looksLikeApkBytes(head)) invalid()
        if (item.downloadSize > 0 && file.length() != item.downloadSize) invalid()
        val expectedHash = item.downloadHash.removePrefix("sha256-").trim().lowercase()
        if (expectedHash.isNotEmpty()) {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n <= 0) break
                    digest.update(buffer, 0, n)
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (actual != expectedHash) invalid()
        }
        val pluginClass = runCatching {
            ZipFile(file).use { zip ->
                val entry = zip.getEntry("manifest.json") ?: return@use null
                val manifestRaw = zip.getInputStream(entry).bufferedReader().use { it.readText() }
                json.parseToJsonElement(manifestRaw).jsonObject["pluginClassName"]
                    ?.jsonPrimitive?.content
            }
        }.getOrNull()
        if (pluginClass.isNullOrBlank()) invalid()
    }

    fun deletePlugin(item: ExtensionItem) {
        loadedPlugins.remove(item.id)?.let { unloadPlugin(it) }
        val file = resolvePluginFile(item)
        if (file.exists()) {
            file.setWritable(true)
            file.delete()
        }
    }

    private fun unloadPlugin(loaded: LoadedPlugin) {
        runCatching { loaded.plugin.beforeUnload() }
        val fn = loaded.plugin.filename ?: return
        synchronized(APIHolder.allProviders) {
            APIHolder.allProviders.filter { it.sourcePlugin == fn }.forEach(APIHolder::removePluginMapping)
            APIHolder.allProviders.removeIf { it.sourcePlugin == fn }
        }
        synchronized(extractorApis) {
            extractorApis.removeIf { it.sourcePlugin == fn }
        }
        loaded.preparedFile.setWritable(true)
        loaded.preparedFile.delete()
    }

    private val domainPrefs = context.getSharedPreferences("cs_source_overrides", Context.MODE_PRIVATE)

    private fun loadProviders(item: ExtensionItem): List<MainAPI> {
        ensureRuntimeConfigured()
        val file = resolvePluginFile(item)
        check(file.exists()) { "Plugin file missing for ${item.name}. Please reinstall." }
        val signature = "${file.length()}:${file.lastModified()}"
        loadedPlugins[item.id]?.takeIf { it.signature == signature }?.let { return it.providers }
        loadedPlugins.remove(item.id)?.let { unloadPlugin(it) }

        val (className, requiresResources) = ZipFile(file).use { zip ->
            val entry = zip.getEntry("manifest.json") ?: error("${item.name}.cs3 missing manifest.json")
            val manifestRaw = zip.getInputStream(entry).bufferedReader().use { it.readText() }
            val manifestObj = json.parseToJsonElement(manifestRaw).jsonObject
            val clsName = manifestObj["pluginClassName"]?.jsonPrimitive?.content
                ?: error("manifest.json missing pluginClassName")
            val reqRes = manifestObj["requiresResources"]?.jsonPrimitive?.content == "true"
            clsName to reqRes
        }

        val prepared = File(preparedDir, "${safeFileName(item.id)}-${"%08x".format(signature.hashCode())}.cs3")
        if (prepared.exists()) prepared.setWritable(true)
        file.copyTo(prepared, overwrite = true)
        prepared.setReadOnly()

        val loader = DexClassLoader(prepared.absolutePath, dexCacheDir.absolutePath, null, context.classLoader)
        val plugin = loader.loadClass(className).getDeclaredConstructor().newInstance() as BasePlugin
        plugin.filename = prepared.absolutePath

        if (requiresResources && plugin is Plugin) {
            @Suppress("DEPRECATION")
            val assets = AssetManager::class.java.getDeclaredConstructor().newInstance()
            AssetManager::class.java.getMethod("addAssetPath", String::class.java)
                .invoke(assets, prepared.absolutePath)
            @Suppress("DEPRECATION")
            plugin.resources = Resources(assets, context.resources.displayMetrics, context.resources.configuration)
        }

        val hostCtx: Context = CommonActivity.INSTANCE.activity ?: context
        if (plugin is Plugin) plugin.load(hostCtx) else plugin.load()

        val providers = synchronized(APIHolder.allProviders) {
            APIHolder.allProviders.filter { it.sourcePlugin == prepared.absolutePath }
        }.also { list -> list.forEach(MainAPI::init) }

        check(providers.isNotEmpty()) { "${item.name} registered 0 MainAPI providers" }
        val customDomain = getCustomBaseUrl(item)
        if (!customDomain.isNullOrBlank()) {
            providers.forEach { it.mainUrl = customDomain.trimEnd('/') }
        }
        loadedPlugins[item.id] = LoadedPlugin(file, signature, plugin, prepared, providers)
        return providers
    }

    fun getCustomBaseUrl(item: ExtensionItem): String? =
        domainPrefs.getString("domain_${item.id}", null)?.takeIf { it.isNotBlank() }

    fun setCustomBaseUrl(item: ExtensionItem, url: String?) {
        val clean = url?.trim().orEmpty()
        if (clean.isBlank()) {
            domainPrefs.edit().remove("domain_${item.id}").apply()
        } else {
            domainPrefs.edit().putString("domain_${item.id}", clean.trimEnd('/')).apply()
            loadedPlugins[item.id]?.providers?.forEach { it.mainUrl = clean.trimEnd('/') }
        }
    }

    fun openPluginSettings(item: ExtensionItem, activityContext: Context? = null): Boolean {
        val loaded = runCatching {
            loadProviders(item)
            loadedPlugins[item.id]
        }.getOrNull() ?: return false
        val plugin = loaded.plugin as? Plugin ?: return false
        val handler = plugin.openSettings ?: return false
        val host = activityContext ?: CommonActivity.INSTANCE.activity ?: context
        handler.invoke(host)
        return true
    }

    fun hasPluginNativeSettings(item: ExtensionItem): Boolean =
        runCatching {
            loadProviders(item)
            (loadedPlugins[item.id]?.plugin as? Plugin)?.openSettings != null
        }.getOrDefault(false)

    fun getSectionNames(item: ExtensionItem): List<String> = runCatching {
        loadProviders(item).first().mainPage.map { it.name }.filter { it.isNotBlank() }
    }.getOrDefault(emptyList())

    fun getBaseUrl(item: ExtensionItem): String? = runCatching {
        loadProviders(item).firstOrNull()?.mainUrl
    }.getOrNull()

    fun isPluginNsfw(item: ExtensionItem): Boolean = runCatching {
        loadProviders(item).any { TvType.NSFW in it.supportedTypes }
    }.getOrDefault(item.isNsfw)

    suspend fun getCatalog(
        item: ExtensionItem,
        filterMode: ExtensionFilterMode,
        query: String,
        sectionIndex: Int? = null,
        page: Int = 1
    ): Result<List<ExtensionCatalogCard>> = withContext(Dispatchers.IO) {
        runCatching {
            val api = loadProviders(item).first()
            if (query.isNotBlank()) {
                val res = withTimeout(25_000L) { api.search(query, page) }
                    ?: error("${api.name}: search returned null")
                return@runCatching res.items.mapToCards(api, item.id)
            }

            // If plugin declares hasMainPage == false or empty mainPage, fallback to api.search("a") / ""
            if (!api.hasMainPage || api.mainPage.isEmpty()) {
                val res = withTimeout(25_000L) {
                    api.search("a", page) ?: api.search("", page)
                } ?: error("${api.name}: no mainPage and search returned null")
                return@runCatching res.items.mapToCards(api, item.id)
            }

            val targetSections = when {
                sectionIndex != null && sectionIndex in api.mainPage.indices -> listOf(api.mainPage[sectionIndex])
                filterMode == ExtensionFilterMode.LATEST && api.mainPage.size > 1 -> listOf(api.mainPage.last())
                else -> api.mainPage
            }

            val loadedEntries: List<List<SearchResponse>> = coroutineScope {
                targetSections.map { data ->
                    async {
                        val req = MainPageRequest(data.name, data.data, data.horizontalImages)
                        val resp = withTimeout(25_000L) { api.getMainPage(page, req) }
                        resp?.items?.flatMap { it.list }.orEmpty()
                    }
                }.awaitAll()
            }
            loadedEntries.flatten().distinctBy { it.url }.mapToCards(api, item.id)
        }
    }

    suspend fun getDetailsAndEpisodes(
        item: ExtensionItem,
        showUrl: String,
        fallbackTitle: String,
        fallbackCover: String?
    ): Result<ExtensionFallbackDetail> = withContext(Dispatchers.IO) {
        runCatching {
            val api = loadProviders(item).first()
            val loadResp: LoadResponse = withTimeout(25_000L) { api.load(api.fixUrl(showUrl)) }
                ?: error("${api.name}: load($showUrl) returned null")
            val episodes = extractEpisodesFromLoadResponse(loadResp, api.name, api.mainUrl)
            val statusLabel = when ((loadResp as? com.lagradost.cloudstream3.EpisodeResponse)?.showStatus) {
                com.lagradost.cloudstream3.ShowStatus.Ongoing -> "Releasing"
                com.lagradost.cloudstream3.ShowStatus.Completed -> "Completed"
                null -> "Anime"
            }
            ExtensionFallbackDetail(
                title = loadResp.name.takeIf { it.isNotBlank() } ?: fallbackTitle,
                coverUrl = resolveExtensionUrl(api.mainUrl, loadResp.posterUrl)
                    ?: resolveExtensionUrl(api.mainUrl, loadResp.backgroundPosterUrl)
                    ?: resolveExtensionUrl(api.mainUrl, fallbackCover),
                coverHeaders = loadResp.posterHeaders.orEmpty(),
                coverBaseUrl = api.mainUrl,
                description = loadResp.plot.orEmpty(),
                genres = loadResp.tags?.filter { it.isNotBlank() }.orEmpty(),
                status = statusLabel,
                items = episodes
            )
        }
    }

    suspend fun getEpisodes(item: ExtensionItem, showUrl: String): Result<List<ExtensionMediaItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val api = loadProviders(item).first()
                val loadResp: LoadResponse = withTimeout(25_000L) { api.load(api.fixUrl(showUrl)) }
                    ?: error("${api.name}: load($showUrl) returned null")
                extractEpisodesFromLoadResponse(loadResp, api.name, api.mainUrl)
            }
        }

    private fun extractEpisodesFromLoadResponse(loadResp: LoadResponse, apiName: String, baseUrl: String?): List<ExtensionMediaItem> =
        when (loadResp) {
            is MovieLoadResponse -> listOf(
                ExtensionMediaItem(1, loadResp.name, apiName, loadResp.dataUrl)
            )
            is LiveStreamLoadResponse -> listOf(
                ExtensionMediaItem(1, loadResp.name, apiName, loadResp.dataUrl)
            )
            is TvSeriesLoadResponse -> loadResp.episodes
                .filter { it.data.isNotBlank() }
                .sortedWith(compareBy({ it.season ?: 0 }, { it.episode ?: Int.MAX_VALUE }))
                .mapIndexed { idx, ep -> ep.toMediaItem(idx + 1, apiName, baseUrl) }
            is AnimeLoadResponse -> loadResp.episodes.entries.flatMap { (dub, eps) ->
                eps.filter { it.data.isNotBlank() }
                    .sortedWith(compareBy({ it.season ?: 0 }, { it.episode ?: Int.MAX_VALUE }))
                    .mapIndexed { idx, ep ->
                        ep.toMediaItem(
                            idx + 1,
                            dub.takeUnless { it == DubStatus.None }?.name ?: apiName,
                            baseUrl
                        )
                    }
            }
            else -> emptyList()
        }

    suspend fun loadLinks(
        item: ExtensionItem,
        episodeDataUrl: String
    ): Result<List<ExtensionStreamLink>> = withContext(Dispatchers.IO) {
        runCatching {
            val api = loadProviders(item).first()
            val playableTypes = setOf(
                ExtractorLinkType.VIDEO,
                ExtractorLinkType.M3U8,
                ExtractorLinkType.DASH,
            )
            val links = LinkedHashMap<String, ExtractorLink>()
            val subtitles = mutableListOf<SubtitleFile>()
            val ready = CompletableDeferred<Unit>()
            val done = CompletableDeferred<Throwable?>()

            val worker = CoroutineScope(Dispatchers.IO).launch {
                try {
                    api.loadLinks(
                        data = episodeDataUrl,
                        isCasting = false,
                        subtitleCallback = { sub ->
                            if (sub.url.isNotBlank()) synchronized(subtitles) { subtitles += sub }
                        },
                        callback = { link: ExtractorLink ->
                            val cleanUrl = link.url.trim()
                            if (link.type in playableTypes &&
                                cleanUrl.isNotBlank() &&
                                cleanUrl != "null" &&
                                !cleanUrl.substringBefore('?').endsWith(".css", ignoreCase = true)
                            ) {
                                synchronized(links) { links.putIfAbsent(cleanUrl, link) }
                                ready.complete(Unit)
                            }
                        }
                    )
                    done.complete(null)
                } catch (t: Throwable) {
                    done.complete(t)
                } finally {
                    ready.complete(Unit)
                }
            }

            try {
                withTimeoutOrNull(60_000L) {
                    ready.await()
                    withTimeoutOrNull(2_500L) { done.await() }
                }
            } finally {
                worker.cancel()
            }

            val mappedSubs = synchronized(subtitles) {
                subtitles.distinctBy { it.url }.map {
                    ExtensionSubtitleTrack(
                        url = it.url,
                        label = it.lang.ifBlank { "Subtitle" },
                        language = it.lang
                    )
                }
            }
            val firstSub = mappedSubs.firstOrNull()?.url
            val subCount = mappedSubs.size
            val playableLinks = synchronized(links) { links.values.toList() }

            val finalLinks = if (playableLinks.isEmpty() && episodeDataUrl.isDirectMediaUrl()) {
                val lower = episodeDataUrl.substringBefore('?').lowercase()
                val directKind = when {
                    lower.endsWith(".m3u8") -> StreamMediaKind.HLS
                    lower.endsWith(".mpd") -> StreamMediaKind.DASH
                    else -> StreamMediaKind.PROGRESSIVE
                }
                listOf(
                    ExtensionStreamLink(
                        url = episodeDataUrl,
                        name = api.name,
                        quality = "Auto",
                        headers = mapOf("User-Agent" to USER_AGENT),
                        subtitleUrl = firstSub,
                        subtitles = mappedSubs,
                        subtitleCount = subCount,
                        streamKind = directKind,
                    )
                )
            } else {
                playableLinks.map { link ->
                    val allHeaders = LinkedHashMap<String, String>()
                    runCatching {
                        link.getAllHeaders().forEach { (k, v) ->
                            if (v.isNotBlank()) allHeaders[k] = v
                        }
                    }
                    val referer = allHeaders.entries.firstOrNull {
                        it.key.equals("Referer", ignoreCase = true)
                    }?.value ?: link.referer
                    val origin = allHeaders.entries.firstOrNull {
                        it.key.equals("Origin", ignoreCase = true)
                    }?.value.orEmpty()
                    val userAgent = allHeaders.entries.firstOrNull {
                        it.key.equals("User-Agent", ignoreCase = true)
                    }?.value ?: USER_AGENT
                    if (!allHeaders.keys.any { it.equals("User-Agent", ignoreCase = true) }) {
                        allHeaders["User-Agent"] = userAgent
                    }
                    val kind = when (link.type) {
                        ExtractorLinkType.M3U8 -> StreamMediaKind.HLS
                        ExtractorLinkType.DASH -> StreamMediaKind.DASH
                        ExtractorLinkType.VIDEO -> {
                            val lowerUrl = link.url.substringBefore('?').lowercase()
                            when {
                                lowerUrl.endsWith(".m3u8") -> StreamMediaKind.HLS
                                lowerUrl.endsWith(".mpd") -> StreamMediaKind.DASH
                                else -> StreamMediaKind.PROGRESSIVE
                            }
                        }
                        else -> StreamMediaKind.AUTO
                    }
                    val audioList = runCatching {
                        link.audioTracks.mapIndexed { idx, af ->
                            ExtensionAudioTrack(
                                url = af.url,
                                label = "Audio ${idx + 1}",
                                headers = af.headers.orEmpty(),
                            )
                        }
                    }.getOrDefault(emptyList())

                    val qLabel = if (link.quality > 0) "${link.quality}p" else "Auto"
                    ExtensionStreamLink(
                        url = link.url,
                        name = link.name.ifBlank { api.name },
                        quality = qLabel,
                        referer = referer,
                        origin = origin,
                        userAgent = userAgent,
                        headers = allHeaders,
                        subtitleUrl = firstSub,
                        subtitles = mappedSubs,
                        audioTracks = audioList,
                        subtitleCount = subCount,
                        streamKind = kind,
                    )
                }
            }

            if (finalLinks.isEmpty()) {
                if (done.isCompleted) done.await()?.let { throw it }
                error("${api.name}: no playable streams extracted")
            }
            finalLinks
        }
    }

    private fun String.isDirectMediaUrl(): Boolean {
        if (!startsWith("http://") && !startsWith("https://")) return false
        val lower = substringBefore('?').lowercase()
        return lower.endsWith(".m3u8") ||
            lower.endsWith(".mp4") ||
            lower.endsWith(".mkv") ||
            lower.endsWith(".webm") ||
            lower.endsWith(".mpd")
    }

    private fun List<SearchResponse>.mapToCards(api: MainAPI, extId: String): List<ExtensionCatalogCard> =
        mapIndexed { idx, r ->
            ExtensionCatalogCard(
                id = "${extId}_${idx}_${r.url.hashCode()}",
                // Plugins frequently return relative show/poster URLs; titles still
                // render, but OkHttp rejects a relative poster outright, which is why
                // every cover fell back to the placeholder. Absolutize against mainUrl
                // and keep posterHeaders (Referer/UA) the CDN requires.
                // Only path-like show URLs are absolutized: some plugins use an
                // opaque data payload (id/JSON) as SearchResponse.url instead.
                url = if (r.url.startsWith("/") || r.url.startsWith("./") ||
                    r.url.startsWith("../")
                ) {
                    resolveExtensionUrl(api.mainUrl, r.url) ?: r.url
                } else {
                    r.url
                },
                title = r.name,
                subtitle = api.name,
                coverUrl = resolveExtensionUrl(api.mainUrl, r.posterUrl),
                coverHeaders = r.posterHeaders.orEmpty(),
                coverBaseUrl = api.mainUrl
            )
        }

    private fun Episode.toMediaItem(fallbackNum: Int, sub: String, baseUrl: String?): ExtensionMediaItem {
        val num = episode ?: fallbackNum
        val dateText = date?.takeIf { it > 0L }?.let { raw ->
            val ms = if (raw < 10_000_000_000L) raw * 1000L else raw
            java.text.SimpleDateFormat("dd-MM-yyyy", java.util.Locale.US).format(java.util.Date(ms))
        }
        return ExtensionMediaItem(
            number = num,
            title = name?.takeIf { it.isNotBlank() } ?: "Episode $num",
            subtitle = sub,
            url = data,
            thumbnailUrl = resolveExtensionUrl(baseUrl, posterUrl),
            description = description.orEmpty(),
            airDate = dateText,
            season = season,
            runtimeMinutes = runTime
        )
    }

    private fun resolvePluginFile(item: ExtensionItem): File =
        if (item.localPath.isNotBlank()) File(item.localPath)
        else File(pluginDir, "${safeFileName(item.pkgName.ifBlank { item.id })}.cs3")

    private fun normalizeRepoUrl(input: String): String {
        val v = input.trim()
        return when {
            v.startsWith("cloudstreamrepo://", ignoreCase = true) -> "https://" + v.substringAfter("://")
            v.startsWith("http://") || v.startsWith("https://") -> v
            Regex("[A-Za-z0-9_-]+").matches(v) -> "https://cutt.ly/$v"
            else -> v
        }
    }

    private fun safeFileName(raw: String): String = raw.replace(Regex("[^a-zA-Z0-9._-]"), "_")

    private class SimpleNewPipeDownloader(baseClient: OkHttpClient) : Downloader() {
        private val client = baseClient.newBuilder().readTimeout(30, TimeUnit.SECONDS).build()
        override fun execute(request: org.schabi.newpipe.extractor.downloader.Request): org.schabi.newpipe.extractor.downloader.Response {
            val builder = Request.Builder()
                .method(request.httpMethod(), request.dataToSend()?.toRequestBody())
                .url(request.url())
                .header("User-Agent", USER_AGENT)
            request.headers().forEach { (k, vals) ->
                builder.removeHeader(k)
                vals.forEach { v -> builder.addHeader(k, v) }
            }
            client.newCall(builder.build()).execute().use { resp ->
                if (resp.code == 429) throw ReCaptchaException("Rate limited", request.url())
                return org.schabi.newpipe.extractor.downloader.Response(
                    resp.code, resp.message, resp.headers.toMultimap(),
                    resp.body.string(), resp.request.url.toString()
                )
            }
        }
    }
}
