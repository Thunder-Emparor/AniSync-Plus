package com.anisync.android.presentation.settings

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PersonAddAlt
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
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
import com.anisync.android.presentation.components.UserAvatar
import com.anisync.android.presentation.components.menu.Menu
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
    var showSimklTokenDialog by rememberSaveable { mutableStateOf(false) }
    var showSimklCredentialsDialog by rememberSaveable { mutableStateOf(false) }
    var showKitsuLoginDialog by rememberSaveable { mutableStateOf(false) }
    var logoutTrackerTarget by remember { mutableStateOf<TrackerProvider?>(null) }
    var customClientTarget by remember { mutableStateOf<TrackerProvider?>(null) }
    var accountToRemove by remember { mutableStateOf<Account?>(null) }

    LaunchedEffect(simklStatusMessage) {
        val msg = simklStatusMessage ?: return@LaunchedEffect
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        simklViewModel.clearMessage()
    }

    fun launchOAuth() {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AniListAuth.AUTH_URL)))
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
            TrackerProvider.KITSU -> showKitsuLoginDialog = true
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

    if (showSimklTokenDialog) {
        var tokenInput by rememberSaveable { mutableStateOf("") }
        AppAlertDialog(
            onDismissRequest = { showSimklTokenDialog = false },
            title = { Text("Sign in with Simkl Token") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Paste your Simkl OAuth access token. Make sure a Simkl Client ID is also configured.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        label = { Text("Access Token") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = tokenInput.isNotBlank(),
                    onClick = {
                        showSimklTokenDialog = false
                        simklViewModel.signInWithToken(tokenInput)
                    }
                ) { Text("Connect") }
            },
            dismissButton = {
                TextButton(onClick = { showSimklTokenDialog = false }) {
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
                        text = "Enter your Simkl App Client ID & Secret (redirect URI: anisync://simkl-auth). Leave blank to use the build's default secrets.",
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

    if (showKitsuLoginDialog) {
        var username by rememberSaveable { mutableStateOf("") }
        var password by rememberSaveable { mutableStateOf("") }
        AppAlertDialog(
            onDismissRequest = { showKitsuLoginDialog = false },
            title = { Text("Sign in to Kitsu") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Enter your Kitsu email/username and password.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("Email or Username") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = username.isNotBlank() && password.isNotBlank(),
                    onClick = {
                        showKitsuLoginDialog = false
                        simklViewModel.loginKitsu(username, password)
                    }
                ) { Text("Sign In") }
            },
            dismissButton = {
                TextButton(onClick = { showKitsuLoginDialog = false }) {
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
                    val webUrl = when (currentProvider) {
                        TrackerProvider.KITSU -> "https://kitsu.app"
                        TrackerProvider.MAL -> "https://myanimelist.net"
                        TrackerProvider.MANGABAKA -> "https://mangabaka.org"
                        TrackerProvider.SHIKIMORI -> "https://shikimori.one"
                        else -> "https://anilist.co"
                    }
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
                val iconRes = when (trk) {
                    TrackerProvider.ANILIST -> R.drawable.ic_tracker_anilist
                    TrackerProvider.KITSU -> R.drawable.ic_tracker_kitsu
                    TrackerProvider.MAL -> R.drawable.ic_tracker_mal
                    TrackerProvider.MANGABAKA -> R.drawable.ic_tracker_mangabaka
                    TrackerProvider.SHIKIMORI -> R.drawable.ic_tracker_shikimori
                    TrackerProvider.SIMKL -> R.drawable.ic_tracker_simkl
                }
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

        // ── Swipeable Account Cards (6 Providers in HorizontalPager) ─────────────────────────────
        HorizontalPager(
            state = pagerState,
            pageSpacing = 12.dp,
            modifier = Modifier.fillMaxWidth(),
        ) { page ->
            val pTrk = providers[page]
            when (pTrk) {
                TrackerProvider.ANILIST -> {
                    SettingsGroup(modifier = Modifier.fillMaxWidth()) {
                        accounts.forEach { account ->
                            AccountRow(
                                account = account,
                                isActive = account.id == activeAccount?.id,
                                onSwitch = {
                                    if (account.isExpired) launchOAuth()
                                    else accountViewModel.switch(account.id)
                                },
                                onReauthenticate = ::launchOAuth,
                                onRemove = { accountToRemove = account }
                            )
                        }
                        SettingsItem(
                            title = stringResource(R.string.account_add),
                            subtitle = stringResource(R.string.account_add_desc),
                            icon = Icons.Outlined.PersonAddAlt,
                            onClick = ::launchOAuth
                        )
                    }
                }
                TrackerProvider.SIMKL -> {
                    val prof = simklProfile
                    SettingsGroup(modifier = Modifier.fillMaxWidth()) {
                        if (prof != null) {
                            SimklAccountRow(
                                name = prof.name,
                                avatarUrl = prof.avatarUrl,
                                subtitle = "Connected · ${prof.showsCompleted} shows · ${prof.moviesCompleted} movies",
                                isBusy = simklBusy || simklSyncing,
                                onRefresh = simklViewModel::refreshProfileAndLists,
                                onSignOut = { showSimklLogoutDialog = true },
                            )
                        } else {
                            SettingsItem(
                                title = "Sign in with Simkl",
                                subtitle = if (simklViewModel.simklRepository.hasClientCredentials()) {
                                    "Authorize Movies, TV Series & Anime tracking via Simkl"
                                } else {
                                    "Configure Simkl API Client ID first or use an access token"
                                },
                                icon = Icons.Outlined.PersonAddAlt,
                                onClick = ::launchSimklOAuth,
                            )
                        }
                        SettingsItem(
                            title = if (prof != null) "Switch token / reconnect Simkl" else "Sign in with Access Token",
                            subtitle = "Paste a Simkl OAuth token directly",
                            icon = Icons.Outlined.VpnKey,
                            onClick = { showSimklTokenDialog = true },
                        )
                    }
                }
                else -> {
                    val prof = trackerProfiles[pTrk]
                    val loggedIn = simklViewModel.trackerHubRepository.isLoggedIn(pTrk)
                    val entriesCount = trackerLibraries[pTrk].orEmpty().size
                    val syncing = simklBusy || pTrk in syncingTrackers
                    SettingsGroup(modifier = Modifier.fillMaxWidth()) {
                        if (prof != null || loggedIn) {
                            SimklAccountRow(
                                name = prof?.name ?: pTrk.label,
                                avatarUrl = prof?.avatarUrl,
                                subtitle = prof?.subtitle?.ifBlank { "Connected · $entriesCount items cached" }
                                    ?: "Connected · $entriesCount items cached",
                                isBusy = syncing,
                                onRefresh = { simklViewModel.refreshTracker(pTrk) },
                                onSignOut = { logoutTrackerTarget = pTrk },
                            )
                        } else {
                            val desc = when (pTrk) {
                                TrackerProvider.KITSU -> "Sign in with Kitsu username/email & password"
                                TrackerProvider.MAL -> "Authorize via MyAnimeList OAuth2 (Anime, Manga, Novel)"
                                TrackerProvider.MANGABAKA -> "Authorize via MangaBaka OAuth2 (Manga & Light Novel)"
                                TrackerProvider.SHIKIMORI -> "Authorize via Shikimori OAuth2 (Anime, Manga, Novel)"
                                else -> ""
                            }
                            SettingsItem(
                                title = "Sign in to ${pTrk.label}",
                                subtitle = desc,
                                icon = Icons.Outlined.PersonAddAlt,
                                onClick = { launchProviderAuth(pTrk) },
                            )
                        }
                    }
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

/**
 * One signed-in account: tap to switch, overflow for switch / re-auth / remove. Active account shows
 * a check and can't be removed via the row (logout handles it).
 */
@Composable
private fun AccountRow(
    account: Account,
    isActive: Boolean,
    onSwitch: () -> Unit,
    onReauthenticate: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = !isActive, onClick = onSwitch)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp).fillMaxWidth()
        ) {
            UserAvatar(
                url = account.avatarUrl,
                contentDescription = null,
                size = 44.dp
            )

            Column(
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp)
            ) {
                Text(
                    text = account.name.ifBlank { stringResource(R.string.settings_account_unknown) },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                val status = when {
                    account.isExpired -> stringResource(R.string.account_expired)
                    isActive -> stringResource(R.string.account_active)
                    else -> stringResource(R.string.settings_account_anilist)
                }
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (account.isExpired) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (isActive) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = stringResource(R.string.account_active),
                    tint = MaterialTheme.colorScheme.primary
                )
            } else {
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = null
                        )
                    }
                    Menu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        if (account.isExpired) {
                            item(
                                text = stringResource(R.string.account_reauthenticate),
                                onClick = {
                                    menuExpanded = false
                                    onReauthenticate()
                                }
                            )
                        } else {
                            item(
                                text = stringResource(R.string.account_switch),
                                onClick = {
                                    menuExpanded = false
                                    onSwitch()
                                }
                            )
                        }
                        gap()
                        item(
                            text = stringResource(R.string.account_remove),
                            onClick = {
                                menuExpanded = false
                                onRemove()
                            },
                            destructive = true
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SimklAccountRow(
    name: String,
    avatarUrl: String?,
    subtitle: String,
    isBusy: Boolean,
    onRefresh: () -> Unit,
    onSignOut: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .padding(12.dp)
                .fillMaxWidth(),
        ) {
            UserAvatar(
                url = avatarUrl,
                contentDescription = null,
                size = 44.dp,
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
            ) {
                Text(
                    text = name.ifBlank { "Simkl User" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (isBusy) {
                AppCircularProgressIndicator(modifier = Modifier.size(20.dp))
            } else {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "Connected",
                    tint = MaterialTheme.colorScheme.primary,
                )
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = null,
                        )
                    }
                    Menu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        item(
                            text = "Sync watchlists",
                            onClick = {
                                menuExpanded = false
                                onRefresh()
                            },
                        )
                        gap()
                        item(
                            text = stringResource(R.string.control_log_out),
                            onClick = {
                                menuExpanded = false
                                onSignOut()
                            },
                            destructive = true,
                        )
                    }
                }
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
    Text(
        text = "These settings control your Simkl metadata, watchlist sync, and episode history across Movies, TV Series, and Anime.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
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
            checked = options.autoSyncProgress,
            onCheckedChange = { checked -> onUpdateOptions { it.copy(autoSyncProgress = checked) } },
        )
        SwitchSettingsItem(
            title = "Auto-complete movies",
            subtitle = "Mark movies completed on Simkl automatically after watching",
            checked = options.autoCompleteMovies,
            onCheckedChange = { checked -> onUpdateOptions { it.copy(autoCompleteMovies = checked) } },
        )
        SwitchSettingsItem(
            title = "Prefer English titles",
            subtitle = "Display English Simkl titles when available",
            checked = options.preferEnglishTitles,
            onCheckedChange = { checked -> onUpdateOptions { it.copy(preferEnglishTitles = checked) } },
        )
        SwitchSettingsItem(
            title = "Show adult content (18+)",
            subtitle = "Include mature Simkl results in Discover and search",
            checked = options.showAdultContent,
            onCheckedChange = { checked -> onUpdateOptions { it.copy(showAdultContent = checked) } },
        )

        var showStatusSheet by remember { mutableStateOf(false) }
        val statusOptions = listOf("CURRENT", "PLANNING", "COMPLETED", "PAUSED", "DROPPED")
        SelectionSettingsItem(
            title = "Default watchlist status",
            currentValue = simklStatusLabel(options.defaultWatchlistStatus),
            onClick = { showStatusSheet = true },
        )
        if (showStatusSheet) {
            SettingsPickerSheet(
                title = "Default watchlist status",
                items = statusOptions,
                selected = options.defaultWatchlistStatus,
                itemLabel = { simklStatusLabel(it) },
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
    Spacer(modifier = Modifier.height(8.dp))
}

private fun simklStatusLabel(alStatus: String): String = when (alStatus.uppercase()) {
    "CURRENT" -> "Watching"
    "PLANNING" -> "Plan to Watch"
    "COMPLETED" -> "Completed"
    "PAUSED" -> "On Hold"
    "DROPPED" -> "Dropped"
    else -> "Watching"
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
    Text(
        text = "Configure ${provider.label} metadata preferences, library sync ($entriesCount cached entries), and OAuth options.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
    )

    SectionLabel("Content & sync")
    SettingsGroup {
        SwitchSettingsItem(
            title = "Auto-sync progress",
            subtitle = "Automatically update progress on ${provider.label} after watching or reading >= 82%",
            checked = options.autoSyncProgress,
            onCheckedChange = { checked -> onUpdateOptions { it.copy(autoSyncProgress = checked) } },
        )
        SwitchSettingsItem(
            title = "Prefer English titles",
            subtitle = "Display English ${provider.label} titles when available",
            checked = options.preferEnglishTitles,
            onCheckedChange = { checked -> onUpdateOptions { it.copy(preferEnglishTitles = checked) } },
        )
        SwitchSettingsItem(
            title = "Show mature results",
            subtitle = "Include mature catalog entries on ${provider.label}",
            checked = options.showAdultContent,
            onCheckedChange = { checked -> onUpdateOptions { it.copy(showAdultContent = checked) } },
        )

        var showStatusSheet by remember { mutableStateOf(false) }
        val statusOptions = listOf("CURRENT", "PLANNING", "COMPLETED", "PAUSED", "DROPPED")
        SelectionSettingsItem(
            title = "Default list status",
            currentValue = simklStatusLabel(options.defaultStatus),
            onClick = { showStatusSheet = true },
        )
        if (showStatusSheet) {
            SettingsPickerSheet(
                title = "Default list status",
                items = statusOptions,
                selected = options.defaultStatus,
                itemLabel = { simklStatusLabel(it) },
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
                subtitle = if (options.customClientId.isNotBlank()) "Custom ID set" else "Using built-in Yugen Client ID",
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
    Spacer(modifier = Modifier.height(8.dp))
}

