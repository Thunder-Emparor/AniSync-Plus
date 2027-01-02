package com.anisync.android.extension

import eu.kanade.tachiyomi.network.dohCloudflare
import eu.kanade.tachiyomi.network.dohGoogle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Shared network helpers for the extension engines.
 *
 * Two failure modes motivated this file:
 *  - CloudStream/Mihon/LNReader catalog entries routinely carry *relative* or
 *    protocol-relative poster URLs (and hotlink-protected absolute ones). Feeding those
 *    straight to OkHttp throws / 403s, so every poster rendered as a placeholder even
 *    though titles loaded fine.
 *  - Mihon (keiyoushi) APKs are GitHub *release* assets
 *    (`github.com/<owner>/<repo>/releases/download/<tag>/<file>.apk`), while the repo
 *    index lives on `raw.githubusercontent.com` and icons on `cdn.jsdelivr.net`. A
 *    device/ISP DNS failure for `github.com` alone therefore breaks installs while the
 *    catalogue and icons still load. Release assets have no jsDelivr/raw mirror, so the
 *    resilience lever is retry + DNS-over-HTTPS fallback, not a mirror host.
 */

/** A user-actionable extension failure. [message] is safe to show as-is (no raw exception text). */
class ExtensionActionException(
    message: String,
    val retryable: Boolean = false,
    cause: Throwable? = null,
) : IOException(message, cause)

/**
 * Absolutizes [raw] against [baseUrl] (the source/site base URL).
 * Handles protocol-relative (`//cdn/...`), root-relative (`/img/...`), path-relative
 * (`img/...`, `../img/...`) and already-absolute URLs. Returns null for blank/`"null"`
 * values and for non-http(s) schemes other than `data:` image URIs.
 */
fun resolveExtensionUrl(baseUrl: String?, raw: String?): String? {
    // Scraped poster URLs often arrive HTML-escaped and/or with literal spaces.
    val clean = raw?.trim()
        ?.replace("&amp;", "&")
        ?.replace(" ", "%20")
        ?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        ?: return null
    if (clean.startsWith("data:image/", ignoreCase = true)) return clean
    if (clean.startsWith("//")) return "https:$clean"
    clean.toHttpUrlOrNull()?.let { return it.toString() }
    val base = baseUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { b ->
        (if (b.startsWith("//")) "https:$b" else b).toHttpUrlOrNull()
    } ?: return null
    // HttpUrl.resolve needs a trailing slash to treat the base as a directory;
    // source base URLs (mainUrl/baseUrl/site) are origins or directory-like roots.
    val dirBase = if (base.encodedPath.endsWith("/")) base
    else base.newBuilder().addPathSegment("").build()
    return dirBase.resolve(clean)?.toString()
}

/** True when [url] can be handed to OkHttp as-is. */
fun isAbsoluteHttpUrl(url: String?): Boolean =
    url?.trim()?.toHttpUrlOrNull() != null

/**
 * Candidate URLs to try for an image, best first. The app targets SDK 37 with cleartext
 * blocked by default, so an `http://` poster fails outright on device; most poster CDNs
 * serve the same path over HTTPS, so try the upgrade first and keep the original as a
 * last resort (it can still work where a network-security config permits it).
 */
fun extensionImageUrlCandidates(url: String): List<String> {
    val clean = url.trim()
    if (!clean.startsWith("http://", ignoreCase = true)) return listOf(clean)
    return listOf("https://" + clean.substring("http://".length), clean)
}

/** Cheap sniff so an HTML error/anti-bot page served with HTTP 200 is not cached as a poster. */
fun looksLikeImageBytes(bytes: ByteArray, contentType: String?): Boolean {
    if (bytes.isEmpty()) return false
    val type = contentType?.substringBefore(';')?.trim()?.lowercase()
    if (type != null && type.startsWith("image/")) return true
    if (type != null && (type.startsWith("text/html") || type.startsWith("application/xhtml"))) {
        return false
    }
    fun startsWith(vararg magic: Int): Boolean =
        bytes.size >= magic.size && magic.indices.all { (bytes[it].toInt() and 0xFF) == magic[it] }
    return when {
        startsWith(0xFF, 0xD8, 0xFF) -> true // JPEG
        startsWith(0x89, 0x50, 0x4E, 0x47) -> true // PNG
        startsWith(0x47, 0x49, 0x46, 0x38) -> true // GIF8
        startsWith(0x42, 0x4D) -> true // BMP
        bytes.size >= 12 &&
            bytes.copyOfRange(0, 4).contentEquals("RIFF".toByteArray()) &&
            bytes.copyOfRange(8, 12).contentEquals("WEBP".toByteArray()) -> true
        bytes.size >= 12 &&
            bytes.copyOfRange(4, 8).contentEquals("ftyp".toByteArray()) -> true // AVIF/HEIF family
        else -> {
            // SVG is text; accept only an actual svg/xml prolog, not an HTML page.
            val head = bytes.copyOfRange(0, minOf(bytes.size, 512))
                .toString(Charsets.UTF_8).trimStart().lowercase()
            head.startsWith("<svg") || (head.startsWith("<?xml") && head.contains("<svg"))
        }
    }
}

/** ZIP local-file magic every APK starts with. */
fun looksLikeApkBytes(head: ByteArray): Boolean =
    head.size >= 4 &&
        head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() &&
        head[2] == 3.toByte() && head[3] == 4.toByte()

/**
 * Normalises the canonical NovelSourcery/Tsundoku add-repo form
 * `github.com/<owner>/<repo>/raw/<branch>/<path>` to the equivalent
 * `raw.githubusercontent.com/<owner>/<repo>/<branch>/<path>` so index
 * candidate building (index.pb -> index.json sibling, etc.) works on a plain
 * file URL instead of treating the whole thing as a base directory.
 * Non-matching URLs are returned trimmed but otherwise unchanged.
 */
fun normalizeGithubRawRepoUrl(url: String): String {
    val clean = url.trim()
    val parsed = clean.toHttpUrlOrNull() ?: return clean
    if (!parsed.host.equals("github.com", ignoreCase = true)) return clean
    val segments = parsed.pathSegments.filter { it.isNotEmpty() }
    // /<owner>/<repo>/raw/<branch>/<path...> (branch may be refs/heads/<branch>)
    if (segments.size < 5 || segments[2] != "raw") return clean
    return "https://raw.githubusercontent.com/${segments[0]}/${segments[1]}/" +
        stripRefsHeads(segments.drop(3)).joinToString("/")
}

/** Drops a leading literal `refs/heads/` pair so the next segment is the branch name. */
private fun stripRefsHeads(segments: List<String>): List<String> =
    if (segments.size >= 3 && segments[0] == "refs" && segments[1] == "heads") {
        segments.drop(2)
    } else {
        segments
    }

/**
 * Mirror candidates for a *repository file* URL, or empty when no real mirror exists.
 *
 * Verified patterns only:
 *  - `raw.githubusercontent.com/<o>/<r>/<branch>/<path>` is the same file jsDelivr serves
 *    at `cdn.jsdelivr.net/gh/<o>/<r>@<branch>/<path>` (this is exactly how keiyoushi
 *    index.json already points its `iconUrl`s at jsDelivr).
 *  - `github.com/<o>/<r>/raw/<branch>/<path>` is the same file as
 *    `raw.githubusercontent.com/<o>/<r>/<branch>/<path>`.
 *
 * GitHub *release* assets (`github.com/.../releases/download/...`, which is what current
 * keiyoushi `apkUrl`s are) are NOT repo files: neither raw nor jsDelivr can serve them,
 * so this deliberately returns nothing for them instead of inventing a broken mirror.
 */
fun githubRepoFileMirrors(url: String): List<String> {
    val parsed = url.trim().toHttpUrlOrNull() ?: return emptyList()
    val segments = parsed.pathSegments.filter { it.isNotEmpty() }
    return when (parsed.host.lowercase()) {
        "raw.githubusercontent.com" -> {
            // /<owner>/<repo>/[<refs/heads/>]<branch>/<path...>
            val rest = stripRefsHeads(segments.drop(2))
            if (segments.size < 4 || rest.size < 2) emptyList()
            else listOf(
                "https://cdn.jsdelivr.net/gh/${segments[0]}/${segments[1]}@${rest[0]}/" +
                    rest.drop(1).joinToString("/")
            )
        }
        "github.com" -> {
            // /<owner>/<repo>/raw/[<refs/heads/>]<branch>/<path...>
            val rest = stripRefsHeads(segments.drop(3))
            if (segments.size < 5 || segments[2] != "raw" || rest.size < 2) emptyList()
            else listOf(
                "https://raw.githubusercontent.com/${segments[0]}/${segments[1]}/" +
                    rest.joinToString("/"),
                "https://cdn.jsdelivr.net/gh/${segments[0]}/${segments[1]}@${rest[0]}/" +
                    rest.drop(1).joinToString("/"),
            )
        }
        else -> emptyList()
    }
}

/**
 * Clients to try, in order, for extension downloads: the shared client (system DNS)
 * first, then DNS-over-HTTPS variants built from the already-bundled
 * `okhttp-dnsoverhttps` dependency (the same [dohCloudflare]/[dohGoogle] helpers Mihon
 * extensions themselves use). DoH is only a fallback after a DNS/connect failure, so
 * normal installs keep using the device resolver (and any Private DNS the user set).
 */
fun extensionFallbackClients(base: OkHttpClient): List<OkHttpClient> = listOf(
    base,
    runCatching { base.newBuilder().dohCloudflare().build() }.getOrDefault(base),
    runCatching { base.newBuilder().dohGoogle().build() }.getOrDefault(base),
).distinct()

/** True for failures another attempt (different DNS / mirror / backoff) can plausibly fix. */
fun isRetryableNetworkFailure(t: Throwable): Boolean = when (t) {
    is ExtensionActionException -> t.retryable
    is UnknownHostException, is SocketTimeoutException, is ConnectException,
    is SSLException -> true
    is IOException -> true
    else -> false
}

/**
 * Maps a failure to a short, actionable message. Never leaks raw exception text such as
 * `Unable to resolve host "github.com": No address associated with hostname`.
 *
 * @param action what was being attempted, e.g. `download 1Manga.co`.
 */
fun friendlyExtensionError(t: Throwable, action: String): String = when {
    t is ExtensionActionException -> t.message ?: "Couldn't $action. Tap Retry to try again."
    t is UnknownHostException ->
        "Couldn't $action: your network couldn't look up the download server (DNS). " +
            "Check your connection or Private DNS setting, then tap Retry."
    t is SocketTimeoutException ->
        "Couldn't $action: the connection timed out. Check your connection, then tap Retry."
    t is ConnectException ->
        "Couldn't $action: couldn't connect to the download server. " +
            "Check your connection, then tap Retry."
    t is SSLException ->
        "Couldn't $action: secure connection failed. Check your network/date & time, then tap Retry."
    t is IOException ->
        "Couldn't $action due to a network problem. Check your connection, then tap Retry."
    // Extension code linked against a class/method this build does not provide
    // (e.g. R8 removed a host class). Raw linkage text names internal classes
    // and retrying cannot help; point at updating instead.
    t is LinkageError ->
        "Couldn't $action: this extension is not compatible with this app build. " +
            "Update AniSync Plus (or reinstall the extension), then try again."
    else -> "Couldn't $action. Tap Retry to try again."
}

/**
 * Attempt plan shared by resilient extension downloads/fetches: original URL on
 * system DNS, then Cloudflare DoH, then the jsDelivr mirror on system DNS, then
 * Google DoH, then mirror over both DoH providers. Interleaving means a DNS
 * failure for one host (e.g. `raw.githubusercontent.com`, where CloudStream
 * `.cs3` files live) is survived by both a different resolver and a different
 * host, instead of failing the install on the first lookup.
 */
private fun resilientAttempts(
    baseClient: OkHttpClient,
    urls: List<String>,
): List<Pair<String, OkHttpClient>> {
    val clients = extensionFallbackClients(baseClient)
    val primary = urls.first()
    val mirror = urls.getOrNull(1)
    return buildList {
        add(primary to clients[0])
        clients.getOrNull(1)?.let { add(primary to it) }
        mirror?.let { add(it to clients[0]) }
        clients.getOrNull(2)?.let { add(primary to it) }
        mirror?.let { m -> clients.getOrNull(1)?.let { add(m to it) } }
        mirror?.let { m -> clients.getOrNull(2)?.let { add(m to it) } }
        // Further candidate URLs (e.g. LNReader index filename variants).
        urls.drop(2).forEach { add(it to clients[0]) }
    }.distinct()
}

private fun resilientFailure(lastFailure: Throwable?, action: String): ExtensionActionException {
    val failure = lastFailure
    return ExtensionActionException(
        if (failure is ExtensionActionException) {
            failure.message ?: friendlyExtensionError(failure, action)
        } else {
            friendlyExtensionError(failure ?: IOException("Download failed"), action)
        },
        retryable = true,
        cause = failure,
    )
}

/**
 * Downloads [url] to the caller-owned [staged] file with the same resilience
 * Mihon APK installs have: retries with backoff across system DNS ->
 * Cloudflare DoH -> Google DoH and the jsDelivr mirror for GitHub repo files.
 * HTML error pages and truncated bodies are rejected; [verify] runs on the
 * staged file before returning (throw [ExtensionActionException] retryable to
 * make the loop try the next attempt, e.g. a stale mirror failing a hash
 * check). The caller renames [staged] into place only after this returns, so
 * a failed update never destroys the installed copy.
 */
suspend fun downloadExtensionFileResilient(
    baseClient: OkHttpClient,
    url: String,
    displayName: String,
    staged: File,
    verify: (File) -> Unit = {},
) {
    if (url.isBlank()) {
        throw ExtensionActionException(
            "No download link for $displayName. Sync the repository, then tap Retry.",
            retryable = true,
        )
    }
    val urls = (listOf(url) + githubRepoFileMirrors(url)).distinct()
    val attempts = resilientAttempts(baseClient, urls)
    var lastFailure: Throwable? = null
    for ((index, attempt) in attempts.withIndex()) {
        currentCoroutineContext().ensureActive()
        val (attemptUrl, client) = attempt
        try {
            val request = Request.Builder()
                .url(attemptUrl)
                .header("User-Agent", ExtensionMediaItem.DEFAULT_USER_AGENT)
                .build()
            client.newCall(request).execute().use { response ->
                when {
                    response.isSuccessful -> {
                        val contentType = response.header("Content-Type").orEmpty()
                        if (contentType.startsWith("text/html", ignoreCase = true)) {
                            throw ExtensionActionException(
                                "The download server returned a web page instead of $displayName. " +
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
                        verify(staged)
                        return
                    }
                    response.code == 404 || response.code == 410 -> {
                        lastFailure = ExtensionActionException(
                            "$displayName was not found on the download server (HTTP ${response.code}). " +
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
                        "Couldn't download $displayName (HTTP ${response.code}). " +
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
    throw resilientFailure(lastFailure, "download $displayName")
}

/**
 * Fetches text (repo/index JSON) with the same DNS/mirror resilience as
 * [downloadExtensionFileResilient]. [urls] are candidate locations in
 * preference order; each is expanded with its GitHub mirror. A response only
 * counts when [accept] approves the body (e.g. JSON object/array), so an HTML
 * error page or wrong filename falls through to the next attempt.
 * Returns the URL that actually served the body alongside it.
 */
suspend fun fetchExtensionTextResilient(
    baseClient: OkHttpClient,
    urls: List<String>,
    displayName: String,
    accept: (String) -> Boolean,
): Pair<String, String> {
    val expanded = urls.flatMap { listOf(it) + githubRepoFileMirrors(it) }.distinct()
    require(expanded.isNotEmpty()) { "No URL to fetch for $displayName" }
    val attempts = resilientAttempts(baseClient, expanded)
    var lastFailure: Throwable? = null
    for ((index, attempt) in attempts.withIndex()) {
        currentCoroutineContext().ensureActive()
        val (attemptUrl, client) = attempt
        try {
            val request = Request.Builder()
                .url(attemptUrl)
                .header("User-Agent", ExtensionMediaItem.DEFAULT_USER_AGENT)
                .build()
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body.string()
                    if (accept(body)) return attemptUrl to body
                    lastFailure = ExtensionActionException(
                        "Unexpected response from the $displayName server. Tap Retry to try again.",
                        retryable = true,
                    )
                } else {
                    lastFailure = ExtensionActionException(
                        "Couldn't fetch $displayName (HTTP ${response.code}). Tap Retry to try again.",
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
        if (index < attempts.lastIndex) delay(500L * (index + 1))
    }
    throw resilientFailure(lastFailure, "fetch $displayName")
}
