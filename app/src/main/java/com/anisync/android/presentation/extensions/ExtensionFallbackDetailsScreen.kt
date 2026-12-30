package com.anisync.android.presentation.extensions

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import com.anisync.android.extension.ExtensionEngine
import com.anisync.android.extension.ExtensionFallbackDetail
import com.anisync.android.extension.ExtensionItem
import com.anisync.android.extension.ExtensionType
import com.anisync.android.presentation.details.components.AnymeXCommentsPanel
import com.anisync.android.presentation.details.components.AnymeXDetailsFloatingBar
import com.anisync.android.presentation.details.components.DetailsBottomTab
import com.anisync.android.presentation.details.components.ExtensionSourcesAndEpisodesPanel
import kotlinx.coroutines.launch

/**
 * Fallback AnymeX-style Details screen powered directly by an installed extension
 * when a title has no AniList entry (or the user opts to open straight from the source).
 */
@Composable
fun ExtensionFallbackDetailsScreen(
    extensionId: String,
    extensionName: String,
    isAnime: Boolean,
    itemUrl: String,
    initialTitle: String,
    initialCoverUrl: String,
    onBackClick: () -> Unit,
    onOpenExtensionSettings: () -> Unit,
    onPlayEpisode: (mediaId: Int, title: String, episodeNumber: Int, streamUrl: String, referer: String, origin: String, userAgent: String) -> Unit,
    onReadChapter: (mediaId: Int, title: String, chapterNumber: Int, sourceName: String, chapterUrl: String) -> Unit,
    viewModel: ExtensionSettingsViewModel = hiltViewModel()
) {
    val allExtensions by viewModel.repository.extensions.collectAsState()
    val extension = remember(allExtensions, extensionId, extensionName, isAnime) {
        allExtensions.find { it.id == extensionId } ?: ExtensionItem(
            id = extensionId,
            name = extensionName,
            type = if (isAnime) ExtensionType.ANIME else ExtensionType.MANGA,
            engine = if (isAnime) ExtensionEngine.CLOUDSTREAM else ExtensionEngine.MIHON,
            language = "EN",
            version = "v1"
        )
    }

    var selectedTab by rememberSaveable { mutableStateOf(DetailsBottomTab.MEDIA) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var detail by remember {
        mutableStateOf(
            ExtensionFallbackDetail(
                title = initialTitle,
                coverUrl = initialCoverUrl.takeIf { it.isNotBlank() }
            )
        )
    }
    val scope = rememberCoroutineScope()

    LaunchedEffect(extension.id, itemUrl) {
        isLoading = true
        errorMessage = null
        viewModel.repository.getDetailsFromExtension(
            extension = extension,
            itemUrl = itemUrl,
            fallbackTitle = initialTitle,
            fallbackCover = initialCoverUrl.takeIf { it.isNotBlank() }
        ).onSuccess { loaded ->
            detail = loaded
        }.onFailure { err ->
            errorMessage = "${extension.name}: ${err.message}"
        }
        isLoading = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        MaterialTheme.colorScheme.background
                    )
                )
            )
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 110.dp)
        ) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    IconButton(
                        onClick = onBackClick,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f))
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier
                                .width(106.dp)
                                .height(150.dp)
                        ) {
                            if (!detail.coverUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = detail.coverUrl,
                                    contentDescription = detail.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Text(
                                    text = "${extension.name} · Source Only",
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            if (detail.status.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                                ) {
                                    Text(
                                        text = detail.status,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            Text(
                                text = detail.title,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }

            if (isLoading) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
            } else if (errorMessage != null) {
                item {
                    Text(
                        text = errorMessage.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }

            when (selectedTab) {
                DetailsBottomTab.INFO -> {
                    item {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Synopsis",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = detail.description.ifBlank { "No description provided by ${extension.name}." },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (detail.genres.isNotEmpty()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = detail.genres.joinToString(" · "),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }

                DetailsBottomTab.MEDIA -> {
                    item {
                        ExtensionSourcesAndEpisodesPanel(
                            isAnime = isAnime,
                            sources = listOf(extension),
                            selectedSourceId = extension.id,
                            autoSelect = false,
                            items = detail.items,
                            onToggleAutoSelect = {},
                            onSelectSource = {},
                            onItemClick = { item, srcName ->
                                if (isAnime) {
                                    scope.launch {
                                        viewModel.repository.loadStreamLinks(extension, item.url)
                                            .onSuccess { links ->
                                                val best = links.firstOrNull()
                                                if (best != null) {
                                                    onPlayEpisode(
                                                        0,
                                                        detail.title,
                                                        item.number,
                                                        best.url,
                                                        best.referer,
                                                        best.origin,
                                                        best.userAgent
                                                    )
                                                } else {
                                                    errorMessage = "No playable links extracted"
                                                }
                                            }
                                            .onFailure { err -> errorMessage = "Stream error: ${err.message}" }
                                    }
                                } else {
                                    onReadChapter(0, detail.title, item.number, srcName, item.url)
                                }
                            },
                            onManageReposClick = onOpenExtensionSettings
                        )
                    }
                }

                DetailsBottomTab.COMMENTS -> {
                    item {
                        AnymeXCommentsPanel(mediaTitle = detail.title)
                    }
                }
            }
        }

        AnymeXDetailsFloatingBar(
            selectedTab = selectedTab,
            isAnime = isAnime,
            onSelectTab = { selectedTab = it },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
        )
    }
}
