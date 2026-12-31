package com.anisync.android.tracker

import com.anisync.android.domain.LibraryEntry
import com.anisync.android.domain.LibraryStatus
import com.anisync.android.extension.AppContentMode
import com.anisync.android.extension.TrackerProvider
import com.anisync.android.simkl.SimklRepository
import com.anisync.android.type.MediaFormat
import com.anisync.android.type.MediaType
import kotlinx.serialization.Serializable
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

data class SyntheticTrackerRef(
    val provider: TrackerProvider,
    val externalId: String,
    val mediaKind: AppContentMode,
)

/**
 * Collision-free registry mapping external tracker items (Kitsu, MAL, MangaBaka, Shikimori, Simkl)
 * onto deterministic negative `Int` mediaIds so existing Discover, Search, Library, Reader, and
 * Player components can handle all 6 tracking services uniformly without colliding with AniList IDs.
 */
object TrackerSyntheticRegistry {
    private val map = ConcurrentHashMap<Int, SyntheticTrackerRef>()

    fun register(provider: TrackerProvider, externalId: String, mediaKind: AppContentMode): Int {
        if (provider == TrackerProvider.SIMKL) {
            val isMovie = mediaKind == AppContentMode.TV_MOVIE
            val id = com.anisync.android.simkl.SimklMediaItem.syntheticMediaId(externalId, isMovie)
            map[id] = SyntheticTrackerRef(provider, externalId, mediaKind)
            return id
        }
        val keySeed = "${provider.name}:${mediaKind.name}:$externalId"
        val baseHash = (keySeed.hashCode() and 0x01FFFFFF).coerceAtLeast(1)
        var candidate = -((provider.ordinal + 1) * 50_000_000 + baseHash)
        while (true) {
            val existing = map[candidate]
            if (existing == null ||
                (existing.provider == provider && existing.externalId == externalId && existing.mediaKind == mediaKind)
            ) {
                map[candidate] = SyntheticTrackerRef(provider, externalId, mediaKind)
                return candidate
            }
            candidate -= 1
        }
    }

    fun resolve(mediaId: Int): SyntheticTrackerRef? {
        if (mediaId >= 0) return null
        map[mediaId]?.let { return it }
        val legacySimkl = SimklRepository.resolveSyntheticMediaId(mediaId) ?: return null
        return SyntheticTrackerRef(
            provider = TrackerProvider.SIMKL,
            externalId = legacySimkl.first,
            mediaKind = if (legacySimkl.second) AppContentMode.TV_MOVIE else AppContentMode.ANIME,
        )
    }
}

@Serializable
data class TrackerAccountProfile(
    val providerName: String,
    val id: String = "",
    val name: String = "",
    val avatarUrl: String? = null,
    val subtitle: String = "",
    val totalCount: Int = 0,
    val completedCount: Int = 0,
) {
    val provider: TrackerProvider
        get() = TrackerProvider.entries.firstOrNull { it.name == providerName } ?: TrackerProvider.ANILIST
}

@Serializable
data class TrackerServiceOptions(
    val autoSyncProgress: Boolean = true,
    val preferEnglishTitles: Boolean = true,
    val showAdultContent: Boolean = false,
    val defaultStatus: String = "CURRENT",
    val customClientId: String = "",
    val customClientSecret: String = "",
)

data class TrackerMediaItem(
    val provider: TrackerProvider,
    val externalId: String,
    val mediaKind: AppContentMode,
    val title: String,
    val altTitle: String? = null,
    val overview: String = "",
    val posterUrl: String? = null,
    val coverUrl: String? = null,
    val status: String = "Unknown",
    val format: String = "",
    val year: Int? = null,
    val score100: Int? = null,
    val totalUnits: Int? = null,
    val genres: List<String> = emptyList(),
    val synonyms: List<String> = emptyList(),
    val webUrl: String = "",
) {
    fun toLibraryEntry(
        userStatus: LibraryStatus = LibraryStatus.UNKNOWN,
        progress: Int = 0,
        userScore: Double? = null,
    ): LibraryEntry {
        val isAnime = mediaKind == AppContentMode.ANIME || mediaKind == AppContentMode.TV_MOVIE
        return LibraryEntry(
            id = 0,
            mediaId = TrackerSyntheticRegistry.register(provider, externalId, mediaKind),
            titleRomaji = altTitle ?: title,
            titleEnglish = title,
            titleNative = null,
            titleUserPreferred = title,
            coverUrl = posterUrl,
            progress = progress,
            totalEpisodes = if (isAnime) totalUnits else null,
            totalChapters = if (!isAnime) totalUnits else null,
            totalVolumes = null,
            type = if (isAnime) MediaType.ANIME else MediaType.MANGA,
            format = if (mediaKind == AppContentMode.NOVEL) MediaFormat.NOVEL else null,
            status = userStatus,
            mediaStatus = status.uppercase(),
            score = userScore,
            averageScore = score100,
            genres = genres,
            bannerUrl = coverUrl ?: posterUrl,
            seasonYear = year,
        )
    }
}

@Serializable
data class TrackerUserEntry(
    val providerName: String,
    val externalId: String,
    val mediaKindName: String,
    val rateId: String = "",
    val title: String,
    val posterUrl: String? = null,
    val status: String = "CURRENT",
    val progress: Int = 0,
    val totalUnits: Int? = null,
    val score10: Float = 0f,
    val score100Avg: Int? = null,
    val year: Int? = null,
    val updatedAtMs: Long = 0L,
) {
    val provider: TrackerProvider
        get() = TrackerProvider.entries.firstOrNull { it.name == providerName } ?: TrackerProvider.MAL

    val mediaKind: AppContentMode
        get() = AppContentMode.entries.firstOrNull { it.name == mediaKindName } ?: AppContentMode.ANIME

    fun toLibraryStatus(): LibraryStatus = when (status.uppercase()) {
        "CURRENT" -> LibraryStatus.CURRENT
        "COMPLETED" -> LibraryStatus.COMPLETED
        "PAUSED" -> LibraryStatus.PAUSED
        "DROPPED" -> LibraryStatus.DROPPED
        "PLANNING" -> LibraryStatus.PLANNING
        else -> LibraryStatus.PLANNING
    }

    fun toLibraryEntry(): LibraryEntry {
        val kind = mediaKind
        val isAnime = kind == AppContentMode.ANIME || kind == AppContentMode.TV_MOVIE
        return LibraryEntry(
            id = "$providerName:$externalId:$mediaKindName".hashCode(),
            mediaId = TrackerSyntheticRegistry.register(provider, externalId, kind),
            titleRomaji = title,
            titleEnglish = title,
            titleNative = null,
            titleUserPreferred = title,
            coverUrl = posterUrl,
            progress = progress,
            totalEpisodes = if (isAnime) totalUnits else null,
            totalChapters = if (!isAnime) totalUnits else null,
            totalVolumes = null,
            type = if (isAnime) MediaType.ANIME else MediaType.MANGA,
            format = if (kind == AppContentMode.NOVEL) MediaFormat.NOVEL else null,
            status = toLibraryStatus(),
            mediaStatus = status,
            score = if (score10 > 0f) score10.toDouble() else null,
            averageScore = score100Avg ?: if (score10 > 0f) (score10 * 10f).roundToInt() else null,
            seasonYear = year,
            updatedAt = updatedAtMs,
        )
    }
}
