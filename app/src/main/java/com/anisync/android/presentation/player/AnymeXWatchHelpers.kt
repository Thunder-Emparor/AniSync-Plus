package com.anisync.android.presentation.player

import com.anisync.android.extension.ExtensionMediaItem
import com.anisync.android.extension.ExtensionStreamLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.ConcurrentHashMap

data class PlayerSkipSegment(
    val type: String,
    val startMs: Long,
    val endMs: Long,
) {
    val label: String
        get() = when {
            type.contains("op", ignoreCase = true) -> "Opening"
            type.contains("ed", ignoreCase = true) -> "Ending"
            type.contains("recap", ignoreCase = true) -> "Recap"
            else -> "Intro"
        }
}

data class ParsedSubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

enum class ServerProbeState { TESTING, OK, FAILED }

data class ServerProbeResult(
    val state: ServerProbeState,
    val latencyMs: Int? = null,
    val statusCode: Int? = null,
)

object AnymeXWatchHelpers {

    private val malIdCache = ConcurrentHashMap<Int, Int>()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * Resolves MAL ID from AniList media ID and queries AniSkip v2 API for OP/ED/Recap skip intervals.
     * Bounded with short timeouts and fails silently if offline or unmapped.
     */
    suspend fun fetchAniSkipSegments(
        client: OkHttpClient,
        anilistMediaId: Int,
        episodeNumber: Int,
    ): List<PlayerSkipSegment> = withContext(Dispatchers.IO) {
        if (anilistMediaId <= 0 || episodeNumber <= 0) return@withContext emptyList()
        withTimeoutOrNull(4500L) {
            val malId = malIdCache[anilistMediaId] ?: run {
                val query = """{"query":"query(${"$"}id:Int){Media(id:${"$"}id,type:ANIME){idMal}}","variables":{"id":$anilistMediaId}}"""
                val req = Request.Builder()
                    .url("https://graphql.anilist.co")
                    .post(query.toRequestBody("application/json".toMediaType()))
                    .build()
                val fetched = runCatching {
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val obj = json.parseToJsonElement(resp.body.string()).jsonObject
                        obj["data"]?.jsonObject?.get("Media")?.jsonObject?.get("idMal")?.jsonPrimitive?.intOrNull
                    }
                }.getOrNull()
                if (fetched != null && fetched > 0) malIdCache[anilistMediaId] = fetched
                fetched
            } ?: return@withTimeoutOrNull emptyList()

            val skipUrl =
                "https://api.aniskip.com/v2/skip-times/$malId/$episodeNumber?types[]=op&types[]=ed&types[]=recap&types[]=mixed-op&episodeLength=0"
            val req = Request.Builder()
                .url(skipUrl)
                .header("User-Agent", ExtensionMediaItem.DEFAULT_USER_AGENT)
                .build()
            runCatching {
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val root = json.parseToJsonElement(resp.body.string()).jsonObject
                    val found = root["found"]?.jsonPrimitive?.content == "true"
                    if (!found) return@use emptyList()
                    root["results"]?.jsonArray?.mapNotNull { el ->
                        val item = el.jsonObject
                        val type = item["skipType"]?.jsonPrimitive?.content ?: return@mapNotNull null
                        val interval = item["interval"]?.jsonObject ?: return@mapNotNull null
                        val startSec = interval["startTime"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                        val endSec = interval["endTime"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                        if (endSec > startSec) {
                            PlayerSkipSegment(
                                type = type,
                                startMs = (startSec * 1000.0).toLong(),
                                endMs = (endSec * 1000.0).toLong(),
                            )
                        } else null
                    }.orEmpty().sortedBy { it.startMs }
                }
            }.getOrDefault(emptyList())
        }.orEmpty()
    }

    /**
     * Pings an extracted CloudStream server URL with its headers to measure latency & reachability
     * (AnymeX `source_popup.dart` Test Servers feature).
     */
    suspend fun testServerConnection(
        client: OkHttpClient,
        link: ExtensionStreamLink,
    ): ServerProbeResult = withContext(Dispatchers.IO) {
        val startNs = System.nanoTime()
        runCatching {
            val req = Request.Builder()
                .url(link.url)
                .apply {
                    link.headers.forEach { (k, v) -> if (v.isNotBlank()) runCatching { header(k, v) } }
                    if (link.userAgent.isNotBlank()) header("User-Agent", link.userAgent)
                    if (link.referer.isNotBlank()) header("Referer", link.referer)
                    if (link.origin.isNotBlank()) header("Origin", link.origin)
                    header("Range", "bytes=0-1")
                }
                .build()
            client.newCall(req).execute().use { resp ->
                val ms = ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
                val ok = resp.code in 200..399
                ServerProbeResult(
                    state = if (ok) ServerProbeState.OK else ServerProbeState.FAILED,
                    latencyMs = ms,
                    statusCode = resp.code,
                )
            }
        }.getOrElse {
            val ms = ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
            ServerProbeResult(state = ServerProbeState.FAILED, latencyMs = ms, statusCode = null)
        }
    }

    /**
     * Downloads and parses VTT / SRT / ASS external subtitles into searchable cues so Sync Subtitles
     * can display live lines and apply real-time millisecond sync delay.
     */
    suspend fun fetchSubtitleCues(
        client: OkHttpClient,
        url: String,
        headers: Map<String, String> = emptyMap(),
    ): List<ParsedSubtitleCue> = withContext(Dispatchers.IO) {
        if (url.isBlank()) return@withContext emptyList()
        val raw = runCatching {
            val req = Request.Builder()
                .url(url)
                .apply {
                    headers.forEach { (k, v) -> if (v.isNotBlank()) runCatching { header(k, v) } }
                    if (!headers.keys.any { it.equals("User-Agent", true) }) {
                        header("User-Agent", ExtensionMediaItem.DEFAULT_USER_AGENT)
                    }
                }
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body.string() else ""
            }
        }.getOrDefault("")
        if (raw.isBlank()) return@withContext emptyList()
        parseCues(raw)
    }

    private val timePattern = Regex("""(?:(\d{1,2}):)?(\d{2}):(\d{2})[.,](\d{3})""")
    private val assDialoguePattern = Regex("""^Dialogue:\s*\d+,(\d+:\d{2}:\d{2}\.\d{2}),(\d+:\d{2}:\d{2}\.\d{2}),[^,]*,[^,]*,\d+,\d+,\d+,[^,]*,(.*)$""")
    private val tagStrip = Regex("""<[^>]+>|\{[^}]+\}""")

    fun parseCues(raw: String): List<ParsedSubtitleCue> {
        val text = raw.removePrefix("\uFEFF").replace("\r\n", "\n")
        if (text.contains("[Events]") || text.contains("Dialogue:")) {
            val cues = mutableListOf<ParsedSubtitleCue>()
            text.lines().forEach { line ->
                val m = assDialoguePattern.matchEntire(line.trim()) ?: return@forEach
                val startMs = parseAssTime(m.groupValues[1]) ?: return@forEach
                val endMs = parseAssTime(m.groupValues[2]) ?: return@forEach
                val cleanText = m.groupValues[3]
                    .replace("\\N", "\n")
                    .replace("\\n", "\n")
                    .replace(tagStrip, "")
                    .trim()
                if (cleanText.isNotBlank() && endMs > startMs) {
                    cues += ParsedSubtitleCue(startMs, endMs, cleanText)
                }
            }
            if (cues.isNotEmpty()) return cues.sortedBy { it.startMs }
        }

        val cues = mutableListOf<ParsedSubtitleCue>()
        val blocks = text.split(Regex("""\n\s*\n"""))
        for (block in blocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) continue
            val tsLineIdx = lines.indexOfFirst { it.contains("-->") }
            if (tsLineIdx < 0) continue
            val tsParts = lines[tsLineIdx].split("-->")
            if (tsParts.size < 2) continue
            val startMs = parseVttSrtTime(tsParts[0].trim()) ?: continue
            val endMs = parseVttSrtTime(tsParts[1].trim().substringBefore(' ')) ?: continue
            val body = lines.drop(tsLineIdx + 1)
                .joinToString("\n")
                .replace(tagStrip, "")
                .trim()
            if (body.isNotBlank() && endMs > startMs) {
                cues += ParsedSubtitleCue(startMs, endMs, body)
            }
        }
        return cues.sortedBy { it.startMs }
    }

    private fun parseVttSrtTime(token: String): Long? {
        val m = timePattern.find(token) ?: return null
        val h = m.groupValues[1].toLongOrNull() ?: 0L
        val min = m.groupValues[2].toLongOrNull() ?: 0L
        val s = m.groupValues[3].toLongOrNull() ?: 0L
        val ms = m.groupValues[4].toLongOrNull() ?: 0L
        return (h * 3600L + min * 60L + s) * 1000L + ms
    }

    private fun parseAssTime(token: String): Long? {
        val parts = token.split(':', '.')
        if (parts.size < 4) return null
        val h = parts[0].toLongOrNull() ?: 0L
        val m = parts[1].toLongOrNull() ?: 0L
        val s = parts[2].toLongOrNull() ?: 0L
        val cs = parts[3].toLongOrNull() ?: 0L
        return (h * 3600L + m * 60L + s) * 1000L + cs * 10L
    }
}
