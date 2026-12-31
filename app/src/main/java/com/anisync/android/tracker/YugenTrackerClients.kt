package com.anisync.android.tracker

import android.content.SharedPreferences
import android.net.Uri
import android.util.Base64
import com.anisync.android.domain.DiscoverSection
import com.anisync.android.domain.Result
import com.anisync.android.extension.AppContentMode
import com.anisync.android.extension.TrackerProvider
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Calendar
import kotlin.math.roundToInt

internal fun cleanTrackerSynopsis(raw: String?): String =
    raw.orEmpty()
        .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("""<[^>]+>"""), "")
        .replace(Regex("""\[/?[a-zA-Z0-9_=:-]+\]"""), "")
        .trim()

internal fun TrackerProvider.alToServiceStatus(alStatus: String, isAnime: Boolean): String = when (this) {
    TrackerProvider.MAL -> when (alStatus.uppercase()) {
        "CURRENT" -> if (isAnime) "watching" else "reading"
        "COMPLETED" -> "completed"
        "PAUSED" -> "on_hold"
        "DROPPED" -> "dropped"
        else -> if (isAnime) "plan_to_watch" else "plan_to_read"
    }
    TrackerProvider.KITSU -> when (alStatus.uppercase()) {
        "CURRENT" -> "current"
        "COMPLETED" -> "completed"
        "PAUSED" -> "on_hold"
        "DROPPED" -> "dropped"
        else -> "planned"
    }
    TrackerProvider.MANGABAKA -> when (alStatus.uppercase()) {
        "CURRENT" -> "reading"
        "COMPLETED" -> "completed"
        "PAUSED" -> "paused"
        "DROPPED" -> "dropped"
        else -> "considering"
    }
    TrackerProvider.SHIKIMORI -> when (alStatus.uppercase()) {
        "CURRENT" -> "watching"
        "COMPLETED" -> "completed"
        "PAUSED" -> "on_hold"
        "DROPPED" -> "dropped"
        else -> "planned"
    }
    else -> alStatus
}

internal fun TrackerProvider.serviceToAlStatus(raw: String?): String = when (raw.orEmpty().lowercase().trim()) {
    "watching", "reading", "current" -> "CURRENT"
    "completed" -> "COMPLETED"
    "on_hold", "paused", "hold" -> "PAUSED"
    "dropped", "notinteresting" -> "DROPPED"
    "plan_to_watch", "plan_to_read", "planned", "considering", "plantowatch" -> "PLANNING"
    else -> "PLANNING"
}

/**
 * Yugen-ported MyAnimeList client (OAuth2 PKCE plain + X-MAL-CLIENT-ID public metadata + user lists).
 */
internal class MalTrackerClient(
    private val client: OkHttpClient,
    private val prefs: SharedPreferences,
    private val optionsProvider: () -> TrackerServiceOptions,
) {
    companion object {
        const val DEFAULT_CLIENT_ID = "6cd8e6349e9a36bc1fc1ab97703c9fd1"
        const val REDIRECT_URI = "kotatsu://mal-auth"
        private const val API = "https://api.myanimelist.net/v2"
        private const val FIELDS =
            "id,title,main_picture,alternative_titles,synopsis,mean,status,media_type,num_episodes,num_chapters,genres,start_date"
        private const val KEY_ACCESS = "mal_access_token"
        private const val KEY_REFRESH = "mal_refresh_token"
        private const val KEY_VERIFIER = "mal_pkce_verifier"
    }

    private fun cid(): String = optionsProvider().customClientId.trim().ifBlank { DEFAULT_CLIENT_ID }

    fun accessToken(): String = prefs.getString(KEY_ACCESS, "").orEmpty()
    fun refreshToken(): String = prefs.getString(KEY_REFRESH, "").orEmpty()

    fun logout() {
        prefs.edit().remove(KEY_ACCESS).remove(KEY_REFRESH).remove(KEY_VERIFIER).apply()
    }

    fun buildAuthorizeUrl(): String {
        val bytes = ByteArray(48).also { SecureRandom().nextBytes(it) }
        val verifier = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        prefs.edit().putString(KEY_VERIFIER, verifier).apply()
        return "https://myanimelist.net/v1/oauth2/authorize?response_type=code" +
            "&client_id=${Uri.encode(cid())}&code_challenge=${Uri.encode(verifier)}&code_challenge_method=plain" +
            "&redirect_uri=${Uri.encode(REDIRECT_URI)}"
    }

    fun exchangeCode(code: String): Result<TrackerAccountProfile> {
        val verifier = prefs.getString(KEY_VERIFIER, "").orEmpty()
        if (verifier.isBlank()) return Result.Error("Missing MAL PKCE session; retry Sign In")
        val body = FormBody.Builder()
            .add("client_id", cid())
            .add("code", code.trim())
            .add("code_verifier", verifier)
            .add("grant_type", "authorization_code")
            .add("redirect_uri", REDIRECT_URI)
            .build()
        val req = Request.Builder().url("https://myanimelist.net/v1/oauth2/token").post(body).build()
        return runCatching {
            val raw = client.newCall(req).execute().use { resp ->
                val str = resp.body.string()
                check(resp.isSuccessful) { "MAL auth HTTP ${resp.code}: $str" }
                str
            }
            val obj = JSONObject(raw)
            val access = obj.getString("access_token")
            val refresh = obj.optString("refresh_token")
            prefs.edit().putString(KEY_ACCESS, access).putString(KEY_REFRESH, refresh).remove(KEY_VERIFIER).apply()
            fetchProfile()
        }.getOrElse { Result.Error(it.message ?: "MAL login failed") }
    }

    private fun refreshAccessToken(): Boolean {
        val rt = refreshToken().takeIf { it.isNotBlank() } ?: return false
        val body = FormBody.Builder()
            .add("client_id", cid())
            .add("refresh_token", rt)
            .add("grant_type", "refresh_token")
            .build()
        val req = Request.Builder().url("https://myanimelist.net/v1/oauth2/token").post(body).build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return false
                val obj = JSONObject(resp.body.string())
                val access = obj.getString("access_token")
                val refresh = obj.optString("refresh_token").ifBlank { rt }
                prefs.edit().putString(KEY_ACCESS, access).putString(KEY_REFRESH, refresh).apply()
                true
            }
        }.getOrDefault(false)
    }

    private fun executeAuthed(buildReq: (String) -> Request): Pair<Int, String> {
        var token = accessToken()
        if (token.isBlank()) return 401 to "Not signed in to MAL"
        var code = 0
        var body = ""
        client.newCall(buildReq(token)).execute().use { resp ->
            code = resp.code
            body = resp.body.string()
        }
        if (code == 401 && refreshAccessToken()) {
            token = accessToken()
            client.newCall(buildReq(token)).execute().use { resp ->
                code = resp.code
                body = resp.body.string()
            }
        }
        return code to body
    }

    private fun executePublic(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("X-MAL-CLIENT-ID", cid())
            .get()
            .build()
        return client.newCall(req).execute().use { resp ->
            val raw = resp.body.string()
            check(resp.isSuccessful) { "MAL HTTP ${resp.code}: $raw" }
            raw
        }
    }

    fun fetchProfile(): Result<TrackerAccountProfile> {
        val (code, raw) = executeAuthed { token ->
            Request.Builder()
                .url("$API/users/@me?fields=id,name,picture,anime_statistics")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
        }
        if (code !in 200..299) return Result.Error("MAL profile HTTP $code: $raw")
        val obj = JSONObject(raw)
        val stats = obj.optJSONObject("anime_statistics")
        val completed = stats?.optInt("num_items_completed") ?: 0
        val total = stats?.optInt("num_items") ?: 0
        return Result.Success(
            TrackerAccountProfile(
                providerName = TrackerProvider.MAL.name,
                id = obj.optString("id"),
                name = obj.optString("name", "MAL User"),
                avatarUrl = obj.optString("picture").takeIf { it.isNotBlank() },
                subtitle = if (total > 0) "$completed completed · $total entries" else "Connected to MyAnimeList",
                totalCount = total,
                completedCount = completed,
            )
        )
    }

    fun fetchCatalog(section: DiscoverSection, mode: AppContentMode): Result<List<TrackerMediaItem>> = runCatching {
        val nsfw = if (optionsProvider().showAdultContent) "true" else "false"
        val url = when (mode) {
            AppContentMode.ANIME -> when (section) {
                DiscoverSection.TRENDING -> "$API/anime/ranking?ranking_type=airing&limit=25&nsfw=$nsfw&fields=$FIELDS"
                DiscoverSection.NEWLY_ADDED -> {
                    val cal = Calendar.getInstance()
                    val y = cal.get(Calendar.YEAR)
                    val s = when (cal.get(Calendar.MONTH)) {
                        0, 1, 2 -> "winter"
                        3, 4, 5 -> "spring"
                        6, 7, 8 -> "summer"
                        else -> "fall"
                    }
                    "$API/anime/season/$y/$s?limit=25&sort=anime_score&nsfw=$nsfw&fields=$FIELDS"
                }
                else -> "$API/anime/ranking?ranking_type=bypopularity&limit=25&nsfw=$nsfw&fields=$FIELDS"
            }
            AppContentMode.NOVEL -> when (section) {
                DiscoverSection.POPULAR -> "$API/manga/ranking?ranking_type=novels&limit=25&nsfw=$nsfw&fields=$FIELDS"
                DiscoverSection.NEWLY_ADDED -> "$API/manga/ranking?ranking_type=novels&offset=25&limit=25&nsfw=$nsfw&fields=$FIELDS"
                else -> "$API/manga/ranking?ranking_type=novels&limit=25&nsfw=$nsfw&fields=$FIELDS"
            }
            else -> when (section) {
                DiscoverSection.TRENDING -> "$API/manga/ranking?ranking_type=manga&limit=25&nsfw=$nsfw&fields=$FIELDS"
                DiscoverSection.NEWLY_ADDED -> "$API/manga/ranking?ranking_type=favorite&limit=25&nsfw=$nsfw&fields=$FIELDS"
                else -> "$API/manga/ranking?ranking_type=bypopularity&limit=25&nsfw=$nsfw&fields=$FIELDS"
            }
        }
        val arr = JSONObject(executePublic(url)).optJSONArray("data") ?: JSONArray()
        buildList {
            for (i in 0 until arr.length()) {
                val node = arr.optJSONObject(i)?.optJSONObject("node") ?: continue
                add(parseNode(node, mode))
            }
        }
    }.fold(
        onSuccess = { Result.Success(it) },
        onFailure = { Result.Error(it.message ?: "MAL catalog failed") }
    )

    fun search(query: String, mode: AppContentMode): Result<List<TrackerMediaItem>> = runCatching {
        val clean = query.trim()
        if (clean.isBlank()) return@runCatching emptyList()
        val nsfw = if (optionsProvider().showAdultContent) "true" else "false"
        val endpoint = if (mode == AppContentMode.ANIME) "anime" else "manga"
        val url = "$API/$endpoint".toHttpUrl().newBuilder()
            .addQueryParameter("q", clean)
            .addQueryParameter("limit", "25")
            .addQueryParameter("nsfw", nsfw)
            .addQueryParameter("fields", FIELDS)
            .build()
        val arr = JSONObject(executePublic(url.toString())).optJSONArray("data") ?: JSONArray()
        val parsed = buildList {
            for (i in 0 until arr.length()) {
                val node = arr.optJSONObject(i)?.optJSONObject("node") ?: continue
                add(parseNode(node, mode))
            }
        }
        if (mode == AppContentMode.NOVEL) {
            parsed.sortedByDescending { it.format.contains("novel", ignoreCase = true) }
        } else parsed
    }.fold(
        onSuccess = { Result.Success(it) },
        onFailure = { Result.Error(it.message ?: "MAL search failed") }
    )

    fun fetchDetails(externalId: String, mode: AppContentMode): Result<TrackerMediaItem> = runCatching {
        val ep = if (mode == AppContentMode.ANIME) "anime" else "manga"
        val raw = executePublic("$API/$ep/$externalId?fields=$FIELDS")
        parseNode(JSONObject(raw), mode)
    }.fold(
        onSuccess = { Result.Success(it) },
        onFailure = { Result.Error(it.message ?: "MAL details failed") }
    )

    fun fetchUserLibraries(): Result<List<TrackerUserEntry>> {
        if (accessToken().isBlank()) return Result.Success(emptyList())
        return runCatching {
            val out = mutableListOf<TrackerUserEntry>()
            listOf("animelist" to AppContentMode.ANIME, "mangalist" to AppContentMode.MANGA).forEach { (path, defaultMode) ->
                val (code, raw) = executeAuthed { token ->
                    Request.Builder()
                        .url("$API/users/@me/$path?fields=list_status,id,title,main_picture,num_episodes,num_chapters,media_type&limit=100&sort=list_updated_at")
                        .header("Authorization", "Bearer $token")
                        .get()
                        .build()
                }
                if (code !in 200..299) error("MAL $path HTTP $code")
                val arr = JSONObject(raw).optJSONArray("data") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val row = arr.optJSONObject(i) ?: continue
                    val node = row.optJSONObject("node") ?: continue
                    val st = row.optJSONObject("list_status") ?: continue
                    val mType = node.optString("media_type").lowercase()
                    val resolvedKind = if (defaultMode == AppContentMode.MANGA && (mType == "light_novel" || mType == "novel")) {
                        AppContentMode.NOVEL
                    } else defaultMode
                    val isAnime = resolvedKind == AppContentMode.ANIME
                    val pic = node.optJSONObject("main_picture")?.let { p ->
                        p.optString("large").ifBlank { p.optString("medium") }
                    }?.takeIf { it.isNotBlank() }
                    out += TrackerUserEntry(
                        providerName = TrackerProvider.MAL.name,
                        externalId = node.optLong("id").toString(),
                        mediaKindName = resolvedKind.name,
                        title = node.optString("title"),
                        posterUrl = pic,
                        status = TrackerProvider.MAL.serviceToAlStatus(st.optString("status")),
                        progress = if (isAnime) st.optInt("num_watched_episodes") else st.optInt("num_chapters_read"),
                        totalUnits = (if (isAnime) node.optInt("num_episodes") else node.optInt("num_chapters")).takeIf { it > 0 },
                        score10 = st.optInt("score").toFloat(),
                        updatedAtMs = System.currentTimeMillis(),
                    )
                }
            }
            out
        }.fold(
            onSuccess = { Result.Success(it) },
            onFailure = { Result.Error(it.message ?: "MAL library sync failed") }
        )
    }

    fun updateEntry(
        externalId: String,
        kind: AppContentMode,
        alStatus: String,
        progress: Int,
        score10: Int?,
    ): Result<TrackerUserEntry> {
        val isAnime = kind == AppContentMode.ANIME || kind == AppContentMode.TV_MOVIE
        val ep = if (isAnime) "anime" else "manga"
        val form = FormBody.Builder()
            .add("status", TrackerProvider.MAL.alToServiceStatus(alStatus, isAnime))
            .add(if (isAnime) "num_watched_episodes" else "num_chapters_read", progress.coerceAtLeast(0).toString())
        if (score10 != null && score10 in 0..10) {
            form.add("score", score10.toString())
        }
        val (code, raw) = executeAuthed { token ->
            Request.Builder()
                .url("$API/$ep/$externalId/my_list_status")
                .header("Authorization", "Bearer $token")
                .put(form.build())
                .build()
        }
        if (code !in 200..299) return Result.Error("MAL update failed ($code): $raw")
        val st = JSONObject(raw)
        return Result.Success(
            TrackerUserEntry(
                providerName = TrackerProvider.MAL.name,
                externalId = externalId,
                mediaKindName = kind.name,
                title = "",
                status = TrackerProvider.MAL.serviceToAlStatus(st.optString("status")),
                progress = if (isAnime) st.optInt("num_watched_episodes") else st.optInt("num_chapters_read"),
                score10 = st.optInt("score").toFloat(),
                updatedAtMs = System.currentTimeMillis(),
            )
        )
    }

    fun removeEntry(externalId: String, kind: AppContentMode): Result<Unit> {
        val ep = if (kind == AppContentMode.ANIME || kind == AppContentMode.TV_MOVIE) "anime" else "manga"
        val (code, raw) = executeAuthed { token ->
            Request.Builder()
                .url("$API/$ep/$externalId/my_list_status")
                .header("Authorization", "Bearer $token")
                .delete()
                .build()
        }
        return if (code in 200..299 || code == 404) Result.Success(Unit) else Result.Error("MAL remove failed ($code): $raw")
    }

    private fun parseNode(node: JSONObject, mode: AppContentMode): TrackerMediaItem {
        val alts = node.optJSONObject("alternative_titles")
        val en = alts?.optString("en")?.takeIf { it.isNotBlank() }
        val orig = node.optString("title")
        val title = if (optionsProvider().preferEnglishTitles) en ?: orig else orig
        val pic = node.optJSONObject("main_picture")?.let { p ->
            p.optString("large").ifBlank { p.optString("medium") }
        }?.takeIf { it.isNotBlank() }
        val mType = node.optString("media_type")
        val actualKind = if (mode == AppContentMode.MANGA && (mType.equals("light_novel", true) || mType.equals("novel", true))) {
            AppContentMode.NOVEL
        } else mode
        val isAnime = actualKind == AppContentMode.ANIME
        val genres = mutableListOf<String>()
        node.optJSONArray("genres")?.let { g ->
            for (i in 0 until g.length()) g.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }?.let(genres::add)
        }
        val year = node.optString("start_date").take(4).toIntOrNull()
        val syns = mutableListOf<String>().apply {
            if (orig.isNotBlank()) add(orig)
            if (!en.isNullOrBlank() && en != orig) add(en)
            alts?.optJSONArray("synonyms")?.let { s ->
                for (i in 0 until s.length()) s.optString(i).takeIf { it.isNotBlank() }?.let(::add)
            }
        }.distinct()
        return TrackerMediaItem(
            provider = TrackerProvider.MAL,
            externalId = node.optLong("id").toString(),
            mediaKind = actualKind,
            title = title,
            altTitle = orig,
            overview = cleanTrackerSynopsis(node.optString("synopsis")),
            posterUrl = pic,
            coverUrl = pic,
            status = node.optString("status").replace('_', ' ').replaceFirstChar { it.uppercase() },
            format = mType.uppercase(),
            year = year,
            score100 = node.optDouble("mean", Double.NaN).takeIf { !it.isNaN() && it > 0 }?.let { (it * 10).roundToInt() },
            totalUnits = (if (isAnime) node.optInt("num_episodes") else node.optInt("num_chapters")).takeIf { it > 0 },
            genres = genres,
            synonyms = syns,
            webUrl = "https://myanimelist.net/${if (isAnime) "anime" else "manga"}/${node.optLong("id")}",
        )
    }
}

/**
 * Yugen-ported Kitsu client (password OAuth + public JSON:API catalog + library sync).
 */
internal class KitsuTrackerClient(
    private val client: OkHttpClient,
    private val prefs: SharedPreferences,
    private val optionsProvider: () -> TrackerServiceOptions,
) {
    companion object {
        private const val BASE = "https://kitsu.app"
        private const val KEY_ACCESS = "kitsu_access_token"
        private const val KEY_REFRESH = "kitsu_refresh_token"
        private const val KEY_USER_ID = "kitsu_user_id"
        private val VND_JSON = "application/vnd.api+json; charset=utf-8".toMediaType()
    }

    fun accessToken(): String = prefs.getString(KEY_ACCESS, "").orEmpty()
    fun userId(): String = prefs.getString(KEY_USER_ID, "").orEmpty()

    fun logout() {
        prefs.edit().remove(KEY_ACCESS).remove(KEY_REFRESH).remove(KEY_USER_ID).apply()
    }

    fun loginWithPassword(username: String, password: String): Result<TrackerAccountProfile> {
        val body = FormBody.Builder()
            .add("grant_type", "password")
            .add("username", username.trim())
            .add("password", password)
            .build()
        val req = Request.Builder().url("$BASE/api/oauth/token").post(body).build()
        return runCatching {
            val raw = client.newCall(req).execute().use { resp ->
                val str = resp.body.string()
                if (!resp.isSuccessful) {
                    val errDetail = runCatching {
                        val obj = JSONObject(str)
                        obj.optString("error_description").ifBlank {
                            obj.optJSONArray("errors")?.optJSONObject(0)?.optString("detail").orEmpty()
                        }.ifBlank { obj.optString("error") }
                    }.getOrNull().orEmpty()
                    error(errDetail.ifBlank { "Kitsu auth failed (${resp.code})" })
                }
                str
            }
            val obj = JSONObject(raw)
            prefs.edit()
                .putString(KEY_ACCESS, obj.getString("access_token"))
                .putString(KEY_REFRESH, obj.optString("refresh_token"))
                .apply()
            fetchProfile()
        }.getOrElse { Result.Error(it.message ?: "Kitsu sign-in failed") }
    }

    private fun executeAuthed(buildReq: (String) -> Request): Pair<Int, String> {
        var token = accessToken()
        if (token.isBlank()) return 401 to "Not signed in to Kitsu"
        var code = 0
        var body = ""
        client.newCall(buildReq(token)).execute().use { resp ->
            code = resp.code
            body = resp.body.string()
        }
        val rt = prefs.getString(KEY_REFRESH, "").orEmpty()
        if (code == 401 && rt.isNotBlank()) {
            val refreshed = runCatching {
                val form = FormBody.Builder().add("grant_type", "refresh_token").add("refresh_token", rt).build()
                client.newCall(Request.Builder().url("$BASE/api/oauth/token").post(form).build()).execute().use { r ->
                    if (!r.isSuccessful) return@runCatching false
                    val obj = JSONObject(r.body.string())
                    prefs.edit()
                        .putString(KEY_ACCESS, obj.getString("access_token"))
                        .putString(KEY_REFRESH, obj.optString("refresh_token").ifBlank { rt })
                        .apply()
                    true
                }
            }.getOrDefault(false)
            if (refreshed) {
                token = accessToken()
                client.newCall(buildReq(token)).execute().use { resp ->
                    code = resp.code
                    body = resp.body.string()
                }
            }
        }
        return code to body
    }

    fun fetchProfile(): Result<TrackerAccountProfile> {
        val (code, raw) = executeAuthed { token ->
            Request.Builder()
                .url("$BASE/api/edge/users?filter[self]=true")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
        }
        if (code !in 200..299) return Result.Error("Kitsu user HTTP $code")
        val row = JSONObject(raw).optJSONArray("data")?.optJSONObject(0)
            ?: return Result.Error("Empty Kitsu profile")
        val uid = row.optString("id")
        prefs.edit().putString(KEY_USER_ID, uid).apply()
        val attrs = row.optJSONObject("attributes") ?: JSONObject()
        val avatar = attrs.optJSONObject("avatar")?.let { a ->
            a.optString("large").ifBlank { a.optString("medium").ifBlank { a.optString("small") } }
        }?.takeIf { it.isNotBlank() }
        return Result.Success(
            TrackerAccountProfile(
                providerName = TrackerProvider.KITSU.name,
                id = uid,
                name = attrs.optString("name", "Kitsu User"),
                avatarUrl = avatar,
                subtitle = "Connected to Kitsu",
            )
        )
    }

    fun fetchCatalog(section: DiscoverSection, mode: AppContentMode): Result<List<TrackerMediaItem>> = runCatching {
        val kind = if (mode == AppContentMode.ANIME) "anime" else "manga"
        val url = when {
            section == DiscoverSection.TRENDING && mode != AppContentMode.NOVEL ->
                "$BASE/api/edge/trending/$kind?limit=20"
            else -> {
                val b = "$BASE/api/edge/$kind".toHttpUrl().newBuilder()
                    .addQueryParameter("page[limit]", "20")
                if (mode == AppContentMode.NOVEL) {
                    b.addQueryParameter("filter[subtype]", "novel")
                } else if (mode == AppContentMode.MANGA) {
                    b.addQueryParameter("filter[subtype]", "manga,manhwa,manhua,oneshot,doujin,oel")
                }
                val sort = when (section) {
                    DiscoverSection.TRENDING -> "-averageRating,-userCount"
                    DiscoverSection.NEWLY_ADDED -> "-startDate"
                    else -> "-userCount"
                }
                b.addQueryParameter("sort", sort).build().toString()
            }
        }
        val req = Request.Builder().url(url).header("Accept", "application/vnd.api+json").get().build()
        val raw = client.newCall(req).execute().use { resp ->
            val str = resp.body.string()
            check(resp.isSuccessful) { "Kitsu HTTP ${resp.code}" }
            str
        }
        val arr = JSONObject(raw).optJSONArray("data") ?: JSONArray()
        buildList {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { add(parseItem(it, mode, emptyList())) }
            }
        }
    }.fold(
        onSuccess = { Result.Success(it) },
        onFailure = { Result.Error(it.message ?: "Kitsu catalog failed") }
    )

    fun search(query: String, mode: AppContentMode): Result<List<TrackerMediaItem>> = runCatching {
        val clean = query.trim()
        if (clean.isBlank()) return@runCatching emptyList()
        val kind = if (mode == AppContentMode.ANIME) "anime" else "manga"
        val b = "$BASE/api/edge/$kind".toHttpUrl().newBuilder()
            .addQueryParameter("filter[text]", clean)
            .addQueryParameter("page[limit]", "20")
        if (mode == AppContentMode.NOVEL) {
            b.addQueryParameter("filter[subtype]", "novel")
        }
        val req = Request.Builder().url(b.build()).header("Accept", "application/vnd.api+json").get().build()
        val raw = client.newCall(req).execute().use { resp ->
            val str = resp.body.string()
            check(resp.isSuccessful) { "Kitsu HTTP ${resp.code}" }
            str
        }
        val arr = JSONObject(raw).optJSONArray("data") ?: JSONArray()
        buildList {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { add(parseItem(it, mode, emptyList())) }
            }
        }
    }.fold(
        onSuccess = { Result.Success(it) },
        onFailure = { Result.Error(it.message ?: "Kitsu search failed") }
    )

    fun fetchDetails(externalId: String, mode: AppContentMode): Result<TrackerMediaItem> = runCatching {
        val kind = if (mode == AppContentMode.ANIME) "anime" else "manga"
        val req = Request.Builder()
            .url("$BASE/api/edge/$kind/$externalId?include=genres")
            .header("Accept", "application/vnd.api+json")
            .get()
            .build()
        val raw = client.newCall(req).execute().use { resp ->
            val str = resp.body.string()
            check(resp.isSuccessful) { "Kitsu HTTP ${resp.code}" }
            str
        }
        val obj = JSONObject(raw)
        val genres = buildList {
            val inc = obj.optJSONArray("included") ?: JSONArray()
            for (i in 0 until inc.length()) {
                val g = inc.optJSONObject(i) ?: continue
                if (g.optString("type") == "genres") {
                    g.optJSONObject("attributes")?.optString("name")?.takeIf { it.isNotBlank() }?.let(::add)
                }
            }
        }
        parseItem(obj.getJSONObject("data"), mode, genres)
    }.fold(
        onSuccess = { Result.Success(it) },
        onFailure = { Result.Error(it.message ?: "Kitsu details failed") }
    )

    fun fetchUserLibraries(): Result<List<TrackerUserEntry>> {
        if (accessToken().isBlank()) return Result.Success(emptyList())
        return runCatching {
            val uid = userId().ifBlank {
                (fetchProfile() as? Result.Success)?.data?.id.orEmpty()
            }
            if (uid.isBlank()) return@runCatching emptyList()
            val out = mutableListOf<TrackerUserEntry>()
            listOf("anime" to AppContentMode.ANIME, "manga" to AppContentMode.MANGA).forEach { (kind, defaultMode) ->
                val url = "$BASE/api/edge/library-entries?filter[userId]=$uid&filter[kind]=$kind&include=$kind&page[limit]=50&sort=-progressed_at"
                val (code, raw) = executeAuthed { token ->
                    Request.Builder()
                        .url(url)
                        .header("Authorization", "Bearer $token")
                        .header("Accept", "application/vnd.api+json")
                        .get()
                        .build()
                }
                if (code !in 200..299) error("Kitsu list HTTP $code")
                val root = JSONObject(raw)
                val includedMap = mutableMapOf<String, JSONObject>()
                root.optJSONArray("included")?.let { inc ->
                    for (i in 0 until inc.length()) {
                        val row = inc.optJSONObject(i) ?: continue
                        includedMap["${row.optString("type")}:${row.optString("id")}"] = row
                    }
                }
                val entries = root.optJSONArray("data") ?: JSONArray()
                for (i in 0 until entries.length()) {
                    val row = entries.optJSONObject(i) ?: continue
                    val attrs = row.optJSONObject("attributes") ?: continue
                    val rel = row.optJSONObject("relationships")?.optJSONObject(kind)?.optJSONObject("data") ?: continue
                    val mediaId = rel.optString("id")
                    val mediaObj = includedMap["${rel.optString("type")}:$mediaId"]
                    val mAttrs = mediaObj?.optJSONObject("attributes")
                    val subtype = mAttrs?.optString("subtype").orEmpty()
                    val resolvedKind = if (kind == "manga" && subtype.equals("novel", true)) {
                        AppContentMode.NOVEL
                    } else defaultMode
                    val title = mAttrs?.let { extractTitle(it) }.orEmpty().ifBlank { "#$mediaId" }
                    val poster = mAttrs?.optJSONObject("posterImage")?.let { p ->
                        p.optString("large").ifBlank { p.optString("original").ifBlank { p.optString("medium") } }
                    }?.takeIf { it.isNotBlank() }
                    val total = mAttrs?.let {
                        val c = if (kind == "anime") it.optInt("episodeCount") else it.optInt("chapterCount")
                        c.takeIf { n -> n > 0 }
                    }
                    val r20 = attrs.optInt("ratingTwenty", 0)
                    out += TrackerUserEntry(
                        providerName = TrackerProvider.KITSU.name,
                        externalId = mediaId,
                        mediaKindName = resolvedKind.name,
                        rateId = row.optString("id"),
                        title = title,
                        posterUrl = poster,
                        status = TrackerProvider.KITSU.serviceToAlStatus(attrs.optString("status")),
                        progress = attrs.optInt("progress"),
                        totalUnits = total,
                        score10 = if (r20 > 0) r20 / 2f else 0f,
                        updatedAtMs = System.currentTimeMillis(),
                    )
                }
            }
            out
        }.fold(
            onSuccess = { Result.Success(it) },
            onFailure = { Result.Error(it.message ?: "Kitsu library failed") }
        )
    }

    fun updateEntry(
        externalId: String,
        kind: AppContentMode,
        existingRateId: String?,
        alStatus: String,
        progress: Int,
        score10: Int?,
    ): Result<TrackerUserEntry> {
        val uid = userId().ifBlank {
            (fetchProfile() as? Result.Success)?.data?.id.orEmpty()
        }
        if (uid.isBlank()) return Result.Error("Please sign in to Kitsu")
        val isAnime = kind == AppContentMode.ANIME || kind == AppContentMode.TV_MOVIE
        val mediaType = if (isAnime) "anime" else "manga"
        val attrs = JSONObject()
            .put("status", TrackerProvider.KITSU.alToServiceStatus(alStatus, isAnime))
            .put("progress", progress.coerceAtLeast(0))
        if (score10 != null && score10 in 1..10) {
            attrs.put("ratingTwenty", (score10 * 2).coerceIn(2, 20))
        }
        val payload = JSONObject().put(
            "data",
            JSONObject().apply {
                put("type", "library-entries")
                if (!existingRateId.isNullOrBlank()) put("id", existingRateId)
                put("attributes", attrs)
                if (existingRateId.isNullOrBlank()) {
                    put(
                        "relationships",
                        JSONObject()
                            .put("user", JSONObject().put("data", JSONObject().put("type", "users").put("id", uid)))
                            .put(mediaType, JSONObject().put("data", JSONObject().put("type", mediaType).put("id", externalId)))
                    )
                }
            }
        )
        val (code, raw) = executeAuthed { token ->
            val rb = payload.toString().toRequestBody(VND_JSON)
            val b = Request.Builder()
                .header("Authorization", "Bearer $token")
                .header("Content-Type", "application/vnd.api+json")
                .header("Accept", "application/vnd.api+json")
            if (!existingRateId.isNullOrBlank()) {
                b.url("$BASE/api/edge/library-entries/$existingRateId").patch(rb).build()
            } else {
                b.url("$BASE/api/edge/library-entries").post(rb).build()
            }
        }
        if (code !in 200..299) return Result.Error("Kitsu update failed ($code): $raw")
        val data = JSONObject(raw).getJSONObject("data")
        val resAttrs = data.getJSONObject("attributes")
        val r20 = resAttrs.optInt("ratingTwenty", 0)
        return Result.Success(
            TrackerUserEntry(
                providerName = TrackerProvider.KITSU.name,
                externalId = externalId,
                mediaKindName = kind.name,
                rateId = data.optString("id"),
                title = "",
                status = TrackerProvider.KITSU.serviceToAlStatus(resAttrs.optString("status")),
                progress = resAttrs.optInt("progress"),
                score10 = if (r20 > 0) r20 / 2f else 0f,
                updatedAtMs = System.currentTimeMillis(),
            )
        )
    }

    fun removeEntry(rateId: String): Result<Unit> {
        if (rateId.isBlank()) return Result.Success(Unit)
        val (code, raw) = executeAuthed { token ->
            Request.Builder()
                .url("$BASE/api/edge/library-entries/$rateId")
                .header("Authorization", "Bearer $token")
                .delete()
                .build()
        }
        return if (code in 200..299 || code == 404) Result.Success(Unit) else Result.Error("Kitsu remove ($code): $raw")
    }

    private fun extractTitle(attrs: JSONObject): String {
        val titles = attrs.optJSONObject("titles")
        val en = titles?.optString("en")?.takeIf { it.isNotBlank() }
        val enJp = titles?.optString("en_jp")?.takeIf { it.isNotBlank() }
        val canonical = attrs.optString("canonicalTitle")
        return if (optionsProvider().preferEnglishTitles) {
            en ?: canonical.ifBlank { enJp.orEmpty() }
        } else {
            enJp ?: canonical.ifBlank { en.orEmpty() }
        }
    }

    private fun parseItem(data: JSONObject, mode: AppContentMode, genres: List<String>): TrackerMediaItem {
        val attrs = data.optJSONObject("attributes") ?: JSONObject()
        val subtype = attrs.optString("subtype")
        val actualKind = if (mode != AppContentMode.ANIME && subtype.equals("novel", true)) AppContentMode.NOVEL else mode
        val isAnime = actualKind == AppContentMode.ANIME
        val poster = attrs.optJSONObject("posterImage")?.let { p ->
            p.optString("large").ifBlank { p.optString("original").ifBlank { p.optString("medium") } }
        }?.takeIf { it.isNotBlank() }
        val cover = attrs.optJSONObject("coverImage")?.let { p ->
            p.optString("original").ifBlank { p.optString("large") }
        }?.takeIf { it.isNotBlank() }
        val rating = attrs.optString("averageRating").toFloatOrNull()?.roundToInt()
        val total = (if (isAnime) attrs.optInt("episodeCount") else attrs.optInt("chapterCount")).takeIf { it > 0 }
        val slug = attrs.optString("slug").ifBlank { data.optString("id") }
        val titlesObj = attrs.optJSONObject("titles")
        val syns = buildList {
            attrs.optString("canonicalTitle").takeIf { it.isNotBlank() }?.let(::add)
            titlesObj?.keys()?.forEach { k ->
                titlesObj.optString(k).takeIf { it.isNotBlank() }?.let(::add)
            }
        }.distinct()
        return TrackerMediaItem(
            provider = TrackerProvider.KITSU,
            externalId = data.optString("id"),
            mediaKind = actualKind,
            title = extractTitle(attrs).ifBlank { "Kitsu #${data.optString("id")}" },
            altTitle = titlesObj?.optString("en_jp")?.takeIf { it.isNotBlank() },
            overview = cleanTrackerSynopsis(attrs.optString("synopsis")),
            posterUrl = poster,
            coverUrl = cover ?: poster,
            status = attrs.optString("status").replaceFirstChar { it.uppercase() },
            format = subtype.uppercase(),
            year = attrs.optString("startDate").take(4).toIntOrNull(),
            score100 = rating,
            totalUnits = total,
            genres = genres,
            synonyms = syns,
            webUrl = "https://kitsu.app/${if (isAnime) "anime" else "manga"}/$slug",
        )
    }
}

/**
 * Yugen-ported MangaBaka client (S256 PKCE OAuth + api.mangabaka.org/v1 manga & novel metadata + library sync).
 */
internal class MangaBakaTrackerClient(
    private val client: OkHttpClient,
    private val prefs: SharedPreferences,
    private val optionsProvider: () -> TrackerServiceOptions,
) {
    companion object {
        const val DEFAULT_CLIENT_ID = "fYKQAWhMFjYnXOKiIcrPKIZKQMjhAdBJ"
        const val REDIRECT_URI = "kotatsu://mangabaka-auth"
        private const val AUTH_BASE = "https://mangabaka.org"
        private const val API_BASE = "https://api.mangabaka.org"
        private const val SCOPES = "library.read library.write offline_access openid"
        private const val KEY_ACCESS = "mangabaka_access_token"
        private const val KEY_REFRESH = "mangabaka_refresh_token"
        private const val KEY_VERIFIER = "mangabaka_pkce_verifier"
        private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()
    }

    private fun cid(): String = optionsProvider().customClientId.trim().ifBlank { DEFAULT_CLIENT_ID }
    fun accessToken(): String = prefs.getString(KEY_ACCESS, "").orEmpty()

    fun logout() {
        prefs.edit().remove(KEY_ACCESS).remove(KEY_REFRESH).remove(KEY_VERIFIER).apply()
    }

    fun buildAuthorizeUrl(): String {
        val bytes = ByteArray(48).also { SecureRandom().nextBytes(it) }
        val verifier = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        val challenge = Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        prefs.edit().putString(KEY_VERIFIER, verifier).apply()
        return "$AUTH_BASE/auth/oauth2/authorize".toHttpUrl().newBuilder()
            .addQueryParameter("client_id", cid())
            .addQueryParameter("response_type", "code")
            .addQueryParameter("redirect_uri", REDIRECT_URI)
            .addQueryParameter("scope", SCOPES)
            .addQueryParameter("code_challenge", challenge)
            .addQueryParameter("code_challenge_method", "S256")
            .build().toString()
    }

    fun exchangeCode(code: String): Result<TrackerAccountProfile> {
        val verifier = prefs.getString(KEY_VERIFIER, "").orEmpty()
        if (verifier.isBlank()) return Result.Error("Missing MangaBaka PKCE session; retry Sign In")
        val body = FormBody.Builder()
            .add("client_id", cid())
            .add("redirect_uri", REDIRECT_URI)
            .add("grant_type", "authorization_code")
            .add("code", code.trim())
            .add("code_verifier", verifier)
            .add("code_challenge_method", "S256")
            .add("scope", SCOPES)
            .build()
        val req = Request.Builder().url("$AUTH_BASE/auth/oauth2/token").post(body).build()
        return runCatching {
            val raw = client.newCall(req).execute().use { resp ->
                val str = resp.body.string()
                check(resp.isSuccessful) { "MangaBaka auth HTTP ${resp.code}: $str" }
                str
            }
            val obj = JSONObject(raw)
            prefs.edit()
                .putString(KEY_ACCESS, obj.getString("access_token"))
                .putString(KEY_REFRESH, obj.optString("refresh_token"))
                .remove(KEY_VERIFIER)
                .apply()
            fetchProfile()
        }.getOrElse { Result.Error(it.message ?: "MangaBaka sign-in failed") }
    }

    private fun refreshTokenIfNeeded(): Boolean {
        val rt = prefs.getString(KEY_REFRESH, "").orEmpty()
        if (rt.isBlank()) return false
        val body = FormBody.Builder()
            .add("client_id", cid())
            .add("refresh_token", rt)
            .add("grant_type", "refresh_token")
            .build()
        return runCatching {
            client.newCall(Request.Builder().url("$AUTH_BASE/auth/oauth2/token").post(body).build()).execute().use { resp ->
                if (!resp.isSuccessful) return false
                val obj = JSONObject(resp.body.string())
                prefs.edit()
                    .putString(KEY_ACCESS, obj.getString("access_token"))
                    .putString(KEY_REFRESH, obj.optString("refresh_token").ifBlank { rt })
                    .apply()
                true
            }
        }.getOrDefault(false)
    }

    private fun executeAuthed(buildReq: (String) -> Request): Pair<Int, String> {
        var token = accessToken()
        if (token.isBlank()) return 401 to "Not signed in to MangaBaka"
        var code = 0
        var raw = ""
        client.newCall(buildReq(token)).execute().use { resp ->
            code = resp.code
            raw = resp.body.string()
        }
        if (code == 401 && refreshTokenIfNeeded()) {
            token = accessToken()
            client.newCall(buildReq(token)).execute().use { resp ->
                code = resp.code
                raw = resp.body.string()
            }
        }
        return code to raw
    }

    fun fetchProfile(): Result<TrackerAccountProfile> {
        val (code, raw) = executeAuthed { token ->
            Request.Builder().url("$API_BASE/v1/my/profile").header("Authorization", "Bearer $token").get().build()
        }
        if (code !in 200..299) return Result.Error("MangaBaka profile HTTP $code")
        val data = JSONObject(raw).optJSONObject("data") ?: JSONObject()
        val id = data.optString("id").ifBlank { data.optString("sub") }
        val name = data.optString("name").ifBlank { data.optString("preferred_username").ifBlank { "MangaBaka User" } }
        val pic = data.optString("image").ifBlank { data.optString("picture") }.takeIf { it.isNotBlank() }
        return Result.Success(
            TrackerAccountProfile(
                providerName = TrackerProvider.MANGABAKA.name,
                id = id,
                name = name,
                avatarUrl = pic,
                subtitle = "Connected to MangaBaka",
            )
        )
    }

    fun fetchCatalog(section: DiscoverSection, mode: AppContentMode): Result<List<TrackerMediaItem>> = runCatching {
        val b = "$API_BASE/v1/series/search".toHttpUrl().newBuilder()
            .addQueryParameter("limit", if (section == DiscoverSection.TRENDING) "40" else "25")
        if (mode == AppContentMode.NOVEL) {
            b.addQueryParameter("type", "novel")
        } else {
            b.addQueryParameter("type_not", "novel")
        }
        if (!optionsProvider().showAdultContent) {
            b.addQueryParameter("content_rating", "safe")
            b.addQueryParameter("content_rating", "suggestive")
        }
        val sort = if (section == DiscoverSection.NEWLY_ADDED) "created_at_desc" else "popularity_asc"
        b.addQueryParameter("sort_by", sort)
        val raw = client.newCall(Request.Builder().url(b.build()).get().build()).execute().use { resp ->
            val str = resp.body.string()
            check(resp.isSuccessful) { "MangaBaka HTTP ${resp.code}" }
            str
        }
        val data = JSONObject(raw).optJSONArray("data") ?: JSONArray()
        val objs = (0 until data.length()).mapNotNull { data.optJSONObject(it) }
        val ordered = if (section == DiscoverSection.TRENDING) {
            // Rank by Yugen's 1-week popularity improvement velocity
            objs.sortedByDescending { obj ->
                val pop = obj.optJSONObject("popularity")?.optJSONObject("global")
                val cur = pop?.optDouble("rank", Double.NaN) ?: Double.NaN
                val hist = pop?.optJSONObject("history")?.optDouble("1w", Double.NaN) ?: Double.NaN
                if (!cur.isNaN() && !hist.isNaN()) hist - cur else -1e9
            }.take(25)
        } else objs
        ordered.map { parseSeries(it, mode) }
    }.fold(
        onSuccess = { Result.Success(it) },
        onFailure = { Result.Error(it.message ?: "MangaBaka catalog failed") }
    )

    fun search(query: String, mode: AppContentMode): Result<List<TrackerMediaItem>> = runCatching {
        val clean = query.trim()
        if (clean.isBlank()) return@runCatching emptyList()
        val b = "$API_BASE/v1/series/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", clean)
            .addQueryParameter("limit", "25")
        if (mode == AppContentMode.NOVEL) b.addQueryParameter("type", "novel") else b.addQueryParameter("type_not", "novel")
        val raw = client.newCall(Request.Builder().url(b.build()).get().build()).execute().use { resp ->
            val str = resp.body.string()
            check(resp.isSuccessful) { "MangaBaka HTTP ${resp.code}" }
            str
        }
        val data = JSONObject(raw).optJSONArray("data") ?: JSONArray()
        (0 until data.length()).mapNotNull { data.optJSONObject(it)?.let { obj -> parseSeries(obj, mode) } }
    }.fold(
        onSuccess = { Result.Success(it) },
        onFailure = { Result.Error(it.message ?: "MangaBaka search failed") }
    )

    fun fetchDetails(externalId: String, mode: AppContentMode): Result<TrackerMediaItem> = runCatching {
        val raw = client.newCall(Request.Builder().url("$API_BASE/v1/series/$externalId").get().build()).execute().use { resp ->
            val str = resp.body.string()
            check(resp.isSuccessful) { "MangaBaka HTTP ${resp.code}" }
            str
        }
        val data = JSONObject(raw).optJSONObject("data") ?: error("Empty series")
        parseSeries(data, mode)
    }.fold(
        onSuccess = { Result.Success(it) },
        onFailure = { Result.Error(it.message ?: "MangaBaka details failed") }
    )

    fun fetchUserLibraries(): Result<List<TrackerUserEntry>> {
        if (accessToken().isBlank()) return Result.Success(emptyList())
        return runCatching {
            val (code, raw) = executeAuthed { token ->
                Request.Builder()
                    .url("$API_BASE/v1/my/library?limit=100")
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()
            }
            if (code !in 200..299) error("MangaBaka library HTTP $code")
            val data = JSONObject(raw).optJSONArray("data") ?: JSONArray()
            buildList {
                for (i in 0 until data.length()) {
                    val row = data.optJSONObject(i) ?: continue
                    val series = row.optJSONObject("series")
                    val sid = row.optLong("series_id", 0L).takeIf { it > 0 }?.toString()
                        ?: series?.optLong("id")?.toString()
                        ?: continue
                    val sType = series?.optString("type").orEmpty()
                    val kind = if (sType.equals("novel", true)) AppContentMode.NOVEL else AppContentMode.MANGA
                    val title = series?.optString("title").orEmpty().ifBlank { "#$sid" }
                    val poster = extractCover(series?.optJSONObject("cover"))
                    val total = series?.optString("total_chapters")?.toDoubleOrNull()?.roundToInt()?.takeIf { it > 0 }
                    add(
                        TrackerUserEntry(
                            providerName = TrackerProvider.MANGABAKA.name,
                            externalId = sid,
                            mediaKindName = kind.name,
                            rateId = row.optString("id"),
                            title = title,
                            posterUrl = poster,
                            status = TrackerProvider.MANGABAKA.serviceToAlStatus(row.optString("state")),
                            progress = row.optDouble("progress_chapter", 0.0).takeIf { !it.isNaN() }?.roundToInt() ?: 0,
                            totalUnits = total,
                            score10 = row.optDouble("rating", 0.0).takeIf { !it.isNaN() }?.toFloat() ?: 0f,
                            updatedAtMs = System.currentTimeMillis(),
                        )
                    )
                }
            }
        }.fold(
            onSuccess = { Result.Success(it) },
            onFailure = { Result.Error(it.message ?: "MangaBaka library sync failed") }
        )
    }

    fun updateEntry(
        externalId: String,
        kind: AppContentMode,
        alStatus: String,
        progress: Int,
        score10: Int?,
        isUpdateExisting: Boolean,
    ): Result<TrackerUserEntry> {
        val bodyObj = JSONObject()
            .put("state", TrackerProvider.MANGABAKA.alToServiceStatus(alStatus, isAnime = false))
            .put("progress_chapter", progress.coerceAtLeast(0))
        if (score10 != null && score10 in 0..10) {
            bodyObj.put("rating", score10.toDouble())
        }
        val (code, raw) = executeAuthed { token ->
            val rb = bodyObj.toString().toRequestBody(JSON_TYPE)
            val req = Request.Builder()
                .url("$API_BASE/v1/my/library/$externalId")
                .header("Authorization", "Bearer $token")
            if (isUpdateExisting) req.patch(rb).build() else req.post(rb).build()
        }
        if (code == 404 && isUpdateExisting) {
            return updateEntry(externalId, kind, alStatus, progress, score10, isUpdateExisting = false)
        }
        if (code !in 200..299) return Result.Error("MangaBaka update ($code): $raw")
        val data = runCatching { JSONObject(raw).optJSONObject("data") }.getOrNull() ?: bodyObj
        return Result.Success(
            TrackerUserEntry(
                providerName = TrackerProvider.MANGABAKA.name,
                externalId = externalId,
                mediaKindName = kind.name,
                rateId = externalId,
                title = "",
                status = TrackerProvider.MANGABAKA.serviceToAlStatus(data.optString("state")),
                progress = data.optDouble("progress_chapter", progress.toDouble()).roundToInt(),
                score10 = data.optDouble("rating", score10?.toDouble() ?: 0.0).toFloat(),
                updatedAtMs = System.currentTimeMillis(),
            )
        )
    }

    fun removeEntry(externalId: String): Result<Unit> {
        val (code, raw) = executeAuthed { token ->
            Request.Builder()
                .url("$API_BASE/v1/my/library/$externalId")
                .header("Authorization", "Bearer $token")
                .delete()
                .build()
        }
        return if (code in 200..299 || code == 404) Result.Success(Unit) else Result.Error("MangaBaka remove ($code): $raw")
    }

    private fun extractCover(coverObj: JSONObject?): String? {
        if (coverObj == null) return null
        val x250 = coverObj.optJSONObject("x250")?.optString("x1")?.takeIf { it.isNotBlank() }
        val x150 = coverObj.optJSONObject("x150")?.optString("x1")?.takeIf { it.isNotBlank() }
        val raw = coverObj.optJSONObject("raw")?.optString("url")?.takeIf { it.isNotBlank() }
        return x250 ?: raw ?: x150
    }

    private fun parseSeries(obj: JSONObject, fallbackMode: AppContentMode): TrackerMediaItem {
        val sType = obj.optString("type")
        val kind = if (sType.equals("novel", true) || fallbackMode == AppContentMode.NOVEL) {
            AppContentMode.NOVEL
        } else AppContentMode.MANGA
        val title = obj.optString("title").ifBlank { "#${obj.optLong("id")}" }
        val rom = obj.optString("romanized_title").takeIf { it.isNotBlank() }
        val nat = obj.optString("native_title").takeIf { it.isNotBlank() }
        val genres = buildList {
            obj.optJSONArray("genres")?.let { g ->
                for (i in 0 until g.length()) g.optString(i).takeIf { it.isNotBlank() }?.let(::add)
            }
        }
        val syns = listOfNotNull(title, rom, nat).distinct()
        return TrackerMediaItem(
            provider = TrackerProvider.MANGABAKA,
            externalId = obj.optLong("id").toString(),
            mediaKind = kind,
            title = title,
            altTitle = rom ?: nat,
            overview = cleanTrackerSynopsis(obj.optString("description")),
            posterUrl = extractCover(obj.optJSONObject("cover")),
            coverUrl = extractCover(obj.optJSONObject("cover")),
            status = obj.optString("status").replace('_', ' ').replaceFirstChar { it.uppercase() },
            format = sType.uppercase(),
            year = obj.optInt("year").takeIf { it > 1900 },
            score100 = obj.optDouble("rating", Double.NaN).takeIf { !it.isNaN() && it > 0 }?.roundToInt(),
            totalUnits = obj.optString("total_chapters").toDoubleOrNull()?.roundToInt()?.takeIf { it > 0 },
            genres = genres,
            synonyms = syns,
            webUrl = "https://mangabaka.org/${obj.optLong("id")}",
        )
    }
}

/**
 * Yugen-ported Shikimori client (OAuth2 + /api/{animes|mangas|ranobe} + /api/v2/user_rates sync).
 */
internal class ShikimoriTrackerClient(
    private val client: OkHttpClient,
    private val prefs: SharedPreferences,
    private val optionsProvider: () -> TrackerServiceOptions,
) {
    companion object {
        const val DEFAULT_CLIENT_ID = "Mw6F0tPEOgyV7F9U9Twg50Q8SndMY7hzIOfXg0AX_XU"
        const val DEFAULT_CLIENT_SECRET = "euBMt1GGRSDpVIFQVPxZrO7Kh6X4gWyv0dABuj4B-M8"
        const val REDIRECT_URI = "kotatsu://shikimori-auth"
        private const val BASE = "https://shikimori.one"
        private const val UA = "Kotatsu"
        private const val KEY_ACCESS = "shiki_access_token"
        private const val KEY_REFRESH = "shiki_refresh_token"
        private const val KEY_USER_ID = "shiki_user_id"
        private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()
    }

    private fun cid(): String = optionsProvider().customClientId.trim().ifBlank { DEFAULT_CLIENT_ID }
    private fun secret(): String = optionsProvider().customClientSecret.trim().ifBlank { DEFAULT_CLIENT_SECRET }
    fun accessToken(): String = prefs.getString(KEY_ACCESS, "").orEmpty()
    fun userId(): String = prefs.getString(KEY_USER_ID, "").orEmpty()

    fun logout() {
        prefs.edit().remove(KEY_ACCESS).remove(KEY_REFRESH).remove(KEY_USER_ID).apply()
    }

    fun buildAuthorizeUrl(): String =
        "$BASE/oauth/authorize?client_id=${Uri.encode(cid())}&redirect_uri=${Uri.encode(REDIRECT_URI)}&response_type=code&scope="

    fun exchangeCode(code: String): Result<TrackerAccountProfile> {
        val body = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("client_id", cid())
            .add("client_secret", secret())
            .add("code", code.trim())
            .add("redirect_uri", REDIRECT_URI)
            .build()
        val req = Request.Builder().url("$BASE/oauth/token").header("User-Agent", UA).post(body).build()
        return runCatching {
            val raw = client.newCall(req).execute().use { resp ->
                val str = resp.body.string()
                check(resp.isSuccessful) { "Shikimori auth HTTP ${resp.code}: $str" }
                str
            }
            val obj = JSONObject(raw)
            prefs.edit()
                .putString(KEY_ACCESS, obj.getString("access_token"))
                .putString(KEY_REFRESH, obj.optString("refresh_token"))
                .apply()
            fetchProfile()
        }.getOrElse { Result.Error(it.message ?: "Shikimori sign-in failed") }
    }

    private fun refreshTokenIfNeeded(): Boolean {
        val rt = prefs.getString(KEY_REFRESH, "").orEmpty()
        if (rt.isBlank()) return false
        val body = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("client_id", cid())
            .add("client_secret", secret())
            .add("refresh_token", rt)
            .build()
        return runCatching {
            client.newCall(Request.Builder().url("$BASE/oauth/token").header("User-Agent", UA).post(body).build()).execute().use { resp ->
                if (!resp.isSuccessful) return false
                val obj = JSONObject(resp.body.string())
                prefs.edit()
                    .putString(KEY_ACCESS, obj.getString("access_token"))
                    .putString(KEY_REFRESH, obj.optString("refresh_token").ifBlank { rt })
                    .apply()
                true
            }
        }.getOrDefault(false)
    }

    private fun executeAuthed(buildReq: (String) -> Request): Pair<Int, String> {
        var token = accessToken()
        if (token.isBlank()) return 401 to "Not signed in to Shikimori"
        var code = 0
        var raw = ""
        client.newCall(buildReq(token)).execute().use { resp ->
            code = resp.code
            raw = resp.body.string()
        }
        if (code == 401 && refreshTokenIfNeeded()) {
            token = accessToken()
            client.newCall(buildReq(token)).execute().use { resp ->
                code = resp.code
                raw = resp.body.string()
            }
        }
        return code to raw
    }

    fun fetchProfile(): Result<TrackerAccountProfile> {
        val (code, raw) = executeAuthed { token ->
            Request.Builder()
                .url("$BASE/api/users/whoami")
                .header("Authorization", "Bearer $token")
                .header("User-Agent", UA)
                .get()
                .build()
        }
        if (code !in 200..299) return Result.Error("Shikimori whoami HTTP $code")
        val obj = JSONObject(raw)
        val uid = obj.optLong("id").toString()
        prefs.edit().putString(KEY_USER_ID, uid).apply()
        val avatar = obj.optString("avatar").takeIf { it.isNotBlank() }?.let(::toAbsoluteShikiUrl)
        return Result.Success(
            TrackerAccountProfile(
                providerName = TrackerProvider.SHIKIMORI.name,
                id = uid,
                name = obj.optString("nickname", "Shikimori User"),
                avatarUrl = avatar,
                subtitle = "Connected to Shikimori",
            )
        )
    }

    fun fetchCatalog(section: DiscoverSection, mode: AppContentMode): Result<List<TrackerMediaItem>> = runCatching {
        val segment = when (mode) {
            AppContentMode.ANIME -> "animes"
            AppContentMode.NOVEL -> "ranobe"
            else -> "mangas"
        }
        val b = "$BASE/api/$segment".toHttpUrl().newBuilder()
            .addQueryParameter("limit", "25")
            .addQueryParameter("censored", (!optionsProvider().showAdultContent).toString())
        when (section) {
            DiscoverSection.TRENDING -> {
                b.addQueryParameter("order", "popularity")
                b.addQueryParameter("status", "ongoing")
            }
            DiscoverSection.NEWLY_ADDED -> b.addQueryParameter("order", "aired_on")
            else -> b.addQueryParameter("order", "ranked")
        }
        val req = Request.Builder().url(b.build()).header("User-Agent", UA).get().build()
        val raw = client.newCall(req).execute().use { resp ->
            val str = resp.body.string()
            check(resp.isSuccessful) { "Shikimori HTTP ${resp.code}" }
            str
        }
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let { obj -> parseSummary(obj, mode) } }
    }.fold(
        onSuccess = { Result.Success(it) },
        onFailure = { Result.Error(it.message ?: "Shikimori catalog failed") }
    )

    fun search(query: String, mode: AppContentMode): Result<List<TrackerMediaItem>> = runCatching {
        val clean = query.trim()
        if (clean.isBlank()) return@runCatching emptyList()
        val segment = when (mode) {
            AppContentMode.ANIME -> "animes"
            AppContentMode.NOVEL -> "ranobe"
            else -> "mangas"
        }
        val url = "$BASE/api/$segment".toHttpUrl().newBuilder()
            .addQueryParameter("search", clean)
            .addQueryParameter("limit", "25")
            .addQueryParameter("censored", (!optionsProvider().showAdultContent).toString())
            .build()
        val raw = client.newCall(Request.Builder().url(url).header("User-Agent", UA).get().build()).execute().use { resp ->
            val str = resp.body.string()
            check(resp.isSuccessful) { "Shikimori HTTP ${resp.code}" }
            str
        }
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let { obj -> parseSummary(obj, mode) } }
    }.fold(
        onSuccess = { Result.Success(it) },
        onFailure = { Result.Error(it.message ?: "Shikimori search failed") }
    )

    fun fetchDetails(externalId: String, mode: AppContentMode): Result<TrackerMediaItem> = runCatching {
        val segment = when (mode) {
            AppContentMode.ANIME -> "animes"
            AppContentMode.NOVEL -> "ranobe"
            else -> "mangas"
        }
        val raw = client.newCall(Request.Builder().url("$BASE/api/$segment/$externalId").header("User-Agent", UA).get().build())
            .execute().use { resp ->
                val str = resp.body.string()
                check(resp.isSuccessful) { "Shikimori HTTP ${resp.code}" }
                str
            }
        parseSummary(JSONObject(raw), mode)
    }.fold(
        onSuccess = { Result.Success(it) },
        onFailure = { Result.Error(it.message ?: "Shikimori details failed") }
    )

    fun fetchUserLibraries(): Result<List<TrackerUserEntry>> {
        if (accessToken().isBlank()) return Result.Success(emptyList())
        return runCatching {
            val uid = userId().ifBlank { (fetchProfile() as? Result.Success)?.data?.id.orEmpty() }
            if (uid.isBlank()) return@runCatching emptyList()
            val (code, raw) = executeAuthed { token ->
                Request.Builder()
                    .url("$BASE/api/v2/user_rates?user_id=$uid&limit=200")
                    .header("Authorization", "Bearer $token")
                    .header("User-Agent", UA)
                    .get()
                    .build()
            }
            if (code !in 200..299) error("Shikimori rates HTTP $code")
            val rates = JSONArray(raw)
            val animeIds = mutableListOf<String>()
            val mangaIds = mutableListOf<String>()
            for (i in 0 until rates.length()) {
                val r = rates.optJSONObject(i) ?: continue
                val tid = r.optLong("target_id").toString()
                if (r.optString("target_type") == "Anime") animeIds += tid else mangaIds += tid
            }
            val metaLookup = mutableMapOf<String, JSONObject>()
            animeIds.distinct().chunked(50).forEach { chunk ->
                val url = "$BASE/api/animes?ids=${chunk.joinToString(",")}&limit=${chunk.size}"
                runCatching {
                    client.newCall(Request.Builder().url(url).header("User-Agent", UA).get().build()).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val a = JSONArray(resp.body.string())
                            for (j in 0 until a.length()) {
                                a.optJSONObject(j)?.let { obj -> metaLookup["Anime:${obj.optLong("id")}"] = obj }
                            }
                        }
                    }
                }
            }
            mangaIds.distinct().chunked(50).forEach { chunk ->
                val url = "$BASE/api/mangas?ids=${chunk.joinToString(",")}&limit=${chunk.size}"
                runCatching {
                    client.newCall(Request.Builder().url(url).header("User-Agent", UA).get().build()).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val a = JSONArray(resp.body.string())
                            for (j in 0 until a.length()) {
                                a.optJSONObject(j)?.let { obj -> metaLookup["Manga:${obj.optLong("id")}"] = obj }
                            }
                        }
                    }
                }
            }
            buildList {
                for (i in 0 until rates.length()) {
                    val r = rates.optJSONObject(i) ?: continue
                    val targetType = r.optString("target_type")
                    val isAnime = targetType == "Anime"
                    val tid = r.optLong("target_id").toString()
                    val meta = metaLookup["$targetType:$tid"]
                    val sKind = meta?.optString("kind").orEmpty()
                    val resolvedKind = when {
                        isAnime -> AppContentMode.ANIME
                        sKind.equals("light_novel", true) || sKind.equals("novel", true) -> AppContentMode.NOVEL
                        else -> AppContentMode.MANGA
                    }
                    val en = meta?.optJSONArray("english")?.optString(0)?.takeIf { it.isNotBlank() }
                    val name = meta?.optString("name").orEmpty()
                    val title = if (optionsProvider().preferEnglishTitles) en ?: name.ifBlank { "#$tid" } else name.ifBlank { "#$tid" }
                    val poster = meta?.optJSONObject("image")?.let { img ->
                        img.optString("original").ifBlank { img.optString("preview") }
                    }?.takeIf { it.isNotBlank() }?.let(::toAbsoluteShikiUrl)
                    val total = meta?.let { m -> (if (isAnime) m.optInt("episodes") else m.optInt("chapters")).takeIf { it > 0 } }
                    add(
                        TrackerUserEntry(
                            providerName = TrackerProvider.SHIKIMORI.name,
                            externalId = tid,
                            mediaKindName = resolvedKind.name,
                            rateId = r.optInt("id").toString(),
                            title = title,
                            posterUrl = poster,
                            status = TrackerProvider.SHIKIMORI.serviceToAlStatus(r.optString("status")),
                            progress = if (isAnime) r.optInt("episodes") else r.optInt("chapters"),
                            totalUnits = total,
                            score10 = r.optInt("score").toFloat(),
                            updatedAtMs = System.currentTimeMillis(),
                        )
                    )
                }
            }
        }.fold(
            onSuccess = { Result.Success(it) },
            onFailure = { Result.Error(it.message ?: "Shikimori library sync failed") }
        )
    }

    fun updateEntry(
        externalId: String,
        kind: AppContentMode,
        existingRateId: String?,
        alStatus: String,
        progress: Int,
        score10: Int?,
    ): Result<TrackerUserEntry> {
        val uid = userId().ifBlank { (fetchProfile() as? Result.Success)?.data?.id.orEmpty() }
        if (uid.isBlank()) return Result.Error("Please sign in to Shikimori")
        val isAnime = kind == AppContentMode.ANIME || kind == AppContentMode.TV_MOVIE
        val targetType = if (isAnime) "Anime" else "Manga"
        val rateBody = JSONObject().apply {
            if (existingRateId.isNullOrBlank()) {
                put("user_id", uid)
                put("target_id", externalId.toLongOrNull() ?: externalId)
                put("target_type", targetType)
            }
            put("status", TrackerProvider.SHIKIMORI.alToServiceStatus(alStatus, isAnime))
            if (isAnime) put("episodes", progress.coerceAtLeast(0)) else put("chapters", progress.coerceAtLeast(0))
            if (score10 != null && score10 in 0..10) put("score", score10)
        }
        val payload = JSONObject().put("user_rate", rateBody).toString().toRequestBody(JSON_TYPE)
        val (code, raw) = executeAuthed { token ->
            val b = Request.Builder()
                .header("Authorization", "Bearer $token")
                .header("User-Agent", UA)
                .header("Content-Type", "application/json")
            if (!existingRateId.isNullOrBlank()) {
                b.url("$BASE/api/v2/user_rates/$existingRateId").patch(payload).build()
            } else {
                b.url("$BASE/api/v2/user_rates").post(payload).build()
            }
        }
        if (code !in 200..299) return Result.Error("Shikimori update ($code): $raw")
        val res = JSONObject(raw)
        return Result.Success(
            TrackerUserEntry(
                providerName = TrackerProvider.SHIKIMORI.name,
                externalId = externalId,
                mediaKindName = kind.name,
                rateId = res.optInt("id").toString(),
                title = "",
                status = TrackerProvider.SHIKIMORI.serviceToAlStatus(res.optString("status")),
                progress = if (isAnime) res.optInt("episodes") else res.optInt("chapters"),
                score10 = res.optInt("score").toFloat(),
                updatedAtMs = System.currentTimeMillis(),
            )
        )
    }

    fun removeEntry(rateId: String): Result<Unit> {
        if (rateId.isBlank()) return Result.Success(Unit)
        val (code, raw) = executeAuthed { token ->
            Request.Builder()
                .url("$BASE/api/v2/user_rates/$rateId")
                .header("Authorization", "Bearer $token")
                .header("User-Agent", UA)
                .delete()
                .build()
        }
        return if (code in 200..299 || code == 404) Result.Success(Unit) else Result.Error("Shikimori remove ($code): $raw")
    }

    private fun toAbsoluteShikiUrl(path: String): String = when {
        path.startsWith("http://") || path.startsWith("https://") -> path
        path.startsWith("//") -> "https:$path"
        path.startsWith("/") -> "$BASE$path"
        else -> "$BASE/$path"
    }

    private fun parseSummary(obj: JSONObject, mode: AppContentMode): TrackerMediaItem {
        val isAnime = mode == AppContentMode.ANIME
        val kindStr = obj.optString("kind")
        val actualKind = if (!isAnime && (kindStr.equals("light_novel", true) || kindStr.equals("novel", true) || mode == AppContentMode.NOVEL)) {
            AppContentMode.NOVEL
        } else mode
        val name = obj.optString("name")
        val ru = obj.optString("russian").takeIf { it.isNotBlank() }
        val en = obj.optJSONArray("english")?.optString(0)?.takeIf { it.isNotBlank() }
        val title = if (optionsProvider().preferEnglishTitles) en ?: name else name
        val imgObj = obj.optJSONObject("image")
        val poster = imgObj?.let { img ->
            img.optString("original").ifBlank { img.optString("preview") }
        }?.takeIf { it.isNotBlank() }?.let(::toAbsoluteShikiUrl)
        val genres = buildList {
            obj.optJSONArray("genres")?.let { g ->
                for (i in 0 until g.length()) {
                    val go = g.optJSONObject(i) ?: continue
                    go.optString("name").ifBlank { go.optString("russian") }.takeIf { it.isNotBlank() }?.let(::add)
                }
            }
        }
        val syns = listOfNotNull(name, en, ru).distinct()
        return TrackerMediaItem(
            provider = TrackerProvider.SHIKIMORI,
            externalId = obj.optLong("id").toString(),
            mediaKind = actualKind,
            title = title.ifBlank { "Shikimori #${obj.optLong("id")}" },
            altTitle = ru ?: name,
            overview = cleanTrackerSynopsis(obj.optString("description").ifBlank { obj.optString("description_html") }),
            posterUrl = poster,
            coverUrl = poster,
            status = obj.optString("status").replace('_', ' ').replaceFirstChar { it.uppercase() },
            format = kindStr.uppercase(),
            year = obj.optString("aired_on").take(4).toIntOrNull(),
            score100 = obj.optString("score").toFloatOrNull()?.takeIf { it > 0f }?.let { (it * 10f).roundToInt() },
            totalUnits = (if (isAnime) obj.optInt("episodes") else obj.optInt("chapters")).takeIf { it > 0 },
            genres = genres,
            synonyms = syns,
            webUrl = obj.optString("url").takeIf { it.isNotBlank() }?.let(::toAbsoluteShikiUrl) ?: BASE,
        )
    }
}
