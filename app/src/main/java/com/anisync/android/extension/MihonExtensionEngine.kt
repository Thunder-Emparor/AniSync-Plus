package com.anisync.android.extension

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import dalvik.system.PathClassLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.lang.reflect.Method

/**
 * Real Mihon (Tachiyomi) extension engine:
 * - Parses real `index.min.json` repository manifests.
 * - Downloads extension APKs and launches Android's package installer via FileProvider.
 * - Detects installed `tachiyomi.extension` packages via PackageManager.
 * - Loads CatalogueSource / HttpSource / SourceFactory classes via PathClassLoader.
 */
class MihonExtensionEngine(
    private val context: Context,
    private val httpClient: OkHttpClient,
    private val json: Json
) {
    private val apkDir = File(context.externalCacheDir ?: context.cacheDir, "apk").apply { mkdirs() }
    private val loadedSources = mutableMapOf<String, Any>()

    /**
     * Fetches and parses a real Mihon repository manifest.
     * Supports:
     * - New Keiyoushi `index.json` object schema (`{ "extensionList": { "extensions": [...] } }`)
     * - Legacy `index.min.json` / `index.json` array schema (`[ ... ]`)
     * - `index.pb` (e.g., Keiyoushi's protobuf URL) by resolving sibling `index.json` / `index.min.json`
     * - Bare repository base URL (appends `/index.json` then `/index.min.json`)
     */
    suspend fun fetchRepository(repoUrl: String): Result<List<ExtensionItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = repoUrl.trim().trimEnd('/')
            val candidates = when {
                trimmed.endsWith("index.pb", ignoreCase = true) -> listOf(
                    trimmed.removeSuffix("index.pb") + "index.json",
                    trimmed.removeSuffix("index.pb") + "index.min.json"
                )
                trimmed.endsWith(".pb", ignoreCase = true) -> listOf(
                    trimmed.substringBeforeLast('/') + "/index.json",
                    trimmed.substringBeforeLast('/') + "/index.min.json"
                )
                trimmed.endsWith(".json", ignoreCase = true) -> listOf(trimmed)
                else -> listOf("$trimmed/index.json", "$trimmed/index.min.json")
            }

            var raw: String? = null
            var resolvedUrl = candidates.first()
            var lastError: String? = null

            for (candidate in candidates) {
                val request = Request.Builder()
                    .url(candidate)
                    .header("User-Agent", ExtensionMediaItem.DEFAULT_USER_AGENT)
                    .build()
                runCatching {
                    httpClient.newCall(request).execute().use { response ->
                        if (response.isSuccessful) {
                            val body = response.body.string()
                            val firstChar = body.trimStart().firstOrNull()
                            if (firstChar == '[' || firstChar == '{') {
                                raw = body
                                resolvedUrl = candidate
                            } else {
                                lastError = "Unexpected non-JSON manifest at $candidate"
                            }
                        } else {
                            lastError = "HTTP ${response.code} at $candidate"
                        }
                    }
                }.onFailure { err ->
                    lastError = err.message
                }
                if (raw != null) break
            }

            val jsonText = raw ?: error(lastError ?: "Could not fetch Mihon repository index from $trimmed")
            val repoBase = resolvedUrl.substringBeforeLast('/')
            val root = json.parseToJsonElement(jsonText)

            val parsed = if (root is kotlinx.serialization.json.JsonObject) {
                // New Keiyoushi index.json format: { "extensionList": { "extensions": [ ... ] } }
                val extArray = root["extensionList"]
                    ?.jsonObject
                    ?.get("extensions")
                    ?.jsonArray
                    ?: error("JSON manifest at $resolvedUrl missing extensionList.extensions")
                extArray.mapNotNull { element ->
                    val obj = element.jsonObject
                    val pkg = obj["packageName"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    val rawName = obj["name"]?.jsonPrimitive?.content ?: pkg
                    val name = rawName.removePrefix("Tachiyomi: ").removePrefix("Mihon: ")
                    val resources = obj["resources"]?.jsonObject
                    val apkUrl = resources?.get("apkUrl")?.jsonPrimitive?.content ?: return@mapNotNull null
                    val iconUrl = resources["iconUrl"]?.jsonPrimitive?.content
                    val version = obj["versionName"]?.jsonPrimitive?.content ?: "1.0"
                    val code = obj["versionCode"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                    val sources = obj["sources"]?.jsonArray
                    val lang = sources
                        ?.firstOrNull()
                        ?.jsonObject
                        ?.get("language")
                        ?.jsonPrimitive
                        ?.content
                        ?.uppercase()
                        ?: "MULTI"
                    val nsfw = obj["contentWarning"]?.jsonPrimitive?.content
                        ?.contains("ADULT", ignoreCase = true) == true
                    ExtensionItem(
                        id = "mh_$pkg",
                        name = name,
                        pkgName = pkg,
                        type = ExtensionType.MANGA,
                        engine = ExtensionEngine.MIHON,
                        language = lang,
                        version = "v$version",
                        latestVersion = "v$version",
                        versionCode = code,
                        status = ExtensionStatus.AVAILABLE,
                        downloadUrl = apkUrl,
                        iconUrl = iconUrl,
                        repoUrl = trimmed,
                        sourceCount = sources?.size ?: 1,
                        isNsfw = nsfw
                    )
                }
            } else {
                // Legacy array format: index.min.json
                root.jsonArray.mapNotNull { element ->
                    val obj = element.jsonObject
                    val pkg = obj["pkg"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    val rawName = obj["name"]?.jsonPrimitive?.content ?: pkg
                    val name = rawName.removePrefix("Tachiyomi: ").removePrefix("Mihon: ")
                    val apk = obj["apk"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    val version = obj["version"]?.jsonPrimitive?.content ?: "1.0"
                    val code = obj["code"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                    val lang = obj["lang"]?.jsonPrimitive?.content?.uppercase() ?: "EN"
                    val nsfw = obj["nsfw"]?.jsonPrimitive?.content == "1"
                    val sourcesCount = obj["sources"]?.jsonArray?.size ?: 1
                    val downloadUrl = if (apk.startsWith("http")) apk else "$repoBase/apk/$apk"
                    val iconUrl = "$repoBase/icon/$pkg.png"
                    ExtensionItem(
                        id = "mh_$pkg",
                        name = name,
                        pkgName = pkg,
                        type = ExtensionType.MANGA,
                        engine = ExtensionEngine.MIHON,
                        language = lang,
                        version = "v$version",
                        latestVersion = "v$version",
                        versionCode = code,
                        status = ExtensionStatus.AVAILABLE,
                        downloadUrl = downloadUrl,
                        iconUrl = iconUrl,
                        repoUrl = trimmed,
                        sourceCount = sourcesCount,
                        isNsfw = nsfw
                    )
                }
            }
            parsed
        }
    }

    /**
     * Evicts cached ClassLoader/source instances for packages no longer installed on device.
     */
    fun evictUninstalled(installedPkgNames: Set<String>) {
        loadedSources.keys.toList().forEach { pkg ->
            if (pkg !in installedPkgNames) {
                loadedSources.remove(pkg)
            }
        }
    }

    /**
     * Scans device PackageManager for installed `tachiyomi.extension` packages.
     */
    fun getInstalledExtensions(): List<ExtensionItem> {
        val pm = context.packageManager
        val flags = PackageManager.GET_CONFIGURATIONS or PackageManager.GET_META_DATA
        val packages: List<PackageInfo> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledPackages(flags)
        }

        return packages.mapNotNull { pkgInfo ->
            val isExtension = pkgInfo.reqFeatures?.any { it.name == EXTENSION_FEATURE } == true
            if (!isExtension) return@mapNotNull null
            val appInfo = pkgInfo.applicationInfo ?: return@mapNotNull null
            val meta = appInfo.metaData
            val sourceClass = meta?.getString(METADATA_SOURCE_CLASS).orEmpty()
            val isNsfw = meta?.getInt(METADATA_NSFW, 0) == 1
            val label = appInfo.loadLabel(pm).toString()
                .removePrefix("Tachiyomi: ")
                .removePrefix("Mihon: ")
            val versionName = pkgInfo.versionName ?: "1.0"
            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pkgInfo.versionCode.toLong()
            }
            ExtensionItem(
                id = "mh_${pkgInfo.packageName}",
                name = label,
                pkgName = pkgInfo.packageName,
                type = ExtensionType.MANGA,
                engine = ExtensionEngine.MIHON,
                language = "MULTI",
                version = "v$versionName",
                latestVersion = "v$versionName",
                versionCode = versionCode,
                status = ExtensionStatus.INSTALLED,
                sourceClass = sourceClass,
                isNsfw = isNsfw
            )
        }
    }

    /**
     * Downloads the real extension APK and triggers Android's package installer UI.
     */
    suspend fun downloadAndPromptInstall(item: ExtensionItem): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            check(item.downloadUrl.isNotBlank()) { "No APK download URL for ${item.name}" }
            val safeName = item.pkgName.ifBlank { item.id }.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val apkFile = File(apkDir, "$safeName.apk")
            val request = Request.Builder()
                .url(item.downloadUrl)
                .header("User-Agent", ExtensionMediaItem.DEFAULT_USER_AGENT)
                .build()
            httpClient.newCall(request).execute().use { response ->
                check(response.isSuccessful) { "HTTP ${response.code} downloading ${item.name}" }
                apkFile.outputStream().use { out ->
                    response.body.byteStream().copyTo(out)
                }
            }
            withContext(Dispatchers.Main) {
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    apkFile
                )
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(installIntent)
            }
            apkFile
        }
    }

    fun promptUninstall(pkgName: String) {
        if (pkgName.isBlank()) return
        val intent = Intent(Intent.ACTION_DELETE).apply {
            data = android.net.Uri.parse("package:$pkgName")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    /**
     * Dynamically instantiates a Mihon CatalogueSource / HttpSource from its installed APK
     * using PathClassLoader.
     */
    private fun loadSourceInstance(item: ExtensionItem): Any {
        loadedSources[item.pkgName]?.let { return it }
        check(item.pkgName.isNotBlank()) { "Extension ${item.name} has no package name." }
        val pm = context.packageManager
        val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getApplicationInfo(item.pkgName, PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getApplicationInfo(item.pkgName, PackageManager.GET_META_DATA)
        }
        val rawClass = item.sourceClass.ifBlank {
            appInfo.metaData?.getString(METADATA_SOURCE_CLASS).orEmpty()
        }
        check(rawClass.isNotBlank()) {
            "Extension ${item.name} does not declare $METADATA_SOURCE_CLASS metadata."
        }
        val classNames = rawClass.split(";").map { it.trim() }.filter { it.isNotEmpty() }
        val fullName = classNames.first().let { name ->
            if (name.startsWith(".")) "${item.pkgName}$name" else name
        }
        val loader = PathClassLoader(appInfo.sourceDir, context.classLoader)
        val cls = Class.forName(fullName, false, loader)
        val instance = cls.getDeclaredConstructor().newInstance()
        val resolved = resolveIfFactory(instance)
        loadedSources[item.pkgName] = resolved
        return resolved
    }

    private fun resolveIfFactory(obj: Any): Any {
        val createMethod = obj.javaClass.methods.firstOrNull { it.name == "createSources" && it.parameterCount == 0 }
        if (createMethod != null) {
            val list = createMethod.invoke(obj) as? List<*>
            val first = list?.firstOrNull()
            if (first != null) return first
        }
        return obj
    }

    suspend fun getCatalog(
        item: ExtensionItem,
        filter: ExtensionFilterMode,
        query: String,
        page: Int = 1
    ): Result<List<ExtensionCatalogCard>> = withContext(Dispatchers.IO) {
        runCatching {
            val source = loadSourceInstance(item)
            val methodName = when {
                query.isNotBlank() || filter == ExtensionFilterMode.CUSTOM -> "getSearchManga"
                filter == ExtensionFilterMode.LATEST -> "getLatestUpdates"
                else -> "getPopularManga"
            }
            val resultObj = invokeSourceMethod(source, methodName, page, query)
                ?: error("Extension ${item.name} returned null from $methodName")
            extractMangasFromPage(resultObj, item.name)
        }
    }

    suspend fun getChapterList(item: ExtensionItem, mangaUrl: String): Result<List<ExtensionMediaItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val source = loadSourceInstance(item)
                val smanga = createSMangaProxy(source.javaClass.classLoader, mangaUrl)
                val method = findMethod(source, "getChapterList", 1)
                    ?: error("getChapterList not found on ${source.javaClass.name}")
                val raw = awaitIfSuspendOrRx(method, source, smanga)
                val list = raw as? List<*> ?: emptyList<Any>()
                list.mapIndexedNotNull { idx, ch ->
                    ch ?: return@mapIndexedNotNull null
                    val url = getProp(ch, "getUrl") as? String ?: return@mapIndexedNotNull null
                    val name = getProp(ch, "getName") as? String ?: "Chapter ${idx + 1}"
                    val num = (getProp(ch, "getChapter_number") as? Float)?.toInt() ?: (list.size - idx)
                    ExtensionMediaItem(
                        number = num,
                        title = name,
                        subtitle = item.name,
                        url = url
                    )
                }
            }
        }

    suspend fun getPageList(item: ExtensionItem, chapterUrl: String): Result<List<ExtensionPage>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val source = loadSourceInstance(item)
                val schapter = createSChapterProxy(source.javaClass.classLoader, chapterUrl)
                val method = findMethod(source, "getPageList", 1)
                    ?: error("getPageList not found on ${source.javaClass.name}")
                val raw = awaitIfSuspendOrRx(method, source, schapter)
                val list = raw as? List<*> ?: emptyList<Any>()
                list.mapIndexedNotNull { idx, page ->
                    page ?: return@mapIndexedNotNull null
                    val imgUrl = (getProp(page, "getImageUrl") as? String)
                        ?: (getProp(page, "getUrl") as? String)
                        ?: return@mapIndexedNotNull null
                    ExtensionPage(index = idx + 1, imageUrl = imgUrl)
                }
            }
        }

    private fun invokeSourceMethod(source: Any, methodName: String, page: Int, query: String): Any? {
        val method = when (methodName) {
            "getSearchManga" -> source.javaClass.methods.firstOrNull {
                it.name == methodName && it.parameterCount >= 2
            }
            else -> source.javaClass.methods.firstOrNull {
                it.name == methodName && it.parameterCount >= 1
            }
        } ?: error("$methodName not exposed on ${source.javaClass.name}")
        return if (methodName == "getSearchManga") {
            awaitIfSuspendOrRx(method, source, page, query, emptyList<Any>())
        } else {
            awaitIfSuspendOrRx(method, source, page)
        }
    }

    private fun extractMangasFromPage(pageObj: Any, sourceName: String): List<ExtensionCatalogCard> {
        val list = getProp(pageObj, "getMangas") as? List<*> ?: emptyList<Any>()
        return list.mapIndexedNotNull { idx, manga ->
            manga ?: return@mapIndexedNotNull null
            val url = getProp(manga, "getUrl") as? String ?: return@mapIndexedNotNull null
            val title = getProp(manga, "getTitle") as? String ?: "Untitled"
            val thumb = getProp(manga, "getThumbnail_url") as? String
            ExtensionCatalogCard(
                id = "${sourceName}_${idx}_${url.hashCode()}",
                url = url,
                title = title,
                subtitle = sourceName,
                coverUrl = thumb
            )
        }
    }

    private fun findMethod(target: Any, name: String, paramCount: Int): Method? =
        target.javaClass.methods.firstOrNull { it.name == name && it.parameterCount == paramCount }

    private fun getProp(target: Any, getterName: String): Any? =
        runCatching { target.javaClass.getMethod(getterName).invoke(target) }.getOrNull()

    private fun awaitIfSuspendOrRx(method: Method, target: Any, vararg args: Any?): Any? {
        val result = method.invoke(target, *args) ?: return null
        // RxJava 1 Observable compatibility: call .toBlocking().first() reflectively if present
        if (result.javaClass.name.startsWith("rx.Observable")) {
            val blocking = result.javaClass.getMethod("toBlocking").invoke(result)
            return blocking.javaClass.getMethod("first").invoke(blocking)
        }
        return result
    }

    private fun createSMangaProxy(loader: ClassLoader?, url: String): Any {
        val cls = Class.forName("eu.kanade.tachiyomi.source.model.SMangaImpl", false, loader)
        val inst = cls.getDeclaredConstructor().newInstance()
        cls.getMethod("setUrl", String::class.java).invoke(inst, url)
        return inst
    }

    private fun createSChapterProxy(loader: ClassLoader?, url: String): Any {
        val cls = Class.forName("eu.kanade.tachiyomi.source.model.SChapterImpl", false, loader)
        val inst = cls.getDeclaredConstructor().newInstance()
        cls.getMethod("setUrl", String::class.java).invoke(inst, url)
        return inst
    }

    companion object {
        const val EXTENSION_FEATURE = "tachiyomi.extension"
        const val METADATA_SOURCE_CLASS = "tachiyomi.extension.class"
        const val METADATA_NSFW = "tachiyomi.extension.nsfw"
    }
}
