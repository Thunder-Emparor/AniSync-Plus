package com.anisync.android.extension

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dispatcher
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.PushbackInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Pure URI-rewriting engine for HLS playlists used by [AnimeStreamProxy] so segments,
 * keys, init segments, and alternate audio/subtitle renditions all route through the proxy.
 * Ported from Yugen.
 */
object HlsRewriter {

    fun rewrite(body: String, playlistUrl: String, resolveUri: (String) -> String): String {
        val stripped = playlistUrl.substringBefore("?")
        val baseDir = stripped.let { s ->
            val idx = s.lastIndexOf('/')
            if (idx >= 0) s.substring(0, idx + 1) else "$s/"
        }
        val schemeHost = playlistUrl.let { u ->
            val s = u.indexOf("://")
            if (s < 0) return@let ""
            val slash = u.indexOf('/', s + 3)
            if (slash < 0) u else u.substring(0, slash)
        }

        fun toAbsolute(uri: String): String = when {
            uri.startsWith("http://") || uri.startsWith("https://") -> uri
            uri.startsWith("//") -> "https:$uri"
            uri.startsWith("/") -> "$schemeHost$uri"
            else -> "$baseDir$uri"
        }

        val uriTagPrefix = Regex("""^#EXT-X-(KEY|MEDIA|MAP|I-FRAME-STREAM-INF|SESSION-KEY):""")
        val uriAttr = Regex("""URI="([^"]+)"""")

        return body.lines().joinToString("\n") { line ->
            when {
                line.isBlank() -> line
                uriTagPrefix.containsMatchIn(line) -> uriAttr.replace(line) { m ->
                    """URI="${resolveUri(toAbsolute(m.groupValues[1]))}""""
                }
                line.startsWith("#") -> line
                else -> resolveUri(toAbsolute(line.trim()))
            }
        }
    }
}

enum class StreamKind { HLS, DASH, PROGRESSIVE, ERROR }

class StreamProbe(
    val kind: StreamKind,
    val separateAudio: Boolean = false,
    val note: String? = null,
    val detail: String? = null,
)

/**
 * Probes stream URLs (first 4 KB) before ExoPlayer guesses container/manifest format on extension-less
 * CloudStream links, detecting `#EXTM3U`, `<MPD`, HTML challenge/expired pages, and media magic bytes.
 * Ported from Yugen's `AnimeStreamProbe`.
 */
object AnimeStreamProbe {

    private const val PEEK_SIZE = 4096

    private val separateAudioMedia =
        Regex("""#EXT-X-MEDIA:[^\r\n]*TYPE=AUDIO[^\r\n]*URI="[^"]+"""", RegexOption.IGNORE_CASE)
    private val variantWithAudio =
        Regex("""#EXT-X-STREAM-INF:[^\r\n]*AUDIO="[^"]+"""", RegexOption.IGNORE_CASE)

    private class Peek(val code: Int, val contentType: String, val head: ByteArray)

    suspend fun probeUrl(
        client: OkHttpClient,
        url: String,
        headers: Headers?,
        hintKind: StreamMediaKind = StreamMediaKind.AUTO,
    ): StreamProbe = withContext(Dispatchers.IO) {
        val path = url.substringBefore('?').lowercase()
        val byHintOrExt = when {
            hintKind == StreamMediaKind.HLS || path.endsWith(".m3u8") || path.endsWith(".m3u") -> StreamKind.HLS
            hintKind == StreamMediaKind.DASH || path.endsWith(".mpd") -> StreamKind.DASH
            else -> StreamKind.PROGRESSIVE
        }
        if (url.startsWith("file://") || url.startsWith("/")) {
            return@withContext StreamProbe(byHintOrExt)
        }
        try {
            var peek = peek(client, url, headers, withRange = true)
            if (peek.code == 416 || peek.code == 400 || peek.code == 501) {
                peek = peek(client, url, headers, withRange = false)
            }
            if (peek.code == 404 || peek.code == 410) {
                return@withContext StreamProbe(
                    StreamKind.ERROR,
                    note = "The host answered HTTP ${peek.code} for this stream (link expired or removed).",
                )
            }
            if (peek.code !in 200..299) {
                return@withContext StreamProbe(byHintOrExt, detail = describe(peek))
            }
            classify(client, url, headers, peek, byHintOrExt)
        } catch (_: Exception) {
            StreamProbe(byHintOrExt)
        }
    }

    private fun peek(client: OkHttpClient, url: String, headers: Headers?, withRange: Boolean): Peek {
        val request = Request.Builder().url(url).apply {
            if (headers != null) headers(headers)
            if (withRange) header("Range", "bytes=0-${PEEK_SIZE - 1}")
        }.build()
        return client.newCall(request).execute().use { resp ->
            val buf = ByteArray(PEEK_SIZE)
            var n = 0
            if (resp.code in 200..299) {
                val input = resp.body.byteStream()
                while (n < buf.size) {
                    val r = input.read(buf, n, buf.size - n)
                    if (r < 0) break
                    n += r
                }
            }
            Peek(resp.code, resp.header("Content-Type").orEmpty().lowercase(), buf.copyOf(n))
        }
    }

    private fun classify(
        client: OkHttpClient,
        url: String,
        headers: Headers?,
        peek: Peek,
        fallbackKind: StreamKind,
    ): StreamProbe {
        val bytes = peek.head
        val ctype = peek.contentType
        val detail = describe(peek)
        if (bytes.isEmpty()) return StreamProbe(fallbackKind, detail = detail)

        var start = 0
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            start = 3
        }
        while (start < bytes.size && bytes[start].toInt().let { it == 0x20 || it == 0x09 || it == 0x0A || it == 0x0D }) {
            start++
        }
        val text = String(bytes, start, minOf(bytes.size - start, 1024), Charsets.ISO_8859_1)

        return when {
            text.startsWith("#EXTM3U") -> hls(client, url, headers, detail)
            text.contains("<MPD", ignoreCase = true) || ctype.contains("dash+xml") ->
                StreamProbe(StreamKind.DASH, detail = detail)
            ctype.contains("mpegurl") && looksLikeText(bytes, start) ->
                hls(client, url, headers, detail)
            text.startsWith("<!doctype", ignoreCase = true) || text.contains("<html", ignoreCase = true) ->
                StreamProbe(
                    StreamKind.ERROR,
                    note = "This link returned a web page instead of video (expired link or host protection).",
                    detail = detail,
                )
            looksLikeMedia(bytes) -> StreamProbe(StreamKind.PROGRESSIVE, detail = detail)
            looksLikeText(bytes, start) ->
                StreamProbe(
                    StreamKind.ERROR,
                    note = "Server returned text instead of video: \"${text.take(120).replace(Regex("\\s+"), " ").trim()}\"",
                    detail = detail,
                )
            else -> StreamProbe(fallbackKind, detail = detail)
        }
    }

    private fun hls(client: OkHttpClient, url: String, headers: Headers?, detail: String): StreamProbe {
        val text = runCatching {
            val req = Request.Builder().url(url).apply { if (headers != null) headers(headers) }.build()
            client.newCall(req).execute().use { it.body.string() }
        }.getOrDefault("")
        val separate = text.contains("#EXT-X-STREAM-INF") &&
            separateAudioMedia.containsMatchIn(text) && variantWithAudio.containsMatchIn(text)
        return StreamProbe(StreamKind.HLS, separateAudio = separate, detail = detail)
    }

    private fun looksLikeMedia(b: ByteArray): Boolean {
        fun at(i: Int, s: String) = b.size >= i + s.length && s.indices.all { b[i + it].toInt() == s[it].code }
        fun u(i: Int) = if (i < b.size) b[i].toInt() and 0xFF else -1
        return when {
            b.size >= 8 && (at(4, "ftyp") || at(4, "moov") || at(4, "mdat") || at(4, "styp") || at(4, "moof") ||
                at(4, "free") || at(4, "wide") || at(4, "sidx")) -> true
            u(0) == 0x1A && u(1) == 0x45 && u(2) == 0xDF && u(3) == 0xA3 -> true
            at(0, "FLV") || at(0, "OggS") || at(0, "ID3") || at(0, "RIFF") || at(0, "fLaC") || at(0, "#!AMR") -> true
            u(0) == 0x00 && u(1) == 0x00 && u(2) == 0x01 && u(3) == 0xBA -> true
            u(0) == 0x47 && (b.size <= 188 || u(188) == 0x47) -> true
            u(0) == 0xFF && (u(1) and 0xE0) == 0xE0 -> true
            else -> false
        }
    }

    private fun looksLikeText(b: ByteArray, from: Int): Boolean {
        val len = b.size - from
        if (len <= 0) return false
        var printable = 0
        for (i in from until b.size) {
            val c = b[i].toInt() and 0xFF
            if (c == 9 || c == 10 || c == 13 || c in 32..126) printable++
        }
        return printable * 100 / len >= 95
    }

    private fun describe(p: Peek): String {
        val hex = p.head.take(8).joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
        return "HTTP ${p.code}, ${p.contentType.ifEmpty { "no content-type" }}, bytes: ${hex.ifEmpty { "(empty)" }}"
    }
}

/**
 * Header-aware loopback HTTP/1.1 proxy ported from Yugen's `AnimeStreamProxy`:
 * re-issues stream requests with full CloudStream headers (`Referer`, `Origin`, `Cookie`, `User-Agent`)
 * and rewrites HLS manifests recursively so segments/keys/alternate audio use the same session.
 */
object AnimeStreamProxy {

    private class Session(val client: OkHttpClient, val url: String, val headers: Map<String, String>)

    private const val MAX_SESSIONS = 256
    private const val MAX_PLAYLISTS = 128

    private val sessions: MutableMap<String, Session> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Session>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Session>?): Boolean =
                size > MAX_SESSIONS
        }
    )

    private val playlistCache: MutableMap<String, String> = Collections.synchronizedMap(
        object : LinkedHashMap<String, String>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
                size > MAX_PLAYLISTS
        }
    )

    private val streamClients = ConcurrentHashMap<Int, OkHttpClient>()
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "anime-stream-proxy").apply { isDaemon = true } }

    @Volatile
    private var server: ServerSocket? = null

    private fun streamClient(base: OkHttpClient): OkHttpClient =
        streamClients.getOrPut(System.identityHashCode(base)) {
            base.newBuilder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .callTimeout(0, TimeUnit.MILLISECONDS)
                .dispatcher(Dispatcher().apply { maxRequests = 64; maxRequestsPerHost = 16 })
                .build()
        }

    @Synchronized
    private fun ensureStarted(): ServerSocket {
        server?.takeIf { !it.isClosed }?.let { return it }
        val socket = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
        server = socket
        pool.execute {
            while (!socket.isClosed) {
                val client = try {
                    socket.accept()
                } catch (_: IOException) {
                    break
                }
                pool.execute { handle(client) }
            }
        }
        return socket
    }

    fun proxyUrl(client: OkHttpClient, url: String, headers: Map<String, String>): String {
        val port = ensureStarted().localPort
        val token = UUID.randomUUID().toString().replace("-", "")
        sessions[token] = Session(client, url, headers)
        val suffix = if (url.substringBefore('?').endsWith(".m3u8", true)) ".m3u8" else ""
        return "http://127.0.0.1:$port/s/$token$suffix"
    }

    private fun handle(socket: Socket) {
        socket.use { s ->
            try {
                s.soTimeout = 30_000
                val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.ISO_8859_1))
                val requestLine = reader.readLine() ?: return
                val parts = requestLine.split(' ')
                if (parts.size < 2) return
                val method = parts[0].uppercase()
                val path = parts[1]
                val requestHeaders = HashMap<String, String>()
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    val i = line.indexOf(':')
                    if (i > 0) requestHeaders[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
                }
                val out = s.getOutputStream().buffered(64 * 1024)
                if (method != "GET" && method != "HEAD") {
                    writeSimple(out, 405, "Method Not Allowed", "method not allowed")
                } else {
                    serve(out, method == "HEAD", path, requestHeaders)
                }
                out.flush()
            } catch (_: IOException) {
            } catch (_: Exception) {
            }
        }
    }

    private fun serve(out: OutputStream, headOnly: Boolean, path: String, request: Map<String, String>) {
        val token = path.removePrefix("/s/").substringBefore("?").substringBefore(".")
        val ps = sessions[token] ?: return writeSimple(out, 404, "Not Found", "unknown token")

        val urlPath = ps.url.substringBefore("?")
        val looksHls = urlPath.endsWith(".m3u8", true) || urlPath.endsWith(".m3u", true)
        if (looksHls) {
            playlistCache[ps.url]?.let { return writePlaylist(out, headOnly, it) }
        }

        val upstreamRequest = try {
            Request.Builder().url(ps.url).headers(
                Headers.Builder().apply {
                    ps.headers.forEach { (k, v) -> if (v.isNotBlank()) runCatching { add(k, v) } }
                    request["range"]?.let { set("Range", it) }
                }.build(),
            ).build()
        } catch (e: Exception) {
            return writeSimple(out, 400, "Bad Request", e.message ?: "bad url")
        }
        val upstream = try {
            streamClient(ps.client).newCall(upstreamRequest).execute()
        } catch (e: Exception) {
            return writeSimple(out, 502, "Bad Gateway", e.message ?: "upstream request failed")
        }

        upstream.use { resp ->
            val contentType = resp.header("Content-Type") ?: "application/octet-stream"
            if (looksHls || contentType.contains("mpegurl", ignoreCase = true)) {
                val rewritten = rewrite(resp.body.string(), ps)
                playlistCache[ps.url] = rewritten
                return writePlaylist(out, headOnly, rewritten)
            }
            val body = PushbackInputStream(resp.body.byteStream(), 7)
            val peek = ByteArray(7)
            val n = body.read(peek)
            if (n > 0) body.unread(peek, 0, n)
            if (n > 0 && String(peek, 0, n, Charsets.US_ASCII).startsWith("#EXTM3U")) {
                val rewritten = rewrite(String(body.readBytes(), Charsets.UTF_8), ps)
                playlistCache[ps.url] = rewritten
                return writePlaylist(out, headOnly, rewritten)
            }
            val code = resp.code
            val head = StringBuilder("HTTP/1.1 $code ${reason(code)}\r\n")
            head.append("Content-Type: $contentType\r\n")
            resp.header("Content-Length")?.let { head.append("Content-Length: $it\r\n") }
            resp.header("Content-Range")?.let { head.append("Content-Range: $it\r\n") }
            head.append("Accept-Ranges: bytes\r\nConnection: close\r\n\r\n")
            out.write(head.toString().toByteArray(Charsets.ISO_8859_1))
            if (!headOnly) copy(body, out)
        }
    }

    private fun copy(input: InputStream, out: OutputStream) {
        val buf = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buf)
            if (read < 0) break
            out.write(buf, 0, read)
        }
    }

    private fun rewrite(text: String, ps: Session): String =
        HlsRewriter.rewrite(text, ps.url) { abs -> proxyUrl(ps.client, abs, ps.headers) }

    private fun writePlaylist(out: OutputStream, headOnly: Boolean, text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 200 OK\r\nContent-Type: application/vnd.apple.mpegurl\r\n" +
            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        if (!headOnly) copy(ByteArrayInputStream(bytes), out)
    }

    private fun writeSimple(out: OutputStream, code: Int, reason: String, message: String) {
        val bytes = message.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $code $reason\r\nContent-Type: text/plain; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        out.write(bytes)
    }

    private fun reason(code: Int) = when (code) {
        200 -> "OK"
        206 -> "Partial Content"
        301 -> "Moved Permanently"
        302 -> "Found"
        304 -> "Not Modified"
        403 -> "Forbidden"
        404 -> "Not Found"
        416 -> "Range Not Satisfiable"
        else -> "Status"
    }
}
