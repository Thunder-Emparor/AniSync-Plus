package com.anisync.android.extension

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.MultiSelectListPreference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceManager
import androidx.preference.TwoStatePreference
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.SourceFactory
import eu.kanade.tachiyomi.source.preferenceKey
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.system.ChildFirstPathClassLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext

/** Which APK-extension ecosystem an index entry / installed package belongs to. */
internal enum class ApkExtensionKind {
    MANGA, NOVEL, ANIME;

    val type: ExtensionType
        get() = when (this) {
            MANGA -> ExtensionType.MANGA
            NOVEL -> ExtensionType.NOVEL
            ANIME -> ExtensionType.ANIME
        }

    val engine: ExtensionEngine
        get() = when (this) {
            MANGA -> ExtensionEngine.MIHON
            NOVEL -> ExtensionEngine.TSUNDOKU
            ANIME -> ExtensionEngine.ANIYOMI
        }

    val idPrefix: String
        get() = when (this) {
            MANGA -> "mh_"
            NOVEL -> "ts_"
            ANIME -> "an_"
        }
}

/**
 * Per-ecosystem parameters for [MihonExtensionEngine]. Mihon (manga), Tsundoku
 * (novel) and the APK mechanics behind Aniyomi (anime) share repo-index
 * parsing, sandbox install, classloading, icon extraction and preference
 * rendering; they differ only in these values. Novel sources are literally
 * Mihon `CatalogueSource`s whose chapters resolve to text, so Tsundoku is a
 * second instance of this class; Aniyomi wraps an instance configured with
 * [ANIYOMI] for APK mechanics and adds its own anime source logic.
 *
 * Multi-source APKs: first-source-only, matching existing Mihon behaviour
 * (v1 parity for all three ecosystems; extra language variants in one APK are
 * not surfaced).
 */
internal data class ApkExtensionConfig(
    val kind: ApkExtensionKind,
    val sandboxSubdir: String,
    val metadataNamespace: String,
    val feature: String,
    /** NovelSourcery's legacy `index.min.json` is a 2-entry "outdated app" stub: never use it. */
    val allowLegacyMinIndex: Boolean = true,
) {
    val type: ExtensionType get() = kind.type
    val engine: ExtensionEngine get() = kind.engine
    val idPrefix: String get() = kind.idPrefix
    val displayName: String get() = engine.displayName

    companion object {
        val MIHON = ApkExtensionConfig(
            kind = ApkExtensionKind.MANGA,
            sandboxSubdir = "mihon",
            metadataNamespace = "tachiyomi.extension",
            feature = "tachiyomi.extension",
        )
        val TSUNDOKU = ApkExtensionConfig(
            kind = ApkExtensionKind.NOVEL,
            sandboxSubdir = "tsundoku",
            metadataNamespace = "tachiyomi.novelextension",
            feature = "tachiyomi.novelextension",
            allowLegacyMinIndex = false,
        )
        val ANIYOMI = ApkExtensionConfig(
            kind = ApkExtensionKind.ANIME,
            sandboxSubdir = "aniyomi",
            metadataNamespace = "tachiyomi.animeextension",
            feature = "tachiyomi.animeextension",
        )
    }
}

/**
 * Real Mihon (Tachiyomi) extension engine with Yugen-style Internal APK Sandboxing:
 * - Parses real `index.json` (Keiyoushi) & `index.min.json` (legacy) & `index.pb` sibling manifests.
 * - Sandbox Mode (default ON): saves extension APKs privately under `filesDir/extensions/mihon/<pkg>.apk`,
 *   marks read-only (required on Android 14+), parses `getPackageArchiveInfo`, and loads `CatalogueSource`
 *   directly with `ChildFirstPathClassLoader` without touching OS app drawer.
 * - System Mode: detects installed `tachiyomi.extension` packages via PackageManager (`<queries>` + `QUERY_ALL_PACKAGES`).
 * - Registers global `Injekt` dependencies (`Application`, `NetworkHelper`, `Json`, `PreferenceStore`) before source init.
 *
 * Parameterised by [config]: the default instance is Mihon/manga; a second
 * instance with [ApkExtensionConfig.TSUNDOKU] serves Tsundoku novel
 * extensions (same `CatalogueSource` API + `fetchPageText`), and
 * [AniyomiExtensionEngine] wraps an [ApkExtensionConfig.ANIYOMI] instance for
 * anime APK mechanics. Index entries and installed APKs are classified by
 * package prefix / `isNovel` / manifest feature, so a novel or anime APK is
 * never force-typed as manga (the old behaviour) regardless of which instance
 * fetched or scanned it.
 */
class MihonExtensionEngine internal constructor(
    private val context: Context,
    private val httpClient: OkHttpClient,
    private val json: Json,
    internal val config: ApkExtensionConfig = ApkExtensionConfig.MIHON
) {
    private val sandboxDir = File(context.filesDir, "extensions/${config.sandboxSubdir}").apply { mkdirs() }

    /**
     * Pre-Tsundoku/Aniyomi builds sandboxed every APK under `extensions/mihon`,
     * including novel/anime ones they mis-typed as manga. Non-Mihon instances
     * still scan/resolve/uninstall from there so those installs keep working.
     */
    private val legacySandboxDir: File?
        get() = if (config.sandboxSubdir == "mihon") null
        else File(context.filesDir, "extensions/mihon")
    private val systemApkCacheDir = File(context.externalCacheDir ?: context.cacheDir, "apk").apply { mkdirs() }
    private val loadedSources = ConcurrentHashMap<String, LoadedMihonExtension>()

    /** Yugen-style sidecar stores preserving `SManga.memo`, `SChapter.memo`, and `Page` objects. */
    private val mangaMemoCache = ConcurrentHashMap<String, SManga>()
    private val chapterMemoCache = ConcurrentHashMap<String, SChapter>()
    private val pageCache = ConcurrentHashMap<String, Page>()

    private class LoadedMihonExtension(
        val apkPath: String,
        val primarySource: CatalogueSource
    )

    suspend fun fetchRepository(repoUrl: String): Result<List<ExtensionItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = repoUrl.trim().trimEnd('/')
            // Canonical Tsundoku URL form github.com/<o>/<r>/raw/<branch>/index.pb
            // must become a raw file URL before sibling-index candidates are built.
            val normalized = normalizeGithubRawRepoUrl(trimmed)
            if (!config.allowLegacyMinIndex && normalized.endsWith("index.min.json", ignoreCase = true)) {
                throw ExtensionActionException(
                    "That link is the legacy index, which only contains an \"outdated app\" " +
                        "placeholder for ${config.displayName} repositories. Use the repository's " +
                        "index.pb link instead.",
                    retryable = false,
                )
            }
            val allCandidates = when {
                normalized.endsWith("index.pb", ignoreCase = true) -> listOf(
                    normalized.removeSuffix("index.pb") + "index.json",
                    normalized.removeSuffix("index.pb") + "index.min.json"
                )
                normalized.endsWith(".pb", ignoreCase = true) -> listOf(
                    normalized.substringBeforeLast('/') + "/index.json",
                    normalized.substringBeforeLast('/') + "/index.min.json"
                )
                normalized.endsWith(".json", ignoreCase = true) -> listOf(normalized)
                else -> listOf("$normalized/index.json", "$normalized/index.min.json")
            }
            // Tsundoku: index.json twin or a clear error — never the stub index.min.json.
            val candidates = if (config.allowLegacyMinIndex) allCandidates
            else allCandidates.filterNot { it.endsWith("index.min.json", ignoreCase = true) }

            // Repo indexes are repository *files*, so real mirrors exist for them
            // (github.com/.../raw/... == raw.githubusercontent.com/... == jsDelivr gh).
            // Trying them covers a DNS failure for one host while others resolve.
            val expandedCandidates = candidates
                .flatMap { listOf(it) + githubRepoFileMirrors(it) }
                .distinct()

            var raw: String? = null
            var resolvedUrl = expandedCandidates.first()
            var lastFailure: Throwable? = null
            var lastHttpCode: Int? = null

            // Pass 1: system DNS for every candidate. Pass 2 (only if pass 1 hit a
            // network/DNS failure): DNS-over-HTTPS, for device/ISP resolvers that
            // fail on github hosts while the rest of the network works.
            val clientPasses = listOf(httpClient) + extensionFallbackClients(httpClient).drop(1)
            for ((passIndex, client) in clientPasses.withIndex()) {
                if (raw != null) break
                if (passIndex > 0 && (lastFailure == null || !isRetryableNetworkFailure(lastFailure!!))) break
                for (candidate in expandedCandidates) {
                    val request = Request.Builder()
                        .url(candidate)
                        .header("User-Agent", ExtensionMediaItem.DEFAULT_USER_AGENT)
                        .build()
                    try {
                        client.newCall(request).execute().use { response ->
                            if (response.isSuccessful) {
                                val body = response.body.string()
                                val firstChar = body.trimStart().firstOrNull()
                                if (firstChar == '[' || firstChar == '{') {
                                    raw = body
                                    resolvedUrl = candidate
                                } else {
                                    lastFailure = ExtensionActionException(
                                        "That repository link didn't return a ${config.displayName} extension index. " +
                                            "Check the link and tap Retry.",
                                        retryable = true,
                                    )
                                }
                            } else {
                                lastHttpCode = response.code
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        lastFailure = e
                    }
                    if (raw != null) break
                }
            }

            val jsonText = raw ?: throw (lastFailure?.let {
                ExtensionActionException(
                    friendlyExtensionError(it, "load the ${config.displayName} repository"),
                    retryable = isRetryableNetworkFailure(it),
                    cause = it,
                )
            } ?: ExtensionActionException(
                "Couldn't load the ${config.displayName} repository (server replied ${lastHttpCode ?: "with an error"}). " +
                    "Check the repository link, then tap Retry.",
                retryable = true,
            ))
            val repoBase = (candidates.firstOrNull { it.endsWith(".json", ignoreCase = true) }
                ?: resolvedUrl).substringBeforeLast('/')
            val root = json.parseToJsonElement(jsonText)

            if (root is JsonObject) {
                // Store signing key (SHA-256 cert fingerprint, hex): remembered per
                // repo URL so install can verify the downloaded APK against it.
                root["signingKey"]?.jsonPrimitive?.content
                    ?.takeIf { it.isNotBlank() }
                    ?.let { rememberSigningKey(trimmed, it) }
                val extArray = root["extensionList"]
                    ?.jsonObject
                    ?.get("extensions")
                    ?.jsonArray
                    ?: error("JSON manifest at $resolvedUrl missing extensionList.extensions")
                extArray.mapNotNull { element ->
                    val obj = element.jsonObject
                    val pkg = obj["packageName"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    // Torrent extensions need a torrent client the app does not
                    // ship: filtered from the catalog entirely (clear-error path
                    // also exists at install/stream time for system-installed ones).
                    if (obj["isTorrent"]?.jsonPrimitive?.content == "true") return@mapNotNull null
                    val rawName = obj["name"]?.jsonPrimitive?.content ?: pkg
                    val name = stripExtensionNamePrefix(rawName)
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
                    // contentWarning enum: CONTENT_WARNING_SAFE / _MIXED / _NSFW
                    // (protobuf-JSON string; numeric 1/2/3 in some indexes).
                    // Only NSFW is adult-gated, matching upstream: MIXED stays
                    // visible. (Previously only a literal "ADULT" matched, so
                    // MIXED and NSFW store entries both came through as safe.)
                    val warning = obj["contentWarning"]?.jsonPrimitive?.content.orEmpty()
                    val nsfw = warning.contains("NSFW", ignoreCase = true) ||
                        warning.contains("ADULT", ignoreCase = true) ||
                        warning == "3"
                    val isNovel = obj["isNovel"]?.jsonPrimitive?.content == "true"
                    val kind = classifyIndexEntry(pkg, isNovel)
                    ExtensionItem(
                        id = "${kind.idPrefix}$pkg",
                        name = name,
                        pkgName = pkg,
                        type = kind.type,
                        engine = kind.engine,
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
                val legacyArray = root.jsonArray
                // NovelSourcery's legacy index is a 2-entry placeholder
                // ("Outdated App" / "Update to ...") aimed at old clients.
                // Never surface it as a real catalog, whichever engine fetched
                // it (sniffing goes through the Mihon instance).
                val legacyNames = legacyArray.mapNotNull {
                    runCatching { it.jsonObject["name"]?.jsonPrimitive?.content }.getOrNull()
                }
                if (legacyNames.isNotEmpty() && legacyNames.all { name ->
                        name.equals("Outdated App", ignoreCase = true) ||
                            name.startsWith("Update to ", ignoreCase = true)
                    }
                ) {
                    throw ExtensionActionException(
                        "That repository link returned an \"outdated app\" placeholder index " +
                            "instead of real extensions. Use the repository's index.pb link instead.",
                        retryable = false,
                    )
                }
                legacyArray.mapNotNull { element ->
                    val obj = element.jsonObject
                    val pkg = obj["pkg"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    if (obj["torrent"]?.jsonPrimitive?.content == "1") return@mapNotNull null
                    val rawName = obj["name"]?.jsonPrimitive?.content ?: pkg
                    val name = stripExtensionNamePrefix(rawName)
                    val apk = obj["apk"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    val version = obj["version"]?.jsonPrimitive?.content ?: "1.0"
                    val code = obj["code"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                    val lang = obj["lang"]?.jsonPrimitive?.content?.uppercase() ?: "EN"
                    val nsfw = obj["nsfw"]?.jsonPrimitive?.content == "1"
                    val sourcesCount = obj["sources"]?.jsonArray?.size ?: 1
                    val downloadUrl = if (apk.startsWith("http")) apk else "$repoBase/apk/$apk"
                    val iconUrl = "$repoBase/icon/$pkg.png"
                    val kind = classifyIndexEntry(
                        pkg,
                        obj["isNovel"]?.jsonPrimitive?.content == "true" ||
                            obj["novel"]?.jsonPrimitive?.content == "1",
                    )
                    ExtensionItem(
                        id = "${kind.idPrefix}$pkg",
                        name = name,
                        pkgName = pkg,
                        type = kind.type,
                        engine = kind.engine,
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
     * Combines both Yugen-style internal Sandboxed APKs
     * (`filesDir/extensions/<sandboxSubdir>/<pkg>.apk`, plus the legacy
     * `extensions/mihon` dir for non-Mihon configs) and OS-installed extension
     * APKs from PackageManager. Only packages classifying as this instance's
     * [ApkExtensionConfig.kind] are claimed: a `tachiyomi.novelextension` APK
     * is Tsundoku/NOVEL and a `tachiyomi.animeextension` APK is Aniyomi/ANIME,
     * never force-typed MANGA/MIHON as before.
     */
    fun getInstalledExtensions(forceRescanSystem: Boolean = false): List<ExtensionItem> {
        val pm = context.packageManager
        val result = linkedMapOf<String, ExtensionItem>()

        // 1. Scan Yugen-style Sandboxed internal APKs first (own dir wins over legacy)
        listOfNotNull(sandboxDir, legacySandboxDir).forEach { dir ->
            dir.listFiles()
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
                    if (classifyPackage(pkgInfo) != config.kind) return@forEach
                    if (result.containsKey(pkgInfo.packageName)) return@forEach
                    val appInfo = pkgInfo.applicationInfo ?: return@forEach
                    val label = stripExtensionNamePrefix(
                        runCatching { appInfo.loadLabel(pm).toString() }.getOrDefault(pkgInfo.packageName)
                    )
                    val meta = appInfo.metaData
                    result[pkgInfo.packageName] = ExtensionItem(
                        id = "${config.idPrefix}${pkgInfo.packageName}",
                        name = label,
                        pkgName = pkgInfo.packageName,
                        type = config.type,
                        engine = config.engine,
                        language = extractLanguage(pkgInfo.packageName),
                        version = "v${pkgInfo.versionName ?: "1.0"}",
                        latestVersion = "v${pkgInfo.versionName ?: "1.0"}",
                        versionCode = PackageInfoCompat.getLongVersionCode(pkgInfo),
                        status = ExtensionStatus.INSTALLED,
                        installMode = ExtensionInstallMode.SANDBOXED,
                        localPath = file.absolutePath,
                        sourceClass = readSourceClass(meta),
                        isNsfw = readNsfw(meta)
                    )
                }
        }

        // 2. Scan system-installed packages via PackageManager (shared short-TTL
        // cache: three engine instances would otherwise each pay a full scan).
        systemPackages(context, forceRescanSystem).forEach { pkgInfo ->
            if (classifyPackage(pkgInfo) != config.kind) return@forEach
            val appInfo = pkgInfo.applicationInfo ?: return@forEach
            val pkg = pkgInfo.packageName
            if (result.containsKey(pkg)) return@forEach // Prefer sandboxed copy if both present
            val label = stripExtensionNamePrefix(
                runCatching { appInfo.loadLabel(pm).toString() }.getOrDefault(pkg)
            )
            val meta = appInfo.metaData
            result[pkg] = ExtensionItem(
                id = "${config.idPrefix}$pkg",
                name = label,
                pkgName = pkg,
                type = config.type,
                engine = config.engine,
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
     *
     * Download resilience: current keiyoushi `apkUrl`s are GitHub *release* assets
     * (`github.com/.../releases/download/...`), which have no raw/jsDelivr mirror, so a
     * device/ISP DNS failure for `github.com` (while `raw.githubusercontent.com` index
     * and jsDelivr icons still load) used to fail every install with a raw hostname
     * toast. Attempts now retry with backoff and fall back to DNS-over-HTTPS clients;
     * legacy repo-file APK URLs additionally try their real jsDelivr mirror. The
     * downloaded file is verified (size, ZIP/APK magic, parseable package, extension
     * metadata, expected package name) before it is activated or handed to Android.
     */
    suspend fun installExtension(item: ExtensionItem, sandboxMode: Boolean): Result<ExtensionItem> =
        withContext(Dispatchers.IO) {
            try {
                check(item.downloadUrl.isNotBlank()) {
                    throw ExtensionActionException(
                        "No download link is available for ${item.name}. Sync the repository, then tap Retry.",
                        retryable = true,
                    )
                }
                val safeName = item.pkgName.ifBlank { item.id }.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val result = if (sandboxMode) {
                    val staged = File(sandboxDir, "$safeName.apk.part")
                    val target = File(sandboxDir, "$safeName.apk")
                    try {
                        downloadApkResilient(item, staged)
                        val pkgInfo = validateExtensionApk(item, staged)
                        if (target.exists()) {
                            target.setWritable(true)
                            target.delete()
                        }
                        check(staged.renameTo(target)) {
                            throw ExtensionActionException(
                                "Couldn't finish installing ${item.name}. Tap Retry to try again.",
                                retryable = true,
                            )
                        }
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
                    } finally {
                        if (staged.exists()) staged.delete()
                    }
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                        !context.packageManager.canRequestPackageInstalls()
                    ) {
                        throw ExtensionActionException(
                            "Unknown app installs are off for AniSync Plus. Allow " +
                                "\"Install unknown apps\" for AniSync Plus, then tap Retry.",
                            retryable = true,
                        )
                    }
                    systemApkCacheDir.mkdirs()
                    val staged = File(systemApkCacheDir, "$safeName.apk.part")
                    val apkFile = File(systemApkCacheDir, "$safeName.apk")
                    try {
                        downloadApkResilient(item, staged)
                        validateExtensionApk(item, staged)
                        if (apkFile.exists()) apkFile.delete()
                        check(staged.renameTo(apkFile)) {
                            throw ExtensionActionException(
                                "Couldn't finish preparing ${item.name} for installation. Tap Retry.",
                                retryable = true,
                            )
                        }
                    } finally {
                        if (staged.exists()) staged.delete()
                    }
                    withContext(Dispatchers.Main) {
                        // Authority must match AndroidManifest (${applicationId}.fileprovider)
                        // and apkFile must live under a filepaths.xml root
                        // (external-cache-path apk/, or cache-path apk/ when external
                        // cache is unavailable) or getUriForFile throws.
                        val uri = FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            apkFile
                        )
                        val installIntent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, "application/vnd.android.package-archive")
                            addFlags(
                                Intent.FLAG_ACTIVITY_NEW_TASK or
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                            )
                        }
                        try {
                            context.startActivity(installIntent)
                        } catch (e: ActivityNotFoundException) {
                            throw ExtensionActionException(
                                "Android couldn't open the installer for ${item.name}. " +
                                    "Enable \"Install unknown apps\" for AniSync Plus, then tap Retry.",
                                retryable = true,
                                cause = e,
                            )
                        }
                    }
                    item
                }
                Result.success(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ExtensionActionException) {
                Result.failure(e)
            } catch (e: Exception) {
                Result.failure(
                    ExtensionActionException(
                        friendlyExtensionError(e, "install ${item.name}"),
                        retryable = isRetryableNetworkFailure(e),
                        cause = e,
                    )
                )
            }
        }

    /**
     * Downloads [ExtensionItem.downloadUrl] to [staged], retrying transient network
     * failures with backoff across system-DNS and DNS-over-HTTPS clients (and the
     * jsDelivr mirror when the URL is a GitHub repo file). Verifies the payload is
     * really an APK (not an HTML error page) before returning.
     */
    private suspend fun downloadApkResilient(item: ExtensionItem, staged: File) {
        val urls = (listOf(item.downloadUrl) + githubRepoFileMirrors(item.downloadUrl)).distinct()
        val clients = extensionFallbackClients(httpClient)
        // Interleave so a mirror is tried before the second DoH provider.
        val attempts = buildList {
            add(urls[0] to clients[0])
            clients.getOrNull(1)?.let { add(urls[0] to it) }
            urls.getOrNull(1)?.let { mirror -> add(mirror to clients[0]) }
            clients.getOrNull(2)?.let { add(urls[0] to it) }
            urls.getOrNull(1)?.let { mirror -> clients.getOrNull(1)?.let { add(mirror to it) } }
        }.distinct()

        var lastFailure: Throwable? = null
        for ((index, attempt) in attempts.withIndex()) {
            coroutineContext.ensureActive()
            val (url, client) = attempt
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", ExtensionMediaItem.DEFAULT_USER_AGENT)
                    .build()
                client.newCall(request).execute().use { response ->
                    when {
                        response.isSuccessful -> {
                            val contentType = response.header("Content-Type").orEmpty()
                            if (contentType.startsWith("text/html", ignoreCase = true)) {
                                throw ExtensionActionException(
                                    "The download server returned a web page instead of ${item.name}. " +
                                        "Sync the repository, then tap Retry.",
                                    retryable = true,
                                )
                            }
                            val expected = response.body.contentLength()
                            val written = staged.outputStream().use { out ->
                                response.body.byteStream().copyTo(out)
                            }
                            if (expected > 0 && written != expected) {
                                throw IOException("Truncated download ($written of $expected bytes)")
                            }
                            verifyApkFile(item, staged)
                            return
                        }
                        response.code == 404 || response.code == 410 -> {
                            // This URL is gone; a mirror (if any) may still have it.
                            lastFailure = ExtensionActionException(
                                "${item.name} was not found on the download server (HTTP ${response.code}). " +
                                    "Sync the repository to get the latest link, then tap Retry.",
                                retryable = true,
                            )
                        }
                        response.code == 429 || response.code >= 500 -> {
                            lastFailure = ExtensionActionException(
                                "The download server is busy (HTTP ${response.code}). " +
                                    "Wait a moment, then tap Retry.",
                                retryable = true,
                            )
                        }
                        else -> throw ExtensionActionException(
                            "Couldn't download ${item.name} (HTTP ${response.code}). " +
                                "Sync the repository, then tap Retry.",
                            retryable = true,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ExtensionActionException) {
                if (!e.retryable) throw e
                lastFailure = e
            } catch (e: Exception) {
                if (!isRetryableNetworkFailure(e)) throw e
                lastFailure = e
            }
            if (index < attempts.lastIndex) delay(700L * (index + 1))
        }
        val failure = lastFailure
        throw ExtensionActionException(
            if (failure is ExtensionActionException) {
                failure.message ?: friendlyExtensionError(failure, "download ${item.name}")
            } else {
                friendlyExtensionError(
                    failure ?: IOException("Download failed"),
                    "download ${item.name}",
                )
            },
            retryable = true,
            cause = failure,
        )
    }

    /** Size + ZIP-magic check; catches HTML error pages and truncated downloads early. */
    private fun verifyApkFile(item: ExtensionItem, file: File) {
        val head = ByteArray(4)
        val read = runCatching {
            file.inputStream().use { it.read(head) }
        }.getOrDefault(0)
        if (file.length() < MIN_APK_BYTES || read < 4 || !looksLikeApkBytes(head)) {
            file.delete()
            throw ExtensionActionException(
                "The downloaded file for ${item.name} isn't a valid extension package. " +
                    "Tap Retry to download it again.",
                retryable = true,
            )
        }
    }

    /** Full trust check shared by sandbox and system installs. */
    private fun validateExtensionApk(item: ExtensionItem, file: File): PackageInfo {
        verifyApkFile(item, file)
        @Suppress("DEPRECATION")
        val pkgInfo = context.packageManager.getPackageArchiveInfo(
            file.absolutePath,
            PackageManager.GET_META_DATA or PackageManager.GET_CONFIGURATIONS
        ) ?: throw ExtensionActionException(
            "The downloaded file for ${item.name} isn't a valid Android package. " +
                "Tap Retry to download it again.",
            retryable = true,
        )
        val kind = classifyPackage(pkgInfo)
        if (kind == null) {
            throw ExtensionActionException(
                "${item.name} isn't a valid ${config.displayName} extension package, so it wasn't installed.",
                retryable = false,
            )
        }
        val expectedKind = when (item.engine) {
            ExtensionEngine.MIHON -> ApkExtensionKind.MANGA
            ExtensionEngine.TSUNDOKU -> ApkExtensionKind.NOVEL
            ExtensionEngine.ANIYOMI -> ApkExtensionKind.ANIME
            else -> kind
        }
        if (kind != expectedKind) {
            throw ExtensionActionException(
                "${item.name} is a ${kind.engine.displayName} extension, not " +
                    "${expectedKind.engine.displayName}, so it wasn't installed here. " +
                    "Sync the repository, then tap Retry.",
                retryable = true,
            )
        }
        if (isTorrentPackage(pkgInfo.applicationInfo?.metaData)) {
            throw ExtensionActionException(
                "${item.name} is a torrent extension, which AniSync Plus can't play " +
                    "(no torrent client), so it wasn't installed.",
                retryable = false,
            )
        }
        if (item.pkgName.isNotBlank() && pkgInfo.packageName != item.pkgName) {
            throw ExtensionActionException(
                "The downloaded package doesn't match ${item.name}, so it wasn't installed. " +
                    "Sync the repository, then tap Retry.",
                retryable = true,
            )
        }
        // Signing-key check: when the store index published a signingKey for
        // this repo (remembered at fetch time), the APK's signing certificate
        // SHA-256 must match it. Skipped only when no key is known (repo added
        // before this check existed and not refreshed since, or legacy index
        // without a key) or the cert cannot be read on this Android version.
        val expectedKey = signingKeyFor(item.repoUrl)
        if (!expectedKey.isNullOrBlank()) {
            val actualKey = apkSigningCertSha256(file)
            if (actualKey != null &&
                !actualKey.equals(expectedKey.replace(":", "").replace(" ", ""), ignoreCase = true)
            ) {
                throw ExtensionActionException(
                    "${item.name} isn't signed with the repository's published signing key, " +
                        "so it wasn't installed.",
                    retryable = false,
                )
            }
        }
        return pkgInfo
    }

    private fun rememberSigningKey(repoUrl: String, signingKey: String) {
        runCatching {
            context.getSharedPreferences(SIGNING_KEYS_PREFS, Context.MODE_PRIVATE)
                .edit().putString(repoUrl, signingKey.trim()).apply()
        }
    }

    private fun signingKeyFor(repoUrl: String): String? {
        if (repoUrl.isBlank()) return null
        return runCatching {
            context.getSharedPreferences(SIGNING_KEYS_PREFS, Context.MODE_PRIVATE)
                .getString(repoUrl, null)
        }.getOrNull()
    }

    /** SHA-256 hex of the APK's first signing certificate, or null if unreadable. */
    private fun apkSigningCertSha256(file: File): String? = runCatching {
        val pm = context.packageManager
        val certBytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            @Suppress("DEPRECATION")
            val info = pm.getPackageArchiveInfo(
                file.absolutePath,
                PackageManager.GET_SIGNING_CERTIFICATES,
            )
            info?.signingInfo?.signingCertificateHistory?.firstOrNull()?.toByteArray()
        } else {
            @Suppress("DEPRECATION")
            val info = pm.getPackageArchiveInfo(
                file.absolutePath,
                PackageManager.GET_SIGNATURES,
            )
            @Suppress("DEPRECATION")
            info?.signatures?.firstOrNull()?.toByteArray()
        }
        certBytes?.let { bytes ->
            java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it) }
        }
    }.getOrNull()

    fun uninstallExtension(item: ExtensionItem): Boolean {
        val pkg = packageNameFor(item)
        loadedSources.remove(pkg)
        val fileName = "${pkg.replace(Regex("[^a-zA-Z0-9._-]"), "_")}.apk"
        val sandboxFile = File(sandboxDir, fileName)
        val legacyFile = legacySandboxDir?.let { File(it, fileName) }
        val existing = when {
            sandboxFile.exists() -> sandboxFile
            legacyFile?.exists() == true -> legacyFile
            else -> null
        }
        if (item.installMode == ExtensionInstallMode.SANDBOXED || existing != null) {
            val target = existing ?: sandboxFile
            target.setWritable(true)
            return target.delete()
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

    /** Package name for [item], tolerating any engine id prefix (`mh_`/`ts_`/`an_`). */
    internal fun packageNameFor(item: ExtensionItem): String =
        item.pkgName.ifBlank { item.id.substringAfter('_', item.id) }

    /**
     * Instantiates the extension's entry class (first listed class only —
     * multi-source APKs surface their first source, v1 parity) from a
     * sandboxed or system-installed APK. Returns the raw instance: a
     * `CatalogueSource`/`SourceFactory` for Mihon/Tsundoku, an
     * `AnimeCatalogueSource`/`AnimeSourceFactory` for Aniyomi.
     */
    internal fun instantiateExtension(item: ExtensionItem): Any {
        AniSyncInjektBridge.ensureInitialized(context, httpClient)
        val pkg = packageNameFor(item)
        val apkPath = resolveApkPath(item, pkg)

        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val pkgInfo = pm.getPackageArchiveInfo(
            apkPath,
            PackageManager.GET_META_DATA or PackageManager.GET_CONFIGURATIONS
        ) ?: error("Unable to read ${config.displayName} APK metadata at $apkPath")
        val appInfo: ApplicationInfo = pkgInfo.applicationInfo
            ?: error("Missing ApplicationInfo in $apkPath")
        appInfo.sourceDir = apkPath
        appInfo.publicSourceDir = apkPath

        val rawClasses = item.sourceClass.ifBlank { readSourceClass(appInfo.metaData) }
        check(rawClasses.isNotBlank()) {
            "Extension ${item.name} has no ${config.metadataNamespace}.class metadata"
        }

        val fullClassName = rawClasses.split(';', ':', ',')
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            ?.let { name ->
                when {
                    name.startsWith(".") -> "$pkg$name"
                    // Tsundoku loader fallback for its own package prefix.
                    name.startsWith("app.tsundoku.extension.") ->
                        "eu.kanade.tachiyomi.extension." + name.removePrefix("app.tsundoku.extension.")
                    else -> name
                }
            }
            ?: error("No valid source class in $rawClasses")

        val loader = ChildFirstPathClassLoader(apkPath, appInfo.nativeLibraryDir, context.classLoader)
        val cls = Class.forName(fullClassName, false, loader)
        return cls.getDeclaredConstructor().newInstance()
    }

    /** APK path [instantiateExtension] would load for [item]; used as a cache key. */
    internal fun apkPathFor(item: ExtensionItem): String =
        resolveApkPath(item, packageNameFor(item))

    /**
     * Instantiates the real [CatalogueSource] from either a private sandboxed APK or
     * a system-installed extension APK, ensuring Injekt dependencies are registered first.
     */
    fun loadSource(item: ExtensionItem): CatalogueSource {
        val pkg = packageNameFor(item)
        val apkPath = apkPathFor(item)
        loadedSources[pkg]?.takeIf { it.apkPath == apkPath }?.let { return it.primarySource }
        val instance = instantiateExtension(item)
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
            val httpSrc = source as? HttpSource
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
                val rawUrl = runCatching { manga.url }.getOrDefault("")
                if (rawUrl.isNotBlank()) {
                    mangaMemoCache["${item.id}|$rawUrl"] = manga
                }
                val thumb = normalizeUrl(
                    httpSrc?.baseUrl,
                    runCatching { manga.thumbnail_url }.getOrNull()
                )
                if (!thumb.isNullOrBlank()) manga.thumbnail_url = thumb
                ExtensionCatalogCard(
                    id = "${item.id}_${idx}_${rawUrl.hashCode()}",
                    url = rawUrl,
                    title = runCatching { manga.title }.getOrDefault(""),
                    subtitle = source.name,
                    coverUrl = thumb,
                    coverBaseUrl = httpSrc?.baseUrl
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
            val httpSrc = source as? HttpSource
            val smanga = buildSourceManga(item.id, mangaUrl, fallbackTitle, fallbackCover)
            val update = runCatching {
                source.getMangaUpdate(smanga, emptyList(), fetchDetails = true, fetchChapters = true)
            }.getOrNull()
            val details = update?.manga ?: runCatching {
                @Suppress("DEPRECATION")
                source.getMangaDetails(smanga)
            }.getOrDefault(smanga)
            val detailsUrl = runCatching { details.url }.getOrDefault("").ifBlank { mangaUrl }
            details.url = detailsUrl
            mangaMemoCache["${item.id}|$detailsUrl"] = details

            val rawChapters: List<SChapter> = update?.chapters ?: runCatching {
                @Suppress("DEPRECATION")
                source.getChapterList(smanga)
            }.getOrDefault(emptyList())

            val items = normalizeAndCacheChapters(item.id, rawChapters, details, source, httpSrc)

            val detailsThumb = normalizeUrl(
                httpSrc?.baseUrl,
                runCatching { details.thumbnail_url }.getOrNull()
            )?.takeUnless { it == detailsUrl || it == mangaUrl }
                ?: normalizeUrl(httpSrc?.baseUrl, runCatching { smanga.thumbnail_url }.getOrNull())
                ?: normalizeUrl(httpSrc?.baseUrl, fallbackCover)

            val statusLabel = when (details.status) {
                SManga.ONGOING -> "Publishing"
                SManga.COMPLETED -> "Completed"
                SManga.ON_HIATUS -> "Hiatus"
                SManga.CANCELLED -> "Cancelled"
                else -> if (config.type == ExtensionType.NOVEL) "Novel" else "Manga"
            }
            val resolvedTitle = runCatching { details.title }.getOrDefault("")
                .takeIf { it.isNotBlank() } ?: fallbackTitle
            ExtensionFallbackDetail(
                title = resolvedTitle,
                coverUrl = detailsThumb,
                coverBaseUrl = httpSrc?.baseUrl,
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
                val httpSrc = source as? HttpSource
                val smanga = buildSourceManga(item.id, mangaUrl, "", null)
                val update = runCatching {
                    source.getMangaUpdate(smanga, emptyList(), fetchDetails = false, fetchChapters = true)
                }.getOrNull()
                val rawChapters: List<SChapter> = update?.chapters ?: @Suppress("DEPRECATION") source.getChapterList(smanga)
                normalizeAndCacheChapters(item.id, rawChapters, smanga, source, httpSrc)
            }
        }

    private fun buildSourceManga(
        extensionId: String,
        mangaUrl: String,
        fallbackTitle: String,
        fallbackCover: String?
    ): SManga {
        val cached = mangaMemoCache["$extensionId|$mangaUrl"]
        val target = cached?.copy() ?: SManga.create()
        return target.apply {
            url = mangaUrl
            if (cached == null) {
                title = fallbackTitle
                thumbnail_url = fallbackCover
            } else if (runCatching { title }.getOrDefault("").isBlank() && fallbackTitle.isNotBlank()) {
                title = fallbackTitle
            }
            if (thumbnail_url.isNullOrBlank() && !fallbackCover.isNullOrBlank()) {
                thumbnail_url = fallbackCover
            }
        }
    }

    private fun normalizeAndCacheChapters(
        extensionId: String,
        rawChapters: List<SChapter>,
        smanga: SManga,
        source: CatalogueSource,
        httpSrc: HttpSource?
    ): List<ExtensionMediaItem> {
        val unique = rawChapters.distinctBy { it.url }
        if (httpSrc != null) {
            unique.forEach { runCatching { httpSrc.prepareNewChapter(it, smanga) } }
        }
        // Reverse Mihon's newest-first order once into chronological chapter order (Yugen/AnymeX parity).
        val ordered = unique.asReversed()
        return ordered.mapIndexed { idx, ch ->
            chapterMemoCache["$extensionId|${ch.url}"] = ch
            ch.toMediaItem(idx + 1, source.name)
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
                if (source.isNovelSource || config.kind == ApkExtensionKind.NOVEL) {
                    throw ExtensionActionException(
                        "${item.name} is a novel source; its chapters open in the novel reader, not as pages.",
                        retryable = false,
                    )
                }
                val httpSrc = source as? HttpSource
                val cachedChapter = chapterMemoCache["${item.id}|$chapterUrl"]
                val schapter = SChapter.create().apply {
                    url = chapterUrl
                    if (cachedChapter != null) {
                        copyFrom(cachedChapter)
                        memo = cachedChapter.memo
                    } else {
                        name = ""
                    }
                }
                @Suppress("DEPRECATION")
                val rawPages = source.getPageList(schapter)
                @Suppress("UNCHECKED_CAST")
                val pages = (rawPages as List<Page?>).filterNotNull()
                pages.mapIndexedNotNull { idx, page ->
                    val pageNumber = idx + 1
                    pageCache["${item.id}|$chapterUrl|$pageNumber"] = page
                    val resolvedImageUrl = normalizeUrl(
                        httpSrc?.baseUrl,
                        page.imageUrl?.takeIf { it.isNotBlank() }
                            ?: (if (httpSrc != null && page.url.isNotBlank()) {
                                runCatching { httpSrc.getImageUrl(page) }.getOrNull()
                            } else null)
                            ?: page.url.takeIf { it.isNotBlank() }
                    )?.takeIf { it.isNotBlank() }
                        ?: return@mapIndexedNotNull null
                    if (page.imageUrl.isNullOrBlank()) page.imageUrl = resolvedImageUrl
                    val hdrs = runCatching {
                        httpSrc?.getImageHeaders(
                            Page(index = page.index, url = page.url, imageUrl = resolvedImageUrl)
                        )
                    }.getOrNull()
                    ExtensionPage(
                        index = pageNumber,
                        imageUrl = resolvedImageUrl,
                        pageUrl = page.url,
                        extensionId = item.id,
                        referer = hdrs?.get("Referer").orEmpty(),
                        userAgent = hdrs?.get("User-Agent") ?: ExtensionMediaItem.DEFAULT_USER_AGENT
                    )
                }
            }
        }

    /**
     * Tsundoku novel chapter body as HTML for the novel reader.
     * Flow mirrors Tsundoku: `getPageList(chapter)` yields (typically) one
     * page, then `fetchPageText(page)` returns its text — HTML from some
     * sources, plain text from others. Inline `page.text` (set by sources
     * that embed the body in the page list) is honoured when fetch is
     * unsupported/empty. Plain text is normalised to HTML paragraphs.
     */
    suspend fun getChapterText(item: ExtensionItem, chapterUrl: String): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val source = loadSource(item)
                check(source.isNovelSource || config.kind == ApkExtensionKind.NOVEL) {
                    "${item.name} is not a novel source"
                }
                val cachedChapter = chapterMemoCache["${item.id}|$chapterUrl"]
                val schapter = SChapter.create().apply {
                    url = chapterUrl
                    if (cachedChapter != null) {
                        copyFrom(cachedChapter)
                        memo = cachedChapter.memo
                    } else {
                        name = ""
                    }
                }
                @Suppress("DEPRECATION")
                val pages = try {
                    source.getPageList(schapter)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emptyList()
                }
                val page = pages.firstOrNull() ?: Page(index = 0, url = chapterUrl)
                val fetched = try {
                    source.fetchPageText(page)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                val rawText = fetched?.takeIf { it.isNotBlank() }
                    ?: page.text?.takeIf { it.isNotBlank() }
                    ?: pages.firstNotNullOfOrNull { it.text?.takeIf { t -> t.isNotBlank() } }
                    ?: throw ExtensionActionException(
                        "${item.name} returned no text for this chapter. Tap Retry to try again.",
                        retryable = true,
                    )
                Result.success(normalizeNovelTextToHtml(rawText))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * Yugen-style page fetcher: routes through `HttpSource.getImage(page)` so `httpSource.client`
     * (cookies, Cloudflare, Referer, custom headers, and extension image unscramblers) all execute.
     */
    suspend fun loadPageBytes(item: ExtensionItem, extensionPage: ExtensionPage, chapterUrl: String = ""): ByteArray? =
        withContext(Dispatchers.IO) {
            runCatching {
                val source = loadSource(item)
                val httpSrc = source as? HttpSource ?: return@runCatching null
                val realPage = (if (chapterUrl.isNotBlank()) pageCache["${item.id}|$chapterUrl|${extensionPage.index}"] else null)
                    ?: Page(
                        index = (extensionPage.index - 1).coerceAtLeast(0),
                        url = extensionPage.pageUrl.ifBlank { extensionPage.imageUrl },
                        imageUrl = extensionPage.imageUrl
                    )
                val targetImageUrl = normalizeUrl(
                    httpSrc.baseUrl,
                    realPage.imageUrl?.takeIf { it.isNotBlank() }
                        ?: (if (realPage.url.isNotBlank()) runCatching { httpSrc.getImageUrl(realPage) }.getOrNull() else null)
                        ?: extensionPage.imageUrl
                )
                if (!targetImageUrl.isNullOrBlank()) {
                    realPage.imageUrl = targetImageUrl
                }
                httpSrc.getImage(realPage).use { resp ->
                    check(resp.isSuccessful) { "HTTP ${resp.code} loading page ${extensionPage.index}" }
                    resp.body.bytes()
                }
            }.getOrNull()
        }

    /**
     * Yugen-style cover/thumbnail fetcher: uses `httpSource.client` + `httpSource.headers` instead of
     * the bare host client so sources behind 403/Cloudflare serve cover artwork reliably.
     */
    suspend fun loadCoverBytes(item: ExtensionItem, coverUrl: String): ByteArray? =
        withContext(Dispatchers.IO) {
            runCatching {
                val source = loadSource(item)
                val httpSrc = source as? HttpSource ?: return@runCatching null
                val fullUrl = normalizeUrl(httpSrc.baseUrl, coverUrl) ?: return@runCatching null
                val req = Request.Builder()
                    .url(fullUrl)
                    .headers(httpSrc.headers)
                    .build()
                httpSrc.client.newCall(req).awaitSuccess().use { resp ->
                    resp.body.bytes()
                }
            }.getOrNull()
        }

    /**
     * Extracts the extension app icon directly from the sandboxed or system-installed APK via
     * [PackageManager] (matching Yugen's FaviconFetcher) so every Mihon extension card shows its real icon.
     */
    suspend fun loadExtensionIconBytes(item: ExtensionItem): ByteArray? =
        withContext(Dispatchers.IO) {
            runCatching {
                val pkg = packageNameFor(item)
                val pm = context.packageManager
                val drawable = run {
                    val apkPath = runCatching { resolveApkPath(item, pkg) }.getOrNull()
                    if (!apkPath.isNullOrBlank()) {
                        @Suppress("DEPRECATION")
                        val pkgInfo = pm.getPackageArchiveInfo(apkPath, PackageManager.GET_META_DATA)
                        val appInfo = pkgInfo?.applicationInfo
                        if (appInfo != null) {
                            appInfo.sourceDir = apkPath
                            appInfo.publicSourceDir = apkPath
                            runCatching { appInfo.loadIcon(pm) }.getOrNull()
                        } else null
                    } else null
                } ?: runCatching { pm.getApplicationIcon(pkg) }.getOrNull() ?: return@runCatching null

                val bmp = if (drawable is BitmapDrawable && drawable.bitmap != null) {
                    drawable.bitmap
                } else {
                    val w = drawable.intrinsicWidth.coerceAtLeast(128)
                    val h = drawable.intrinsicHeight.coerceAtLeast(128)
                    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { canvasBmp ->
                        val canvas = Canvas(canvasBmp)
                        drawable.setBounds(0, 0, canvas.width, canvas.height)
                        drawable.draw(canvas)
                    }
                }
                java.io.ByteArrayOutputStream().use { out ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 95, out)
                    out.toByteArray()
                }
            }.getOrNull()
        }

    /**
     * Reads [ConfigurableSource.setupPreferenceScreen] into Compose-friendly preference items
     * bound to `source_<id>` SharedPreferences.
     */
    suspend fun readPreferences(item: ExtensionItem): List<ExtensionPreferenceItem> {
        val source = runCatching { loadSource(item) }.getOrNull() as? ConfigurableSource
            ?: return emptyList()
        return readPreferencesFor(
            prefKey = source.preferenceKey(),
            prefs = source.getSourcePreferences(),
            setup = { screen -> source.setupPreferenceScreen(screen) },
        )
    }

    /**
     * Shared preference-screen rendering for Mihon/Tsundoku
     * ([ConfigurableSource]) and Aniyomi (`ConfigurableAnimeSource`, same
     * contract and `source_<id>` prefs).
     */
    @SuppressLint("RestrictedApi")
    internal suspend fun readPreferencesFor(
        prefKey: String,
        prefs: android.content.SharedPreferences,
        setup: (androidx.preference.PreferenceScreen) -> Unit,
    ): List<ExtensionPreferenceItem> =
        withContext(Dispatchers.Main.immediate) {
            runCatching {
                val mgr = PreferenceManager(context).apply { sharedPreferencesName = prefKey }
                val screen = mgr.createPreferenceScreen(context)
                setup(screen)
                val out = mutableListOf<ExtensionPreferenceItem>()

                fun collectGroup(group: PreferenceGroup) {
                    for (i in 0 until group.preferenceCount) {
                        val pref = group.getPreference(i)
                        val pKey = pref.key ?: "pref_${out.size}"
                        val pTitle = pref.title?.toString()?.takeIf { it.isNotBlank() } ?: pKey
                        val pSummary = pref.summary?.toString()
                        when (pref) {
                            is PreferenceCategory -> {
                                out += ExtensionPreferenceItem.Category(pKey, pTitle, pSummary)
                                collectGroup(pref)
                            }
                            is PreferenceGroup -> collectGroup(pref)
                            is TwoStatePreference -> {
                                val current = prefs.getBoolean(pKey, pref.isChecked)
                                out += ExtensionPreferenceItem.Toggle(pKey, pTitle, pSummary, current)
                            }
                            is ListPreference -> {
                                val entries = pref.entries?.map { it.toString() }.orEmpty()
                                val values = pref.entryValues?.map { it.toString() }.orEmpty()
                                val cur = prefs.getString(pKey, pref.value)
                                out += ExtensionPreferenceItem.SingleChoice(
                                    key = pKey,
                                    title = pTitle,
                                    summary = pSummary,
                                    entries = entries,
                                    entryValues = values,
                                    selectedValue = cur,
                                )
                            }
                            is MultiSelectListPreference -> {
                                val entries = pref.entries?.map { it.toString() }.orEmpty()
                                val values = pref.entryValues?.map { it.toString() }.orEmpty()
                                val cur = prefs.getStringSet(pKey, pref.values) ?: emptySet()
                                out += ExtensionPreferenceItem.MultiChoice(
                                    key = pKey,
                                    title = pTitle,
                                    summary = pSummary,
                                    entries = entries,
                                    entryValues = values,
                                    selectedValues = cur,
                                )
                            }
                            is EditTextPreference -> {
                                val cur = prefs.getString(pKey, pref.text).orEmpty()
                                out += ExtensionPreferenceItem.TextValue(pKey, pTitle, pSummary, cur)
                            }
                        }
                    }
                }
                collectGroup(screen)
                out
            }.getOrDefault(emptyList())
        }

    suspend fun updatePreference(item: ExtensionItem, prefKey: String, newValue: Any) {
        val source = runCatching { loadSource(item) }.getOrNull() as? ConfigurableSource ?: return
        updatePreferenceFor(
            prefKey = source.preferenceKey(),
            prefs = source.getSourcePreferences(),
            setup = { screen -> source.setupPreferenceScreen(screen) },
            key = prefKey,
            newValue = newValue,
        )
    }

    @SuppressLint("RestrictedApi")
    internal suspend fun updatePreferenceFor(
        prefKey: String,
        prefs: android.content.SharedPreferences,
        setup: (androidx.preference.PreferenceScreen) -> Unit,
        key: String,
        newValue: Any,
    ) =
        withContext(Dispatchers.Main.immediate) {
            runCatching {
                val editor = prefs.edit()
                when (newValue) {
                    is Boolean -> editor.putBoolean(key, newValue)
                    is String -> editor.putString(key, newValue)
                    is Set<*> -> editor.putStringSet(key, newValue.mapNotNull { it?.toString() }.toSet())
                }
                editor.apply()

                val mgr = PreferenceManager(context).apply { sharedPreferencesName = prefKey }
                val screen = mgr.createPreferenceScreen(context)
                setup(screen)
                screen.findPreference<androidx.preference.Preference>(key)
                    ?.callChangeListener(newValue)
            }
        }

    fun clearSourceCookiesAndPrefs(item: ExtensionItem, clearPrefs: Boolean = false) {
        clearCookiesForBaseUrl(getBaseUrl(item))
        if (clearPrefs) {
            val source = runCatching { loadSource(item) }.getOrNull() as? ConfigurableSource
            source?.getSourcePreferences()?.edit()?.clear()?.apply()
        }
    }

    /** Shared cookie clearing (Mihon/Tsundoku/Aniyomi all key cookies by source host). */
    internal fun clearCookiesForBaseUrl(baseUrl: String?) {
        if (!baseUrl.isNullOrBlank()) {
            runCatching {
                val httpUrl = okhttp3.HttpUrl.Builder()
                    .scheme("https")
                    .host(android.net.Uri.parse(baseUrl).host ?: return@runCatching)
                    .build()
                AniSyncInjektBridge.sharedCookieJar.remove(httpUrl)
                android.webkit.CookieManager.getInstance().flush()
            }
        }
    }

    private fun normalizeUrl(baseUrl: String?, raw: String?): String? =
        // Shared resolver: also handles path-relative thumbnails ("img/x.jpg"),
        // which the old prefix checks passed through to OkHttp to fail on.
        resolveExtensionUrl(baseUrl, raw)

    private fun resolveApkPath(item: ExtensionItem, pkg: String): String {
        val fileName = "${pkg.replace(Regex("[^a-zA-Z0-9._-]"), "_")}.apk"
        val sandboxFile = File(sandboxDir, fileName)
        if (sandboxFile.isFile) {
            if (sandboxFile.canWrite()) sandboxFile.setReadOnly()
            return sandboxFile.absolutePath
        }
        val legacyFile = legacySandboxDir?.let { File(it, fileName) }
        if (legacyFile?.isFile == true) {
            if (legacyFile.canWrite()) legacyFile.setReadOnly()
            return legacyFile.absolutePath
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

    /**
     * Classifies an APK by manifest feature/metadata namespace, falling back
     * to the ecosystem-unique package prefix. Null = not an extension package.
     * Order matters: novel APKs may declare the plain `tachiyomi.extension`
     * feature with `<ns>.novel == 1` (Tsundoku loader rule), so novel/anime
     * signals are checked before the manga default.
     */
    internal fun classifyPackage(pkgInfo: PackageInfo): ApkExtensionKind? {
        val meta = pkgInfo.applicationInfo?.metaData
        val features = pkgInfo.reqFeatures?.mapNotNull { it.name }?.toSet().orEmpty()
        val pkg = pkgInfo.packageName.orEmpty()
        fun hasMeta(key: String): Boolean = meta?.getString(key)?.isNotBlank() == true
        fun metaFlag(key: String): Boolean =
            meta != null && (meta.getInt(key, 0) != 0 || meta.getString(key) == "1" ||
                meta.getBoolean(key, false))
        return when {
            EXTENSION_FEATURE_ANIME in features ||
                hasMeta(METADATA_ANIME_CLASS) || hasMeta(METADATA_ANIME_FACTORY) ||
                pkg.contains(".animeextension.") -> ApkExtensionKind.ANIME
            EXTENSION_FEATURE_NOVEL in features ||
                hasMeta(METADATA_NOVEL_CLASS) || hasMeta(METADATA_NOVEL_FACTORY) ||
                metaFlag("$METADATA_NS.novel") || metaFlag("$METADATA_NOVEL_NS.novel") ||
                pkg.contains(".novelextension.") -> ApkExtensionKind.NOVEL
            EXTENSION_FEATURE in features ||
                hasMeta(METADATA_SOURCE_CLASS) || hasMeta(METADATA_SOURCE_FACTORY) ->
                ApkExtensionKind.MANGA
            else -> null
        }
    }

    private fun isTorrentPackage(meta: android.os.Bundle?): Boolean {
        meta ?: return false
        fun flag(key: String): Boolean =
            meta.getInt(key, 0) != 0 || meta.getString(key) == "1" || meta.getBoolean(key, false)
        return flag("tachiyomi.animeextension.torrent") || flag("aniyomix.torrent")
    }

    private fun readSourceClass(meta: android.os.Bundle?): String {
        meta ?: return ""
        // This instance's namespace first, then the other ecosystems' (a novel
        // APK using the plain extension namespace, etc.).
        val namespaces = listOf(
            config.metadataNamespace,
            METADATA_NS,
            METADATA_NOVEL_NS,
            METADATA_ANIME_NS,
        ).distinct()
        for (ns in namespaces) {
            meta.getString("$ns.class")?.takeIf { it.isNotBlank() }?.let { return it }
            meta.getString("$ns.factory")?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return ""
    }

    private fun readNsfw(meta: android.os.Bundle?): Boolean {
        meta ?: return false
        fun flag(key: String): Boolean =
            meta.getInt(key, 0) != 0 || meta.getString(key) == "1"
        if (flag(METADATA_NSFW) || flag("$METADATA_NOVEL_NS.nsfw") || flag("$METADATA_ANIME_NS.nsfw")) {
            return true
        }
        // New-style contentWarning meta: 0 safe / 1 mixed / 2 NSFW (only NSFW gates).
        for (key in listOf("tachiyomix.contentWarning", "aniyomix.contentWarning")) {
            if (meta.getInt(key, 0) >= 2) return true
            val text = meta.getString(key).orEmpty()
            if (text.contains("NSFW", ignoreCase = true)) return true
        }
        return false
    }

    private fun extractLanguage(pkgName: String): String {
        val parts = pkgName.split('.')
        val idx = parts.indexOfFirst {
            it == "extension" || it == "animeextension" || it == "novelextension"
        }
        return if (idx in 0 until parts.lastIndex - 1) parts[idx + 1].uppercase() else "MULTI"
    }

    companion object {
        private const val MIN_APK_BYTES = 4_096L
        private const val SIGNING_KEYS_PREFS = "extension_signing_keys"
        const val EXTENSION_FEATURE = "tachiyomi.extension"
        const val EXTENSION_FEATURE_NOVEL = "tachiyomi.novelextension"
        const val EXTENSION_FEATURE_ANIME = "tachiyomi.animeextension"
        const val METADATA_NS = "tachiyomi.extension"
        const val METADATA_NOVEL_NS = "tachiyomi.novelextension"
        const val METADATA_ANIME_NS = "tachiyomi.animeextension"
        const val METADATA_SOURCE_CLASS = "tachiyomi.extension.class"
        const val METADATA_SOURCE_FACTORY = "tachiyomi.extension.factory"
        const val METADATA_NOVEL_CLASS = "tachiyomi.novelextension.class"
        const val METADATA_NOVEL_FACTORY = "tachiyomi.novelextension.factory"
        const val METADATA_ANIME_CLASS = "tachiyomi.animeextension.class"
        const val METADATA_ANIME_FACTORY = "tachiyomi.animeextension.factory"
        const val METADATA_NSFW = "tachiyomi.extension.nsfw"

        // Shared system-package scan cache (Mihon/Tsundoku/Aniyomi instances
        // all scan PackageManager; 10s TTL keeps startup/merge cheap while
        // explicit rescans pass force=true).
        @Volatile
        private var systemPackagesCache: Pair<Long, List<PackageInfo>>? = null

        internal fun systemPackages(context: Context, force: Boolean): List<PackageInfo> {
            val now = System.currentTimeMillis()
            systemPackagesCache?.let { (at, packages) ->
                if (!force && now - at < 10_000L) return packages
            }
            val pm = context.packageManager
            val flags = PackageManager.GET_CONFIGURATIONS or PackageManager.GET_META_DATA
            val packages: List<PackageInfo> =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags.toLong()))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getInstalledPackages(flags)
                }
            systemPackagesCache = now to packages
            return packages
        }
    }
}

/** Classifies a repo-index entry by `isNovel` flag / ecosystem package prefix. */
internal fun classifyIndexEntry(pkg: String, isNovel: Boolean): ApkExtensionKind = when {
    pkg.contains(".animeextension.") -> ApkExtensionKind.ANIME
    isNovel || pkg.contains(".novelextension.") -> ApkExtensionKind.NOVEL
    else -> ApkExtensionKind.MANGA
}

internal fun stripExtensionNamePrefix(name: String): String = name
    .removePrefix("Tachiyomi: ")
    .removePrefix("Mihon: ")
    .removePrefix("Aniyomi: ")
    .removePrefix("Tsundoku: ")

/**
 * Normalises a Tsundoku chapter body for the novel reader: HTML (block or
 * inline-only) passes through untouched, JSON-wrapped / HTML-escaped bodies
 * are unwrapped first, and plain text becomes escaped `<p>` paragraphs,
 * blank-line separated, single newlines as `<br/>`.
 *
 * The previous version only recognised block-level tags and escaped
 * everything else, so escaped markup (`&lt;p&gt;…`) was escaped a second
 * time and inline-only HTML was shown as literal tags.
 */
internal fun normalizeNovelTextToHtml(raw: String): String {
    val text = unwrapNovelChapterContent(raw)
    if (text.isEmpty()) return text
    val hasHtml = Regex(
        "</?[a-zA-Z][a-zA-Z0-9-]*(\\s[^>]*)?/?>",
    ).containsMatchIn(text)
    if (hasHtml) return text
    fun escape(line: String): String = line
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
    return text
        .split(Regex("\\n\\s*\\n"))
        .map { paragraph -> paragraph.trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\n") { paragraph ->
            "<p>" + paragraph.lines().joinToString("<br/>") { escape(it.trim()) } + "</p>"
        }
}
