package com.anisync.android.tracker

import android.content.Context
import com.anisync.android.domain.LibraryEntry
import com.anisync.android.domain.Result
import com.anisync.android.extension.AppContentMode
import com.anisync.android.extension.TitleFuzzyMatcher
import com.anisync.android.extension.TrackerProvider
import com.anisync.android.presentation.discover.DiscoverSection
import com.anisync.android.simkl.SimklRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Unified Multi-Tracker Metadata & Library Repository integrating Yugen's 6 tracking services:
 * AniList (delegated to native repo), Kitsu, MyAnimeList (MAL), MangaBaka, Shikimori, and Simkl.
 */
@Singleton
class TrackerHubRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    val simklRepository: SimklRepository,
) {
    private val prefs = context.getSharedPreferences("yugen_trackers_store", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _optionsMap = MutableStateFlow(loadOptionsMap())
    val optionsMap: StateFlow<Map<TrackerProvider, TrackerServiceOptions>> = _optionsMap.asStateFlow()

    private val _profilesMap = MutableStateFlow(loadProfilesMap())
    val profilesMap: StateFlow<Map<TrackerProvider, TrackerAccountProfile?>> = _profilesMap.asStateFlow()

    private val _librariesMap = MutableStateFlow(loadLibrariesMap())
    val librariesMap: StateFlow<Map<TrackerProvider, List<TrackerUserEntry>>> = _librariesMap.asStateFlow()

    private val _syncingProviders = MutableStateFlow<Set<TrackerProvider>>(emptySet())
    val syncingProviders: StateFlow<Set<TrackerProvider>> = _syncingProviders.asStateFlow()

    private fun optionsFor(provider: TrackerProvider): TrackerServiceOptions =
        _optionsMap.value[provider] ?: TrackerServiceOptions()

    private val malClient = MalTrackerClient(client, prefs) { optionsFor(TrackerProvider.MAL) }
    private val kitsuClient = KitsuTrackerClient(client, prefs) { optionsFor(TrackerProvider.KITSU) }
    private val mangabakaClient = MangaBakaTrackerClient(client, prefs) { optionsFor(TrackerProvider.MANGABAKA) }
    private val shikimoriClient = ShikimoriTrackerClient(client, prefs) { optionsFor(TrackerProvider.SHIKIMORI) }

    fun options(provider: TrackerProvider): TrackerServiceOptions = optionsFor(provider)

    fun updateOptions(provider: TrackerProvider, transform: (TrackerServiceOptions) -> TrackerServiceOptions) {
        val current = _optionsMap.value.toMutableMap()
        val updated = transform(current[provider] ?: TrackerServiceOptions())
        current[provider] = updated
        _optionsMap.value = current
        prefs.edit().putString("opts_${provider.name}", json.encodeToString(updated)).apply()
    }

    fun isLoggedIn(provider: TrackerProvider): Boolean = when (provider) {
        TrackerProvider.SIMKL -> simklRepository.isLoggedIn
        TrackerProvider.MAL -> malClient.accessToken().isNotBlank()
        TrackerProvider.KITSU -> kitsuClient.accessToken().isNotBlank()
        TrackerProvider.MANGABAKA -> mangabakaClient.accessToken().isNotBlank()
        TrackerProvider.SHIKIMORI -> shikimoriClient.accessToken().isNotBlank()
        TrackerProvider.ANILIST -> false
    }

    fun buildAuthorizeUrl(provider: TrackerProvider): String? = when (provider) {
        TrackerProvider.MAL -> malClient.buildAuthorizeUrl()
        TrackerProvider.MANGABAKA -> mangabakaClient.buildAuthorizeUrl()
        TrackerProvider.SHIKIMORI -> shikimoriClient.buildAuthorizeUrl()
        TrackerProvider.SIMKL -> simklRepository.buildAuthorizeUrl()
        TrackerProvider.KITSU, TrackerProvider.ANILIST -> null
    }

    suspend fun exchangeAuthCode(provider: TrackerProvider, code: String): Result<TrackerAccountProfile> =
        withContext(Dispatchers.IO) {
            val res = when (provider) {
                TrackerProvider.MAL -> malClient.exchangeCode(code)
                TrackerProvider.MANGABAKA -> mangabakaClient.exchangeCode(code)
                TrackerProvider.SHIKIMORI -> shikimoriClient.exchangeCode(code)
                else -> Result.Error("${provider.label} does not use OAuth code flow")
            }
            if (res is Result.Success) {
                saveProfile(provider, res.data)
                refreshLibrary(provider)
            }
            res
        }

    suspend fun loginKitsu(username: String, password: String): Result<TrackerAccountProfile> =
        withContext(Dispatchers.IO) {
            val res = kitsuClient.loginWithPassword(username, password)
            if (res is Result.Success) {
                saveProfile(TrackerProvider.KITSU, res.data)
                refreshLibrary(TrackerProvider.KITSU)
            }
            res
        }

    fun logout(provider: TrackerProvider) {
        when (provider) {
            TrackerProvider.MAL -> malClient.logout()
            TrackerProvider.KITSU -> kitsuClient.logout()
            TrackerProvider.MANGABAKA -> mangabakaClient.logout()
            TrackerProvider.SHIKIMORI -> shikimoriClient.logout()
            TrackerProvider.SIMKL -> simklRepository.logout()
            TrackerProvider.ANILIST -> Unit
        }
        saveProfile(provider, null)
        saveLibrary(provider, emptyList())
    }

    fun clearLocalCache(provider: TrackerProvider) {
        if (provider == TrackerProvider.SIMKL) {
            simklRepository.clearLocalCache()
        } else {
            saveLibrary(provider, emptyList())
        }
    }

    suspend fun refreshProfileAndLibrary(provider: TrackerProvider): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (provider == TrackerProvider.SIMKL) {
                val info = simklRepository.fetchUserInfo()
                if (info is Result.Error) return@withContext info
                val sync = simklRepository.refreshAllLists()
                return@withContext if (sync is Result.Success) Result.Success(Unit) else (sync as Result.Error)
            }
            val pRes = when (provider) {
                TrackerProvider.MAL -> malClient.fetchProfile()
                TrackerProvider.KITSU -> kitsuClient.fetchProfile()
                TrackerProvider.MANGABAKA -> mangabakaClient.fetchProfile()
                TrackerProvider.SHIKIMORI -> shikimoriClient.fetchProfile()
                else -> return@withContext Result.Success(Unit)
            }
            if (pRes is Result.Error) return@withContext pRes
            if (pRes is Result.Success) saveProfile(provider, pRes.data)
            refreshLibrary(provider)
        }

    suspend fun refreshLibrary(provider: TrackerProvider): Result<Unit> = withContext(Dispatchers.IO) {
        if (provider == TrackerProvider.SIMKL) {
            val res = simklRepository.refreshAllLists()
            return@withContext if (res is Result.Success) Result.Success(Unit) else (res as Result.Error)
        }
        if (provider == TrackerProvider.ANILIST) return@withContext Result.Success(Unit)
        _syncingProviders.value = _syncingProviders.value + provider
        try {
            val res = when (provider) {
                TrackerProvider.MAL -> malClient.fetchUserLibraries()
                TrackerProvider.KITSU -> kitsuClient.fetchUserLibraries()
                TrackerProvider.MANGABAKA -> mangabakaClient.fetchUserLibraries()
                TrackerProvider.SHIKIMORI -> shikimoriClient.fetchUserLibraries()
                else -> Result.Success(emptyList())
            }
            when (res) {
                is Result.Success -> {
                    saveLibrary(provider, res.data)
                    Result.Success(Unit)
                }
                is Result.Error -> res
            }
        } finally {
            _syncingProviders.value = _syncingProviders.value - provider
        }
    }

    suspend fun fetchCatalog(
        provider: TrackerProvider,
        section: DiscoverSection,
        mode: AppContentMode,
    ): Result<List<LibraryEntry>> = withContext(Dispatchers.IO) {
        if (!provider.supports(mode)) return@withContext Result.Success(emptyList())
        val itemsRes = when (provider) {
            TrackerProvider.MAL -> malClient.fetchCatalog(section, mode)
            TrackerProvider.KITSU -> kitsuClient.fetchCatalog(section, mode)
            TrackerProvider.MANGABAKA -> mangabakaClient.fetchCatalog(section, mode)
            TrackerProvider.SHIKIMORI -> shikimoriClient.fetchCatalog(section, mode)
            else -> Result.Success(emptyList())
        }
        when (itemsRes) {
            is Result.Success -> Result.Success(itemsRes.data.map { it.toLibraryEntry() })
            is Result.Error -> itemsRes
        }
    }

    suspend fun search(
        provider: TrackerProvider,
        query: String,
        mode: AppContentMode,
    ): Result<List<TrackerMediaItem>> = withContext(Dispatchers.IO) {
        if (!provider.supports(mode)) return@withContext Result.Success(emptyList())
        when (provider) {
            TrackerProvider.MAL -> malClient.search(query, mode)
            TrackerProvider.KITSU -> kitsuClient.search(query, mode)
            TrackerProvider.MANGABAKA -> mangabakaClient.search(query, mode)
            TrackerProvider.SHIKIMORI -> shikimoriClient.search(query, mode)
            else -> Result.Success(emptyList())
        }
    }

    suspend fun findBestMatch(
        provider: TrackerProvider,
        title: String,
        mode: AppContentMode,
    ): TrackerMediaItem? = withContext(Dispatchers.IO) {
        if (provider == TrackerProvider.SIMKL || provider == TrackerProvider.ANILIST || !provider.supports(mode)) {
            return@withContext null
        }
        val clean = title.trim()
        if (clean.isBlank()) return@withContext null
        val candidates = TitleFuzzyMatcher.searchVariants(clean).distinct().take(2)
        var best: TrackerMediaItem? = null
        var bestScore = 0f
        for (q in candidates) {
            val found = (search(provider, q, mode) as? Result.Success)?.data.orEmpty()
            for (item in found) {
                val sc = TitleFuzzyMatcher.bestScore(
                    listOf(clean),
                    listOfNotNull(item.title, item.altTitle) + item.synonyms,
                )
                if (sc > bestScore) {
                    bestScore = sc
                    best = item
                }
            }
            if (bestScore >= 0.85f) break
        }
        best?.takeIf { bestScore >= 0.42f }
    }

    suspend fun fetchDetails(
        provider: TrackerProvider,
        externalId: String,
        mode: AppContentMode,
    ): Result<TrackerMediaItem> = withContext(Dispatchers.IO) {
        when (provider) {
            TrackerProvider.MAL -> malClient.fetchDetails(externalId, mode)
            TrackerProvider.KITSU -> kitsuClient.fetchDetails(externalId, mode)
            TrackerProvider.MANGABAKA -> mangabakaClient.fetchDetails(externalId, mode)
            TrackerProvider.SHIKIMORI -> shikimoriClient.fetchDetails(externalId, mode)
            else -> Result.Error("${provider.label} details handled by dedicated repository")
        }
    }

    fun getTrackedEntry(provider: TrackerProvider, externalId: String, mode: AppContentMode): TrackerUserEntry? {
        val list = _librariesMap.value[provider].orEmpty()
        return list.firstOrNull { it.externalId == externalId && it.mediaKind == mode }
            ?: list.firstOrNull { it.externalId == externalId }
    }

    suspend fun updateEntry(
        provider: TrackerProvider,
        media: TrackerMediaItem,
        alStatus: String,
        progress: Int,
        score10: Int?,
    ): Result<TrackerUserEntry> = withContext(Dispatchers.IO) {
        val existing = getTrackedEntry(provider, media.externalId, media.mediaKind)
        val res = when (provider) {
            TrackerProvider.MAL -> malClient.updateEntry(media.externalId, media.mediaKind, alStatus, progress, score10)
            TrackerProvider.KITSU -> kitsuClient.updateEntry(
                media.externalId,
                media.mediaKind,
                existing?.rateId,
                alStatus,
                progress,
                score10,
            )
            TrackerProvider.MANGABAKA -> mangabakaClient.updateEntry(
                media.externalId,
                media.mediaKind,
                alStatus,
                progress,
                score10,
                isUpdateExisting = existing != null,
            )
            TrackerProvider.SHIKIMORI -> shikimoriClient.updateEntry(
                media.externalId,
                media.mediaKind,
                existing?.rateId,
                alStatus,
                progress,
                score10,
            )
            else -> Result.Error("Unsupported tracker $provider")
        }
        if (res is Result.Success) {
            val merged = res.data.copy(
                title = existing?.title?.ifBlank { media.title } ?: media.title,
                posterUrl = media.posterUrl ?: existing?.posterUrl,
                totalUnits = media.totalUnits ?: existing?.totalUnits,
                score100Avg = media.score100 ?: existing?.score100Avg,
                year = media.year ?: existing?.year,
            )
            upsertLocalEntry(provider, merged)
            Result.Success(merged)
        } else {
            res
        }
    }

    suspend fun removeEntry(
        provider: TrackerProvider,
        externalId: String,
        mode: AppContentMode,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val existing = getTrackedEntry(provider, externalId, mode)
        val res = when (provider) {
            TrackerProvider.MAL -> malClient.removeEntry(externalId, mode)
            TrackerProvider.KITSU -> kitsuClient.removeEntry(existing?.rateId.orEmpty())
            TrackerProvider.MANGABAKA -> mangabakaClient.removeEntry(externalId)
            TrackerProvider.SHIKIMORI -> shikimoriClient.removeEntry(existing?.rateId.orEmpty())
            else -> Result.Success(Unit)
        }
        if (res is Result.Success) {
            val current = _librariesMap.value[provider].orEmpty()
                .filterNot { it.externalId == externalId }
            saveLibrary(provider, current)
        }
        res
    }

    suspend fun syncProgressBySyntheticId(mediaId: Int, unitNumber: Int) {
        val ref = TrackerSyntheticRegistry.resolve(mediaId) ?: return
        if (ref.provider == TrackerProvider.SIMKL) {
            val isMovie = ref.mediaKind == AppContentMode.TV_MOVIE
            val item = (simklRepository.fetchDetails(ref.externalId, isMovie) as? Result.Success)?.data
            val tracked = (if (isMovie) simklRepository.movieList.value else simklRepository.seriesList.value + simklRepository.animeList.value)
                .firstOrNull { it.simklId == ref.externalId }
            if (item != null && isLoggedIn(TrackerProvider.SIMKL)) {
                val targetStatus = if (item.totalEpisodes != null && unitNumber >= item.totalEpisodes) {
                    "COMPLETED"
                } else tracked?.status ?: simklRepository.options.value.defaultWatchlistStatus
                simklRepository.updateStatusAndProgress(
                    media = item,
                    alStatus = targetStatus,
                    episodeProgress = unitNumber,
                )
            }
            return
        }
        if (!isLoggedIn(ref.provider)) return
        val existing = getTrackedEntry(ref.provider, ref.externalId, ref.mediaKind)
        val details = (fetchDetails(ref.provider, ref.externalId, ref.mediaKind) as? Result.Success)?.data ?: return
        val total = details.totalUnits
        val nextStatus = when {
            total != null && total > 0 && unitNumber >= total -> "COMPLETED"
            existing?.status == "COMPLETED" -> "COMPLETED"
            else -> "CURRENT"
        }
        updateEntry(
            provider = ref.provider,
            media = details,
            alStatus = nextStatus,
            progress = maxOf(unitNumber, existing?.progress ?: 0),
            score10 = existing?.score10?.toInt()?.takeIf { it > 0 },
        )
    }

    private fun upsertLocalEntry(provider: TrackerProvider, entry: TrackerUserEntry) {
        val cur = _librariesMap.value[provider].orEmpty().toMutableList()
        val idx = cur.indexOfFirst { it.externalId == entry.externalId && it.mediaKindName == entry.mediaKindName }
        if (idx >= 0) cur[idx] = entry else cur.add(0, entry)
        saveLibrary(provider, cur)
    }

    private fun saveProfile(provider: TrackerProvider, profile: TrackerAccountProfile?) {
        val cur = _profilesMap.value.toMutableMap()
        if (profile == null) {
            cur.remove(provider)
            prefs.edit().remove("prof_${provider.name}").apply()
        } else {
            cur[provider] = profile
            prefs.edit().putString("prof_${provider.name}", json.encodeToString(profile)).apply()
        }
        _profilesMap.value = cur
    }

    private fun saveLibrary(provider: TrackerProvider, entries: List<TrackerUserEntry>) {
        val cur = _librariesMap.value.toMutableMap()
        cur[provider] = entries
        _librariesMap.value = cur
        prefs.edit().putString("lib_${provider.name}", json.encodeToString(entries)).apply()
    }

    private fun loadOptionsMap(): Map<TrackerProvider, TrackerServiceOptions> =
        TrackerProvider.entries.associateWith { p ->
            val raw = prefs.getString("opts_${p.name}", null)
            if (raw.isNullOrBlank()) TrackerServiceOptions()
            else runCatching { json.decodeFromString<TrackerServiceOptions>(raw) }.getOrDefault(TrackerServiceOptions())
        }

    private fun loadProfilesMap(): Map<TrackerProvider, TrackerAccountProfile?> =
        TrackerProvider.entries.associateWith { p ->
            val raw = prefs.getString("prof_${p.name}", null)
            if (raw.isNullOrBlank()) null
            else runCatching { json.decodeFromString<TrackerAccountProfile>(raw) }.getOrNull()
        }

    private fun loadLibrariesMap(): Map<TrackerProvider, List<TrackerUserEntry>> =
        TrackerProvider.entries.associateWith { p ->
            val raw = prefs.getString("lib_${p.name}", null)
            if (raw.isNullOrBlank()) emptyList()
            else runCatching { json.decodeFromString<List<TrackerUserEntry>>(raw) }.getOrDefault(emptyList())
        }
}
