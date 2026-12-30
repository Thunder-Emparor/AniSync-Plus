package com.anisync.android.extension

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.SourceFactory
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.util.system.ChildFirstPathClassLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Real Mihon (Tachiyomi) extension engine with Yugen-style Internal APK Sandboxing:
 * - Parses real `index.json` (Keiyoushi) & `index.min.json` (legacy) & `index.pb` sibling manifests.
 * - Sandbox Mode (default ON): saves extension APKs privately under `filesDir/extensions/mihon/<pkg>.apk`,
 *   marks read-only (required on Android 14+), parses `getPackageArchiveInfo`, and loads `CatalogueSource`
 *   directly with `ChildFirstPathClassLoader` without touching OS app drawer.
 * - System Mode: detects installed `tachiyomi.extension` packages via PackageManager (`<queries>` + `QUERY_ALL_PACKAGES`).
 * - Registers global `Injekt` dependencies (`Application`, `NetworkHelper`, `Json`, `PreferenceStore`) before source init.
 */
class MihonExtensionEngine(
    private val context: Context,
    private val httpClient: OkHttpClient,
    private val json: Json
) {
    private val sandboxDir = File(context.filesDir, "extensions/mihon").apply { mkdirs() }
    private val systemApkCacheDir = File(context.externalCacheDir ?: context.cacheDir, "apk").apply { mkdirs() }
    private val loadedSources = ConcurrentHashMap<String, LoadedMihonExtension>()

    private class LoadedMihonExtension(
        val apkPath: String,
        val primarySource: CatalogueSource
    )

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

            if (root is JsonObject) {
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
        }
    }

    /**
     * Combines both Yugen-style internal Sandboxed APKs (`filesDir/extensions/mihon/<pkg>.apk`)
     * and OS-installed `tachiyomi.extension` APKs from PackageManager.
     */
    fun getInstalledExtensions(): List<ExtensionItem> {
        val pm = context.packageManager
        val result = linkedMapOf<String, ExtensionItem>()

        // 1. Scan Yugen-style Sandboxed internal APKs first
        sandboxDir.listFiles()
            ?.filter { it.isFile && it.extension.equals("apk", ignoreCase = true) }
            ?.forEach { file ->
                if (file.canWrite()) file.setReadOnly()
                @Suppress("DEPRECATION")
                val pkgInfo = pm.getPackageArchiveInfo(
                    file.absolutePath,
                    PackageManager.GET_META_DATA or PackageManager.GET_CONFIGURATIONS
                ) ?: return@forEach
                pkgInfo.applicationInfo?.apply {
                    sourceDir = file.absolutePath
                    publicSourceDir = file.absolutePath
                }
                if (!isExtensionPackageInfo(pkgInfo)) return@forEach
                val appInfo = pkgInfo.applicationInfo ?: return@forEach
                val label = runCatching { appInfo.loadLabel(pm).toString() }.getOrDefault(pkgInfo.packageName)
                    .removePrefix("Tachiyomi: ").removePrefix("Mihon: ")
                val meta = appInfo.metaData
                val sourceClass = readSourceClass(meta)
                result[pkgInfo.packageName] = ExtensionItem(
                    id = "mh_${pkgInfo.packageName}",
                    name = label,
                    pkgName = pkgInfo.packageName,
                    type = ExtensionType.MANGA,
                    engine = ExtensionEngine.MIHON,
                    language = extractLanguage(pkgInfo.packageName),
                    version = "v${pkgInfo.versionName ?: "1.0"}",
                    latestVersion = "v${pkgInfo.versionName ?: "1.0"}",
                    versionCode = PackageInfoCompat.getLongVersionCode(pkgInfo),
                    status = ExtensionStatus.INSTALLED,
                    installMode = ExtensionInstallMode.SANDBOXED,
                    localPath = file.absolutePath,
                    sourceClass = sourceClass,
                    isNsfw = readNsfw(meta)
                )
            }

        // 2. Scan system-installed packages via PackageManager
        val flags = PackageManager.GET_CONFIGURATIONS or PackageManager.GET_META_DATA
        val packages: List<PackageInfo> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledPackages(flags)
        }
        packages.forEach { pkgInfo ->
            if (!isExtensionPackageInfo(pkgInfo)) return@forEach
            val appInfo = pkgInfo.applicationInfo ?: return@forEach
            val pkg = pkgInfo.packageName
            if (result.containsKey(pkg)) return@forEach // Prefer sandboxed copy if both present
            val label = runCatching { appInfo.loadLabel(pm).toString() }.getOrDefault(pkg)
                .removePrefix("Tachiyomi: ").removePrefix("Mihon: ")
            val meta = appInfo.metaData
            result[pkg] = ExtensionItem(
                id = "mh_$pkg",
                name = label,
                pkgName = pkg,
                type = ExtensionType.MANGA,
                engine = ExtensionEngine.MIHON,
                language = extractLanguage(pkg),
                version = "v${pkgInfo.versionName ?: "1.0"}",
                latestVersion = "v${pkgInfo.versionName ?: "1.0"}",
                versionCode = PackageInfoCompat.getLongVersionCode(pkgInfo),
                status = ExtensionStatus.INSTALLED,
                installMode = ExtensionInstallMode.SYSTEM,
                localPath = appInfo.sourceDir.orEmpty(),
                sourceClass = readSourceClass(meta),
                isNsfw = readNsfw(meta)
            )
        }
        return result.values.toList()
    }

    /**
     * Installs a Mihon APK either into private Internal Sandbox storage (`sandboxMode = true`)
     * or via Android's system PackageInstaller (`sandboxMode = false`).
     */
    suspend fun installExtension(item: ExtensionItem, sandboxMode: Boolean): Result<ExtensionItem> =
        withContext(Dispatchers.IO) {
            runCatching {
                check(item.downloadUrl.isNotBlank()) { "No APK download URL for ${item.name}" }
                val safeName = item.pkgName.ifBlank { item.id }.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val request = Request.Builder()
                    .url(item.downloadUrl)
                    .header("User-Agent", ExtensionMediaItem.DEFAULT_USER_AGENT)
                    .build()

                if (sandboxMode) {
                    val staged = File(sandboxDir, "$safeName.apk.part")
                    val target = File(sandboxDir, "$safeName.apk")
                    httpClient.newCall(request).execute().use { response ->
                        check(response.isSuccessful) { "HTTP ${response.code} downloading ${item.name}" }
                        staged.outputStream().use { out -> response.body.byteStream().copyTo(out) }
                    }
                    // Validate extension APK before activating
                    @Suppress("DEPRECATION")
                    val pkgInfo = context.packageManager.getPackageArchiveInfo(
                        staged.absolutePath,
                        PackageManager.GET_META_DATA or PackageManager.GET_CONFIGURATIONS
                    ) ?: run {
                        staged.delete()
                        error("Downloaded file for ${item.name} is not a valid Android APK")
                    }
                    check(isExtensionPackageInfo(pkgInfo)) {
                        staged.delete()
                        "${item.name} is not a valid Mihon extension APK"
                    }
                    if (target.exists()) {
                        target.setWritable(true)
                        target.delete()
                    }
                    check(staged.renameTo(target)) { "Failed to stage sandbox APK for ${item.name}" }
                    // Mandatory on Android 14+ for PathClassLoader / DexClassLoader security
                    target.setReadOnly()
                    loadedSources.remove(pkgInfo.packageName)

                    val meta = pkgInfo.applicationInfo?.metaData
                    item.copy(
                        pkgName = pkgInfo.packageName,
                        version = "v${pkgInfo.versionName ?: item.latestVersion.removePrefix("v")}",
                        latestVersion = "v${pkgInfo.versionName ?: item.latestVersion.removePrefix("v")}",
                        versionCode = PackageInfoCompat.getLongVersionCode(pkgInfo),
                        status = ExtensionStatus.INSTALLED,
                        installMode = ExtensionInstallMode.SANDBOXED,
                        localPath = target.absolutePath,
                        sourceClass = readSourceClass(meta)
                    )
                } else {
                    val apkFile = File(systemApkCacheDir, "$safeName.apk")
                    httpClient.newCall(request).execute().use { response ->
                        check(response.isSuccessful) { "HTTP ${response.code} downloading ${item.name}" }
                        apkFile.outputStream().use { out -> response.body.byteStream().copyTo(out) }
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
                    item
                }
            }
        }

    fun uninstallExtension(item: ExtensionItem): Boolean {
        val pkg = item.pkgName.ifBlank { item.id.removePrefix("mh_") }
        loadedSources.remove(pkg)
        val sandboxFile = File(sandboxDir, "${pkg.replace(Regex("[^a-zA-Z0-9._-]"), "_")}.apk")
        if (item.installMode == ExtensionInstallMode.SANDBOXED || sandboxFile.exists()) {
            sandboxFile.setWritable(true)
            return sandboxFile.delete()
        }
        val intent = Intent(Intent.ACTION_DELETE).apply {
            data = android.net.Uri.parse("package:$pkg")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return true
    }

    fun evictUninstalled(installedPkgNames: Set<String>) {
        loadedSources.keys.toList().forEach { pkg ->
            if (pkg !in installedPkgNames) loadedSources.remove(pkg)
        }
    }

    /**
     * Instantiates the real [CatalogueSource] from either a private sandboxed APK or
     * a system-installed extension APK, ensuring Injekt dependencies are registered first.
     */
    fun loadSource(item: ExtensionItem): CatalogueSource {
        AniSyncInjektBridge.ensureInitialized(context, httpClient)
        val pkg = item.pkgName.ifBlank { item.id.removePrefix("mh_") }
        val apkPath = resolveApkPath(item, pkg)
        loadedSources[pkg]?.takeIf { it.apkPath == apkPath }?.let { return it.primarySource }

        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val pkgInfo = pm.getPackageArchiveInfo(
            apkPath,
            PackageManager.GET_META_DATA or PackageManager.GET_CONFIGURATIONS
        ) ?: error("Unable to read Mihon APK metadata at $apkPath")
        val appInfo: ApplicationInfo = pkgInfo.applicationInfo
            ?: error("Missing ApplicationInfo in $apkPath")
        appInfo.sourceDir = apkPath
        appInfo.publicSourceDir = apkPath

        val rawClasses = item.sourceClass.ifBlank { readSourceClass(appInfo.metaData) }
        check(rawClasses.isNotBlank()) { "Extension ${item.name} has no $METADATA_SOURCE_CLASS metadata" }

        val fullClassName = rawClasses.split(';', ':', ',')
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            ?.let { name -> if (name.startsWith(".")) "$pkg$name" else name }
            ?: error("No valid source class in $rawClasses")

        val loader = ChildFirstPathClassLoader(apkPath, appInfo.nativeLibraryDir, context.classLoader)
        val cls = Class.forName(fullClassName, false, loader)
        val instance = cls.getDeclaredConstructor().newInstance()
        val resolved = when (instance) {
            is SourceFactory -> instance.createSources().firstOrNull() as? CatalogueSource
                ?: error("${item.name} SourceFactory produced no CatalogueSource")
            is CatalogueSource -> instance
            else -> error("${instance.javaClass.name} does not implement CatalogueSource")
        }
        loadedSources[pkg] = LoadedMihonExtension(apkPath, resolved)
        return resolved
    }

    fun getFilterList(item: ExtensionItem): FilterList =
        runCatching { loadSource(item).getFilterList() }.getOrElse { FilterList() }

    fun getBaseUrl(item: ExtensionItem): String? =
        runCatching { (loadSource(item) as? eu.kanade.tachiyomi.source.online.HttpSource)?.baseUrl }.getOrNull()

    suspend fun getCatalog(
        item: ExtensionItem,
        filterMode: ExtensionFilterMode,
        query: String,
        filterList: FilterList? = null,
        page: Int = 1
    ): Result<List<ExtensionCatalogCard>> = withContext(Dispatchers.IO) {
        runCatching {
            val source = loadSource(item)
            val effectiveFilters = filterList ?: source.getFilterList()
            val mangasPage = when {
                query.isNotBlank() || filterList != null -> {
                    @Suppress("DEPRECATION")
                    source.getSearchManga(page, query, effectiveFilters)
                }
                filterMode == ExtensionFilterMode.LATEST && source.supportsLatest -> {
                    @Suppress("DEPRECATION")
                    source.getLatestUpdates(page)
                }
                else -> {
                    @Suppress("DEPRECATION")
                    source.getPopularManga(page)
                }
            }
            mangasPage.mangas.mapIndexed { idx, manga ->
                ExtensionCatalogCard(
                    id = "${item.id}_${idx}_${manga.url.hashCode()}",
                    url = manga.url,
                    title = manga.title,
                    subtitle = source.name,
                    coverUrl = manga.thumbnail_url
                )
            }
        }
    }

    suspend fun getDetailsAndChapters(
        item: ExtensionItem,
        mangaUrl: String,
        fallbackTitle: String,
        fallbackCover: String?
    ): Result<ExtensionFallbackDetail> = withContext(Dispatchers.IO) {
        runCatching {
            val source = loadSource(item)
            val smanga = SManga.create().apply { url = mangaUrl; title = fallbackTitle }
            val details = runCatching {
                @Suppress("DEPRECATION")
                source.getMangaDetails(smanga)
            }.getOrDefault(smanga)
            @Suppress("DEPRECATION")
            val chapters: List<SChapter> = source.getChapterList(smanga)
            val items = chapters.mapIndexed { idx, ch ->
                ch.toMediaItem(chapters.size - idx, source.name)
            }
            val statusLabel = when (details.status) {
                SManga.ONGOING -> "Publishing"
                SManga.COMPLETED -> "Completed"
                SManga.ON_HIATUS -> "Hiatus"
                SManga.CANCELLED -> "Cancelled"
                else -> "Manga"
            }
            ExtensionFallbackDetail(
                title = details.title.takeIf { it.isNotBlank() } ?: fallbackTitle,
                coverUrl = details.thumbnail_url ?: fallbackCover,
                description = details.description.orEmpty(),
                genres = details.genre.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() },
                status = statusLabel,
                items = items
            )
        }
    }

    suspend fun getChapterList(item: ExtensionItem, mangaUrl: String): Result<List<ExtensionMediaItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val source = loadSource(item)
                val smanga = SManga.create().apply { url = mangaUrl }
                @Suppress("DEPRECATION")
                val chapters: List<SChapter> = source.getChapterList(smanga)
                chapters.mapIndexed { idx, ch ->
                    ch.toMediaItem(chapters.size - idx, source.name)
                }
            }
        }

    private fun SChapter.toMediaItem(fallbackNum: Int, sourceName: String): ExtensionMediaItem {
        val num = if (chapter_number >= 0f) chapter_number.toInt() else fallbackNum
        val dateText = if (date_upload > 0L) {
            val ms = if (date_upload < 10_000_000_000L) date_upload * 1000L else date_upload
            java.text.SimpleDateFormat("dd-MM-yyyy", java.util.Locale.US).format(java.util.Date(ms))
        } else {
            null
        }
        return ExtensionMediaItem(
            number = num,
            title = name.ifBlank { "Chapter $num" },
            subtitle = scanlator?.takeIf { it.isNotBlank() } ?: sourceName,
            url = url,
            airDate = dateText
        )
    }

    suspend fun getPageList(item: ExtensionItem, chapterUrl: String): Result<List<ExtensionPage>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val source = loadSource(item)
                val schapter = SChapter.create().apply { url = chapterUrl }
                @Suppress("DEPRECATION")
                val pages = source.getPageList(schapter)
                pages.mapIndexedNotNull { idx, page ->
                    val httpSrc = source as? eu.kanade.tachiyomi.source.online.HttpSource
                    val resolvedImageUrl = page.imageUrl?.takeIf { it.isNotBlank() }
                        ?: (if (httpSrc != null && page.url.isNotBlank()) {
                            runCatching { httpSrc.getImageUrl(page) }.getOrNull()
                        } else null)
                        ?: page.url.takeIf { it.isNotBlank() }
                        ?: return@mapIndexedNotNull null
                    val hdrs = runCatching {
                        httpSrc?.getImageHeaders(
                            eu.kanade.tachiyomi.source.model.Page(
                                index = page.index,
                                url = page.url,
                                imageUrl = resolvedImageUrl
                            )
                        )
                    }.getOrNull()
                    ExtensionPage(
                        index = idx + 1,
                        imageUrl = resolvedImageUrl,
                        referer = hdrs?.get("Referer").orEmpty(),
                        userAgent = hdrs?.get("User-Agent") ?: ExtensionMediaItem.DEFAULT_USER_AGENT
                    )
                }
            }
        }

    private fun resolveApkPath(item: ExtensionItem, pkg: String): String {
        val sandboxFile = File(sandboxDir, "${pkg.replace(Regex("[^a-zA-Z0-9._-]"), "_")}.apk")
        if (sandboxFile.isFile) {
            if (sandboxFile.canWrite()) sandboxFile.setReadOnly()
            return sandboxFile.absolutePath
        }
        if (item.localPath.isNotBlank() && File(item.localPath).isFile) {
            return item.localPath
        }
        val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getApplicationInfo(
                pkg,
                PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getApplicationInfo(pkg, PackageManager.GET_META_DATA)
        }
        return appInfo.sourceDir
    }

    private fun isExtensionPackageInfo(pkgInfo: PackageInfo): Boolean {
        val hasFeature = pkgInfo.reqFeatures?.any {
            it.name == EXTENSION_FEATURE || it.name == EXTENSION_FEATURE_NOVEL
        } == true
        return hasFeature || readSourceClass(pkgInfo.applicationInfo?.metaData).isNotBlank()
    }

    private fun readSourceClass(meta: android.os.Bundle?): String {
        meta ?: return ""
        return meta.getString(METADATA_SOURCE_CLASS)
            ?: meta.getString(METADATA_SOURCE_FACTORY)
            ?: meta.getString(METADATA_NOVEL_CLASS)
            ?: ""
    }

    private fun readNsfw(meta: android.os.Bundle?): Boolean {
        meta ?: return false
        return meta.getInt(METADATA_NSFW, 0) != 0 || meta.getString(METADATA_NSFW) == "1"
    }

    private fun extractLanguage(pkgName: String): String {
        val parts = pkgName.split('.')
        val idx = parts.indexOf("extension")
        return if (idx in 0 until parts.lastIndex - 1) parts[idx + 1].uppercase() else "MULTI"
    }

    companion object {
        const val EXTENSION_FEATURE = "tachiyomi.extension"
        const val EXTENSION_FEATURE_NOVEL = "tachiyomi.novelextension"
        const val METADATA_SOURCE_CLASS = "tachiyomi.extension.class"
        const val METADATA_SOURCE_FACTORY = "tachiyomi.extension.factory"
        const val METADATA_NOVEL_CLASS = "tachiyomi.novelextension.class"
        const val METADATA_NSFW = "tachiyomi.extension.nsfw"
    }
}
