package com.anisync.android.extension

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.Serializable

enum class ExtensionType {
    ANIME,
    MANGA
}

enum class ExtensionEngine(val displayName: String) {
    CLOUDSTREAM("CloudStream"),
    MIHON("Mihon")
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
    val isNsfw: Boolean = false
)

data class ExtensionCatalogCard(
    val id: String,
    val url: String,
    val title: String,
    val subtitle: String = "",
    val coverUrl: String? = null,
    val badge: String = "",
    val anilistMediaId: Int? = null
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
    val thumbnailUrl: String? = null,
    val localPath: String = "",
    val progress: Float = 0f,
    val status: ExtensionDownloadStatus = ExtensionDownloadStatus.QUEUED,
    val error: String? = null
)

data class ExtensionStreamLink(
    val url: String,
    val name: String,
    val quality: String = "Auto",
    val referer: String = "",
    val origin: String = "",
    val userAgent: String = ExtensionMediaItem.DEFAULT_USER_AGENT,
    val subtitleUrl: String? = null,
    val subtitleCount: Int = 0,
    val isHls: Boolean = url.contains(".m3u8", ignoreCase = true)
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
    val extensionId: String
)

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
    val description: String = "",
    val genres: List<String> = emptyList(),
    val status: String = "",
    val items: List<ExtensionMediaItem> = emptyList()
)

/**
 * Shared reactive holder so Library's active MediaType stays synced with Discovery's
 * dynamic toggle (Anime | Extension Mode or Manga | Extension Mode).
 */
object AppModeSync {
    val activeLibraryType = MutableStateFlow(com.anisync.android.type.MediaType.ANIME)
    val extensionModeActive = MutableStateFlow(false)

    fun onLibraryModeChanged(mediaType: com.anisync.android.type.MediaType) {
        activeLibraryType.value = mediaType
    }

    fun setExtensionMode(active: Boolean) {
        extensionModeActive.value = active
    }
}
