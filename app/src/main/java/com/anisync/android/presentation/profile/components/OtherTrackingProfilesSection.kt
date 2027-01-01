package com.anisync.android.presentation.profile.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anisync.android.R
import com.anisync.android.extension.TrackerProvider
import com.anisync.android.presentation.components.AppAlertDialog
import com.anisync.android.presentation.components.AppCircularProgressIndicator
import com.anisync.android.presentation.components.HeaderLevel
import com.anisync.android.presentation.components.KitsuCredentialInputs
import com.anisync.android.presentation.components.SectionHeader
import com.anisync.android.presentation.components.TrackerAccountDisplay
import com.anisync.android.presentation.components.TrackerLogoBadge
import com.anisync.android.presentation.components.TrackingServiceAuthCard
import com.anisync.android.presentation.components.UserAvatar
import com.anisync.android.presentation.components.menu.Menu
import com.anisync.android.presentation.components.trackerSupportedModesSummary
import com.anisync.android.presentation.components.trackerWebUrl
import com.anisync.android.simkl.SimklAccountProfile
import com.anisync.android.tracker.TrackerAccountProfile
import com.anisync.android.tracker.TrackerUserEntry

internal val LocalOtherTrackersPanel = compositionLocalOf<(@Composable () -> Unit)?> { null }

private val EXTERNAL_TRACKERS = listOf(
    TrackerProvider.SIMKL,
    TrackerProvider.KITSU,
    TrackerProvider.MAL,
    TrackerProvider.MANGABAKA,
    TrackerProvider.SHIKIMORI,
)

/**
 * Compact horizontal shelf on own Profile Overview showcasing connected and available
 * non-AniList trackers (Simkl, Kitsu, MAL, MangaBaka, Shikimori).
 */
@Composable
internal fun OtherTrackingProfilesOverviewShelf(
    activeTracker: TrackerProvider,
    simklProfile: SimklAccountProfile?,
    simklMovieCount: Int,
    simklSeriesCount: Int,
    simklAnimeCount: Int,
    simklSyncing: Boolean,
    trackerProfiles: Map<TrackerProvider, TrackerAccountProfile?>,
    trackerLibraries: Map<TrackerProvider, List<TrackerUserEntry>>,
    syncingTrackers: Set<TrackerProvider>,
    isLoggedIn: (TrackerProvider) -> Boolean,
    onConnect: (TrackerProvider) -> Unit,
    onSync: (TrackerProvider) -> Unit,
    onLogout: (TrackerProvider) -> Unit,
    onSelectActive: (TrackerProvider) -> Unit,
    onOpenWeb: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        SectionHeader(
            title = "Tracking Services",
            subtitle = "Active: ${activeTracker.label}",
            level = HeaderLevel.Section,
            padding = PaddingValues(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 10.dp),
            onActionClick = onOpenSettings,
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(EXTERNAL_TRACKERS, key = { it.name }, contentType = { "tracker_overview_card" }) { provider ->
                val connected = isLoggedIn(provider)
                val busy = if (provider == TrackerProvider.SIMKL) simklSyncing else provider in syncingTrackers
                val avatarUrl = if (provider == TrackerProvider.SIMKL) {
                    simklProfile?.avatarUrl
                } else {
                    trackerProfiles[provider]?.avatarUrl
                }
                val displayName = when {
                    provider == TrackerProvider.SIMKL && simklProfile != null -> simklProfile.name
                    provider != TrackerProvider.SIMKL && trackerProfiles[provider] != null ->
                        trackerProfiles[provider]?.name.orEmpty().ifBlank { provider.label }
                    connected -> "Connected"
                    else -> "Not connected"
                }
                val detailText = when {
                    !connected -> provider.trackerSupportedModesSummary()
                    provider == TrackerProvider.SIMKL -> {
                        val total = simklMovieCount + simklSeriesCount + simklAnimeCount
                        if (total > 0) "$total entries · ${simklProfile?.episodesWatched ?: 0} eps"
                        else "${simklProfile?.showsCompleted ?: 0} shows · ${simklProfile?.moviesCompleted ?: 0} movies"
                    }
                    else -> {
                        val prof = trackerProfiles[provider]
                        val entries = trackerLibraries[provider].orEmpty().size
                        prof?.subtitle?.ifBlank { "$entries entries synced" } ?: "$entries entries synced"
                    }
                }
                var menuOpen by remember { mutableStateOf(false) }

                Box {
                    Surface(
                        color = if (activeTracker == provider) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .width(184.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .clickable {
                                if (connected) menuOpen = true else onConnect(provider)
                            }
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (connected && !avatarUrl.isNullOrBlank()) {
                                    UserAvatar(url = avatarUrl, contentDescription = null, size = 34.dp)
                                } else {
                                    TrackerLogoBadge(provider = provider, size = 34)
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = provider.label,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (activeTracker == provider) {
                                            Icon(
                                                imageVector = Icons.Filled.CheckCircle,
                                                contentDescription = "Active",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    }
                                    Text(
                                        text = displayName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (connected) MaterialTheme.colorScheme.onSurface
                                        else MaterialTheme.colorScheme.primary,
                                        fontWeight = if (connected) FontWeight.Medium else FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = detailText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (busy) {
                                    AppCircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                }
                            }
                        }
                    }

                    Menu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        item(
                            text = if (activeTracker == provider) "Active in Halo" else "Use in Halo Switcher",
                            leadingIcon = Icons.Filled.CheckCircle,
                            selected = activeTracker == provider,
                            onClick = {
                                menuOpen = false
                                onSelectActive(provider)
                            },
                        )
                        item(
                            text = "Sync Library",
                            leadingIcon = Icons.Outlined.Sync,
                            onClick = {
                                menuOpen = false
                                onSync(provider)
                            },
                        )
                        item(
                            text = "Open on Web",
                            leadingIcon = Icons.AutoMirrored.Filled.OpenInNew,
                            onClick = {
                                menuOpen = false
                                onOpenWeb(provider.trackerWebUrl())
                            },
                        )
                        gap()
                        item(
                            text = "Disconnect ${provider.label}",
                            leadingIcon = Icons.AutoMirrored.Filled.Logout,
                            onClick = {
                                menuOpen = false
                                onLogout(provider)
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Full Profile experience in guest mode (no AniList account): the header names the guest state
 * outright, then the AniList quick sign-in card sits alongside full profile cards for Simkl,
 * Kitsu, MAL, MangaBaka, and Shikimori so all other tracker profiles live cleanly on the
 * Profile tab. Signing in to AniList clears guest mode (see MainActivity) and this page gives
 * way to the regular profile.
 */
@Composable
internal fun GuestTrackingProfilePage(
    activeTracker: TrackerProvider,
    simklProfile: SimklAccountProfile?,
    simklMovieCount: Int,
    simklSeriesCount: Int,
    simklAnimeCount: Int,
    simklSyncing: Boolean,
    trackerProfiles: Map<TrackerProvider, TrackerAccountProfile?>,
    trackerLibraries: Map<TrackerProvider, List<TrackerUserEntry>>,
    syncingTrackers: Set<TrackerProvider>,
    isLoggedIn: (TrackerProvider) -> Boolean,
    onSignInAniList: () -> Unit,
    onConnectTracker: (TrackerProvider) -> Unit,
    onLoginKitsu: (username: String, password: String) -> Unit,
    onSyncTracker: (TrackerProvider) -> Unit,
    onLogoutTracker: (TrackerProvider) -> Unit,
    onSelectActiveTracker: (TrackerProvider) -> Unit,
    onOpenWeb: (String) -> Unit,
    onOpenSettings: () -> Unit,
    bottomPadding: androidx.compose.ui.unit.Dp = 96.dp,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "guest_header", contentType = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    // The guest state is the headline, not a footnote: this page only exists
                    // while signed out of AniList, and it should say so at a glance.
                    Text(
                        text = stringResource(R.string.guest_profile_title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.guest_profile_supporting),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(
                        text = "Active tracker: ${activeTracker.label}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = "Settings",
                    )
                }
            }
        }

        item(key = "anilist_guest_card", contentType = "anilist_card") {
            TrackingServiceAuthCard(
                provider = TrackerProvider.ANILIST,
                accounts = emptyList(),
                headerSubtitle = "Not signed in · ${TrackerProvider.ANILIST.trackerSupportedModesSummary()}",
                isActiveService = activeTracker == TrackerProvider.ANILIST,
                isHighlighted = activeTracker == TrackerProvider.ANILIST,
                primaryButtonText = "Sign in to AniList",
                onOpenWeb = { onOpenWeb(TrackerProvider.ANILIST.trackerWebUrl()) },
                onOAuthSignIn = onSignInAniList,
            )
        }

        items(EXTERNAL_TRACKERS, key = { "guest_${it.name}" }, contentType = { "tracker_card" }) { provider ->
            val connected = isLoggedIn(provider)
            val busy = if (provider == TrackerProvider.SIMKL) simklSyncing else provider in syncingTrackers
            val simkl = if (provider == TrackerProvider.SIMKL) simklProfile else null
            val prof = if (provider != TrackerProvider.SIMKL) trackerProfiles[provider] else null
            val avatarUrl = simkl?.avatarUrl ?: prof?.avatarUrl
            val accountName = simkl?.name ?: prof?.name ?: provider.label
            val cachedCount = if (provider == TrackerProvider.SIMKL) {
                simklMovieCount + simklSeriesCount + simklAnimeCount
            } else {
                trackerLibraries[provider].orEmpty().size
            }
            val statsLine = when {
                !connected -> provider.trackerSupportedModesSummary()
                provider == TrackerProvider.SIMKL -> {
                    val compShows = simkl?.showsCompleted ?: 0
                    val compMovies = simkl?.moviesCompleted ?: 0
                    val compAnime = simkl?.animeCompleted ?: 0
                    "$cachedCount cached · $compShows shows · $compMovies movies · $compAnime anime"
                }
                else -> prof?.subtitle?.ifBlank { "$cachedCount cached entries" } ?: "$cachedCount cached entries"
            }

            val accountDisplays = if (connected) {
                listOf(
                    TrackerAccountDisplay(
                        id = provider.name,
                        name = accountName.ifBlank { provider.label },
                        avatarUrl = avatarUrl,
                        statusText = statsLine,
                        isActive = activeTracker == provider,
                        isBusy = busy,
                    )
                )
            } else emptyList()

            TrackingServiceAuthCard(
                provider = provider,
                accounts = accountDisplays,
                headerSubtitle = provider.trackerSupportedModesSummary(),
                isActiveService = activeTracker == provider,
                isHighlighted = activeTracker == provider,
                isBusy = busy,
                primaryButtonText = "Sign in to ${provider.label}",
                showSignInSection = !connected,
                onOpenWeb = { onOpenWeb(provider.trackerWebUrl()) },
                onOAuthSignIn = if (provider != TrackerProvider.KITSU) {
                    { onConnectTracker(provider) }
                } else null,
                onCredentialSignIn = if (provider == TrackerProvider.KITSU) onLoginKitsu else null,
                footerContent = if (connected) {
                    {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AssistChip(
                                onClick = { onSelectActiveTracker(provider) },
                                label = {
                                    Text(if (activeTracker == provider) "Active" else "Set Active")
                                },
                                leadingIcon = if (activeTracker == provider) {
                                    {
                                        Icon(
                                            imageVector = Icons.Filled.CheckCircle,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                } else null,
                            )
                            FilledTonalButton(
                                enabled = !busy,
                                onClick = { onSyncTracker(provider) },
                                shape = RoundedCornerShape(16.dp),
                            ) {
                                if (busy) {
                                    AppCircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Outlined.Sync,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Sync")
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            TextButton(onClick = { onLogoutTracker(provider) }) {
                                Text("Sign Out", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                } else null,
            )
        }
    }
}

@Composable
internal fun KitsuProfileSignInDialog(
    onDismiss: () -> Unit,
    onSignIn: (username: String, password: String) -> Unit,
) {
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sign in to Kitsu") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Sign in directly with your Kitsu email or username and password.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                KitsuCredentialInputs(
                    username = username,
                    onUsernameChange = { username = it },
                    password = password,
                    onPasswordChange = { password = it },
                    onSubmit = { onSignIn(username.trim(), password) },
                )
            }
        },
        confirmButton = {
            Button(
                enabled = username.isNotBlank() && password.isNotBlank(),
                shape = RoundedCornerShape(16.dp),
                onClick = { onSignIn(username.trim(), password) },
            ) { Text("Sign in to Kitsu") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
