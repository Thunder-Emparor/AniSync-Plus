package com.anisync.android.extension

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

enum class ExtensionFilterMode(val label: String) {
    POPULAR("Popular"),
    LATEST("Latest"),
    CUSTOM("Custom Filters")
}

@Serializable
data class ExtensionRepo(
    val url: String,
    val name: String,
    val type: ExtensionType,
    val engine: ExtensionEngine
)

@Serializable
data class ExtensionItem(
    val id: String,
    val name: String,
    val type: ExtensionType,
    val engine: ExtensionEngine,
    val language: String,
    val version: String,
    val latestVersion: String = version,
    val status: ExtensionStatus = ExtensionStatus.AVAILABLE,
    val recommended: Boolean = false,
    val baseUrl: String = "",
    val repoUrl: String = ""
)

data class ExtensionCatalogCard(
    val id: String,
    val anilistMediaId: Int,
    val title: String,
    val subtitle: String,
    val coverUrl: String? = null,
    val badge: String = ""
)

data class ExtensionMediaItem(
    val number: Int,
    val title: String,
    val subtitle: String,
    val streamOrChapterUrl: String = "",
    val referer: String = "",
    val userAgent: String = DEFAULT_USER_AGENT,
    val origin: String = ""
) {
    companion object {
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    }
}

data class ExtensionComment(
    val id: String,
    val author: String,
    val scopeLabel: String,
    val body: String,
    val likes: Int = 0
)

/**
 * Shared reactive holder so Library's active MediaType stays synced with Discovery's
 * dynamic toggle (Anime | Extension Mode or Manga | Extension Mode).
 */
object AppModeSync {
    val activeLibraryType = kotlinx.coroutines.flow.MutableStateFlow(
        com.anisync.android.type.MediaType.ANIME
    )
    val extensionModeActive = kotlinx.coroutines.flow.MutableStateFlow(false)

    fun onLibraryModeChanged(mediaType: com.anisync.android.type.MediaType) {
        activeLibraryType.value = mediaType
    }

    fun setExtensionMode(active: Boolean) {
        extensionModeActive.value = active
    }
}
