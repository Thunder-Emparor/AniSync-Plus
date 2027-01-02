package com.anisync.android.extension

import android.annotation.SuppressLint
import android.content.Context
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Yugen-modeled LNReader Novel Extension Engine.
 *
 * Uses a single headless WebView host (`assets/lnreader-host.js` + `assets/lnreader-libs.js`)
 * where `globalThis.fetch` bridges directly into the shared OkHttpClient + cookie jar so custom
 * headers, redirects, and authentication work reliably without CORS or native `.so` dependencies.
 */
class LnReaderEngine(
    private val context: Context,
    private val httpClient: OkHttpClient,
    private val json: Json,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val bootMutex = Mutex()
    private val loadMutex = Mutex()
    private val seq = AtomicLong(0L)
    private val pending = ConcurrentHashMap<Long, CompletableDeferred<String>>()
    private val loadedPlugins = HashSet<String>()
    private val cachedPlugins = ConcurrentHashMap<String, LnPluginMeta>()
    private val chapterCacheDir = File(context.cacheDir, "ln_chapters_cache").apply { mkdirs() }
    private val pluginsRootDir: File
        get() = File(context.filesDir, "lnplugins").apply { mkdirs() }

    @Volatile
    private var webView: WebView? = null

    @Serializable
    private data class LnStoreEntry(
        val id: String,
        val name: String,
        val site: String = "",
        val lang: String = "en",
        val version: String = "0",
        val url: String,
        val iconUrl: String = "",
    )

    data class LnPluginMeta(
        val id: String,
        val name: String,
        val site: String,
        val lang: String,
        val version: String,
        val iconUrl: String,
        val filtersJson: String?,
        val pluginSettingsJson: String?,
        val hasParsePage: Boolean,
        val hasResolveUrl: Boolean,
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("id", id)
            .put("name", name)
            .put("site", site)
            .put("lang", lang)
            .put("version", version)
            .put("iconUrl", iconUrl)
            .put("filters", filtersJson ?: JSONObject.NULL)
            .put("pluginSettings", pluginSettingsJson ?: JSONObject.NULL)
            .put("hasParsePage", hasParsePage)
            .put("hasResolveUrl", hasResolveUrl)

        companion object {
            fun fromJson(obj: JSONObject): LnPluginMeta = LnPluginMeta(
                id = obj.getString("id"),
                name = obj.optString("name").ifEmpty { obj.getString("id") },
                site = obj.optString("site"),
                lang = obj.optString("lang").ifEmpty { "en" },
                version = obj.optString("version", "0"),
                iconUrl = obj.optString("iconUrl"),
                filtersJson = if (obj.isNull("filters")) null else obj.opt("filters")?.toString(),
                pluginSettingsJson = if (obj.isNull("pluginSettings")) null else obj.opt("pluginSettings")?.toString(),
                hasParsePage = obj.optBoolean("hasParsePage", false),
                hasResolveUrl = obj.optBoolean("hasResolveUrl", false),
            )
        }
    }

    suspend fun fetchRepository(rawUrl: String): Result<List<ExtensionItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = rawUrl.trim().trimEnd('/')
            val candidates = buildList {
                if (clean.endsWith(".json", ignoreCase = true)) {
                    add(clean)
                } else {
                    add("$clean/plugins.min.json")
                    add("$clean/plugins.json")
                    add(clean)
                }
            }
            // Resilient fetch (DoH + jsDelivr mirror): a DNS failure for the
            // index host must not defeat every filename candidate at once.
            val (resolvedIndexUrl, payload) = fetchExtensionTextResilient(
                httpClient,
                candidates,
                "LNReader repository",
            ) { it.trimStart().startsWith("[") }
            val entries = json.decodeFromString<List<LnStoreEntry>>(payload)
            val baseDirUrl = resolvedIndexUrl.substringBeforeLast('/', resolvedIndexUrl)

            entries.map { entry ->
                val resolvedJsUrl = when {
                    entry.url.startsWith("http://") || entry.url.startsWith("https://") -> entry.url
                    entry.url.startsWith("//") -> "https:${entry.url}"
                    else -> "$baseDirUrl/${entry.url.trimStart('/')}"
                }
                val resolvedIcon = entry.iconUrl.takeIf { it.isNotBlank() }?.let { ic ->
                    when {
                        ic.startsWith("http://") || ic.startsWith("https://") -> ic
                        ic.startsWith("//") -> "https:$ic"
                        else -> "$baseDirUrl/${ic.trimStart('/')}"
                    }
                }
                val normLang = normalizeLangCode(entry.lang)
                ExtensionItem(
                    id = "lnreader_${entry.id}",
                    name = entry.name.ifBlank { entry.id },
                    pkgName = entry.id,
                    type = ExtensionType.NOVEL,
                    engine = ExtensionEngine.LNREADER,
                    language = normLang,
                    version = entry.version,
                    latestVersion = entry.version,
                    versionCode = parseVersionCode(entry.version),
                    status = ExtensionStatus.AVAILABLE,
                    installMode = ExtensionInstallMode.NONE,
                    downloadUrl = resolvedJsUrl,
                    iconUrl = resolvedIcon,
                    repoUrl = rawUrl.trim(),
                    sourceClass = entry.site,
                    isNsfw = false,
                )
            }
        }
    }

    suspend fun installPlugin(item: ExtensionItem): Result<ExtensionItem> = withContext(Dispatchers.IO) {
        runCatching {
            val url = item.downloadUrl
            require(url.isNotBlank()) { "Missing LNReader plugin download URL" }
            // Resilient download (system DNS -> DoH -> jsDelivr mirror), same
            // as Mihon/CloudStream installs; eval below remains the real
            // verification, this only rejects blank/HTML payloads early.
            val stagedDownload = File.createTempFile("lnreader-plugin-", ".js.part", context.cacheDir)
            val rawCode = try {
                downloadExtensionFileResilient(httpClient, url, item.name, stagedDownload) { file ->
                    val head = file.inputStream().use { input ->
                        val buffer = ByteArray(512)
                        val n = input.read(buffer)
                        if (n <= 0) "" else String(buffer, 0, n, Charsets.UTF_8)
                    }.trimStart().lowercase()
                    if (file.length() == 0L || head.startsWith("<!doctype") || head.startsWith("<html")) {
                        throw ExtensionActionException(
                            "The downloaded file for ${item.name} isn't a valid LNReader plugin. " +
                                "Tap Retry to download it again.",
                            retryable = true,
                        )
                    }
                }
                stagedDownload.readText()
            } finally {
                stagedDownload.delete()
            }
            val pluginId = item.pkgName.ifBlank { item.id.removePrefix("lnreader_") }
            val reportedObj = eval("__host.install(${JSONObject.quote(pluginId)},${JSONObject.quote(rawCode)})")
                .requireOk()
            val reported = LnPluginMeta.fromJson(reportedObj)
            val meta = reported.copy(
                iconUrl = reported.iconUrl.ifEmpty { item.iconUrl.orEmpty() },
                lang = normalizeLangCode(reported.lang.ifEmpty { item.language }),
            )

            loadMutex.withLock {
                val dir = File(pluginsRootDir, pluginId).apply { mkdirs() }
                val staged = File(dir, "index.js.new")
                staged.writeText(rawCode)
                val finalCodeFile = File(dir, "index.js")
                if (finalCodeFile.exists()) finalCodeFile.delete()
                if (!staged.renameTo(finalCodeFile)) {
                    staged.delete()
                    finalCodeFile.writeText(rawCode)
                }
                File(dir, "plugin.json").writeText(meta.toJson().toString())
                loadedPlugins.add(pluginId)
                cachedPlugins[pluginId] = meta
            }

            item.copy(
                id = "lnreader_$pluginId",
                pkgName = pluginId,
                name = meta.name.ifBlank { item.name },
                language = meta.lang,
                version = meta.version.ifBlank { item.version },
                latestVersion = meta.version.ifBlank { item.latestVersion },
                versionCode = parseVersionCode(meta.version.ifBlank { item.version }),
                iconUrl = meta.iconUrl.ifBlank { item.iconUrl.orEmpty() }.takeIf { it.isNotBlank() },
                status = ExtensionStatus.INSTALLED,
                installMode = ExtensionInstallMode.SANDBOXED,
                localPath = File(pluginsRootDir, pluginId).absolutePath,
                sourceClass = meta.site.ifBlank { item.sourceClass },
            )
        }
    }

    fun uninstallPlugin(item: ExtensionItem): Boolean {
        val pluginId = pluginIdFor(item)
        loadedPlugins.remove(pluginId)
        cachedPlugins.remove(pluginId)
        File(pluginsRootDir, pluginId).deleteRecursively()
        scope.launch {
            runCatching { eval("__host.uninstall(${JSONObject.quote(pluginId)});''") }
        }
        return true
    }

    fun getInstalledExtensions(): List<ExtensionItem> {
        val dirs = pluginsRootDir.listFiles { f -> f.isDirectory } ?: return emptyList()
        return dirs.mapNotNull { dir ->
            val manifest = File(dir, "plugin.json")
            val code = File(dir, "index.js")
            if (!manifest.isFile || !code.isFile) return@mapNotNull null
            runCatching {
                val meta = LnPluginMeta.fromJson(JSONObject(manifest.readText()))
                cachedPlugins[meta.id] = meta
                ExtensionItem(
                    id = "lnreader_${meta.id}",
                    name = meta.name,
                    pkgName = meta.id,
                    type = ExtensionType.NOVEL,
                    engine = ExtensionEngine.LNREADER,
                    language = normalizeLangCode(meta.lang),
                    version = meta.version,
                    latestVersion = meta.version,
                    versionCode = parseVersionCode(meta.version),
                    status = ExtensionStatus.INSTALLED,
                    installMode = ExtensionInstallMode.SANDBOXED,
                    downloadUrl = "",
                    iconUrl = meta.iconUrl.takeIf { it.isNotBlank() },
                    localPath = dir.absolutePath,
                    sourceClass = meta.site,
                )
            }.getOrNull()
        }
    }

    fun getBaseUrl(item: ExtensionItem): String? =
        loadPluginMeta(pluginIdFor(item))?.site?.takeIf { it.isNotBlank() }
            ?: item.sourceClass.takeIf { it.startsWith("http") }

    fun getFilterList(item: ExtensionItem): FilterList {
        val meta = loadPluginMeta(pluginIdFor(item)) ?: return FilterList()
        return LnFilterMapperCompat.toFilterList(meta.filtersJson)
    }

    suspend fun getCatalog(
        extension: ExtensionItem,
        filter: ExtensionFilterMode,
        query: String,
        filters: FilterList?,
        page: Int,
    ): Result<List<ExtensionCatalogCard>> = withContext(Dispatchers.IO) {
        runCatching {
            val pluginId = pluginIdFor(extension)
            val meta = ensureLoaded(pluginId)
            val cleanQuery = query.trim()
            val raw = if (cleanQuery.isNotBlank()) {
                call(pluginId, "searchNovels", listOf(cleanQuery, page))
            } else {
                val options = JSONObject().put("showLatestNovels", filter == ExtensionFilterMode.LATEST)
                if (filters != null && !filters.isEmpty()) {
                    LnFilterMapperCompat.toValuesJson(meta?.filtersJson, filters)?.let {
                        options.put("filters", it)
                    }
                }
                call(pluginId, "popularNovels", listOf(page, options))
            }
            val array = raw as? JSONArray ?: return@runCatching emptyList()
            val site = meta?.site.orEmpty().ifBlank { extension.sourceClass }
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val path = obj.optString("path").ifBlank { obj.optString("url") }.ifBlank { continue }
                    val name = obj.optString("name").ifBlank { path }
                    val cover = obj.optString("cover").takeIf { it.isNotBlank() }
                        ?.let { resolveSiteUrl(site, it) }
                    add(
                        ExtensionCatalogCard(
                            id = "${extension.id}|$path",
                            url = path,
                            title = name,
                            coverUrl = cover,
                            badge = extension.name,
                            coverBaseUrl = site.takeIf { it.isNotBlank() },
                        )
                    )
                }
            }
        }
    }

    suspend fun getDetailsAndChapters(
        extension: ExtensionItem,
        novelPath: String,
        fallbackTitle: String,
        fallbackCover: String?,
    ): Result<ExtensionFallbackDetail> = withContext(Dispatchers.IO) {
        runCatching {
            val pluginId = pluginIdFor(extension)
            val meta = ensureLoaded(pluginId)
            val site = meta?.site.orEmpty().ifBlank { extension.sourceClass }
            val novel = call(pluginId, "parseNovel", listOf(novelPath)) as? JSONObject
                ?: error("${extension.name}: parseNovel returned empty response")

            val title = novel.optString("name").ifBlank { fallbackTitle }
            val cover = novel.optString("cover").takeIf { it.isNotBlank() }
                ?.let { resolveSiteUrl(site, it) } ?: fallbackCover
            val summary = novel.optString("summary")
            val status = novel.optString("status")
            val genres = novel.optString("genres")
                .split(',')
                .mapNotNull { it.trim().takeIf(String::isNotEmpty) }

            val rawChapters = mutableListOf<JSONObject>()
            novel.optJSONArray("chapters")?.let { arr ->
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let(rawChapters::add)
            }
            if (meta?.hasParsePage == true) {
                val startPage = if (rawChapters.isEmpty()) 1 else 2
                val totalPages = novel.optInt("totalPages", if (rawChapters.isEmpty()) 1 else 1).coerceIn(1, 50)
                for (p in startPage..totalPages) {
                    val pageObj = call(pluginId, "parsePage", listOf(novelPath, p.toString())) as? JSONObject
                        ?: break
                    val pageArr = pageObj.optJSONArray("chapters") ?: break
                    if (pageArr.length() == 0) break
                    for (i in 0 until pageArr.length()) pageArr.optJSONObject(i)?.let(rawChapters::add)
                }
            }

            val mapped = rawChapters
                .mapNotNull { chObj ->
                    val path = chObj.optString("path").ifBlank { chObj.optString("url") }.trim()
                    if (path.isBlank()) null else chObj to path
                }
                .distinctBy { (_, path) -> path }
                .mapIndexed { index, (chObj, path) ->
                    val chNum = chObj.optDouble("chapterNumber", Double.NaN)
                        .takeIf { !it.isNaN() && it > 0 }
                        ?.toInt()
                        ?: (index + 1)
                    val chName = chObj.optString("name").ifBlank { "Chapter $chNum" }
                    val releaseTime = chObj.optString("releaseTime")
                    ExtensionMediaItem(
                        number = chNum,
                        title = chName,
                        subtitle = releaseTime.ifBlank { extension.name },
                        url = path,
                        referer = site,
                        airDate = releaseTime.takeIf { it.isNotBlank() },
                    )
                }

            ExtensionFallbackDetail(
                title = title,
                coverUrl = cover,
                coverBaseUrl = site.takeIf { it.isNotBlank() },
                description = summary,
                genres = genres,
                status = status,
                items = mapped,
            )
        }
    }

    suspend fun getChapterHtml(extension: ExtensionItem, chapterPath: String): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val pluginId = pluginIdFor(extension)
                val cacheKey = "${pluginId}_${chapterPath.hashCode().toUInt()}"
                val cachedFile = File(chapterCacheDir, "$cacheKey.html")
                if (cachedFile.isFile && cachedFile.length() > 0L) {
                    val cached = cachedFile.readText()
                    if (novelContentHasReadableText(cached)) {
                        return@withContext Result.success(unwrapNovelChapterContent(cached))
                    }
                    // Poisoned cache entry (empty/challenge/wrapped body from
                    // an older build): drop it and refetch instead of
                    // serving a blank chapter forever.
                    cachedFile.delete()
                }
                ensureLoaded(pluginId)
                // parseChapter is documented to return an HTML string, but
                // plugins also return objects ({"chapterText": …}), arrays
                // of paragraphs, JSON-quoted strings, and HTML-escaped
                // markup. unwrapNovelChapterContent normalises all of them;
                // a body with no readable text counts as no body, so the
                // alternate-path retry below still runs.
                val extractHtml: (Any?) -> String? = { raw ->
                    raw?.toString()
                        ?.takeIf { it.isNotBlank() && it != "null" }
                        ?.let { unwrapNovelChapterContent(it) }
                        ?.takeIf { novelContentHasReadableText(it) }
                        ?.takeIf {
                            // Cloudflare interstitial, not a chapter: fail
                            // with error+Retry instead of rendering it.
                            !(it.length < 2500 &&
                                (it.contains("Just a moment", ignoreCase = true) ||
                                    it.contains("Enable JavaScript and cookies", ignoreCase = true)))
                        }
                }
                var firstErr: Throwable? = null
                var raw = runCatching { call(pluginId, "parseChapter", listOf(chapterPath)) }
                    .onFailure { firstErr = it }
                    .getOrNull()
                var html = extractHtml(raw)
                if (html == null) {
                    val altPath = if (chapterPath.startsWith("http")) {
                        null
                    } else {
                        eval("__host.resolveUrl(${JSONObject.quote(pluginId)},${JSONObject.quote(chapterPath)},false)")
                            .takeIf { it.isNotBlank() && it != chapterPath }
                    }
                    if (altPath != null) {
                        raw = runCatching { call(pluginId, "parseChapter", listOf(altPath)) }
                            .onFailure { if (firstErr == null) firstErr = it }
                            .getOrNull()
                        html = extractHtml(raw)
                    }
                }
                val finalHtml = html ?: throw (firstErr ?: IllegalStateException("${extension.name}: Empty chapter body"))
                val looksLikeChallenge = finalHtml.length < 2500 &&
                    (finalHtml.contains("Just a moment", ignoreCase = true) ||
                        finalHtml.contains("Enable JavaScript and cookies", ignoreCase = true))
                if (!looksLikeChallenge) {
                    runCatching {
                        pruneChapterCacheIfNeeded()
                        cachedFile.writeText(finalHtml)
                    }
                }
                Result.success(finalHtml)
            } catch (e: CancellationException) {
                // A call() timeout while this job is still active is a source
                // failure; an outer cancellation/timeout must propagate.
                if (!currentCoroutineContext().isActive) throw e
                Result.failure(e)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    fun getPreferences(item: ExtensionItem): List<ExtensionPreferenceItem> {
        val pluginId = pluginIdFor(item)
        val meta = loadPluginMeta(pluginId) ?: return emptyList()
        val raw = meta.pluginSettingsJson ?: return emptyList()
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyList()
        val prefs = context.getSharedPreferences("ln_${pluginId}_settings", Context.MODE_PRIVATE)
        val items = mutableListOf<ExtensionPreferenceItem>()
        for (key in obj.keys()) {
            val spec = obj.optJSONObject(key) ?: continue
            val label = spec.optString("label").ifBlank { key }
            val type = spec.optString("type")
            val stored = prefs.getString(key, null)
            when (type) {
                "Switch" -> {
                    val checked = stored?.toBooleanStrictOrNull() ?: spec.optBoolean("value", false)
                    items += ExtensionPreferenceItem.Toggle(key, label, null, checked)
                }
                else -> {
                    val value = stored ?: spec.opt("value")?.toString().orEmpty()
                    items += ExtensionPreferenceItem.TextValue(key, label, null, value)
                }
            }
        }
        return items
    }

    fun updatePreference(item: ExtensionItem, key: String, newValue: Any) {
        val pluginId = pluginIdFor(item)
        val prefs = context.getSharedPreferences("ln_${pluginId}_settings", Context.MODE_PRIVATE)
        prefs.edit().putString(key, newValue.toString()).apply()
    }

    fun clearPluginStorage(item: ExtensionItem, clearPrefs: Boolean) {
        val pluginId = pluginIdFor(item)
        if (clearPrefs) {
            context.getSharedPreferences("ln_${pluginId}_settings", Context.MODE_PRIVATE).edit().clear().apply()
        }
        context.getSharedPreferences("ln_${pluginId}_storage", Context.MODE_PRIVATE).edit().clear().apply()
        context.getSharedPreferences("ln_${pluginId}_localStorage", Context.MODE_PRIVATE).edit().clear().apply()
    }

    private fun pluginIdFor(item: ExtensionItem): String =
        item.pkgName.ifBlank { item.id.removePrefix("lnreader_") }

    private fun loadPluginMeta(pluginId: String): LnPluginMeta? {
        cachedPlugins[pluginId]?.let { return it }
        val file = File(File(pluginsRootDir, pluginId), "plugin.json")
        if (!file.isFile) return null
        return runCatching { LnPluginMeta.fromJson(JSONObject(file.readText())) }
            .getOrNull()
            ?.also { cachedPlugins[pluginId] = it }
    }

    private suspend fun ensureLoaded(pluginId: String): LnPluginMeta? {
        val meta = loadPluginMeta(pluginId)
        if (pluginId in loadedPlugins) return meta
        loadMutex.withLock {
            if (pluginId in loadedPlugins) return meta
            val codeFile = File(File(pluginsRootDir, pluginId), "index.js")
            check(codeFile.isFile) { "Novel extension $pluginId is not installed" }
            val code = codeFile.readText()
            eval("__host.install(${JSONObject.quote(pluginId)},${JSONObject.quote(code)})").requireOk()
            loadedPlugins.add(pluginId)
        }
        return meta
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun ensureReady(): WebView {
        webView?.let { return it }
        return bootMutex.withLock {
            webView?.let { return@withLock it }
            val hostJs = withContext(Dispatchers.IO) {
                context.assets.open("lnreader-host.js").use { it.readBytes().decodeToString() }
            }
            val libsJs = withContext(Dispatchers.IO) {
                context.assets.open("lnreader-libs.js").use { it.readBytes().decodeToString() }
            }
            withContext(Dispatchers.Main) {
                val loaded = CompletableDeferred<Unit>()
                val view = WebView(context.applicationContext)
                view.settings.javaScriptEnabled = true
                view.settings.domStorageEnabled = true
                view.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String?) {
                        loaded.complete(Unit)
                    }
                }
                view.addJavascriptInterface(Bridge(), "Native")
                view.loadDataWithBaseURL(
                    "https://lnreader.localhost/",
                    "<html><body></body></html>",
                    "text/html",
                    "utf-8",
                    null,
                )
                withTimeout(20_000L) { loaded.await() }
                val hostEval = CompletableDeferred<String>()
                view.evaluateJavascript(hostJs) { hostEval.complete(it ?: "") }
                withTimeout(20_000L) { hostEval.await() }
                val libsEval = CompletableDeferred<String>()
                view.evaluateJavascript(libsJs) { libsEval.complete(it ?: "") }
                withTimeout(20_000L) { libsEval.await() }
                webView = view
                view
            }
        }
    }

    private suspend fun eval(script: String): String {
        val view = ensureReady()
        val raw = withTimeoutOrNull(20_000L) {
            withContext(Dispatchers.Main) {
                val result = CompletableDeferred<String>()
                view.evaluateJavascript(script) { result.complete(it ?: "null") }
                result.await()
            }
        } ?: run {
            // A wedged JS thread never fires the callback; without a reset
            // the single shared WebView poisons every later LNReader call.
            resetHost()
            throw ExtensionActionException(
                "The novel extension stopped responding. Tap Retry to try again.",
                retryable = true,
            )
        }
        return raw.unwrapJsString()
    }

    /** Destroys the shared JS host so the next call boots a fresh WebView. */
    private suspend fun resetHost() {
        val old = webView
        webView = null
        loadedPlugins.clear()
        pending.clear()
        if (old != null) {
            withContext(Dispatchers.Main) {
                runCatching {
                    old.stopLoading()
                    old.destroy()
                }
            }
        }
    }

    private suspend fun call(
        pluginId: String,
        fn: String,
        args: List<Any?>,
        timeoutMs: Long = 45_000L,
    ): Any? {
        val argsJson = JSONArray().apply {
            args.forEach { put(it ?: JSONObject.NULL) }
        }.toString()
        val view = ensureReady()
        val id = seq.incrementAndGet()
        val deferred = CompletableDeferred<String>()
        pending[id] = deferred
        try {
            withContext(Dispatchers.Main) {
                view.evaluateJavascript(
                    "__host.call($id,${JSONObject.quote(pluginId)},${JSONObject.quote(fn)},${JSONObject.quote(argsJson)})",
                    null,
                )
            }
            val reply = withTimeout(timeoutMs) { deferred.await() }
            val replyObj = JSONObject(reply)
            replyObj.optString("err").takeIf { it.isNotEmpty() }?.let { err ->
                error("$pluginId.$fn: $err")
            }
            return replyObj.opt("ok").takeUnless { it == JSONObject.NULL }
        } finally {
            pending.remove(id)
        }
    }

    private inner class Bridge {
        @JavascriptInterface
        fun resolve(id: String, json: String) {
            pending[id.toLongOrNull() ?: return]?.complete(json)
        }

        @JavascriptInterface
        fun httpRequest(id: String, spec: String) {
            scope.launch {
                val reply = try {
                    performHttp(JSONObject(spec))
                } catch (t: Throwable) {
                    JSONObject().put("err", t.message ?: t.toString())
                }
                val view = webView ?: return@launch
                withContext(Dispatchers.Main) {
                    view.evaluateJavascript(
                        "__host.httpResolve(${JSONObject.quote(id)},${JSONObject.quote(reply.toString())})",
                        null,
                    )
                }
            }
        }

        @JavascriptInterface
        fun storageGet(pluginId: String, ns: String, key: String): String? =
            context.getSharedPreferences("ln_${pluginId}_$ns", Context.MODE_PRIVATE).getString(key, null)

        @JavascriptInterface
        fun storageSet(pluginId: String, ns: String, key: String, value: String?) {
            context.getSharedPreferences("ln_${pluginId}_$ns", Context.MODE_PRIVATE).edit()
                .apply { if (value == null) remove(key) else putString(key, value) }
                .apply()
        }

        @JavascriptInterface
        fun storageKeys(pluginId: String, ns: String): String {
            val keys = context.getSharedPreferences("ln_${pluginId}_$ns", Context.MODE_PRIVATE).all.keys
            return JSONArray(keys.toList()).toString()
        }

        @JavascriptInterface
        fun storageClear(pluginId: String, ns: String) {
            context.getSharedPreferences("ln_${pluginId}_$ns", Context.MODE_PRIVATE).edit().clear().apply()
        }
    }

    private fun performHttp(spec: JSONObject): JSONObject {
        val method = spec.optString("method", "GET").ifEmpty { "GET" }
        val headers = spec.optJSONObject("headers")
        val formData = spec.optJSONArray("formData")
        val body = when {
            formData != null -> MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .apply {
                    for (i in 0 until formData.length()) {
                        val entry = formData.getJSONArray(i)
                        addFormDataPart(entry.getString(0), entry.getString(1))
                    }
                }
                .build()
            !spec.isNull("body") -> {
                val rawBody = spec.optString("body")
                val bytes = if (spec.optBoolean("bodyIsBase64")) {
                    Base64.decode(rawBody, Base64.DEFAULT)
                } else {
                    rawBody.encodeToByteArray()
                }
                bytes.toRequestBody(headers?.optString("Content-Type")?.toMediaTypeOrNull())
            }
            method in setOf("POST", "PUT", "PATCH", "PROPPATCH", "REPORT") -> byteArrayOf().toRequestBody()
            else -> null
        }

        val pluginId = spec.optString("pluginId").takeIf { it.isNotEmpty() }
        val pluginSite = pluginId?.let { loadPluginMeta(it)?.site }.orEmpty()
        val resolvedUrlStr = resolveSiteUrl(pluginSite, spec.getString("url"))
        val httpUrl = resolvedUrlStr.toHttpUrl()
        val builder = Request.Builder().url(httpUrl).method(method, body)
        var hasUa = false
        var hasCookie = false
        headers?.let { h ->
            h.keys().forEach { k ->
                // Strip Accept-Encoding so OkHttp auto-decompresses gzip/deflate transparently.
                if (k.equals("Accept-Encoding", ignoreCase = true)) return@forEach
                if (k.equals("User-Agent", ignoreCase = true)) hasUa = true
                if (k.equals("Cookie", ignoreCase = true)) hasCookie = true
                builder.header(k, h.optString(k))
            }
        }
        if (!hasUa) builder.header("User-Agent", ExtensionMediaItem.DEFAULT_USER_AGENT)
        if (!hasCookie) {
            val webCookie = runCatching { android.webkit.CookieManager.getInstance().getCookie(resolvedUrlStr) }.getOrNull()
            if (!webCookie.isNullOrBlank()) {
                builder.header("Cookie", webCookie)
            }
        }

        httpClient.newCall(builder.build()).execute().use { resp ->
            val setCookies = resp.headers("Set-Cookie")
            if (setCookies.isNotEmpty()) {
                runCatching {
                    val cm = android.webkit.CookieManager.getInstance()
                    val target = resp.request.url.toString()
                    setCookies.forEach { c -> cm.setCookie(target, c) }
                }
            }
            val respHeaders = JSONObject()
            resp.headers.forEach { (n, v) -> respHeaders.put(n, v) }
            val result = JSONObject()
                .put("status", resp.code)
                .put("statusText", resp.message)
                .put("url", resp.request.url.toString())
                .put("headers", respHeaders)
            val bytes = resp.body.bytes()
            if (spec.optBoolean("wantBase64")) {
                result.put("base64", Base64.encodeToString(bytes, Base64.NO_WRAP))
            } else {
                result.put("body", bytes.decodeToString())
            }
            return result
        }
    }

    private fun resolveSiteUrl(site: String, value: String): String =
        resolveExtensionUrl(site.takeIf { it.isNotBlank() }, value) ?: value

    private fun pruneChapterCacheIfNeeded() {
        val files = chapterCacheDir.listFiles() ?: return
        if (files.size <= 120) return
        files.sortBy { it.lastModified() }
        files.take(files.size - 80).forEach { it.delete() }
    }

    private fun normalizeLangCode(raw: String): String {
        val trimmed = raw.trim().lowercase()
        return when {
            trimmed.isEmpty() -> "en"
            trimmed == "english" -> "en"
            trimmed == "japanese" -> "ja"
            trimmed == "chinese" -> "zh"
            trimmed == "korean" -> "ko"
            trimmed == "spanish" -> "es"
            trimmed == "portuguese" -> "pt"
            trimmed == "french" -> "fr"
            trimmed == "indonesian" -> "id"
            trimmed.contains('-') -> trimmed.substringBefore('-')
            trimmed.length > 3 -> trimmed.take(2)
            else -> trimmed
        }
    }

    private fun parseVersionCode(ver: String): Long {
        val parts = ver.split(Regex("[^0-9]+")).mapNotNull { it.toLongOrNull() }
        var code = 0L
        parts.take(4).forEach { part -> code = code * 1000L + part.coerceAtMost(999L) }
        return code
    }
}

private fun String.unwrapJsString(): String =
    when (val value = runCatching { JSONTokener(this).nextValue() }.getOrNull()) {
        is String -> value
        null, JSONObject.NULL -> ""
        else -> value.toString()
    }

private fun String.requireOk(): JSONObject {
    val json = JSONObject(this)
    json.optString("err").takeIf { it.isNotEmpty() }?.let { error(it) }
    return json.getJSONObject("ok")
}

private object LnFilterMapperCompat {
    private const val TYPE_TEXT = "Text"
    private const val TYPE_PICKER = "Picker"
    private const val TYPE_CHECKBOX = "Checkbox"
    private const val TYPE_SWITCH = "Switch"
    private const val TYPE_XCHECKBOX = "XCheckbox"

    data class LnOption(val label: String, val value: String)

    private class LnCheckBox(name: String, state: Boolean) : Filter.CheckBox(name, state)
    private class LnText(name: String, state: String) : Filter.Text(name, state)
    private class LnTriState(name: String, state: Int) : Filter.TriState(name, state)
    private class LnSelect(
        name: String,
        val options: List<LnOption>,
        state: Int,
    ) : Filter.Select<String>(name, options.map { it.label }.toTypedArray(), state)

    private class LnCheckBoxGroup(
        name: String,
        val options: List<LnOption>,
        state: List<LnCheckBox>,
    ) : Filter.Group<LnCheckBox>(name, state)

    private class LnTriStateGroup(
        name: String,
        val options: List<LnOption>,
        state: List<LnTriState>,
    ) : Filter.Group<LnTriState>(name, state)

    fun toFilterList(rawFilters: String?): FilterList {
        val root = rawFilters?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return FilterList()
        val filters = ArrayList<Filter<*>>()
        for (key in root.keys()) {
            val spec = root.optJSONObject(key) ?: continue
            val label = spec.optString("label").ifEmpty { key }
            val options = spec.optJSONArray("options").toOptions()
            when (spec.optString("type")) {
                TYPE_SWITCH -> filters += LnCheckBox(label, spec.optBoolean("value"))
                TYPE_TEXT -> filters += LnText(label, spec.optString("value"))
                TYPE_PICKER -> {
                    val selected = options.indexOfFirst { it.value == spec.optString("value") }
                    filters += LnSelect(label, options, selected.coerceAtLeast(0))
                }
                TYPE_CHECKBOX -> {
                    val checked = spec.optJSONArray("value").toStringSet()
                    filters += LnCheckBoxGroup(
                        label,
                        options,
                        options.map { LnCheckBox(it.label, it.value in checked) },
                    )
                }
                TYPE_XCHECKBOX -> {
                    val v = spec.optJSONObject("value")
                    val inc = v?.optJSONArray("include").toStringSet()
                    val exc = v?.optJSONArray("exclude").toStringSet()
                    filters += LnTriStateGroup(
                        label,
                        options,
                        options.map { opt ->
                            LnTriState(
                                opt.label,
                                when (opt.value) {
                                    in inc -> Filter.TriState.STATE_INCLUDE
                                    in exc -> Filter.TriState.STATE_EXCLUDE
                                    else -> Filter.TriState.STATE_IGNORE
                                },
                            )
                        },
                    )
                }
            }
        }
        return FilterList(filters)
    }

    fun toValuesJson(rawFilters: String?, filters: FilterList): JSONObject? {
        val root = rawFilters?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        val out = JSONObject()
        val keys = root.keys().asSequence().toList()
        val list = filters.toList()
        for ((idx, key) in keys.withIndex()) {
            val spec = root.optJSONObject(key) ?: continue
            val type = spec.optString("type")
            val filter = list.getOrNull(idx) ?: continue
            val value: Any = when {
                filter is LnCheckBox && type == TYPE_SWITCH -> filter.state
                filter is LnText && type == TYPE_TEXT -> filter.state
                filter is LnSelect && type == TYPE_PICKER ->
                    filter.options.getOrNull(filter.state)?.value ?: continue
                filter is LnCheckBoxGroup && type == TYPE_CHECKBOX -> JSONArray().apply {
                    filter.state.forEachIndexed { i, child ->
                        if (child.state) put(filter.options[i].value)
                    }
                }
                filter is LnTriStateGroup && type == TYPE_XCHECKBOX -> {
                    val inc = JSONArray()
                    val exc = JSONArray()
                    filter.state.forEachIndexed { i, child ->
                        when (child.state) {
                            Filter.TriState.STATE_INCLUDE -> inc.put(filter.options[i].value)
                            Filter.TriState.STATE_EXCLUDE -> exc.put(filter.options[i].value)
                        }
                    }
                    JSONObject().put("include", inc).put("exclude", exc)
                }
                else -> continue
            }
            out.put(key, JSONObject().put("type", type).put("value", value))
        }
        return out.takeIf { it.length() > 0 }
    }

    private fun JSONArray?.toOptions(): List<LnOption> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { idx ->
            val opt = optJSONObject(idx) ?: return@mapNotNull null
            val v = opt.optString("value")
            LnOption(opt.optString("label").ifEmpty { v }, v)
        }
    }

    private fun JSONArray?.toStringSet(): Set<String> {
        if (this == null) return emptySet()
        return (0 until length()).mapTo(HashSet()) { optString(it) }
    }
}
