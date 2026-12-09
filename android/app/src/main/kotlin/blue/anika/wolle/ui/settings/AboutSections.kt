package blue.anika.wolle.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import blue.anika.wolle.R
import blue.anika.wolle.data.update.AppUpdate
import blue.anika.wolle.data.update.UpdateChannel
import blue.anika.wolle.data.update.UpdateInstallState
import blue.anika.wolle.data.update.backgroundUpdatesAvailable
import blue.anika.wolle.data.update.canInstallInApp
import blue.anika.wolle.ui.common.PhosphorIcons
import blue.anika.wolle.ui.update.UpdateFailureActions
import blue.anika.wolle.ui.update.UpdateInstallProgress
import blue.anika.wolle.ui.update.updateInstallStatusText

/** The version card: app and build rows, the update offer and the server version. */
@Composable
internal fun AboutVersionCard(
    appVersion: String,
    installState: UpdateInstallState,
    installing: Boolean,
    failedInstall: UpdateInstallState.Failed?,
    offer: AppUpdate?,
    trailing: AboutUpdateTrailing,
    updateChannel: UpdateChannel,
    build: String?,
    buildDate: String?,
    revision: BuildRevision?,
    hasServerMeta: Boolean,
    serverVersion: String,
    serverBuild: String,
    serverRevision: BuildRevision?,
    autoUpdate: Boolean,
    silentPossible: Boolean,
    notifyUpdates: Boolean,
    onCopy: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onTryAgain: () -> Unit,
    onOpenBrowser: () -> Unit,
    onUpdate: () -> Unit,
    onAutoUpdateChange: (Boolean) -> Unit,
    onNotifyUpdatesChange: (Boolean) -> Unit,
    onBuildRowTap: () -> Unit,
) {
    SettingsGroupCard(
        title = stringResource(R.string.about_settings_version_title),
        icon = PhosphorIcons.Info,
        headerAction = {
            IconButton(onClick = { onCopy() }) {
                Icon(
                    Icons.Filled.ContentCopy,
                    contentDescription = stringResource(R.string.about_copy_button),
                )
            }
        },
    ) {
        SettingsListItem(
            headlineContent = {
                Text(stringResource(R.string.about_settings_app_version_label))
            },
            supportingContent = {
                Column {
                    Text(appVersion)
                    if (installing) {
                        updateInstallStatusText(installState)?.let { Text(it) }
                        UpdateInstallProgress(
                            installState,
                            Modifier.padding(top = 8.dp),
                        )
                    }
                    if (failedInstall != null) {
                        updateInstallStatusText(installState)?.let { Text(it) }
                        UpdateFailureActions(
                            failedInstall.failure,
                            onTryAgain = onTryAgain,
                            onOpenBrowser = onOpenBrowser,
                        )
                    }
                    if (offer != null && !offer.canInstallInApp()) {
                        Text(stringResource(R.string.about_update_browser_hint))
                    }
                }
            },
            trailingContent =
                if (trailing == AboutUpdateTrailing.None) null
                else {
                    {
                        AboutUpdateTrailingContent(
                            trailing = trailing,
                            offer = offer,
                            channel = updateChannel,
                            onUpdate = onUpdate,
                            onOpenPlay = { onOpenUrl(PLAY_URL) },
                        )
                    }
                },
        )
        if (backgroundUpdatesAvailable) {
            AutoUpdateRow(
                checked = autoUpdate,
                silentPossible = silentPossible,
                onChange = onAutoUpdateChange,
            )
        }
        if (backgroundUpdatesAvailable) {
            NotifyUpdatesRow(
                checked = notifyUpdates,
                onChange = onNotifyUpdatesChange,
            )
        }
        val buildHint = stringResource(R.string.about_settings_build_hint)
        SettingsListItem(
            modifier =
                Modifier.clickable(
                    onClickLabel = buildHint,
                    role = Role.Button,
                    onClick = onBuildRowTap,
                ),
            headlineContent = {
                Text(stringResource(R.string.about_settings_build_label))
            },
            supportingContent = {
                Text(build ?: stringResource(R.string.about_settings_build_unknown))
            },
            trailingContent =
                revision?.let {
                    {
                        IconButton(onClick = { onOpenUrl(it.commitUrl) }) {
                            Icon(
                                PhosphorIcons.GithubLogo,
                                contentDescription = stringResource(R.string.about_open_commit),
                            )
                        }
                    }
                },
        )
        SettingsListItem(
            headlineContent = {
                Text(stringResource(R.string.about_settings_build_date_label))
            },
            supportingContent = {
                Text(buildDate ?: stringResource(R.string.about_settings_build_unknown))
            },
        )
        if (hasServerMeta)
            SettingsListItem(
                headlineContent = {
                    Text(stringResource(R.string.about_settings_server_version_label))
                },
                supportingContent = { Text(serverVersion) },
            )
        if (hasServerMeta)
            SettingsListItem(
                headlineContent = {
                    Text(stringResource(R.string.about_settings_server_build_label))
                },
                supportingContent = { Text(serverBuild) },
                trailingContent =
                    serverRevision?.let {
                        {
                            IconButton(onClick = { onOpenUrl(it.commitUrl) }) {
                                Icon(
                                    PhosphorIcons.GithubLogo,
                                    contentDescription =
                                        stringResource(R.string.about_open_server_commit),
                                )
                            }
                        }
                    },
            )
    }
}

/** Source, sponsor, privacy and issues links. */
@Composable
internal fun AboutLinksCard(
    privacyUrl: String,
    onOpenUrl: (String) -> Unit,
) {
    SettingsSingleItemCard {
        AboutLinkRow(
            icon = Icons.Filled.Code,
            title = stringResource(R.string.about_link_source_title),
            description = stringResource(R.string.about_link_source_description),
            onClick = { onOpenUrl(GITHUB_URL) },
        )
        AboutLinkRow(
            icon = PhosphorIcons.Heart,
            title = stringResource(R.string.about_link_sponsor_title),
            description = stringResource(R.string.about_link_sponsor_description),
            warm = true,
            onClick = { onOpenUrl(SPONSOR_URL) },
        )
        AboutLinkRow(
            icon = PhosphorIcons.ShieldCheck,
            title = stringResource(R.string.about_settings_privacy_label),
            description = stringResource(R.string.about_settings_privacy_description),
            chevron = true,
            onClick = {
                onOpenUrl(privacyUrl)
            },
        )
        AboutLinkRow(
            icon = Icons.Filled.BugReport,
            title = stringResource(R.string.about_link_issues_title),
            description = stringResource(R.string.about_link_issues_description),
            onClick = { onOpenUrl(ISSUES_URL) },
        )
    }
}

/** License, fonts and icons credits. */
@Composable
internal fun AboutCreditsCard(
    onOpenUrl: (String) -> Unit,
    onShowLibraries: () -> Unit,
) {
    SettingsGroupCard(
        title = stringResource(R.string.about_credits_title),
        icon = PhosphorIcons.Sparkle,
    ) {
        AboutCreditRow(
            title = stringResource(R.string.about_credits_license_prefix),
            detail = null,
            onClick = { onOpenUrl(LICENSE_URL) },
        )
        AboutCreditRow(
            title = stringResource(R.string.about_credit_icons_title),
            detail = stringResource(R.string.about_credit_icons_detail),
            onClick = { onOpenUrl("https://phosphoricons.com") },
        )
        AboutCreditRow(
            title = stringResource(R.string.about_credit_display_title),
            detail = stringResource(R.string.about_credit_display_detail),
            onClick = {
                onOpenUrl("https://github.com/undercasetype/Fraunces")
            },
        )
        AboutCreditRow(
            title = stringResource(R.string.about_credit_text_title),
            detail = stringResource(R.string.about_credit_text_detail),
            onClick = {
                onOpenUrl("https://github.com/googlefonts/nunito")
            },
        )
        SettingsListItem(
            modifier =
                Modifier.clickable(
                    onClickLabel = stringResource(R.string.libraries_title),
                    role = Role.Button,
                    onClick = onShowLibraries,
                ),
            leadingContent = {
                Icon(
                    Icons.AutoMirrored.Filled.LibraryBooks,
                    contentDescription = null,
                )
            },
            headlineContent = { Text(stringResource(R.string.libraries_title)) },
            supportingContent = {
                Text(stringResource(R.string.about_settings_libraries_description))
            },
        )
    }
}
