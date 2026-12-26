package io.github.aedev.flow.ui.screens.settings.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.account.AccountFullSyncSummary
import io.github.aedev.flow.data.account.AccountSyncStage
import io.github.aedev.flow.data.account.FeedMode
import io.github.aedev.flow.data.account.GoogleAccountState
import io.github.aedev.flow.data.account.GoogleAccountStore
import io.github.aedev.flow.data.account.YouTubeAccountFeedRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface AccountActionFeedback {
    data object Idle : AccountActionFeedback

    data class Syncing(
        val stage: AccountSyncStage,
    ) : AccountActionFeedback

    data class FullSynced(
        val summary: AccountFullSyncSummary,
    ) : AccountActionFeedback

    data class Synced(
        val count: Int,
    ) : AccountActionFeedback

    data object SyncEmpty : AccountActionFeedback

    data object SyncFailed : AccountActionFeedback

    data object ProfileRefreshed : AccountActionFeedback

    data object ProfileFailed : AccountActionFeedback
}

@HiltViewModel
class GoogleAccountViewModel
    @Inject
    constructor(
        private val accountStore: GoogleAccountStore,
        private val accountFeedRepository: YouTubeAccountFeedRepository,
    ) : ViewModel() {
        val state: StateFlow<GoogleAccountState> = accountStore.state

        private val _feedback = MutableStateFlow<AccountActionFeedback>(AccountActionFeedback.Idle)
        val feedback: StateFlow<AccountActionFeedback> = _feedback.asStateFlow()

        private val _lastSyncSummary = MutableStateFlow<AccountFullSyncSummary?>(null)
        val lastSyncSummary: StateFlow<AccountFullSyncSummary?> = _lastSyncSummary.asStateFlow()

        init {
            accountStore.initialize()
        }

        fun selectMode(mode: FeedMode) {
            viewModelScope.launch {
                accountStore.setFeedMode(mode)
            }
        }

        fun onLoginCaptured(
            cookie: String,
            dataSyncId: String?,
            visitorData: String?,
            authUser: String,
        ) {
            viewModelScope.launch {
                accountStore.saveSession(
                    cookie = cookie,
                    dataSyncId = dataSyncId,
                    visitorData = visitorData,
                    authUser = authUser,
                    switchToAccountMode = true,
                )
                // Immediately fetch all feed data right after signing in.
                syncAllData()
            }
        }

        fun syncAllData() {
            if (_feedback.value is AccountActionFeedback.Syncing) return
            _feedback.value = AccountActionFeedback.Syncing(AccountSyncStage.PROFILE)
            viewModelScope.launch {
                accountFeedRepository
                    .syncAllYouTubeData { stage ->
                        _feedback.value = AccountActionFeedback.Syncing(stage)
                    }.onSuccess { summary ->
                        _lastSyncSummary.value = summary
                        _feedback.value =
                            if (summary.totalItems > 0) {
                                AccountActionFeedback.FullSynced(summary)
                            } else {
                                AccountActionFeedback.SyncEmpty
                            }
                    }.onFailure {
                        _feedback.value = AccountActionFeedback.SyncFailed
                    }
            }
        }

        fun refreshProfile() {
            viewModelScope.launch {
                _feedback.value =
                    if (accountFeedRepository.refreshProfile().isSuccess) {
                        AccountActionFeedback.ProfileRefreshed
                    } else {
                        AccountActionFeedback.ProfileFailed
                    }
            }
        }

        fun syncSubscriptions() {
            if (_feedback.value is AccountActionFeedback.Syncing) return
            _feedback.value = AccountActionFeedback.Syncing(AccountSyncStage.SUBSCRIPTIONS)
            viewModelScope.launch {
                accountFeedRepository
                    .syncSubscriptions()
                    .onSuccess { count ->
                        _feedback.value =
                            if (count > 0) {
                                AccountActionFeedback.Synced(count)
                            } else {
                                AccountActionFeedback.SyncEmpty
                            }
                    }.onFailure {
                        _feedback.value = AccountActionFeedback.SyncFailed
                    }
            }
        }

        fun signOut() {
            viewModelScope.launch {
                accountStore.signOut()
                _lastSyncSummary.value = null
                _feedback.value = AccountActionFeedback.Idle
            }
        }

        fun consumeFeedback() {
            if (_feedback.value !is AccountActionFeedback.Syncing) {
                _feedback.value = AccountActionFeedback.Idle
            }
        }
    }
