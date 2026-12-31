package com.anisync.android.presentation.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.anisync.android.R
import com.anisync.android.util.ShareUtils
import com.anisync.android.util.launchUrl

private const val REPOSITORY_URL = "https://github.com/Thunder-Emparor/AniSync-Plus"
private const val RELEASES_URL = "$REPOSITORY_URL/releases"
private const val NEW_ISSUE_URL = "$REPOSITORY_URL/issues/new/choose"

/**
 * Feedback & sharing screen replacing the legacy Support screen.
 * Provides direct Share with Friends and GitHub Issues feedback actions.
 */
@Composable
fun FeedbackScreen(
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val shareText = stringResource(R.string.feedback_share_text, REPOSITORY_URL, RELEASES_URL)

    SettingsScreenScaffold(
        title = stringResource(R.string.feedback_title),
        onBackClick = onBackClick,
        modifier = modifier,
    ) {
        SettingsSectionLabel(stringResource(R.string.feedback_actions_section))
        SettingsGroup {
            SettingsItem(
                title = stringResource(R.string.feedback_share_title),
                subtitle = stringResource(R.string.feedback_share_desc),
                icon = Icons.Outlined.Share,
                onClick = { ShareUtils.shareText(context, shareText) },
            )
            SettingsItem(
                title = stringResource(R.string.feedback_report_title),
                subtitle = stringResource(R.string.feedback_report_desc),
                icon = Icons.Outlined.BugReport,
                onClick = { context.launchUrl(NEW_ISSUE_URL) },
            )
        }

        SettingsSectionLabel(stringResource(R.string.feedback_community_section))
        SettingsGroup {
            SettingsItem(
                title = stringResource(R.string.feedback_star_title),
                subtitle = stringResource(R.string.feedback_star_desc),
                icon = Icons.Outlined.StarOutline,
                onClick = { context.launchUrl(REPOSITORY_URL) },
            )
            SettingsItem(
                title = stringResource(R.string.link_releases),
                subtitle = RELEASES_URL,
                icon = Icons.Outlined.Code,
                onClick = { context.launchUrl(RELEASES_URL) },
            )
        }
    }
}
