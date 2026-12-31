package com.anisync.android.presentation.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Person
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.anisync.android.R
import com.anisync.android.util.launchUrl

@Composable
fun LinksScreen(
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    SettingsScreenScaffold(
        title = stringResource(R.string.settings_links),
        onBackClick = onBackClick,
        modifier = modifier
    ) {
        SettingsGroup {
            SettingsItem(
                title = stringResource(R.string.link_repository),
                subtitle = "https://github.com/Thunder-Emparor/AniSync-Plus",
                icon = Icons.Outlined.Code,
                onClick = { context.launchUrl("https://github.com/Thunder-Emparor/AniSync-Plus") }
            )
            SettingsDivider()
            SettingsItem(
                title = stringResource(R.string.link_developer),
                subtitle = "Thunder-Emparor — https://github.com/Thunder-Emparor",
                icon = Icons.Outlined.Person,
                onClick = { context.launchUrl("https://github.com/Thunder-Emparor") }
            )
            SettingsDivider()
            SettingsItem(
                title = stringResource(R.string.link_releases),
                subtitle = "https://github.com/Thunder-Emparor/AniSync-Plus/releases",
                icon = Icons.Outlined.NewReleases,
                onClick = { context.launchUrl("https://github.com/Thunder-Emparor/AniSync-Plus/releases") }
            )
            SettingsDivider()
            SettingsItem(
                title = stringResource(R.string.link_issues),
                subtitle = "https://github.com/Thunder-Emparor/AniSync-Plus/issues",
                icon = Icons.Outlined.BugReport,
                onClick = { context.launchUrl("https://github.com/Thunder-Emparor/AniSync-Plus/issues") }
            )
        }
    }
}
