package com.anisync.android.simkl

import android.content.Context
import android.net.Uri
import com.anisync.android.BuildConfig
import com.anisync.android.domain.LibraryEntry
import com.anisync.android.domain.LibraryStatus
import com.anisync.android.domain.Result
import com.anisync.android.extension.ExtensionMediaItem
import com.anisync.android.extension.TitleFuzzyMatcher
import com.anisync.android.type.MediaType
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import android.util.Base64
import okhttp3.FormBody
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

@Serializable
data class SimklAccountProfile(
    val id: String = "",
    val name: String = "",
    val avatarUrl: String? = null,
    val coverUrl: String? = null,
    val bio: String? = null,
    val moviesCompleted: Int = 0,
    val showsCompleted: Int = 0,
    val animeCompleted: Int = 0,
    val episodesWatched: Int = 0,
    val minutesWatched: Int = 0,
)

@Serializable
data class SimklOptionsConfig(
    val autoSyncProgress: Boolean = true,
    val autoCompleteMovies: Boolean = true,
    val preferEnglishTitles: Boolean = true,
    val showAdultContent: Boolean = false,
    val defaultWatchlistStatus: String = "CURRENT",
)

data class SimklEpisode(
    val number: Int,
    val season: Int = 1,
    val title: String,
    val description: String = "",
    val thumbnailUrl: String? = null,
    val airDate: String? = null,
)

data class SimklMediaItem(
    val simklId: String,
    val isMovie: Boolean,
    val isAnimeType: Boolean = false,
    val title: String,
    val romajiTitle: String? = null,
    val overview: String = "",
    val posterUrl: String? = null,
    val coverUrl: String? = null,
    val status: String = "Unknown",
    val format: String = "TV",
    val year: Int? = null,
    val releasedDate: String = "",
    val duration: String = "",
    val seasonsLabel: String = "",
    val networkOrDirector: String = "",
    val rating: String? = null,
    val rank: String? = null,
    val totalEpisodes: Int? = null,
    val genres: List<String> = emptyList(),
    val synonyms: List<String> = emptyList(),
    val episodes: List<SimklEpisode> = emptyList(),
) {
    val compositeId: String
        get() = "$simklId*${if (isMovie) "MOVIE" else "SERIES"}"

    fun toLibraryEntry(userStatus: LibraryStatus = LibraryStatus.UNKNOWN, progress: Int = 0, score: Float? = null): LibraryEntry =
        LibraryEntry(
            id = 0,
            mediaId = syntheticMediaId(simklId, isMovie),
            titleRomaji = romajiTitle ?: title,
            titleEnglish = title,
            titleNative = null,
            titleUserPreferred = title,
            coverUrl = posterUrl,
            progress = progress,
            totalEpisodes = totalEpisodes ?: if (isMovie) 1 else null,
            totalChapters = null,
            totalVolumes = null,
            type = MediaType.ANIME,
            status = userStatus,
            mediaStatus = status.uppercase(),
            score = score?.toDouble(),
            averageScore = rating?.toFloatOrNull()?.let { (it * 10f).roundToInt() },
            genres = genres,
            bannerUrl = coverUrl ?: posterUrl,
            seasonYear = year,
        )

    companion object {
        private val syntheticIdRegistry = ConcurrentHashMap<Int, Pair<String, Boolean>>()

        fun syntheticMediaId(simklId: String, isMovie: Boolean): Int {
            val base = simklId.toIntOrNull()?.coerceAtLeast(1) ?: (simklId.hashCode() and 0x3FFFFFF)
            val id = if (isMovie) -(base * 2 + 1) else -(base * 2)
            syntheticIdRegistry[id] = simklId to isMovie
            return id
        }

        fun lookupSynthetic(mediaId: Int): Pair<String, Boolean>? {
            syntheticIdRegistry[mediaId]?.let { return it }
            if (mediaId >= 0) return null
            val absVal = -mediaId
            val isMovie = (absVal % 2) == 1
            val base = if (isMovie) (absVal - 1) / 2 else absVal / 2
            return if (base > 0) base.toString() to isMovie else null
        }
    }
}

@Serializable
data class SimklTrackedEntry(
    val simklId: String,
    val isMovie: Boolean,
    val isAnimeType: Boolean = false,
    val title: String,
    val posterUrl: String? = null,
    val status: String = "CURRENT",
    val progress: Int = 0,
    val totalEpisodes: Int? = null,
    val score: Int? = null,
    val rating: String? = null,
    val year: Int? = null,
    val updatedAtMs: Long = 0L,
) {
    val compositeId: String
        get() = "$simklId*${if (isMovie) "MOVIE" else "SERIES"}"

    fun toLibraryStatus(): LibraryStatus = when (status.uppercase()) {
        "CURRENT" -> LibraryStatus.CURRENT
        "COMPLETED" -> LibraryStatus.COMPLETED
        "PAUSED" -> LibraryStatus.PAUSED
        "DROPPED" -> LibraryStatus.DROPPED
        "PLANNING" -> LibraryStatus.PLANNING
        else -> LibraryStatus.PLANNING
    }

    fun toLibraryEntry(): LibraryEntry = LibraryEntry(
        id = compositeId.hashCode(),
        mediaId = SimklMediaItem.syntheticMediaId(simklId, isMovie),
        titleRomaji = title,
        titleEnglish = title,
        titleNative = null,
        titleUserPreferred = title,
        coverUrl = posterUrl,
        progress = progress,
        totalEpisodes = totalEpisodes ?: if (isMovie) 1 else null,
        totalChapters = null,
        totalVolumes = null,
        type = MediaType.ANIME,
        status = toLibraryStatus(),
        mediaStatus = status,
        score = score?.toDouble(),
        averageScore = rating?.toFloatOrNull()?.let { (it * 10f).roundToInt() },
        seasonYear = year,
        updatedAt = updatedAtMs,
    )
}

/**
 * Simkl Service & API Engine modeled directly after AnymeX's `SimklApi` & `SimklService`.
 * Supports Movies, TV Series, and Anime metadata, OAuth + Token auth, User Watchlists,
 * and bidirectional Sync (Status, Episode Progress History, Ratings, Remove).
 */
@Singleton
class SimklRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val prefs = context.getSharedPreferences("simkl_tracker_store", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _accessToken = MutableStateFlow(prefs.getString(KEY_ACCESS_TOKEN, "").orEmpty())
    val accessToken: StateFlow<String> = _accessToken.asStateFlow()

    private val _customClientId = MutableStateFlow(prefs.getString(KEY_CLIENT_ID, "").orEmpty())
    val customClientId: StateFlow<String> = _customClientId.asStateFlow()

    private val _customClientSecret = MutableStateFlow(prefs.getString(KEY_CLIENT_SECRET, "").orEmpty())
    val customClientSecret: StateFlow<String> = _customClientSecret.asStateFlow()

    private val _profile = MutableStateFlow(loadCachedProfile())
    val profile: StateFlow<SimklAccountProfile?> = _profile.asStateFlow()

    private val _options = MutableStateFlow(loadOptions())
    val options: StateFlow<SimklOptionsConfig> = _options.asStateFlow()

    private val _movieList = MutableStateFlow(loadCachedList(KEY_CACHE_MOVIES))
    val movieList: StateFlow<List<SimklTrackedEntry>> = _movieList.asStateFlow()

    private val _seriesList = MutableStateFlow(loadCachedList(KEY_CACHE_SERIES))
    val seriesList: StateFlow<List<SimklTrackedEntry>> = _seriesList.asStateFlow()

    private val _animeList = MutableStateFlow(loadCachedList(KEY_CACHE_ANIME))
    val animeList: StateFlow<List<SimklTrackedEntry>> = _animeList.asStateFlow()

    private val _isSyncingLists = MutableStateFlow(false)
    val isSyncingLists: StateFlow<Boolean> = _isSyncingLists.asStateFlow()

    val isLoggedIn: Boolean
        get() = _accessToken.value.isNotBlank()

    fun effectiveClientId(): String =
        _customClientId.value.trim()
            .ifBlank { BuildConfig.SIMKL_CLIENT_ID.trim() }
            .ifBlank { DEFAULT_PUBLIC_SIMKL_CLIENT_ID }

    fun effectiveClientSecret(): String =
        _customClientSecret.value.trim().ifBlank { BuildConfig.SIMKL_CLIENT_SECRET.trim() }

    fun hasClientCredentials(): Boolean = effectiveClientId().isNotBlank()

    fun buildAuthorizeUrl(redirectUri: String? = null): String? {
        val cid = effectiveClientId()
        if (cid.isBlank()) return null
        val secret = effectiveClientSecret()
        return if (secret.isBlank()) {
            // Yugen-style AUTH V2 PKCE S256 (no client_secret embedded or required)
            val verifier = generateCodeVerifier()
            prefs.edit().putString(KEY_PKCE_VERIFIER, verifier).apply()
            val challenge = createCodeChallenge(verifier)
            val targetRedirect = redirectUri ?: REDIRECT_URI_PKCE
            "https://simkl.com/oauth2/authorize?response_type=code" +
                "&client_id=${Uri.encode(cid)}" +
                "&redirect_uri=${Uri.encode(targetRedirect)}" +
                "&scope=${Uri.encode("media:read media:write")}" +
                "&code_challenge=${Uri.encode(challenge)}" +
                "&code_challenge_method=S256"
        } else {
            val targetRedirect = redirectUri ?: REDIRECT_URI_APP
            "https://simkl.com/oauth/authorize?response_type=code" +
                "&client_id=${Uri.encode(cid)}" +
                "&redirect_uri=${Uri.encode(targetRedirect)}"
        }
    }

    private fun generateCodeVerifier(): String {
        val bytes = ByteArray(48)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }

    private fun createCodeChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }

    fun saveCustomCredentials(clientId: String, clientSecret: String) {
        val cleanId = clientId.trim()
        val cleanSecret = clientSecret.trim()
        _customClientId.value = cleanId
        _customClientSecret.value = cleanSecret
        prefs.edit()
            .putString(KEY_CLIENT_ID, cleanId)
            .putString(KEY_CLIENT_SECRET, cleanSecret)
            .apply()
    }

    fun updateOptions(transform: (SimklOptionsConfig) -> SimklOptionsConfig) {
        val updated = transform(_options.value)
        _options.value = updated
        prefs.edit().putString(KEY_OPTIONS, json.encodeToString(updated)).apply()
    }

    suspend fun exchangeAuthCode(
        code: String,
        redirectUri: String? = null,
    ): Result<SimklAccountProfile> = withContext(Dispatchers.IO) {
        val cid = effectiveClientId()
        if (cid.isBlank()) {
            return@withContext Result.Error("Missing Simkl Client ID")
        }
        val secret = effectiveClientSecret()
        val verifier = prefs.getString(KEY_PKCE_VERIFIER, "").orEmpty()
        runCatching {
            val req = if (secret.isBlank()) {
                val form = FormBody.Builder()
                    .add("grant_type", "authorization_code")
                    .add("client_id", cid)
                    .add("code", code.trim())
                    .add("redirect_uri", redirectUri ?: REDIRECT_URI_PKCE)
                    .apply {
                        if (verifier.isNotBlank()) add("code_verifier", verifier)
                    }
                    .build()
                Request.Builder()
                    .url("https://api.simkl.com/oauth2/token")
                    .header("Accept", "application/json")
                    .post(form)
                    .build()
            } else {
                val payload = JSONObject()
                    .put("code", code.trim())
                    .put("client_id", cid)
                    .put("client_secret", secret)
                    .put("redirect_uri", redirectUri ?: REDIRECT_URI_APP)
                    .put("grant_type", "authorization_code")
                Request.Builder()
                    .url("https://api.simkl.com/oauth/token")
                    .header("Content-Type", "application/json")
                    .post(payload.toString().toRequestBody(jsonMediaType))
                    .build()
            }
            val bodyStr = client.newCall(req).execute().use { resp ->
                val raw = resp.body.string()
                check(resp.isSuccessful) { "Simkl auth failed (${resp.code}): $raw" }
                raw
            }
            val tokenJson = JSONObject(bodyStr)
            val token = tokenJson.optString("access_token")
            check(token.isNotBlank()) { "Simkl returned empty access token" }
            val refresh = tokenJson.optString("refresh_token")
            prefs.edit().apply {
                remove(KEY_PKCE_VERIFIER)
                if (refresh.isNotBlank()) putString(KEY_REFRESH_TOKEN, refresh)
            }.apply()
            signInWithAccessToken(token)
        }.fold(
            onSuccess = { it },
            onFailure = { Result.Error(it.message ?: "Simkl token exchange failed") }
        )
    }

    private fun refreshAccessTokenSync(): Boolean {
        val refresh = prefs.getString(KEY_REFRESH_TOKEN, "").orEmpty()
        val cid = effectiveClientId()
        if (refresh.isBlank() || cid.isBlank()) return false
        return runCatching {
            val form = FormBody.Builder()
                .add("grant_type", "refresh_token")
                .add("client_id", cid)
                .add("refresh_token", refresh)
                .build()
            val req = Request.Builder()
                .url("https://api.simkl.com/oauth2/token")
                .header("Accept", "application/json")
                .post(form)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use false
                val obj = JSONObject(resp.body.string())
                val newAccess = obj.optString("access_token")
                if (newAccess.isBlank()) return@use false
                val newRefresh = obj.optString("refresh_token")
                _accessToken.value = newAccess
                prefs.edit().apply {
                    putString(KEY_ACCESS_TOKEN, newAccess)
                    if (newRefresh.isNotBlank()) putString(KEY_REFRESH_TOKEN, newRefresh)
                }.apply()
                true
            }
        }.getOrDefault(false)
    }

    suspend fun signInWithAccessToken(rawToken: String): Result<SimklAccountProfile> =
        withContext(Dispatchers.IO) {
            val token = rawToken.trim()
            if (token.isBlank()) return@withContext Result.Error("Token cannot be blank")
            _accessToken.value = token
            prefs.edit().putString(KEY_ACCESS_TOKEN, token).apply()
            val infoRes = fetchUserInfo()
            if (infoRes is Result.Success) {
                refreshAllLists()
            } else {
                _accessToken.value = ""
                prefs.edit().remove(KEY_ACCESS_TOKEN).apply()
            }
            infoRes
        }

    fun logout() {
        _accessToken.value = ""
        _profile.value = null
        _movieList.value = emptyList()
        _seriesList.value = emptyList()
        _animeList.value = emptyList()
        prefs.edit()
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_PKCE_VERIFIER)
            .remove(KEY_PROFILE)
            .remove(KEY_CACHE_MOVIES)
            .remove(KEY_CACHE_SERIES)
            .remove(KEY_CACHE_ANIME)
            .apply()
    }

    fun clearLocalCache() {
        _movieList.value = emptyList()
        _seriesList.value = emptyList()
        _animeList.value = emptyList()
        prefs.edit()
            .remove(KEY_CACHE_MOVIES)
            .remove(KEY_CACHE_SERIES)
            .remove(KEY_CACHE_ANIME)
            .apply()
    }

    suspend fun fetchUserInfo(): Result<SimklAccountProfile> = withContext(Dispatchers.IO) {
        var token = _accessToken.value
        val cid = effectiveClientId()
        if (token.isBlank()) return@withContext Result.Error("Not signed in to Simkl")
        if (cid.isBlank()) return@withContext Result.Error("Simkl Client ID missing")
        runCatching {
            fun buildSettingsRequest(authToken: String) = Request.Builder()
                .url("https://api.simkl.com/users/settings")
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer $authToken")
                .header("simkl-api-key", cid)
                .post("{}".toRequestBody(jsonMediaType))
                .build()

            val settingsJson = client.newCall(buildSettingsRequest(token)).execute().use { resp ->
                if (resp.code == 401 && refreshAccessTokenSync()) {
                    token = _accessToken.value
                    client.newCall(buildSettingsRequest(token)).execute().use { retryResp ->
                        check(retryResp.isSuccessful) { "Simkl settings failed (${retryResp.code})" }
                        JSONObject(retryResp.body.string())
                    }
                } else {
                    check(resp.isSuccessful) { "Simkl settings failed (${resp.code})" }
                    JSONObject(resp.body.string())
                }
            }
            val accountId = settingsJson.optJSONObject("account")?.opt("id")?.toString().orEmpty()
            val userObj = settingsJson.optJSONObject("user")
            val userName = userObj?.optString("name").orEmpty().ifBlank { "Simkl User" }
            val avatar = userObj?.optString("avatar")?.takeIf { it.isNotBlank() && it != "null" }
            val bio = userObj?.optString("bio")?.takeIf { it.isNotBlank() && it != "null" }

            var moviesComp = 0
            var showsComp = 0
            var animeComp = 0
            var totalEps = 0
            var totalMins = 0
            if (accountId.isNotBlank()) {
                runCatching {
                    val statsReq = Request.Builder()
                        .url("https://api.simkl.com/users/$accountId/stats")
                        .header("Content-Type", "application/json")
                        .header("Authorization", "Bearer $token")
                        .header("simkl-api-key", cid)
                        .post("{}".toRequestBody(jsonMediaType))
                        .build()
                    client.newCall(statsReq).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val stats = JSONObject(resp.body.string())
                            val mv = stats.optJSONObject("movies")?.optJSONObject("completed")
                            val tv = stats.optJSONObject("tv")?.optJSONObject("completed")
                            val an = stats.optJSONObject("anime")?.optJSONObject("completed")
                            moviesComp = mv?.optInt("count", 0) ?: 0
                            showsComp = tv?.optInt("count", 0) ?: 0
                            animeComp = an?.optInt("count", 0) ?: 0
                            totalMins = stats.optInt("total_mins", 0)
                            totalEps = (tv?.optInt("watched_episodes_count", 0) ?: 0) +
                                (an?.optInt("watched_episodes_count", 0) ?: 0)
                        }
                    }
                }
            }
            val prof = SimklAccountProfile(
                id = accountId,
                name = userName,
                avatarUrl = avatar,
                coverUrl = accountId.takeIf { it.isNotBlank() }?.let {
                    "https://api.simkl.com/users/recently-watched-background/$it"
                },
                bio = bio,
                moviesCompleted = moviesComp,
                showsCompleted = showsComp,
                animeCompleted = animeComp,
                episodesWatched = totalEps,
                minutesWatched = totalMins,
            )
            _profile.value = prof
            prefs.edit().putString(KEY_PROFILE, json.encodeToString(prof)).apply()
            prof
        }.fold(
            onSuccess = { Result.Success(it) },
            onFailure = { Result.Error(it.message ?: "Failed fetching Simkl profile") }
        )
    }

    suspend fun refreshAllLists(): Result<Unit> = withContext(Dispatchers.IO) {
        val token = _accessToken.value
        val cid = effectiveClientId()
        if (token.isBlank() || cid.isBlank()) {
            return@withContext Result.Error("Simkl session or Client ID missing")
        }
        _isSyncingLists.value = true
        try {
            coroutineScope {
                val mvDef = async { fetchUserCategoryList("movies", token, cid) }
                val tvDef = async { fetchUserCategoryList("shows", token, cid) }
                val anDef = async { fetchUserCategoryList("anime", token, cid) }

                val movies = mvDef.await()
                val shows = tvDef.await()
                val anime = anDef.await()

                _movieList.value = movies
                _seriesList.value = shows
                _animeList.value = anime

                prefs.edit()
                    .putString(KEY_CACHE_MOVIES, json.encodeToString(movies))
                    .putString(KEY_CACHE_SERIES, json.encodeToString(shows))
                    .putString(KEY_CACHE_ANIME, json.encodeToString(anime))
                    .apply()
            }
            Result.Success(Unit)
        } catch (t: Throwable) {
            Result.Error(t.message ?: "Failed syncing Simkl library")
        } finally {
            _isSyncingLists.value = false
        }
    }

    private fun fetchUserCategoryList(category: String, token: String, cid: String): List<SimklTrackedEntry> {
        val req = Request.Builder()
            .url("https://api.simkl.com/sync/all-items/$category")
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer $token")
            .header("simkl-api-key", cid)
            .get()
            .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val obj = JSONObject(resp.body.string())
            val arr = obj.optJSONArray(category) ?: return emptyList()
            val isMovie = category == "movies"
            val itemObjKey = when (category) {
                "movies" -> "movie"
                "anime" -> "show"
                else -> "show"
            }
            buildList {
                for (i in 0 until arr.length()) {
                    val row = arr.optJSONObject(i) ?: continue
                    val itemObj = row.optJSONObject(itemObjKey) ?: continue
                    val ids = itemObj.optJSONObject("ids") ?: continue
                    val simklId = ids.opt("simkl")?.toString().orEmpty()
                    if (simklId.isBlank() || simklId == "null") continue
                    val posterId = itemObj.optString("poster").takeIf { it.isNotBlank() && it != "null" }
                    val rawStatus = row.optString("status")
                    val alStatus = simklStatusToAl(rawStatus)
                    val totalEps = if (isMovie) 1 else (
                        row.optInt("total_episodes_count", 0).takeIf { it > 0 }
                            ?: row.optInt("total_episodes", 0).takeIf { it > 0 }
                            ?: row.optInt("episodes_count", 0).takeIf { it > 0 }
                    )
                    val progress = if (isMovie) {
                        if (alStatus == "COMPLETED") 1 else 0
                    } else {
                        row.optInt("watched_episodes_count", 0)
                    }
                    val rawUserScore = row.optDouble("user_rating", Double.NaN)
                        .takeIf { !it.isNaN() && it > 0.0 }
                        ?.let { (it * 10.0).roundToInt().coerceIn(0, 100) }
                    val simklRating = itemObj.optJSONObject("ratings")?.optJSONObject("simkl")
                        ?.opt("rating")?.toString()?.takeIf { it != "null" && it.isNotBlank() }
                    val year = itemObj.opt("year")?.toString()?.toIntOrNull()
                    add(
                        SimklTrackedEntry(
                            simklId = simklId,
                            isMovie = isMovie,
                            isAnimeType = category == "anime",
                            title = itemObj.optString("title").ifBlank { "Untitled" },
                            posterUrl = formatSimklPoster(posterId),
                            status = alStatus,
                            progress = progress,
                            totalEpisodes = totalEps,
                            score = rawUserScore,
                            rating = simklRating,
                            year = year,
                            updatedAtMs = System.currentTimeMillis() - i * 1000L,
                        )
                    )
                }
            }
        }
    }

    suspend fun fetchTrendingMovies(): Result<List<SimklMediaItem>> =
        fetchTrendingList(isMovie = true, path = "movies/trending?extended=overview&perPage=20")

    suspend fun fetchTrendingShows(): Result<List<SimklMediaItem>> =
        fetchTrendingList(isMovie = false, path = "tv/trending?extended=overview")

    suspend fun fetchTrendingAnime(): Result<List<SimklMediaItem>> =
        fetchTrendingList(isMovie = false, path = "anime/trending?extended=overview", isAnime = true)

    suspend fun fetchPopularByCountry(isMovie: Boolean, country: String): Result<List<SimklMediaItem>> {
        val path = if (isMovie) {
            "movies/genres/all/all-types/$country/all-years/rank?extended=overview&limit=20"
        } else {
            "tv/genres/all/all-types/$country/all-networks/all-years/rank?extended=overview&limit=20"
        }
        return fetchTrendingList(isMovie = isMovie, path = path)
    }

    private suspend fun fetchTrendingList(
        isMovie: Boolean,
        path: String,
        isAnime: Boolean = false,
    ): Result<List<SimklMediaItem>> = withContext(Dispatchers.IO) {
        val cid = effectiveClientId()
        if (cid.isBlank()) {
            return@withContext Result.Error("Add your Simkl Client ID in Settings → Tracking Settings → Simkl")
        }
        val sep = if ('?' in path) '&' else '?'
        val url = "https://api.simkl.com/$path${sep}client_id=${Uri.encode(cid)}"
        runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", ExtensionMediaItem.DEFAULT_USER_AGENT)
                .header("simkl-api-key", cid)
                .get()
                .build()
            val raw = client.newCall(req).execute().use { resp ->
                check(resp.isSuccessful) { "Simkl HTTP ${resp.code}" }
                resp.body.string()
            }
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    parseSimklMediaObject(obj, isMovie = isMovie, isAnime = isAnime)?.let(::add)
                }
            }
        }.fold(
            onSuccess = { Result.Success(it) },
            onFailure = { Result.Error(it.message ?: "Failed loading Simkl list") }
        )
    }

    suspend fun searchMedia(
        category: String, // "tv", "movies", "anime"
        query: String,
        page: Int = 1,
    ): Result<List<SimklMediaItem>> = withContext(Dispatchers.IO) {
        val cid = effectiveClientId()
        if (cid.isBlank()) {
            return@withContext Result.Error("Add your Simkl Client ID in Settings → Tracking Settings → Simkl")
        }
        val url = "https://api.simkl.com/search/$category?q=${Uri.encode(query.trim())}&extended=full&page=$page&limit=25&client_id=${Uri.encode(cid)}"
        runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", ExtensionMediaItem.DEFAULT_USER_AGENT)
                .header("simkl-api-key", cid)
                .get()
                .build()
            val raw = client.newCall(req).execute().use { resp ->
                check(resp.isSuccessful) { "Simkl search HTTP ${resp.code}" }
                resp.body.string()
            }
            val arr = JSONArray(raw)
            val isMovie = category == "movies" || category == "movie"
            val isAnime = category == "anime"
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    parseSimklSearchItem(obj, fallbackMovie = isMovie, fallbackAnime = isAnime)?.let(::add)
                }
            }
        }.fold(
            onSuccess = { Result.Success(it) },
            onFailure = { Result.Error(it.message ?: "Simkl search failed") }
        )
    }

    suspend fun findBestMatch(title: String, includeMovies: Boolean, includeTv: Boolean): SimklMediaItem? {
        val variants = TitleFuzzyMatcher.searchVariants(title).take(3)
        val categories = buildList {
            if (includeTv) add("tv")
            if (includeMovies) add("movies")
            if (!includeTv && !includeMovies) add("anime")
        }
        var bestItem: SimklMediaItem? = null
        var bestScore = 0f
        for (q in variants) {
            val results: List<SimklMediaItem> = coroutineScope {
                categories.map { cat ->
                    async { (searchMedia(cat, q, page = 1) as? Result.Success)?.data.orEmpty() }
                }.flatMap { it.await() }
            }
            for (item in results) {
                val names = listOfNotNull(item.title, item.romajiTitle)
                val s = TitleFuzzyMatcher.bestScore(listOf(title), names)
                if (s > bestScore) {
                    bestScore = s
                    bestItem = item
                }
            }
            if (bestScore >= 0.85f) break
        }
        return bestItem?.takeIf { bestScore >= 0.45f }
    }

    suspend fun fetchDetails(simklId: String, isMovie: Boolean): Result<SimklMediaItem> =
        withContext(Dispatchers.IO) {
            val cid = effectiveClientId()
            if (cid.isBlank()) {
                return@withContext Result.Error("Add your Simkl Client ID in Settings → Tracking Settings → Simkl")
            }
            val endpoint = if (isMovie) "movies" else "tv"
            runCatching {
                val detailReq = Request.Builder()
                    .url("https://api.simkl.com/$endpoint/$simklId?extended=full&client_id=${Uri.encode(cid)}")
                    .header("User-Agent", ExtensionMediaItem.DEFAULT_USER_AGENT)
                    .header("simkl-api-key", cid)
                    .get()
                    .build()
                val obj = client.newCall(detailReq).execute().use { resp ->
                    check(resp.isSuccessful) { "Simkl details failed (${resp.code})" }
                    JSONObject(resp.body.string())
                }

                val epsList = mutableListOf<SimklEpisode>()
                if (!isMovie) {
                    runCatching {
                        val epReq = Request.Builder()
                            .url("https://api.simkl.com/tv/episodes/$simklId?client_id=${Uri.encode(cid)}")
                            .header("User-Agent", ExtensionMediaItem.DEFAULT_USER_AGENT)
                            .header("simkl-api-key", cid)
                            .get()
                            .build()
                        client.newCall(epReq).execute().use { epResp ->
                            if (epResp.isSuccessful) {
                                val epArr = JSONArray(epResp.body.string())
                                for (i in 0 until epArr.length()) {
                                    val ep = epArr.optJSONObject(i) ?: continue
                                    val epType = ep.optString("type").lowercase()
                                    if (epType == "special") continue
                                    val num = ep.optInt("episode", i + 1)
                                    val seasonNum = ep.optInt("season", 1)
                                    val epTitle = ep.optString("title").ifBlank { "Episode $num" }
                                    val img = ep.optString("img").takeIf { it.isNotBlank() && it != "null" }
                                    epsList += SimklEpisode(
                                        number = num,
                                        season = seasonNum,
                                        title = epTitle,
                                        description = ep.optString("description"),
                                        thumbnailUrl = img?.let { "https://simkl.in/episodes/${it}_c.jpg" },
                                        airDate = ep.optString("date").takeIf { it.isNotBlank() },
                                    )
                                }
                            }
                        }
                    }
                }
                parseSimklMediaObject(obj, isMovie = isMovie, episodes = epsList)
                    ?: error("Could not parse Simkl media object")
            }.fold(
                onSuccess = { Result.Success(it) },
                onFailure = { Result.Error(it.message ?: "Failed loading Simkl details") }
            )
        }

    fun findTrackedEntry(simklId: String, isMovie: Boolean): SimklTrackedEntry? {
        val list = if (isMovie) _movieList.value else (_seriesList.value + _animeList.value)
        return list.firstOrNull { it.simklId == simklId }
    }

    suspend fun updateListEntry(
        simklId: String,
        isMovie: Boolean,
        status: String? = null,
        progress: Int? = null,
        score: Int? = null, // 0..100 scale
        season: Int = 1,
        mediaMeta: SimklMediaItem? = null,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val token = _accessToken.value
        val cid = effectiveClientId()
        if (token.isBlank() || cid.isBlank()) {
            return@withContext Result.Error("Sign in to Simkl inside Tracking Settings first")
        }
        runCatching {
            val listKey = if (isMovie) "movies" else "shows"
            if (status != null) {
                val simklTo = alStatusToSimkl(status)
                val body = JSONObject().put(
                    listKey,
                    JSONArray().put(
                        JSONObject()
                            .put("to", simklTo)
                            .put("ids", JSONObject().put("simkl", simklId))
                    )
                )
                postSimklJson("sync/add-to-list", body, token, cid)
            }
            if (progress != null && progress > 0 && status != "PLANNING") {
                val historyBody = if (isMovie) {
                    JSONObject().put(
                        "movies",
                        JSONArray().put(
                            JSONObject().put("ids", JSONObject().put("simkl", simklId))
                        )
                    )
                } else {
                    val epsArr = JSONArray().apply {
                        for (ep in 1..progress) put(JSONObject().put("number", ep))
                    }
                    JSONObject().put(
                        "shows",
                        JSONArray().put(
                            JSONObject()
                                .put("ids", JSONObject().put("simkl", simklId))
                                .put(
                                    "seasons",
                                    JSONArray().put(
                                        JSONObject()
                                            .put("number", season.coerceAtLeast(1))
                                            .put("episodes", epsArr)
                                    )
                                )
                        )
                    )
                }
                postSimklJson("sync/history", historyBody, token, cid)
            }
            if (score != null && score > 0) {
                val rating10 = (score / 10.0).roundToInt().coerceIn(1, 10)
                val ratingBody = JSONObject().put(
                    listKey,
                    JSONArray().put(
                        JSONObject()
                            .put("rating", rating10)
                            .put("ids", JSONObject().put("simkl", simklId))
                    )
                )
                postSimklJson("sync/ratings", ratingBody, token, cid)
            }

            // Optimistic update + live refresh
            val existing = findTrackedEntry(simklId, isMovie)
            val newEntry = SimklTrackedEntry(
                simklId = simklId,
                isMovie = isMovie,
                isAnimeType = mediaMeta?.isAnimeType ?: existing?.isAnimeType ?: false,
                title = mediaMeta?.title ?: existing?.title ?: "Title",
                posterUrl = mediaMeta?.posterUrl ?: existing?.posterUrl,
                status = status ?: existing?.status ?: _options.value.defaultWatchlistStatus,
                progress = progress ?: existing?.progress ?: 0,
                totalEpisodes = mediaMeta?.totalEpisodes ?: existing?.totalEpisodes,
                score = score ?: existing?.score,
                rating = mediaMeta?.rating ?: existing?.rating,
                year = mediaMeta?.year ?: existing?.year,
                updatedAtMs = System.currentTimeMillis(),
            )
            upsertLocalEntry(newEntry)
            refreshAllLists()
            Unit
        }.fold(
            onSuccess = { Result.Success(Unit) },
            onFailure = { Result.Error(it.message ?: "Failed syncing to Simkl") }
        )
    }

    suspend fun removeListEntry(simklId: String, isMovie: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            val token = _accessToken.value
            val cid = effectiveClientId()
            if (token.isBlank() || cid.isBlank()) return@withContext Result.Error("Not signed in to Simkl")
            runCatching {
                val listKey = if (isMovie) "movies" else "shows"
                val body = JSONObject().put(
                    listKey,
                    JSONArray().put(JSONObject().put("ids", JSONObject().put("simkl", simklId)))
                )
                postSimklJson("sync/history/remove", body, token, cid)
                if (isMovie) {
                    _movieList.value = _movieList.value.filterNot { it.simklId == simklId }
                } else {
                    _seriesList.value = _seriesList.value.filterNot { it.simklId == simklId }
                    _animeList.value = _animeList.value.filterNot { it.simklId == simklId }
                }
                refreshAllLists()
                Unit
            }.fold(
                onSuccess = { Result.Success(Unit) },
                onFailure = { Result.Error(it.message ?: "Failed removing entry") }
            )
        }

    suspend fun syncEpisodeProgressBySyntheticId(mediaId: Int, episodeNumber: Int) {
        val (simklId, isMovie) = resolveSyntheticMediaId(mediaId) ?: return
        val cfg = _options.value
        if (!cfg.autoSyncProgress) return
        val targetStatus = if (isMovie && cfg.autoCompleteMovies) "COMPLETED" else "CURRENT"
        updateListEntry(
            simklId = simklId,
            isMovie = isMovie,
            status = targetStatus,
            progress = episodeNumber.coerceAtLeast(1),
        )
    }

    private fun postSimklJson(endpoint: String, body: JSONObject, token: String, cid: String) {
        val req = Request.Builder()
            .url("https://api.simkl.com/$endpoint")
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer $token")
            .header("simkl-api-key", cid)
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()
        client.newCall(req).execute().use { resp ->
            check(resp.isSuccessful) { "Simkl $endpoint failed (${resp.code})" }
        }
    }

    private fun upsertLocalEntry(entry: SimklTrackedEntry) {
        if (entry.isMovie) {
            _movieList.value = listOf(entry) + _movieList.value.filterNot { it.simklId == entry.simklId }
        } else if (entry.isAnimeType) {
            _animeList.value = listOf(entry) + _animeList.value.filterNot { it.simklId == entry.simklId }
        } else {
            _seriesList.value = listOf(entry) + _seriesList.value.filterNot { it.simklId == entry.simklId }
        }
    }

    private fun parseSimklMediaObject(
        obj: JSONObject,
        isMovie: Boolean,
        isAnime: Boolean = false,
        episodes: List<SimklEpisode> = emptyList(),
    ): SimklMediaItem? {
        val ids = obj.optJSONObject("ids")
        val id = ids?.opt("simkl_id")?.toString()?.takeIf { it != "null" && it.isNotBlank() }
            ?: ids?.opt("simkl")?.toString()?.takeIf { it != "null" && it.isNotBlank() }
            ?: obj.opt("id")?.toString()?.substringBefore('*')?.takeIf { it != "null" && it.isNotBlank() }
            ?: return null
        val posterId = obj.optString("poster").takeIf { it.isNotBlank() && it != "null" }
        val fanartId = obj.optString("fanart").takeIf { it.isNotBlank() && it != "null" }
        val rawTitle = obj.optString("title").ifBlank { obj.optString("en_title").ifBlank { "Untitled" } }
        val enTitle = obj.optString("en_title").takeIf { it.isNotBlank() && it != "null" }
        val displayTitle = if (_options.value.preferEnglishTitles && enTitle != null) enTitle else rawTitle

        val genresList = mutableListOf<String>()
        obj.optJSONArray("genres")?.let { gArr ->
            for (i in 0 until gArr.length()) {
                val g = gArr.optString(i).trim()
                if (g.isNotBlank()) genresList += g
            }
        }
        val ratings = obj.optJSONObject("ratings")
        val ratingStr = ratings?.optJSONObject("simkl")?.opt("rating")?.toString()
            ?.takeIf { it.isNotBlank() && it != "null" }
            ?: ratings?.optJSONObject("imdb")?.opt("rating")?.toString()
                ?.takeIf { it.isNotBlank() && it != "null" }
        val runtimeStr = obj.opt("runtime")?.toString()?.takeIf { it.isNotBlank() && it != "0" && it != "null" }
            ?.let { if (it.contains("min")) it else "$it min" } ?: ""
        val netOrDir = if (isMovie) {
            obj.optString("director").takeIf { it.isNotBlank() && it != "null" } ?: ""
        } else {
            obj.optString("network").takeIf { it.isNotBlank() && it != "null" } ?: ""
        }
        val epCount = obj.optInt("total_episodes", 0).takeIf { it > 0 }
            ?: obj.optInt("ep_count", 0).takeIf { it > 0 }
            ?: episodes.size.takeIf { it > 0 }

        return SimklMediaItem(
            simklId = id,
            isMovie = isMovie,
            isAnimeType = isAnime || obj.optString("endpoint_type") == "anime",
            title = displayTitle,
            romajiTitle = rawTitle,
            overview = obj.optString("overview").takeIf { it != "null" }.orEmpty(),
            posterUrl = formatSimklPoster(posterId),
            coverUrl = fanartId?.let { "https://simkl.in/fanart/${it}_w.webp" } ?: formatSimklPoster(posterId),
            status = formatSimklStatus(obj.optString("status")),
            format = obj.optString("show_type").ifBlank { if (isMovie) "Movie" else "TV" },
            year = obj.opt("year")?.toString()?.toIntOrNull(),
            releasedDate = obj.optString("released").ifBlank { obj.optString("first_aired") },
            duration = runtimeStr,
            networkOrDirector = netOrDir,
            rating = ratingStr,
            rank = obj.opt("rank")?.toString()?.takeIf { it.isNotBlank() && it != "0" && it != "null" },
            totalEpisodes = epCount,
            genres = genresList,
            episodes = episodes,
        )
    }

    private fun parseSimklSearchItem(
        obj: JSONObject,
        fallbackMovie: Boolean,
        fallbackAnime: Boolean,
    ): SimklMediaItem? {
        val endpoint = obj.optString("endpoint_type").lowercase()
        val isMovie = when (endpoint) {
            "movies", "movie" -> true
            "tv", "shows" -> false
            else -> fallbackMovie
        }
        val isAnime = endpoint == "anime" || fallbackAnime
        return parseSimklMediaObject(obj, isMovie = isMovie, isAnime = isAnime)
    }

    private fun formatSimklPoster(posterId: String?): String? {
        if (posterId.isNullOrBlank()) return null
        return if (posterId.startsWith("http")) posterId else "https://simkl.in/posters/${posterId}_m.jpg"
    }

    private fun formatSimklStatus(raw: String): String = when (raw.lowercase().trim()) {
        "airing", "returning series" -> "Releasing"
        "ended" -> "Finished"
        "released" -> "Released"
        "canceled", "cancelled" -> "Cancelled"
        "in production", "post production", "pilot" -> "Upcoming"
        else -> raw.ifBlank { "Unknown" }
    }

    private fun loadCachedProfile(): SimklAccountProfile? {
        val raw = prefs.getString(KEY_PROFILE, null) ?: return null
        return runCatching { json.decodeFromString<SimklAccountProfile>(raw) }.getOrNull()
    }

    private fun loadOptions(): SimklOptionsConfig {
        val raw = prefs.getString(KEY_OPTIONS, null) ?: return SimklOptionsConfig()
        return runCatching { json.decodeFromString<SimklOptionsConfig>(raw) }.getOrDefault(SimklOptionsConfig())
    }

    private fun loadCachedList(key: String): List<SimklTrackedEntry> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<SimklTrackedEntry>>(raw) }.getOrDefault(emptyList())
    }

    companion object {
        fun resolveSyntheticMediaId(mediaId: Int): Pair<String, Boolean>? =
            SimklMediaItem.lookupSynthetic(mediaId)

        const val REDIRECT_URI_APP = "anisync://simkl-auth"
        const val REDIRECT_URI_PKCE = "com.kotatsu.deepsync://oauth/simkl"
        const val REDIRECT_URI_WEB = "https://ryanyuuki.github.io/anymex-login/"
        private const val DEFAULT_PUBLIC_SIMKL_CLIENT_ID =
            "78084c0f09bc5cfefd51c0f54335dcfd69ddda17f9a3c020cef8e71c0ad2e1bd"
        private const val KEY_ACCESS_TOKEN = "simkl_access_token"
        private const val KEY_REFRESH_TOKEN = "simkl_refresh_token"
        private const val KEY_PKCE_VERIFIER = "simkl_pkce_verifier"
        private const val KEY_CLIENT_ID = "simkl_client_id"
        private const val KEY_CLIENT_SECRET = "simkl_client_secret"
        private const val KEY_PROFILE = "simkl_profile_json"
        private const val KEY_OPTIONS = "simkl_options_json"
        private const val KEY_CACHE_MOVIES = "simkl_cache_movies_json"
        private const val KEY_CACHE_SERIES = "simkl_cache_series_json"
        private const val KEY_CACHE_ANIME = "simkl_cache_anime_json"

        fun simklStatusToAl(raw: String): String = when (raw.lowercase().trim()) {
            "watching" -> "CURRENT"
            "completed" -> "COMPLETED"
            "hold" -> "PAUSED"
            "notinteresting", "dropped" -> "DROPPED"
            "plantowatch" -> "PLANNING"
            else -> "PLANNING"
        }

        fun alStatusToSimkl(al: String): String = when (al.uppercase()) {
            "CURRENT" -> "watching"
            "COMPLETED" -> "completed"
            "PAUSED" -> "hold"
            "DROPPED" -> "dropped"
            "PLANNING" -> "plantowatch"
            else -> "plantowatch"
        }
    }
}
