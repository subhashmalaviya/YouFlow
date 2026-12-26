package io.github.aedev.flow.ui.screens.settings.account

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.github.aedev.flow.R
import io.github.aedev.flow.data.account.AccountFullSyncSummary
import io.github.aedev.flow.data.account.AccountSyncStage
import io.github.aedev.flow.data.account.FeedMode
import io.github.aedev.flow.ui.components.settings.SettingsPage
import io.github.aedev.flow.ui.components.shared.FlowAlertDialog
import io.github.aedev.flow.ui.components.shared.FlowNavRow

@Composable
internal fun GoogleAccountScreen(
    onBack: (() -> Unit)?,
    highlight: String?,
    viewModel: GoogleAccountViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()
    val lastSummary by viewModel.lastSyncSummary.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showLoginDialog by rememberSaveable { mutableStateOf(false) }
    var showSignOutConfirm by rememberSaveable { mutableStateOf(false) }

    val syncedTemplate = stringResource(R.string.google_account_synced_count)
    val fullSyncedTemplate = stringResource(R.string.google_account_full_synced_snackbar)
    val syncEmpty = stringResource(R.string.google_account_sync_empty)
    val syncFailed = stringResource(R.string.google_account_sync_failed)
    val loginCaptured = stringResource(R.string.google_account_login_captured)

    LaunchedEffect(feedback) {
        val message =
            when (val f = feedback) {
                is AccountActionFeedback.FullSynced -> {
                    String.format(
                        fullSyncedTemplate,
                        f.summary.subscriptions,
                        f.summary.historyVideos,
                        f.summary.likedVideos,
                        f.summary.playlists,
                    )
                }

                is AccountActionFeedback.Synced -> String.format(syncedTemplate, f.count)
                AccountActionFeedback.SyncEmpty -> syncEmpty
                AccountActionFeedback.SyncFailed -> syncFailed
                AccountActionFeedback.ProfileRefreshed -> loginCaptured
                AccountActionFeedback.ProfileFailed -> syncFailed
                AccountActionFeedback.Idle,
                is AccountActionFeedback.Syncing,
                -> return@LaunchedEffect
            }
        try {
            snackbarHostState.showSnackbar(message)
        } finally {
            viewModel.consumeFeedback()
        }
    }

    SettingsPage(
        title = stringResource(R.string.google_account_title),
        onBack = onBack,
        highlight = highlight,
        snackbarHostState = snackbarHostState,
    ) {
        item("account.header") {
            AccountStatusCard(
                isSignedIn = state.isSignedIn,
                name = state.accountName,
                handle = state.accountHandle ?: state.accountEmail,
                avatarUrl = state.accountAvatarUrl,
                isAccountFeedActive = state.useAccountFeed,
                onSignInClick = { showLoginDialog = true },
                onSignOutClick = { showSignOutConfirm = true },
            )
        }

        group(
            key = "account.mode",
            header = R.string.google_account_mode_header,
            footer = R.string.google_account_privacy_note,
        ) {
            row("account.mode.guest") { shape ->
                FeedModeOptionRow(
                    title = stringResource(R.string.google_account_mode_guest_title),
                    summary = stringResource(R.string.google_account_mode_guest_summary),
                    selected = !state.useAccountFeed,
                    enabled = true,
                    onClick = { viewModel.selectMode(FeedMode.GUEST) },
                    icon = Icons.Outlined.PersonOutline,
                )
            }
            row("account.mode.google") { shape ->
                FeedModeOptionRow(
                    title = stringResource(R.string.google_account_mode_account_title),
                    summary = stringResource(R.string.google_account_mode_account_summary),
                    selected = state.useAccountFeed,
                    enabled = true,
                    onClick = {
                        if (state.isSignedIn) {
                            viewModel.selectMode(FeedMode.GOOGLE_ACCOUNT)
                        } else {
                            showLoginDialog = true
                        }
                    },
                    icon = Icons.Outlined.AccountCircle,
                )
            }
        }

        if (state.isSignedIn) {
            val syncingStage = (feedback as? AccountActionFeedback.Syncing)?.stage
            val isSyncing = syncingStage != null
            group(key = "account.actions") {
                row("account.sync_all") { shape ->
                    val stageText =
                        when (syncingStage) {
                            AccountSyncStage.PROFILE -> stringResource(R.string.google_account_stage_profile)
                            AccountSyncStage.SUBSCRIPTIONS -> stringResource(R.string.google_account_stage_subs)
                            AccountSyncStage.SUBSCRIPTIONS_FEED -> stringResource(R.string.google_account_stage_subs_feed)
                            AccountSyncStage.HISTORY -> stringResource(R.string.google_account_stage_history)
                            AccountSyncStage.LIKED -> stringResource(R.string.google_account_stage_liked)
                            AccountSyncStage.WATCH_LATER -> stringResource(R.string.google_account_stage_watch_later)
                            AccountSyncStage.PLAYLISTS -> stringResource(R.string.google_account_stage_playlists)
                            null -> summarySubtitle(lastSummary) ?: stringResource(R.string.google_account_sync_all_summary)
                        }
                    FlowNavRow(
                        title = stringResource(R.string.google_account_sync_all),
                        supportingText = stageText,
                        onClick = viewModel::syncAllData,
                        leadingIcon = Icons.Outlined.CloudDownload,
                        shape = shape,
                        enabled = !isSyncing,
                        showChevron = !isSyncing,
                        trailingContent =
                            if (isSyncing) {
                                { CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp) }
                            } else {
                                null
                            },
                    )
                }
                row("account.sync_subs") { shape ->
                    FlowNavRow(
                        title = stringResource(R.string.google_account_sync_subs),
                        supportingText = stringResource(R.string.google_account_sync_subs_summary),
                        onClick = viewModel::syncSubscriptions,
                        leadingIcon = Icons.Outlined.Subscriptions,
                        shape = shape,
                        enabled = !isSyncing,
                        showChevron = !isSyncing,
                    )
                }
                row("account.refresh_profile") { shape ->
                    FlowNavRow(
                        title = stringResource(R.string.google_account_refresh_profile),
                        onClick = viewModel::refreshProfile,
                        leadingIcon = Icons.Outlined.Refresh,
                        shape = shape,
                    )
                }
                row("account.sign_out") { shape ->
                    FlowNavRow(
                        title = stringResource(R.string.google_account_sign_out),
                        onClick = { showSignOutConfirm = true },
                        leadingIcon = Icons.AutoMirrored.Outlined.Logout,
                        shape = shape,
                    )
                }
            }
        }
    }

    if (showLoginDialog) {
        GoogleLoginWebViewDialog(
            onCaptured = { cookie, syncId, visitor, authUser ->
                showLoginDialog = false
                viewModel.onLoginCaptured(cookie, syncId, visitor, authUser)
            },
            onDismiss = { showLoginDialog = false },
        )
    }

    if (showSignOutConfirm) {
        FlowAlertDialog(
            onDismissRequest = { showSignOutConfirm = false },
            title = { Text(stringResource(R.string.google_account_sign_out_confirm_title)) },
            text = { Text(stringResource(R.string.google_account_sign_out_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSignOutConfirm = false
                        viewModel.signOut()
                    },
                ) {
                    Text(stringResource(R.string.google_account_sign_out))
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutConfirm = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun AccountStatusCard(
    isSignedIn: Boolean,
    name: String?,
    handle: String?,
    avatarUrl: String?,
    isAccountFeedActive: Boolean,
    onSignInClick: () -> Unit,
    onSignOutClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (isSignedIn && !avatarUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = avatarUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(52.dp).clip(CircleShape),
                    )
                } else {
                    Box(
                        modifier =
                            Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isSignedIn) Icons.Outlined.AccountCircle else Icons.Outlined.PersonOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text =
                            if (isSignedIn) {
                                name ?: stringResource(R.string.google_account_signed_in_as)
                            } else {
                                stringResource(R.string.google_account_signed_out_status)
                            },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val sub =
                        if (isSignedIn) {
                            handle ?: stringResource(
                                if (isAccountFeedActive) R.string.google_account_active_badge else R.string.google_account_guest_badge,
                            )
                        } else {
                            stringResource(R.string.google_account_auto_fetch_hint)
                        }
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (isAccountFeedActive) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            if (!isSignedIn) {
                Button(
                    onClick = onSignInClick,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(stringResource(R.string.google_account_sign_in))
                }
            } else {
                OutlinedButton(
                    onClick = onSignOutClick,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(stringResource(R.string.google_account_sign_out))
                }
            }
        }
    }
}

@Composable
private fun summarySubtitle(summary: AccountFullSyncSummary?): String? {
    summary ?: return null
    return stringResource(
        R.string.google_account_sync_summary_line,
        summary.subscriptions,
        summary.subscriptionFeedVideos,
        summary.historyVideos,
        summary.likedVideos,
        summary.watchLaterVideos,
        summary.playlists,
    )
}

@Composable
private fun FeedModeOptionRow(
    title: String,
    summary: String,
    selected: Boolean,
    enabled: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        RadioButton(
            selected = selected,
            onClick = if (enabled) onClick else null,
            enabled = enabled,
        )
    }
}
