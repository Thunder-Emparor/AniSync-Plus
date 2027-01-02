package com.anisync.android.extension

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.Serializable

enum class ExtensionType {
    ANIME,
    MANGA,
    NOVEL
}

enum class ExtensionEngine(val displayName: String) {
    CLOUDSTREAM("CloudStream"),
    MIHON("Mihon"),
    LNREADER("LNReader"),
    ANIYOMI("Aniyomi"),
    TSUNDOKU("Tsundoku")
}

enum class AppContentMode(val label: String) {
    ANIME("Anime"),
    MANGA("Manga"),
    NOVEL("Novel"),
    TV_MOVIE("TV Series / Movie")
}

enum class TrackerProvider(val label: String) {
    ANILIST("AniList"),
    KITSU("Kitsu"),
    MAL("MAL"),
    MANGABAKA("MangaBaka"),
    SHIKIMORI("Shikimori"),
    SIMKL("Simkl");

    fun supports(mode: AppContentMode): Boolean = when (this) {
        ANILIST, KITSU, MAL, SHIKIMORI -> mode != AppContentMode.TV_MOVIE
        MANGABAKA -> mode == AppContentMode.MANGA || mode == AppContentMode.NOVEL
        SIMKL -> mode == AppContentMode.ANIME || mode == AppContentMode.TV_MOVIE
    }
}

enum class ExtensionStreamCategory(val label: String) {
    ANIME("Anime"),
    TV_MOVIE("TV / Movie")
}

enum class ExtensionStatus {
    INSTALLED,
    AVAILABLE,
    UPDATE_AVAILABLE
}

enum class ExtensionInstallMode(val label: String) {
    NONE(""),
    SANDBOXED("Sandboxed"),
    SYSTEM("System")
}

enum class ExtensionFilterMode(val label: String) {
    POPULAR("Popular"),
    LATEST("Latest"),
    CUSTOM("Filters")
}

@Serializable
data class ExtensionRepo(
    val url: String,
    val name: String,
    val type: ExtensionType,
    val engine: ExtensionEngine,
    val description: String = "",
    val iconUrl: String? = null
)

@Serializable
data class ExtensionItem(
    val id: String,
    val name: String,
    val pkgName: String = "",
    val type: ExtensionType,
    val engine: ExtensionEngine,
    val language: String,
    val version: String,
    val latestVersion: String = version,
    val versionCode: Long = 0L,
    val status: ExtensionStatus = ExtensionStatus.AVAILABLE,
    val installMode: ExtensionInstallMode = ExtensionInstallMode.NONE,
    val recommended: Boolean = false,
    val downloadUrl: String = "",
    val iconUrl: String? = null,
    val repoUrl: String = "",
    val localPath: String = "",
    val sourceClass: String = "",
    val sourceCount: Int = 1,
    val isNsfw: Boolean = false,
    val streamCategory: ExtensionStreamCategory = ExtensionStreamCategory.ANIME,
    /** Expected SHA-256 of the download (`sha256-<hex>` or bare hex), when the repo publishes one. */
    val downloadHash: String = "",
    /** Expected download size in bytes, when the repo publishes one (0 = unknown). */
    val downloadSize: Long = 0L
)

data class ExtensionCatalogCard(
    val id: String,
    val url: String,
    val title: String,
    val subtitle: String = "",
    val coverUrl: String? = null,
    val badge: String = "",
    val anilistMediaId: Int? = null,
    /** Headers the source requires for [coverUrl] (CloudStream `posterHeaders`: Referer/UA/…). */
    val coverHeaders: Map<String, String> = emptyMap(),
    /** Source/site base URL [coverUrl] was resolved against; also used as image Referer. */
    val coverBaseUrl: String? = null
)

data class ExtensionMediaItem(
    val number: Int,
    val title: String,
    val subtitle: String,
    val url: String,
    val referer: String = "",
    val userAgent: String = DEFAULT_USER_AGENT,
    val origin: String = "",
    val thumbnailUrl: String? = null,
    val description: String = "",
    val airDate: String? = null,
    val season: Int? = null,
    val runtimeMinutes: Int? = null
) {
    companion object {
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    }
}

enum class ExtensionDownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED
}

@Serializable
data class ExtensionDownloadEntry(
    val key: String,
    val extensionId: String,
    val mediaKey: String,
    val mediaTitle: String,
    val itemTitle: String,
    val itemNumber: Int,
    val itemUrl: String,
    val isAnime: Boolean,
    val mediaKind: String = "",
    val thumbnailUrl: String? = null,
    val localPath: String = "",
    val progress: Float = 0f,
    val status: ExtensionDownloadStatus = ExtensionDownloadStatus.QUEUED,
    val error: String? = null,
    val extensionName: String = "",
    val gopeedTaskId: String? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
) {
    val resolvedKind: String
        get() = mediaKind.ifBlank { if (isAnime) "ANIME" else "MANGA" }
}

enum class StreamMediaKind {
    AUTO,
    HLS,
    DASH,
    PROGRESSIVE
}

@androidx.compose.runtime.Immutable
data class ExtensionSubtitleTrack(
    val url: String,
    val label: String,
    val language: String = ""
)

@androidx.compose.runtime.Immutable
data class ExtensionAudioTrack(
    val url: String,
    val label: String = "Audio",
    val headers: Map<String, String> = emptyMap(),
)

data class ExtensionStreamLink(
    val url: String,
    val name: String,
    val quality: String = "Auto",
    val referer: String = "",
    val origin: String = "",
    val userAgent: String = ExtensionMediaItem.DEFAULT_USER_AGENT,
    val headers: Map<String, String> = emptyMap(),
    val subtitleUrl: String? = null,
    val subtitles: List<ExtensionSubtitleTrack> = emptyList(),
    val audioTracks: List<ExtensionAudioTrack> = emptyList(),
    val subtitleCount: Int = 0,
    val streamKind: StreamMediaKind = StreamMediaKind.AUTO,
    val isHls: Boolean = streamKind == StreamMediaKind.HLS || url.contains(".m3u8", ignoreCase = true)
)

enum class PlayerOrientationMode(val label: String) {
    AUTO_LANDSCAPE("Auto (Landscape)"),
    LANDSCAPE_LEFT("Landscape Left"),
    LANDSCAPE_RIGHT("Landscape Right"),
    AUTO_SENSOR("Auto (Full)"),
    PORTRAIT("Portrait")
}

enum class PlayerResizeMode(val label: String) {
    CONTAIN("Contain"),
    COVER("Cover"),
    FILL("Fill"),
    FIT_WIDTH("Fit Width"),
    FIT_HEIGHT("Fit Height")
}

enum class ReaderLayoutMode(val label: String) {
    CONTINUOUS("Continuous"),
    PAGED("Paged")
}

enum class ReaderDirection(val label: String) {
    TOP_DOWN("Top-Down"),
    BOTTOM_UP("Bottom-Up"),
    LTR("LTR"),
    RTL("RTL")
}

enum class DualPageMode(val label: String) {
    SINGLE("Standard (Single)"),
    AUTO("Auto (Landscape)"),
    FORCE("Always (Dual)")
}

enum class ReaderBackgroundTheme(val label: String) {
    BLACK("Black"),
    GRAY("Dark Gray"),
    WHITE("White"),
    AUTO("System")
}

@Serializable
data class PlayerSettingsConfig(
    val defaultOrientation: PlayerOrientationMode = PlayerOrientationMode.AUTO_LANDSCAPE,
    val playbackSpeed: Float = 1.0f,
    val resizeMode: PlayerResizeMode = PlayerResizeMode.CONTAIN,
    val useExternalPlayer: Boolean = false,
    val ambientMode: Boolean = false,
    val autoPlayNext: Boolean = true,
    val doubleTapSeekSeconds: Int = 10,
    val megaSeekDurationSeconds: Int = 85,
    val swipeGesturesEnabled: Boolean = true,
    val slideToSeekEnabled: Boolean = true,
    val holdFor2xEnabled: Boolean = true,
    val autoSkipIntro: Boolean = false,
    val autoSkipOutro: Boolean = false,
    val hardwareDecodingMode: String = "auto",
    val sliderStyle: String = "Wavy",
    val subtitleFontSizeSp: Float = 18f,
    val subtitleBgOpacity: Float = 0.5f,
    val subtitleDelayMs: Long = 0L,
    val visualPreset: String = "Off"
)

@Serializable
data class NovelReplacementRule(
    val pattern: String,
    val replacement: String,
    val isRegex: Boolean = false,
)

@Serializable
data class NovelTextBookmark(
    val id: String,
    val chapterUrl: String,
    val chapterNumber: Int,
    val chapterTitle: String,
    val blockIndex: Int,
    val snippet: String,
    val note: String = "",
    val highlightColorHex: String? = null, // null = bookmark only; non-null = highlighted passage
    val createdAtMs: Long = 0L,
)

@Serializable
data class NovelSettingsConfig(
    val fontSizeSp: Float = 18f,
    val lineHeightMultiplier: Float = 1.65f,
    val letterSpacingEm: Float = 0.0f,
    val paragraphSpacingDp: Float = 14f,
    val horizontalPaddingDp: Float = 20f,
    val verticalPaddingDp: Float = 18f,
    val fontFamily: String = "Serif",
    val textAlign: String = "Left",
    val themePreset: String = "App Theme",
    val backgroundOpacity: Float = 1.0f,
    val paginatedMode: Boolean = false,
    val keepScreenOn: Boolean = true,
    val volumeKeysScroll: Boolean = true,
    val tapToScroll: Boolean = true,
    val swipeGestures: Boolean = false,
    val overscrollToChapter: Boolean = true,
    val showFocusFooter: Boolean = true,
    val showBatteryAndTime: Boolean = true,
    val autoHideControls: Boolean = true,
    val autoScrollSpeed: Float = 2.5f,
    val ttsEnabled: Boolean = false,
    val ttsSpeechRate: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val ttsAutoAdvance: Boolean = true,
    val cleanText: Boolean = false,
    val replacementRules: List<NovelReplacementRule> = emptyList(),
)

@Serializable
data class ReaderSettingsConfig(
    val layout: ReaderLayoutMode = ReaderLayoutMode.CONTINUOUS,
    val direction: ReaderDirection = ReaderDirection.TOP_DOWN,
    val dualPageMode: DualPageMode = DualPageMode.SINGLE,
    val tapZonesEnabled: Boolean = true,
    val spacedPages: Boolean = false,
    val overscrollToChapter: Boolean = true,
    val autoWebtoonMode: Boolean = false,
    val navigateByNumber: Boolean = false,
    val fitToWidth: Boolean = true,
    val backgroundTheme: ReaderBackgroundTheme = ReaderBackgroundTheme.BLACK,
    val persistentPageIndicator: Boolean = true,
    val keepScreenOn: Boolean = true,
    val volumeKeysNav: Boolean = false,
    val invertVolumeKeys: Boolean = false,
    val autoScrollSpeedSec: Float = 3.5f,
    val preloadPages: Int = 4,
    val customBrightnessEnabled: Boolean = false,
    val customBrightnessValue: Int = 0,
    val enhanceColors: Boolean = false,
    val enhanceProfile: String = "Manga",
    val colorFilterEnabled: Boolean = false,
    val colorFilterR: Int = 255,
    val colorFilterG: Int = 220,
    val colorFilterB: Int = 170,
    val colorFilterA: Int = 48,
    val grayscale: Boolean = false,
    val invertColors: Boolean = false,
    val imageFilterQuality: Int = 2,
    val preferSettingsSheet: Boolean = false
)

data class PlayerEpisodeSession(
    val extension: ExtensionItem? = null,
    val seriesTitle: String = "",
    val episodes: List<ExtensionMediaItem> = emptyList(),
    val currentEpisodeNumber: Int = 1,
    val currentEpisodeTitle: String = "",
    val currentEpisodeUrl: String = "",
    val links: List<ExtensionStreamLink> = emptyList()
)

data class ExtensionPage(
    val index: Int,
    val imageUrl: String,
    val pageUrl: String = "",
    val extensionId: String = "",
    val referer: String = "",
    val userAgent: String = ExtensionMediaItem.DEFAULT_USER_AGENT
)

@androidx.compose.runtime.Immutable
data class ExtensionImageRequest(
    val url: String,
    val extensionId: String,
    /** Source-required image headers (e.g. CloudStream `posterHeaders`). */
    val headers: Map<String, String> = emptyMap(),
    /** Source/site base URL for resolving relative [url]s and as the image Referer. */
    val baseUrl: String? = null
)

@androidx.compose.runtime.Immutable
data class ExtensionIconRequest(
    val extensionId: String,
    val iconUrl: String?
)

@androidx.compose.runtime.Immutable
sealed interface ExtensionPreferenceItem {
    val key: String
    val title: String
    val summary: String?

    data class Category(
        override val key: String,
        override val title: String,
        override val summary: String? = null,
    ) : ExtensionPreferenceItem

    data class Toggle(
        override val key: String,
        override val title: String,
        override val summary: String? = null,
        val checked: Boolean,
    ) : ExtensionPreferenceItem

    data class SingleChoice(
        override val key: String,
        override val title: String,
        override val summary: String? = null,
        val entries: List<String>,
        val entryValues: List<String>,
        val selectedValue: String?,
    ) : ExtensionPreferenceItem

    data class MultiChoice(
        override val key: String,
        override val title: String,
        override val summary: String? = null,
        val entries: List<String>,
        val entryValues: List<String>,
        val selectedValues: Set<String>,
    ) : ExtensionPreferenceItem

    data class TextValue(
        override val key: String,
        override val title: String,
        override val summary: String? = null,
        val value: String,
    ) : ExtensionPreferenceItem
}

data class ExtensionComment(
    val id: String,
    val author: String,
    val scopeLabel: String,
    val body: String,
    val likes: Int = 0
)

data class ExtensionTitleCandidate(
    val mediaId: Int,
    val title: String,
    val secondaryTitle: String? = null,
    val coverUrl: String? = null,
    val format: String? = null,
    val matchScore: Float
)

sealed interface ExtensionMatchResolution {
    data class ExactOrHigh(val mediaId: Int) : ExtensionMatchResolution
    data class Ambiguous(val candidates: List<ExtensionTitleCandidate>) : ExtensionMatchResolution
    data object NoMatch : ExtensionMatchResolution
}

data class ExtensionFallbackDetail(
    val title: String,
    val coverUrl: String? = null,
    val coverHeaders: Map<String, String> = emptyMap(),
    val coverBaseUrl: String? = null,
    val description: String = "",
    val genres: List<String> = emptyList(),
    val status: String = "",
    val items: List<ExtensionMediaItem> = emptyList()
)

/**
 * Shared reactive holder so Library, Discover, Extensions & Details stay synced across
 * Anime, Manga, and Novel modes + Extensions toggle.
 */
object AppModeSync {
    val activeContentMode = MutableStateFlow(AppContentMode.ANIME)
    val activeLibraryType = MutableStateFlow(com.anisync.android.type.MediaType.ANIME)
    val extensionModeActive = MutableStateFlow(false)
    val activeTracker = MutableStateFlow(TrackerProvider.ANILIST)
    val preferredAnimeTracker = MutableStateFlow(TrackerProvider.ANILIST)
    val preferredMangaTracker = MutableStateFlow(TrackerProvider.ANILIST)
    val preferredNovelTracker = MutableStateFlow(TrackerProvider.ANILIST)

    val isNovelMode: Boolean
        get() = activeContentMode.value == AppContentMode.NOVEL

    val isTvMovieMode: Boolean
        get() = activeContentMode.value == AppContentMode.TV_MOVIE

    val isSimklActive: Boolean
        get() = activeTracker.value == TrackerProvider.SIMKL

    fun onContentModeChanged(mode: AppContentMode) {
        val previousMode = activeContentMode.value
        activeContentMode.value = mode
        activeLibraryType.value = when (mode) {
            AppContentMode.ANIME, AppContentMode.TV_MOVIE -> com.anisync.android.type.MediaType.ANIME
            AppContentMode.MANGA, AppContentMode.NOVEL -> com.anisync.android.type.MediaType.MANGA
        }
        val currentTracker = activeTracker.value
        // Simkl in TV mode was forced, not chosen for Anime: when leaving TV, restore the
        // per-mode preferred tracker. An explicit Simkl-for-Anime choice survives because
        // onTrackerSelected records it in preferredAnimeTracker (its guard only skips that
        // when Simkl is selected outside Anime mode).
        val leavingTvMovie = previousMode == AppContentMode.TV_MOVIE && mode != AppContentMode.TV_MOVIE
        activeTracker.value = when {
            mode == AppContentMode.TV_MOVIE -> TrackerProvider.SIMKL
            leavingTvMovie && mode == AppContentMode.ANIME ->
                preferredAnimeTracker.value.takeIf { it.supports(mode) } ?: TrackerProvider.ANILIST
            leavingTvMovie && mode == AppContentMode.MANGA ->
                preferredMangaTracker.value.takeIf { it.supports(mode) } ?: TrackerProvider.ANILIST
            leavingTvMovie && mode == AppContentMode.NOVEL ->
                preferredNovelTracker.value.takeIf { it.supports(mode) } ?: TrackerProvider.ANILIST
            currentTracker.supports(mode) -> currentTracker
            mode == AppContentMode.ANIME -> preferredAnimeTracker.value.takeIf { it.supports(mode) } ?: TrackerProvider.ANILIST
            mode == AppContentMode.MANGA -> preferredMangaTracker.value.takeIf { it.supports(mode) } ?: TrackerProvider.ANILIST
            mode == AppContentMode.NOVEL -> preferredNovelTracker.value.takeIf { it.supports(mode) } ?: TrackerProvider.ANILIST
            else -> TrackerProvider.ANILIST
        }
    }

    fun onTrackerSelected(provider: TrackerProvider) {
        activeTracker.value = provider
        if (provider.supports(AppContentMode.ANIME)) {
            if (activeContentMode.value == AppContentMode.ANIME || provider != TrackerProvider.SIMKL) {
                preferredAnimeTracker.value = provider
            }
        }
        if (provider.supports(AppContentMode.MANGA)) {
            preferredMangaTracker.value = provider
        }
        if (provider.supports(AppContentMode.NOVEL)) {
            preferredNovelTracker.value = provider
        }

        val current = activeContentMode.value
        if (!provider.supports(current)) {
            val targetMode = when (provider) {
                TrackerProvider.SIMKL -> AppContentMode.TV_MOVIE
                TrackerProvider.MANGABAKA -> AppContentMode.MANGA
                else -> AppContentMode.ANIME
            }
            activeContentMode.value = targetMode
            activeLibraryType.value = if (targetMode == AppContentMode.ANIME || targetMode == AppContentMode.TV_MOVIE) {
                com.anisync.android.type.MediaType.ANIME
            } else {
                com.anisync.android.type.MediaType.MANGA
            }
        }
    }

    fun onLibraryModeChanged(mediaType: com.anisync.android.type.MediaType) {
        activeLibraryType.value = mediaType
        if (mediaType == com.anisync.android.type.MediaType.ANIME &&
            activeContentMode.value != AppContentMode.ANIME &&
            activeContentMode.value != AppContentMode.TV_MOVIE
        ) {
            onContentModeChanged(AppContentMode.ANIME)
        } else if (mediaType == com.anisync.android.type.MediaType.MANGA &&
            (activeContentMode.value == AppContentMode.ANIME || activeContentMode.value == AppContentMode.TV_MOVIE)
        ) {
            onContentModeChanged(AppContentMode.MANGA)
        }
    }

    fun setExtensionMode(active: Boolean) {
        extensionModeActive.value = active
    }
}
