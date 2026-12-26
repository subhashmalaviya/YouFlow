package io.github.aedev.flow.data.account

import android.content.Context
import android.webkit.CookieManager
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.KeystoreSecretBox
import io.github.aedev.flow.innertube.YouTube
import io.github.aedev.flow.innertube.utils.parseCookieString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

private val Context.googleAccountDataStore by preferencesDataStore(name = "google_account_prefs")

enum class FeedMode {
    /** Works identically to original Flow: no Google cookies, on-device recommendations. */
    GUEST,

    /** Uses signed-in YouTube account cookies for the live YouTube Home feed. */
    GOOGLE_ACCOUNT,
}

data class GoogleAccountState(
    val mode: FeedMode = FeedMode.GUEST,
    val isSignedIn: Boolean = false,
    val isLoaded: Boolean = false,
    val cookie: String? = null,
    val dataSyncId: String? = null,
    val authUser: String = "0",
    val accountName: String? = null,
    val accountHandle: String? = null,
    val accountEmail: String? = null,
    val accountAvatarUrl: String? = null,
) {
    /** True when the Home feed should fetch YouTube's live authenticated feed. */
    val useAccountFeed: Boolean
        get() = mode == FeedMode.GOOGLE_ACCOUNT && isSignedIn && !cookie.isNullOrBlank()
}

@Singleton
class GoogleAccountStore
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val _state = MutableStateFlow(GoogleAccountState())
        val state: StateFlow<GoogleAccountState> = _state.asStateFlow()

        @Volatile
        private var initialized = false

        fun initialize() {
            if (initialized) return
            initialized = true
            scope.launch { loadFromDisk() }
        }

        suspend fun awaitLoaded(): GoogleAccountState {
            if (!_state.value.isLoaded) {
                loadFromDisk()
            }
            return _state.value
        }

        private suspend fun loadFromDisk() {
            val prefs = context.googleAccountDataStore.data.first()
            val rawCookie = KeystoreSecretBox.open(prefs[KEY_COOKIE]).takeIf { it.isNotBlank() }
            val rawSyncId = KeystoreSecretBox.open(prefs[KEY_DATA_SYNC_ID]).takeIf { it.isNotBlank() }
            val signedIn = rawCookie != null && hasAuthCookies(rawCookie)
            val savedMode =
                prefs[KEY_MODE]
                    ?.let { runCatching { FeedMode.valueOf(it) }.getOrNull() }
                    ?: FeedMode.GUEST
            val effectiveMode = if (savedMode == FeedMode.GOOGLE_ACCOUNT && signedIn) FeedMode.GOOGLE_ACCOUNT else FeedMode.GUEST
            val loaded =
                GoogleAccountState(
                    mode = effectiveMode,
                    isSignedIn = signedIn,
                    isLoaded = true,
                    cookie = rawCookie.takeIf { signedIn },
                    dataSyncId = rawSyncId.takeIf { signedIn },
                    authUser = prefs[KEY_AUTH_USER].orEmpty().ifBlank { "0" },
                    accountName = prefs[KEY_ACCOUNT_NAME].takeIf { signedIn && !it.isNullOrBlank() },
                    accountHandle = prefs[KEY_ACCOUNT_HANDLE].takeIf { signedIn && !it.isNullOrBlank() },
                    accountEmail = prefs[KEY_ACCOUNT_EMAIL].takeIf { signedIn && !it.isNullOrBlank() },
                    accountAvatarUrl = prefs[KEY_ACCOUNT_AVATAR].takeIf { signedIn && !it.isNullOrBlank() },
                )
            _state.value = loaded
            applyToInnerTube(loaded)
        }

        suspend fun saveSession(
            cookie: String,
            dataSyncId: String? = null,
            visitorData: String? = null,
            authUser: String = "0",
            switchToAccountMode: Boolean = true,
        ) {
            val cleanedCookie = cookie.trim()
            val cleanedSyncId = dataSyncId?.trim()?.takeIf { it.isNotEmpty() }
            val cleanedAuthUser = authUser.trim().ifEmpty { "0" }
            val nextMode = if (switchToAccountMode) FeedMode.GOOGLE_ACCOUNT else _state.value.mode

            context.googleAccountDataStore.edit { prefs ->
                prefs[KEY_COOKIE] = KeystoreSecretBox.seal(cleanedCookie)
                if (cleanedSyncId != null) {
                    prefs[KEY_DATA_SYNC_ID] = KeystoreSecretBox.seal(cleanedSyncId)
                } else {
                    prefs.remove(KEY_DATA_SYNC_ID)
                }
                prefs[KEY_AUTH_USER] = cleanedAuthUser
                prefs[KEY_MODE] = nextMode.name
            }

            if (!visitorData.isNullOrBlank()) {
                YouTube.visitorData = visitorData.trim()
            }

            val next =
                _state.value.copy(
                    mode = nextMode,
                    isSignedIn = hasAuthCookies(cleanedCookie),
                    isLoaded = true,
                    cookie = cleanedCookie,
                    dataSyncId = cleanedSyncId,
                    authUser = cleanedAuthUser,
                )
            _state.value = next
            applyToInnerTube(next)
        }

        suspend fun updateProfile(
            name: String?,
            handle: String?,
            email: String?,
            avatarUrl: String?,
        ) {
            context.googleAccountDataStore.edit { prefs ->
                if (!name.isNullOrBlank()) prefs[KEY_ACCOUNT_NAME] = name else prefs.remove(KEY_ACCOUNT_NAME)
                if (!handle.isNullOrBlank()) prefs[KEY_ACCOUNT_HANDLE] = handle else prefs.remove(KEY_ACCOUNT_HANDLE)
                if (!email.isNullOrBlank()) prefs[KEY_ACCOUNT_EMAIL] = email else prefs.remove(KEY_ACCOUNT_EMAIL)
                if (!avatarUrl.isNullOrBlank()) prefs[KEY_ACCOUNT_AVATAR] = avatarUrl else prefs.remove(KEY_ACCOUNT_AVATAR)
            }
            _state.value =
                _state.value.copy(
                    accountName = name?.takeIf { it.isNotBlank() },
                    accountHandle = handle?.takeIf { it.isNotBlank() },
                    accountEmail = email?.takeIf { it.isNotBlank() },
                    accountAvatarUrl = avatarUrl?.takeIf { it.isNotBlank() },
                )
        }

        suspend fun setFeedMode(mode: FeedMode) {
            val current = _state.value
            val effectiveMode = if (mode == FeedMode.GOOGLE_ACCOUNT && !current.isSignedIn) FeedMode.GUEST else mode
            context.googleAccountDataStore.edit { prefs ->
                prefs[KEY_MODE] = effectiveMode.name
            }
            val next = current.copy(mode = effectiveMode)
            _state.value = next
            applyToInnerTube(next)
        }

        suspend fun signOut() {
            context.googleAccountDataStore.edit { prefs ->
                prefs.clear()
            }
            val cleared = GoogleAccountState(mode = FeedMode.GUEST, isSignedIn = false, isLoaded = true)
            _state.value = cleared
            applyToInnerTube(cleared)
            runCatching {
                CookieManager.getInstance().apply {
                    removeAllCookies(null)
                    flush()
                }
            }
        }

        private fun applyToInnerTube(account: GoogleAccountState) {
            if (account.useAccountFeed) {
                YouTube.cookie = account.cookie
                YouTube.dataSyncId = account.dataSyncId
                YouTube.authUser = account.authUser
            } else {
                YouTube.cookie = null
                YouTube.dataSyncId = null
                YouTube.authUser = "0"
            }
            // Keep music/search browse endpoints isolated unless explicitly opted in with setLogin = true.
            YouTube.useLoginForBrowse = false
        }

        companion object {
            private val KEY_MODE = stringPreferencesKey("feed_mode")
            private val KEY_COOKIE = stringPreferencesKey("cookie_sealed")
            private val KEY_DATA_SYNC_ID = stringPreferencesKey("data_sync_id_sealed")
            private val KEY_AUTH_USER = stringPreferencesKey("auth_user")
            private val KEY_ACCOUNT_NAME = stringPreferencesKey("account_name")
            private val KEY_ACCOUNT_HANDLE = stringPreferencesKey("account_handle")
            private val KEY_ACCOUNT_EMAIL = stringPreferencesKey("account_email")
            private val KEY_ACCOUNT_AVATAR = stringPreferencesKey("account_avatar")

            fun hasAuthCookies(cookie: String): Boolean {
                val map = parseCookieString(cookie)
                val hasSapisid =
                    !map["SAPISID"].isNullOrBlank() ||
                        !map["__Secure-3PAPISID"].isNullOrBlank() ||
                        !map["__Secure-1PAPISID"].isNullOrBlank()
                val hasLoginSession =
                    !map["SID"].isNullOrBlank() ||
                        !map["__Secure-1PSID"].isNullOrBlank() ||
                        !map["__Secure-3PSID"].isNullOrBlank() ||
                        !map["LOGIN_INFO"].isNullOrBlank()
                return hasSapisid && hasLoginSession
            }
        }
    }
