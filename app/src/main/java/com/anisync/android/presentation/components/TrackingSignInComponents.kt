package com.anisync.android.presentation.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.PersonAddAlt
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anisync.android.R
import com.anisync.android.extension.AppContentMode
import com.anisync.android.extension.TrackerProvider
import com.anisync.android.presentation.components.menu.Menu

/**
 * Shared UI state describing a signed-in tracking service account row so all tracking providers
 * (AniList, Kitsu, MyAnimeList, MangaBaka, Shikimori, Simkl) render with identical structure.
 */
@Immutable
internal data class TrackerAccountDisplay(
    val id: String,
    val name: String,
    val avatarUrl: String?,
    val statusText: String,
    val isActive: Boolean = false,
    val isExpired: Boolean = false,
    val isBusy: Boolean = false,
    val onRowClick: (() -> Unit)? = null,
    val onSwitch: (() -> Unit)? = null,
    val onReauthenticate: (() -> Unit)? = null,
    val onSync: (() -> Unit)? = null,
    val onRemoveOrSignOut: (() -> Unit)? = null,
    val removeLabel: String? = null,
)

internal fun TrackerProvider.trackerIconRes(): Int = when (this) {
    TrackerProvider.ANILIST -> R.drawable.ic_tracker_anilist
    TrackerProvider.KITSU -> R.drawable.ic_tracker_kitsu
    TrackerProvider.MAL -> R.drawable.ic_tracker_mal
    TrackerProvider.MANGABAKA -> R.drawable.ic_tracker_mangabaka
    TrackerProvider.SHIKIMORI -> R.drawable.ic_tracker_shikimori
    TrackerProvider.SIMKL -> R.drawable.ic_tracker_simkl
}

internal fun TrackerProvider.trackerWebUrl(): String = when (this) {
    TrackerProvider.ANILIST -> "https://anilist.co"
    TrackerProvider.KITSU -> "https://kitsu.app"
    TrackerProvider.MAL -> "https://myanimelist.net"
    TrackerProvider.MANGABAKA -> "https://mangabaka.org"
    TrackerProvider.SHIKIMORI -> "https://shikimori.one"
    TrackerProvider.SIMKL -> "https://simkl.com"
}

internal fun TrackerProvider.trackerAuthMethodLabel(): String = when (this) {
    TrackerProvider.ANILIST -> "OAuth 2.0"
    TrackerProvider.KITSU -> "Credentials"
    TrackerProvider.MAL, TrackerProvider.MANGABAKA -> "OAuth 2.0 · PKCE"
    TrackerProvider.SHIKIMORI, TrackerProvider.SIMKL -> "OAuth 2.0"
}

internal fun TrackerProvider.trackerSupportedModesSummary(): String =
    AppContentMode.entries.filter { supports(it) }.joinToString(" · ") { it.label }

internal fun TrackerProvider.trackerSignInDescription(): String = when (this) {
    TrackerProvider.ANILIST ->
        "Sign in via AniList OAuth 2.0 for library sync, custom lists, social feed, and reviews."
    TrackerProvider.KITSU ->
        "Sign in directly with your Kitsu email or username and password."
    TrackerProvider.MAL ->
        "Authorize via MyAnimeList OAuth 2.0 for anime, manga, and novel list sync."
    TrackerProvider.MANGABAKA ->
        "Authorize via MangaBaka OAuth 2.0 for manga and light novel tracking."
    TrackerProvider.SHIKIMORI ->
        "Authorize via Shikimori OAuth 2.0 for anime, manga, and light novel lists."
    TrackerProvider.SIMKL ->
        "Authorize via Simkl OAuth 2.0 for TV series, movies, and anime watchlists."
}

internal fun trackerStatusDisplayLabel(rawStatus: String): String = when (rawStatus.uppercase()) {
    "CURRENT" -> "Watching / Reading"
    "PLANNING" -> "Planning"
    "COMPLETED" -> "Completed"
    "PAUSED" -> "Paused"
    "DROPPED" -> "Dropped"
    "REPEATING" -> "Rewatching / Rereading"
    else -> "Watching / Reading"
}

/** Circular brand badge shared across all tracker cards and shelves. */
@Composable
internal fun TrackerLogoBadge(
    provider: TrackerProvider,
    size: Int = 44,
    modifier: Modifier = Modifier,
) {
    val iconRes = provider.trackerIconRes()
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shape = CircleShape,
        modifier = modifier.size(size.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (provider == TrackerProvider.MANGABAKA) {
                Image(
                    painter = painterResource(iconRes),
                    contentDescription = provider.label,
                    modifier = Modifier
                        .size((size * 0.62f).dp)
                        .clip(CircleShape),
                )
            } else {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = provider.label,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size((size * 0.56f).dp),
                )
            }
        }
    }
}

/** Consistent header for any tracking provider card or sign-in sheet. */
@Composable
internal fun TrackingServiceHeader(
    provider: TrackerProvider,
    subtitle: String = provider.trackerSupportedModesSummary(),
    isActiveService: Boolean = false,
    onOpenWeb: (() -> Unit)? = null,
    onConfigure: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        TrackerLogoBadge(provider = provider, size = 44)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = provider.label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text(
                        text = provider.trackerAuthMethodLabel(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
                if (isActiveService) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = "Active",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        onConfigure?.let { configure ->
            IconButton(onClick = configure) {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = "Configure ${provider.label}",
                )
            }
        }
        onOpenWeb?.let { openWeb ->
            IconButton(onClick = openWeb) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = "Open ${provider.label} on web",
                )
            }
        }
    }
}

/** Uniform signed-in account row across all 6 tracking providers. */
@Composable
internal fun TrackingConnectedAccountRow(
    account: TrackerAccountDisplay,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val hasOverflow = account.onSwitch != null ||
        account.onReauthenticate != null ||
        account.onSync != null ||
        account.onRemoveOrSignOut != null

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .then(
                if (account.onRowClick != null) Modifier.clickable(onClick = account.onRowClick)
                else Modifier
            ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            UserAvatar(
                url = account.avatarUrl,
                contentDescription = null,
                size = 40.dp,
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = account.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = account.statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (account.isExpired) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (account.isBusy) {
                AppCircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                if (account.isActive) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = stringResource(R.string.account_active),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(end = if (hasOverflow) 2.dp else 4.dp),
                    )
                }
                if (hasOverflow) {
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(
                                imageVector = Icons.Filled.MoreVert,
                                contentDescription = null,
                            )
                        }
                        Menu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                            account.onReauthenticate?.let { reauth ->
                                item(
                                    text = stringResource(R.string.account_reauthenticate),
                                    onClick = {
                                        menuExpanded = false
                                        reauth()
                                    },
                                )
                            }
                            account.onSwitch?.let { switchAccount ->
                                item(
                                    text = stringResource(R.string.account_switch),
                                    leadingIcon = Icons.Filled.CheckCircle,
                                    onClick = {
                                        menuExpanded = false
                                        switchAccount()
                                    },
                                )
                            }
                            account.onSync?.let { sync ->
                                item(
                                    text = "Sync library",
                                    leadingIcon = Icons.Outlined.Sync,
                                    onClick = {
                                        menuExpanded = false
                                        sync()
                                    },
                                )
                            }
                            account.onRemoveOrSignOut?.let { signOut ->
                                if (account.onReauthenticate != null ||
                                    account.onSwitch != null ||
                                    account.onSync != null
                                ) {
                                    gap()
                                }
                                item(
                                    text = account.removeLabel ?: stringResource(R.string.control_log_out),
                                    leadingIcon = Icons.AutoMirrored.Filled.Logout,
                                    onClick = {
                                        menuExpanded = false
                                        signOut()
                                    },
                                    destructive = true,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Shared credential form fields for direct-credential tracking services (currently Kitsu).
 * Reused identically inside cards and modal sheets.
 */
@Composable
internal fun KitsuCredentialInputs(
    username: String,
    onUsernameChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    enabled: Boolean = true,
    onSubmit: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var passwordVisible by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedTextField(
            value = username,
            onValueChange = onUsernameChange,
            label = { Text("Email or Username") },
            enabled = enabled,
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Email,
                imeAction = ImeAction.Next,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password,
            onValueChange = onPasswordChange,
            label = { Text("Password") },
            enabled = enabled,
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = {
                if (enabled && username.isNotBlank() && password.isNotBlank()) onSubmit()
            }),
            trailingIcon = {
                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                    Icon(
                        imageVector = if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = if (passwordVisible) "Hide password" else "Show password",
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Unified tracking service card shared by Settings -> Tracking Settings and Profile -> Trackers.
 * Keeps card geometry, padding, typography, headers, credential forms, and action buttons identical
 * across AniList, Kitsu, MyAnimeList, MangaBaka, Shikimori, and Simkl.
 */
@Composable
internal fun TrackingServiceAuthCard(
    provider: TrackerProvider,
    accounts: List<TrackerAccountDisplay>,
    modifier: Modifier = Modifier,
    headerSubtitle: String = provider.trackerSupportedModesSummary(),
    isActiveService: Boolean = false,
    isHighlighted: Boolean = false,
    isBusy: Boolean = false,
    primaryButtonText: String = if (accounts.isEmpty()) "Sign in to ${provider.label}" else "Add another ${provider.label} account",
    showSignInSection: Boolean = accounts.isEmpty(),
    secondaryButtonText: String? = null,
    onSecondaryClick: (() -> Unit)? = null,
    onOpenWeb: (() -> Unit)? = null,
    onConfigure: (() -> Unit)? = null,
    onOAuthSignIn: (() -> Unit)? = null,
    onCredentialSignIn: ((username: String, password: String) -> Unit)? = null,
    footerContent: (@Composable ColumnScope.() -> Unit)? = null,
) {
    var kitsuUsername by rememberSaveable(provider.name) { mutableStateOf("") }
    var kitsuPassword by rememberSaveable(provider.name) { mutableStateOf("") }

    val cardColor: Color = if (isHighlighted) {
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.52f)
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }

    Surface(
        color = cardColor,
        shape = RoundedCornerShape(24.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TrackingServiceHeader(
                provider = provider,
                subtitle = headerSubtitle,
                isActiveService = isActiveService,
                onOpenWeb = onOpenWeb,
                onConfigure = onConfigure,
            )

            if (accounts.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    accounts.forEach { acc ->
                        TrackingConnectedAccountRow(account = acc)
                    }
                }
            }

            if (showSignInSection) {
                if (provider == TrackerProvider.KITSU && onCredentialSignIn != null && accounts.isEmpty()) {
                    Text(
                        text = provider.trackerSignInDescription(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    KitsuCredentialInputs(
                        username = kitsuUsername,
                        onUsernameChange = { kitsuUsername = it },
                        password = kitsuPassword,
                        onPasswordChange = { kitsuPassword = it },
                        enabled = !isBusy,
                        onSubmit = {
                            if (kitsuUsername.isNotBlank() && kitsuPassword.isNotBlank()) {
                                onCredentialSignIn(kitsuUsername.trim(), kitsuPassword)
                            }
                        },
                    )
                    Button(
                        enabled = !isBusy && kitsuUsername.isNotBlank() && kitsuPassword.isNotBlank(),
                        onClick = { onCredentialSignIn(kitsuUsername.trim(), kitsuPassword) },
                        shape = RoundedCornerShape(16.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                    ) {
                        if (isBusy) {
                            AppCircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.PersonAddAlt,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(primaryButtonText, fontWeight = FontWeight.SemiBold)
                    }
                } else if (onOAuthSignIn != null) {
                    if (accounts.isEmpty()) {
                        Text(
                            text = provider.trackerSignInDescription(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            enabled = !isBusy,
                            onClick = onOAuthSignIn,
                            shape = RoundedCornerShape(16.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                        ) {
                            if (isBusy) {
                                AppCircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.PersonAddAlt,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(primaryButtonText, fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        FilledTonalButton(
                            enabled = !isBusy,
                            onClick = onOAuthSignIn,
                            shape = RoundedCornerShape(16.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PersonAddAlt,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(primaryButtonText, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                if (!secondaryButtonText.isNullOrBlank() && onSecondaryClick != null) {
                    OutlinedButton(
                        enabled = !isBusy,
                        onClick = onSecondaryClick,
                        shape = RoundedCornerShape(16.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp),
                    ) {
                        Text(secondaryButtonText, fontWeight = FontWeight.Medium)
                    }
                }
            }

            footerContent?.invoke(this)
        }
    }
}
