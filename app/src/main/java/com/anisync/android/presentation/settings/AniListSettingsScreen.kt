package com.anisync.android.presentation.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Explicit
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anisync.android.R
import com.anisync.android.data.account.Account
import com.anisync.android.extension.AppModeSync
import com.anisync.android.extension.TrackerProvider
import com.anisync.android.presentation.components.AppAlertDialog
import com.anisync.android.presentation.components.AppCircularProgressIndicator
import com.anisync.android.presentation.components.IconTooltip
import com.anisync.android.presentation.components.TrackerAccountDisplay
import com.anisync.android.presentation.components.TrackingServiceAuthCard
import com.anisync.android.presentation.components.trackerIconRes
import com.anisync.android.presentation.components.trackerStatusDisplayLabel
import com.anisync.android.presentation.components.trackerSupportedModesSummary
import com.anisync.android.presentation.components.trackerWebUrl
import com.anisync.android.presentation.login.AniListAuth
import com.anisync.android.presentation.settings.components.SettingsPickerSheet
import com.anisync.android.simkl.SimklOptionsConfig
import com.anisync.android.util.AniListUrls
import com.anisync.android.util.AppLinksUtil
import kotlinx.coroutines.launch

/**
 * Tracking Settings: one unified screen featuring swipeable AniList & Simkl account cards.
 * Swiping or toggling between the AniList card and Simkl card automatically switches the options
 * section below between AniList account settings and Simkl tracking/sync settings.
 */
@Composable
fun AniListSettingsScreen(
    onLogout: () -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenSentFollowRequests: () -> Unit = {},
    accountViewModel: AccountViewModel = hiltViewModel(),
    optionsViewModel: AniListOptionsViewModel = hiltViewModel(),
    simklViewModel: SimklSettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val accounts by accountViewModel.accounts.collectAsStateWithLifecycle()
    val activeAccount by accountViewModel.activeAccount.collectAsStateWithLifecycle()
    val optionsState by optionsViewModel.uiState.collectAsStateWithLifecycle()

    val simklProfile by simklViewModel.profile.collectAsStateWithLifecycle()
    val simklOptions by simklViewModel.options.collectAsStateWithLifecycle()
    val simklToken by simklViewModel.accessToken.collectAsStateWithLifecycle()
    val simklClientId by simklViewModel.customClientId.collectAsStateWithLifecycle()
    val simklClientSecret by simklViewModel.customClientSecret.collectAsStateWithLifecycle()
    val simklBusy by simklViewModel.isBusy.collectAsStateWithLifecycle()
    val simklSyncing by simklViewModel.isSyncingLists.collectAsStateWithLifecycle()
    val simklStatusMessage by simklViewModel.statusMessage.collectAsStateWithLifecycle()

    val trackerProfiles by simklViewModel.trackerProfiles.collectAsStateWithLifecycle()
    val trackerLibraries by simklViewModel.trackerLibraries.collectAsStateWithLifecycle()
    val trackerOptions by simklViewModel.trackerOptions.collectAsStateWithLifecycle()
    val syncingTrackers by simklViewModel.syncingTrackers.collectAsStateWithLifecycle()

    val providers = TrackerProvider.entries
    val initialIdx = providers.indexOf(AppModeSync.activeTracker.value).coerceAtLeast(0)
    val pagerState = rememberPagerState(
        initialPage = initialIdx,
        pageCount = { providers.size },
    )
    val currentProvider = providers[pagerState.currentPage]

    var showLogoutDialog by rememberSaveable { mutableStateOf(false) }
    var showSimklLogoutDialog by rememberSaveable { mutableStateOf(false) }
    var showSimklCredentialsDialog by rememberSaveable { mutableStateOf(false) }
    var logoutTrackerTarget by remember { mutableStateOf<TrackerProvider?>(null) }
    var customClientTarget by remember { mutableStateOf<TrackerProvider?>(null) }
    var accountToRemove by remember { mutableStateOf<Account?>(null) }

    LaunchedEffect(simklStatusMessage) {
        val msg = simklStatusMessage ?: return@LaunchedEffect
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        simklViewModel.clearMessage()
    }

    fun launchOAuth() {
        AppLinksUtil.openInBrowser(context, AniListAuth.AUTH_URL)
    }

    fun launchSimklOAuth() {
        val url = simklViewModel.simklRepository.buildAuthorizeUrl()
        if (url != null) {
            AppLinksUtil.openInBrowser(context, url)
        } else {
            showSimklCredentialsDialog = true
        }
    }

    fun launchProviderAuth(provider: TrackerProvider) {
        when (provider) {
            TrackerProvider.ANILIST -> launchOAuth()
            TrackerProvider.SIMKL -> launchSimklOAuth()
            TrackerProvider.KITSU -> Unit
            else -> {
                val url = simklViewModel.trackerHubRepository.buildAuthorizeUrl(provider)
                if (url != null) AppLinksUtil.openInBrowser(context, url)
            }
        }
    }

    if (showLogoutDialog) {
        AppAlertDialog(
            onDismissRequest = { showLogoutDialog = false },
            title = { Text(stringResource(R.string.logout_dialog_title)) },
            text = { Text(stringResource(R.string.logout_dialog_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLogoutDialog = false
                        accountViewModel.logoutActive()
                    }
                ) {
                    Text(
                        stringResource(R.string.logout_dialog_confirm),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    accountToRemove?.let { target ->
        AppAlertDialog(
            onDismissRequest = { accountToRemove = null },
            title = { Text(stringResource(R.string.account_remove_dialog_title)) },
            text = {
                Text(stringResource(R.string.account_remove_dialog_message, target.name.ifBlank { "?" }))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        accountToRemove = null
                        accountViewModel.remove(target.id)
                    }
                ) {
                    Text(
                        stringResource(R.string.account_remove),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { accountToRemove = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showSimklLogoutDialog) {
        AppAlertDialog(
            onDismissRequest = { showSimklLogoutDialog = false },
            title = { Text("Sign out of Simkl?") },
            text = { Text("Your local cached Simkl watchlists will be cleared from this device.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSimklLogoutDialog = false
                        simklViewModel.logout()
                    }
                ) {
                    Text(
                        stringResource(R.string.logout_dialog_confirm),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showSimklLogoutDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showSimklCredentialsDialog) {
        var idInput by rememberSaveable { mutableStateOf(simklClientId) }
        var secretInput by rememberSaveable { mutableStateOf(simklClientSecret) }
        AppAlertDialog(
            onDismissRequest = { showSimklCredentialsDialog = false },
            title = { Text("Simkl API Credentials") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Enter your Simkl App Client ID & Secret (PKCE redirect: com.kotatsu.deepsync://oauth/simkl, or secret redirect: anisync://simkl-auth). Leave blank to use the built-in Yugen PKCE client.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = idInput,
                        onValueChange = { idInput = it },
                        label = { Text("Client ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = secretInput,
                        onValueChange = { secretInput = it },
                        label = { Text("Client Secret") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSimklCredentialsDialog = false
                        simklViewModel.saveCredentials(idInput, secretInput)
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showSimklCredentialsDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    logoutTrackerTarget?.let { trk ->
        AppAlertDialog(
            onDismissRequest = { logoutTrackerTarget = null },
            title = { Text("Sign out of ${trk.label}?") },
            text = { Text("Your local cached ${trk.label} library will be cleared from this device.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        logoutTrackerTarget = null
                        simklViewModel.logoutTracker(trk)
                    }
                ) {
                    Text(stringResource(R.string.logout_dialog_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { logoutTrackerTarget = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    customClientTarget?.let { trk ->
        val existing = trackerOptions[trk]?.customClientId.orEmpty()
        var cid by rememberSaveable(trk.name) { mutableStateOf(existing) }
        AppAlertDialog(
            onDismissRequest = { customClientTarget = null },
            title = { Text("${trk.label} Client ID") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Optional: override the default Yugen OAuth Client ID for ${trk.label}. Leave blank for built-in default.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = cid,
                        onValueChange = { cid = it },
                        label = { Text("Custom Client ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        simklViewModel.updateTrackerOptions(trk) { it.copy(customClientId = cid.trim()) }
                        customClientTarget = null
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { customClientTarget = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    SettingsScreenScaffold(
        title = stringResource(R.string.settings_anilist_account),
        onBackClick = onBackClick,
        modifier = modifier,
        actions = {
            when (currentProvider) {
                TrackerProvider.ANILIST -> {
                    val active = activeAccount
                    if (active != null && active.name.isNotBlank()) {
                        IconTooltip(stringResource(R.string.settings_open_in_web)) {
                            IconButton(
                                onClick = { AppLinksUtil.openInBrowser(context, AniListUrls.userUrl(active.name)) }
                            ) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, stringResource(R.string.settings_open_in_web))
                            }
                        }
                        IconTooltip(stringResource(R.string.control_log_out)) {
                            IconButton(onClick = { showLogoutDialog = true }) {
                                Icon(
                                    Icons.AutoMirrored.Filled.Logout,
                                    stringResource(R.string.control_log_out),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
                TrackerProvider.SIMKL -> {
                    IconTooltip("Open Simkl on web") {
                        IconButton(onClick = { AppLinksUtil.openInBrowser(context, "https://simkl.com") }) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, "Open Simkl on web")
                        }
                    }
                    if (simklProfile != null || simklToken.isNotBlank()) {
                        IconTooltip(stringResource(R.string.control_log_out)) {
                            IconButton(onClick = { showSimklLogoutDialog = true }) {
                                Icon(
                                    Icons.AutoMirrored.Filled.Logout,
                                    stringResource(R.string.control_log_out),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
                else -> {
                    val webUrl = currentProvider.trackerWebUrl()
                    IconTooltip("Open ${currentProvider.label} on web") {
                        IconButton(onClick = { AppLinksUtil.openInBrowser(context, webUrl) }) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, "Open ${currentProvider.label} on web")
                        }
                    }
                    if (simklViewModel.trackerHubRepository.isLoggedIn(currentProvider)) {
                        IconTooltip(stringResource(R.string.control_log_out)) {
                            IconButton(onClick = { logoutTrackerTarget = currentProvider }) {
                                Icon(
                                    Icons.AutoMirrored.Filled.Logout,
                                    stringResource(R.string.control_log_out),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }
    ) {
        // ── Swipeable 6-Provider Header Pills ────────────────────────────────────────────────────
        SectionLabel(stringResource(R.string.settings_account))
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 4.dp),
        ) {
            itemsIndexed(providers) { idx, trk ->
                val iconRes = trk.trackerIconRes()
                FilterChip(
                    selected = pagerState.currentPage == idx,
                    onClick = { coroutineScope.launch { pagerState.animateScrollToPage(idx) } },
                    leadingIcon = {
                        if (trk == TrackerProvider.MANGABAKA) {
                            androidx.compose.foundation.Image(
                                painter = painterResource(iconRes),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        } else {
                            Icon(
                                painter = painterResource(iconRes),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    },
                    label = { Text(trk.label) },
                )
            }
        }

        // ── Unified Swipeable Account & Sign-In Cards (All 6 Providers) ──────────────────────────
        HorizontalPager(
            state = pagerState,
            pageSpacing = 12.dp,
            modifier = Modifier.fillMaxWidth(),
        ) { page ->
            val pTrk = providers[page]
            when (pTrk) {
                TrackerProvider.ANILIST -> {
                    val accountDisplays = accounts.map { account ->
                        val isActive = account.id == activeAccount?.id
                        val status = when {
                            account.isExpired -> stringResource(R.string.account_expired)
                            isActive -> stringResource(R.string.account_active)
                            else -> stringResource(R.string.settings_account_anilist)
                        }
                        TrackerAccountDisplay(
                            id = account.id.toString(),
                            name = account.name.ifBlank { stringResource(R.string.settings_account_unknown) },
                            avatarUrl = account.avatarUrl,
                            statusText = status,
                            isActive = isActive,
                            isExpired = account.isExpired,
                            onRowClick = if (!isActive) {
                                {
                                    if (account.isExpired) launchOAuth()
                                    else accountViewModel.switch(account.id)
                                }
                            } else null,
                            onSwitch = if (!isActive && !account.isExpired) {
                                { accountViewModel.switch(account.id) }
                            } else null,
                            onReauthenticate = if (!isActive && account.isExpired) ::launchOAuth else null,
                            onRemoveOrSignOut = if (!isActive) {
                                { accountToRemove = account }
                            } else {
                                { showLogoutDialog = true }
                            },
                            removeLabel = if (isActive) {
                                stringResource(R.string.control_log_out)
                            } else {
                                stringResource(R.string.account_remove)
                            },
                        )
                    }
                    TrackingServiceAuthCard(
                        provider = TrackerProvider.ANILIST,
                        accounts = accountDisplays,
                        headerSubtitle = if (accounts.isEmpty()) {
                            TrackerProvider.ANILIST.trackerSupportedModesSummary()
                        } else {
                            "${accounts.size} account${if (accounts.size == 1) "" else "s"} on this device · ${TrackerProvider.ANILIST.trackerSupportedModesSummary()}"
                        },
                        primaryButtonText = if (accounts.isEmpty()) {
                            stringResource(R.string.empty_sign_in_title)
                        } else {
                            stringResource(R.string.account_add_desc)
                        },
                        showSignInSection = true,
                        onOAuthSignIn = ::launchOAuth,
                    )
                }
                TrackerProvider.SIMKL -> {
                    val prof = simklProfile
                    val hasCreds = simklViewModel.simklRepository.hasClientCredentials()
                    val accountDisplays = if (prof != null) {
                        listOf(
                            TrackerAccountDisplay(
                                id = prof.id.ifBlank { "simkl" },
                                name = prof.name.ifBlank { "Simkl User" },
                                avatarUrl = prof.avatarUrl,
                                statusText = "Connected · ${prof.showsCompleted} shows · ${prof.moviesCompleted} movies",
                                isActive = true,
                                isBusy = simklBusy || simklSyncing,
                                onSync = simklViewModel::refreshProfileAndLists,
                                onRemoveOrSignOut = { showSimklLogoutDialog = true },
                            )
                        )
                    } else emptyList()
                    TrackingServiceAuthCard(
                        provider = TrackerProvider.SIMKL,
                        accounts = accountDisplays,
                        isBusy = simklBusy || simklSyncing,
                        showSignInSection = accountDisplays.isEmpty(),
                        secondaryButtonText = if (accountDisplays.isEmpty() && !hasCreds) {
                            "Configure Simkl API credentials"
                        } else null,
                        onSecondaryClick = { showSimklCredentialsDialog = true },
                        onConfigure = { showSimklCredentialsDialog = true },
                        onOAuthSignIn = ::launchSimklOAuth,
                    )
                }
                else -> {
                    val prof = trackerProfiles[pTrk]
                    val loggedIn = simklViewModel.trackerHubRepository.isLoggedIn(pTrk)
                    val entriesCount = trackerLibraries[pTrk].orEmpty().size
                    val syncing = simklBusy || pTrk in syncingTrackers
                    val accountDisplays = if (prof != null || loggedIn) {
                        listOf(
                            TrackerAccountDisplay(
                                id = prof?.id?.ifBlank { pTrk.name } ?: pTrk.name,
                                name = prof?.name?.ifBlank { pTrk.label } ?: pTrk.label,
                                avatarUrl = prof?.avatarUrl,
                                statusText = prof?.subtitle?.ifBlank { "Connected · $entriesCount items cached" }
                                    ?: "Connected · $entriesCount items cached",
                                isActive = true,
                                isBusy = syncing,
                                onSync = { simklViewModel.refreshTracker(pTrk) },
                                onRemoveOrSignOut = { logoutTrackerTarget = pTrk },
                            )
                        )
                    } else emptyList()
                    TrackingServiceAuthCard(
                        provider = pTrk,
                        accounts = accountDisplays,
                        isBusy = syncing,
                        showSignInSection = accountDisplays.isEmpty(),
                        onConfigure = if (pTrk != TrackerProvider.KITSU) {
                            { customClientTarget = pTrk }
                        } else null,
                        onOAuthSignIn = if (pTrk != TrackerProvider.KITSU) {
                            { launchProviderAuth(pTrk) }
                        } else null,
                        onCredentialSignIn = if (pTrk == TrackerProvider.KITSU) {
                            simklViewModel::loginKitsu
                        } else null,
                    )
                }
            }
        }

        // ── Options Below Card (Automatically Matched to Selected Tracker Card) ─────────────────
        when (currentProvider) {
            TrackerProvider.ANILIST -> {
                if (activeAccount != null) {
                    if (optionsState.isLoading && optionsState.options == null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp),
                            contentAlignment = Alignment.Center,
                        ) { AppCircularProgressIndicator() }
                    } else {
                        AniListOptionsContent(optionsState, optionsViewModel::onAction, onOpenSentFollowRequests)
                    }
                }
            }
            TrackerProvider.SIMKL -> {
                SimklOptionsContent(
                    profile = simklProfile,
                    options = simklOptions,
                    hasCredentials = simklViewModel.simklRepository.hasClientCredentials(),
                    isLoggedIn = simklToken.isNotBlank(),
                    isBusy = simklBusy || simklSyncing,
                    onUpdateOptions = simklViewModel::updateOptions,
                    onOpenCredentials = { showSimklCredentialsDialog = true },
                    onSyncNow = simklViewModel::refreshProfileAndLists,
                    onClearCache = simklViewModel::clearLocalCache,
                    onRequestSignIn = ::launchSimklOAuth,
                )
            }
            else -> {
                val opts = trackerOptions[currentProvider] ?: com.anisync.android.tracker.TrackerServiceOptions()
                val loggedIn = simklViewModel.trackerHubRepository.isLoggedIn(currentProvider)
                val entries = trackerLibraries[currentProvider].orEmpty()
                val busy = simklBusy || currentProvider in syncingTrackers
                GenericTrackerOptionsContent(
                    provider = currentProvider,
                    entriesCount = entries.size,
                    options = opts,
                    isLoggedIn = loggedIn,
                    isBusy = busy,
                    onUpdateOptions = { tr -> simklViewModel.updateTrackerOptions(currentProvider, tr) },
                    onSyncNow = { simklViewModel.refreshTracker(currentProvider) },
                    onClearCache = { simklViewModel.clearTrackerCache(currentProvider) },
                    onOpenClientId = if (currentProvider != TrackerProvider.KITSU) {
                        { customClientTarget = currentProvider }
                    } else null,
                    onRequestSignIn = { launchProviderAuth(currentProvider) },
                )
            }
        }
    }
}

@Composable
private fun SimklOptionsContent(
    profile: com.anisync.android.simkl.SimklAccountProfile?,
    options: SimklOptionsConfig,
    hasCredentials: Boolean,
    isLoggedIn: Boolean,
    isBusy: Boolean,
    onUpdateOptions: ((SimklOptionsConfig) -> SimklOptionsConfig) -> Unit,
    onOpenCredentials: () -> Unit,
    onSyncNow: () -> Unit,
    onClearCache: () -> Unit,
    onRequestSignIn: () -> Unit,
) {
    SectionHeader(
        "These settings control your Simkl metadata, watchlist sync, and episode history across Movies, TV Series, and Anime."
    )

    if (profile != null) {
        SectionLabel("Simkl stats")
        SettingsGroup {
            SettingsItem(
                title = "Completed library",
                subtitle = "${profile.moviesCompleted} Movies · ${profile.showsCompleted} Shows · ${profile.animeCompleted} Anime",
                onClick = onSyncNow,
            )
            SettingsItem(
                title = "Watch history",
                subtitle = "${profile.episodesWatched} episodes · ${(profile.minutesWatched / 60)} hours logged",
                onClick = onSyncNow,
            )
        }
    }

    SectionLabel("Content & sync")
    SettingsGroup {
        SwitchSettingsItem(
            title = "Auto-sync episode progress",
            subtitle = "Automatically log watched episodes to Simkl once playback reaches 85%",
            icon = Icons.Outlined.Sync,
            checked = options.autoSyncProgress,
            onCheckedChange = { checked -> onUpdateOptions { it.copy(autoSyncProgress = checked) } },
        )
        SwitchSettingsItem(
            title = "Auto-complete movies",
            subtitle = "Mark movies completed on Simkl automatically after watching",
            icon = Icons.Outlined.Movie,
            checked = options.autoCompleteMovies,
            onCheckedChange = { checked -> onUpdateOptions { it.copy(autoCompleteMovies = checked) } },
        )
        SwitchSettingsItem(
            title = "Prefer English titles",
            subtitle = "Display English Simkl titles when available",
            icon = Icons.Outlined.Translate,
            checked = options.preferEnglishTitles,
            onCheckedChange = { checked -> onUpdateOptions { it.copy(preferEnglishTitles = checked) } },
        )
        SwitchSettingsItem(
            title = "Show adult content (18+)",
            subtitle = "Include mature Simkl results in Discover and search",
            icon = Icons.Outlined.Explicit,
            checked = options.showAdultContent,
            onCheckedChange = { checked -> onUpdateOptions { it.copy(showAdultContent = checked) } },
        )

        var showStatusSheet by remember { mutableStateOf(false) }
        val statusOptions = listOf("CURRENT", "PLANNING", "PAUSED", "COMPLETED", "DROPPED")
        SelectionSettingsItem(
            title = "Default watchlist status",
            currentValue = trackerStatusDisplayLabel(options.defaultWatchlistStatus),
            icon = Icons.Outlined.BookmarkBorder,
            onClick = { showStatusSheet = true },
        )
        if (showStatusSheet) {
            SettingsPickerSheet(
                title = "Default watchlist status",
                items = statusOptions,
                selected = options.defaultWatchlistStatus,
                itemLabel = { trackerStatusDisplayLabel(it) },
                onSelect = { chosen: String ->
                    onUpdateOptions { it.copy(defaultWatchlistStatus = chosen) }
                    showStatusSheet = false
                },
                onDismiss = { showStatusSheet = false },
            )
        }
    }

    SectionLabel("Connection & storage")
    SettingsGroup {
        SettingsItem(
            title = "Sync Simkl watchlists",
            subtitle = when {
                !isLoggedIn -> "Sign in to Simkl above to sync Movies, Shows & Anime lists"
                isBusy -> "Syncing your Simkl library..."
                else -> "Fetch latest Movies, TV Series, and Anime watchlists from Simkl"
            },
            icon = Icons.Outlined.Sync,
            onClick = {
                if (isLoggedIn) onSyncNow() else onRequestSignIn()
            },
        )
        SettingsItem(
            title = "API credentials (Client ID & Secret)",
            subtitle = if (hasCredentials) {
                "Configured — tap to customize Client ID / Secret"
            } else {
                "Not set — configure Simkl API keys for OAuth and metadata"
            },
            icon = Icons.Outlined.Tune,
            onClick = onOpenCredentials,
        )
        SettingsItem(
            title = "Clear cached Simkl lists",
            subtitle = "Remove locally cached watchlists without signing out",
            icon = Icons.Outlined.DeleteOutline,
            onClick = onClearCache,
        )
    }
}

@Composable
private fun GenericTrackerOptionsContent(
    provider: TrackerProvider,
    entriesCount: Int,
    options: com.anisync.android.tracker.TrackerServiceOptions,
    isLoggedIn: Boolean,
    isBusy: Boolean,
    onUpdateOptions: ((com.anisync.android.tracker.TrackerServiceOptions) -> com.anisync.android.tracker.TrackerServiceOptions) -> Unit,
    onSyncNow: () -> Unit,
    onClearCache: () -> Unit,
    onOpenClientId: (() -> Unit)?,
    onRequestSignIn: () -> Unit,
) {
    SectionHeader(
        "Configure ${provider.label} metadata preferences, library sync ($entriesCount cached entries), and connection options."
    )

    SectionLabel("Content & sync")
    SettingsGroup {
        SwitchSettingsItem(
            title = "Auto-sync progress",
            subtitle = "Automatically update progress on ${provider.label} after watching or reading >= 82%",
            icon = Icons.Outlined.Sync,
            checked = options.autoSyncProgress,
            onCheckedChange = { checked -> onUpdateOptions { it.copy(autoSyncProgress = checked) } },
        )
        SwitchSettingsItem(
            title = "Prefer English titles",
            subtitle = "Display English ${provider.label} titles when available",
            icon = Icons.Outlined.Translate,
            checked = options.preferEnglishTitles,
            onCheckedChange = { checked -> onUpdateOptions { it.copy(preferEnglishTitles = checked) } },
        )
        SwitchSettingsItem(
            title = "Show mature results",
            subtitle = "Include mature catalog entries on ${provider.label}",
            icon = Icons.Outlined.Explicit,
            checked = options.showAdultContent,
            onCheckedChange = { checked -> onUpdateOptions { it.copy(showAdultContent = checked) } },
        )

        var showStatusSheet by remember { mutableStateOf(false) }
        val statusOptions = listOf("CURRENT", "PLANNING", "PAUSED", "COMPLETED", "DROPPED")
        SelectionSettingsItem(
            title = "Default list status",
            currentValue = trackerStatusDisplayLabel(options.defaultStatus),
            icon = Icons.Outlined.BookmarkBorder,
            onClick = { showStatusSheet = true },
        )
        if (showStatusSheet) {
            SettingsPickerSheet(
                title = "Default list status",
                items = statusOptions,
                selected = options.defaultStatus,
                itemLabel = { trackerStatusDisplayLabel(it) },
                onSelect = { chosen: String ->
                    onUpdateOptions { it.copy(defaultStatus = chosen) }
                    showStatusSheet = false
                },
                onDismiss = { showStatusSheet = false },
            )
        }
    }

    SectionLabel("Connection & storage")
    SettingsGroup {
        SettingsItem(
            title = "Sync ${provider.label} library",
            subtitle = when {
                !isLoggedIn -> "Sign in above to sync your ${provider.label} lists"
                isBusy -> "Syncing your ${provider.label} lists..."
                else -> "Fetch latest tracked titles from ${provider.label}"
            },
            icon = Icons.Outlined.Sync,
            onClick = { if (isLoggedIn) onSyncNow() else onRequestSignIn() },
        )
        onOpenClientId?.let { openCid ->
            SettingsItem(
                title = "Custom Client ID (Optional)",
                subtitle = if (options.customClientId.isNotBlank()) "Custom ID set" else "Using built-in Client ID",
                icon = Icons.Outlined.Tune,
                onClick = openCid,
            )
        }
        SettingsItem(
            title = "Clear cached ${provider.label} library",
            subtitle = "Remove locally cached lists without signing out",
            icon = Icons.Outlined.DeleteOutline,
            onClick = onClearCache,
        )
    }
}

