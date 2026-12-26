package io.github.aedev.flow.data.account

import android.util.Log
import io.github.aedev.flow.data.local.ChannelSubscription
import io.github.aedev.flow.data.local.LikedVideoInfo
import io.github.aedev.flow.data.local.LikedVideosRepository
import io.github.aedev.flow.data.local.PlaylistRepository
import io.github.aedev.flow.data.local.SubscriptionRepository
import io.github.aedev.flow.data.local.dao.WatchHistoryDao
import io.github.aedev.flow.data.local.entity.WatchHistoryEntity
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.subscriptions.SubscriptionFeedRepository
import io.github.aedev.flow.innertube.YouTube
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

enum class AccountSyncStage {
    PROFILE,
    SUBSCRIPTIONS,
    SUBSCRIPTIONS_FEED,
    HISTORY,
    LIKED,
    WATCH_LATER,
    PLAYLISTS,
}

@Singleton
class YouTubeAccountFeedRepository
    @Inject
    constructor(
        private val accountStore: GoogleAccountStore,
        private val subscriptionRepository: SubscriptionRepository,
        private val subscriptionFeedRepository: SubscriptionFeedRepository,
        private val watchHistoryDao: WatchHistoryDao,
        private val likedVideosRepository: LikedVideosRepository,
        private val playlistRepository: PlaylistRepository,
    ) {
        private companion object {
            const val TAG = "YouTubeAccountFeed"
            const val HOME_BROWSE_ID = "FEwhat_to_watch"
            const val CHANNELS_BROWSE_ID = "FEchannels"
            const val SUBSCRIPTIONS_FEED_BROWSE_ID = "FEsubscriptions"
            const val HISTORY_BROWSE_ID = "FEhistory"
            const val LIBRARY_BROWSE_ID = "FElibrary"
            const val PLAYLISTS_BROWSE_ID = "FEplaylist_aggregation"
            const val LIKED_PLAYLIST_BROWSE_ID = "VLLL"
            const val WATCH_LATER_BROWSE_ID = "VLWL"
            const val MAX_SUB_PAGES = 15
            const val MAX_VIDEO_PAGES = 4
            const val MAX_PLAYLISTS = 20
        }

        suspend fun fetchHomeFeed(continuation: String? = null): Result<AccountHomeFeedPage> =
            withContext(Dispatchers.IO) {
                val account = accountStore.awaitLoaded()
                if (!account.useAccountFeed) {
                    return@withContext Result.failure(IllegalStateException("Google account mode is not active"))
                }
                YouTube
                    .mainSiteBrowseJson(
                        browseId = if (continuation == null) HOME_BROWSE_ID else null,
                        continuation = continuation,
                        setLogin = true,
                    ).mapCatching { json ->
                        YouTubeAccountFeedParser.parseHomeFeed(json).also { page ->
                            Log.w(TAG, "FEwhat_to_watch parsed videos=${page.videos.size} shorts=${page.shorts.size} hasNext=${page.continuation != null}")
                        }
                    }.onFailure { e ->
                        Log.w(TAG, "Failed to fetch YouTube account Home feed", e)
                    }
            }

        private suspend fun <T> withAccountCookies(block: suspend () -> T): Result<T> =
            withContext(Dispatchers.IO) {
                val account = accountStore.awaitLoaded()
                if (!account.isSignedIn || account.cookie.isNullOrBlank()) {
                    return@withContext Result.failure(IllegalStateException("Not signed in"))
                }
                val prevCookie = YouTube.cookie
                val prevSync = YouTube.dataSyncId
                val prevAuthUser = YouTube.authUser
                YouTube.cookie = account.cookie
                YouTube.dataSyncId = account.dataSyncId
                YouTube.authUser = account.authUser
                try {
                    Result.success(block())
                } catch (e: Exception) {
                    Result.failure(e)
                } finally {
                    if (!account.useAccountFeed) {
                        YouTube.cookie = prevCookie
                        YouTube.dataSyncId = prevSync
                        YouTube.authUser = prevAuthUser
                    }
                }
            }

        suspend fun refreshProfile(): Result<AccountProfileInfo> =
            withAccountCookies {
                val json = YouTube.mainSiteAccountMenuJson().getOrThrow()
                val profile =
                    YouTubeAccountFeedParser.parseAccountMenu(json)
                        ?: error("Could not read YouTube account profile")
                accountStore.updateProfile(
                    name = profile.name,
                    handle = profile.handle,
                    email = profile.email,
                    avatarUrl = profile.avatarUrl,
                )
                profile
            }.onFailure { e ->
                Log.w(TAG, "Failed to refresh profile", e)
            }

        suspend fun syncSubscriptions(): Result<Int> =
            withAccountCookies {
                syncSubscriptionsInternal()
            }.onFailure { e ->
                Log.w(TAG, "Failed to sync subscriptions", e)
            }

        suspend fun syncAllYouTubeData(onStage: (AccountSyncStage) -> Unit = {}): Result<AccountFullSyncSummary> =
            withAccountCookies {
                onStage(AccountSyncStage.PROFILE)
                runCatching {
                    val json = YouTube.mainSiteAccountMenuJson().getOrThrow()
                    YouTubeAccountFeedParser.parseAccountMenu(json)?.let { profile ->
                        accountStore.updateProfile(profile.name, profile.handle, profile.email, profile.avatarUrl)
                    }
                }.onFailure { Log.w(TAG, "Profile sync step failed", it) }

                onStage(AccountSyncStage.SUBSCRIPTIONS)
                val subsCount =
                    runCatching { syncSubscriptionsInternal() }
                        .onFailure { Log.w(TAG, "Subscriptions sync step failed", it) }
                        .getOrDefault(0)

                onStage(AccountSyncStage.SUBSCRIPTIONS_FEED)
                val subFeedCount =
                    runCatching { syncSubscriptionsFeedInternal() }
                        .onFailure { Log.w(TAG, "Subscriptions feed sync step failed", it) }
                        .getOrDefault(0)

                onStage(AccountSyncStage.HISTORY)
                val historyCount =
                    runCatching { syncHistoryInternal() }
                        .onFailure { Log.w(TAG, "History sync step failed", it) }
                        .getOrDefault(0)

                onStage(AccountSyncStage.LIKED)
                val likedCount =
                    runCatching { syncLikedVideosInternal() }
                        .onFailure { Log.w(TAG, "Liked videos sync step failed", it) }
                        .getOrDefault(0)

                onStage(AccountSyncStage.WATCH_LATER)
                val watchLaterCount =
                    runCatching { syncWatchLaterInternal() }
                        .onFailure { Log.w(TAG, "Watch Later sync step failed", it) }
                        .getOrDefault(0)

                onStage(AccountSyncStage.PLAYLISTS)
                val playlistsCount =
                    runCatching { syncPlaylistsInternal() }
                        .onFailure { Log.w(TAG, "Playlists sync step failed", it) }
                        .getOrDefault(0)

                AccountFullSyncSummary(
                    subscriptions = subsCount,
                    subscriptionFeedVideos = subFeedCount,
                    historyVideos = historyCount,
                    likedVideos = likedCount,
                    watchLaterVideos = watchLaterCount,
                    playlists = playlistsCount,
                ).also {
                    Log.w(
                        TAG,
                        "Full sync done: subs=$subsCount feed=$subFeedCount history=$historyCount liked=$likedCount wl=$watchLaterCount playlists=$playlistsCount",
                    )
                }
            }

        private suspend fun syncSubscriptionsInternal(): Int {
            val collected = linkedMapOf<String, ChannelSubscription>()
            var continuation: String? = null
            val seenTokens = mutableSetOf<String>()
            var pageCount = 0
            while (pageCount < MAX_SUB_PAGES) {
                pageCount++
                val json =
                    YouTube
                        .mainSiteBrowseJson(
                            browseId = if (continuation == null) CHANNELS_BROWSE_ID else null,
                            continuation = continuation,
                            setLogin = true,
                        ).getOrThrow()
                val page = YouTubeAccountFeedParser.parseSubscriptions(json)
                page.channels.forEach { collected.putIfAbsent(it.channelId, it) }
                val next = page.continuation
                if (next.isNullOrBlank() || !seenTokens.add(next)) break
                continuation = next
            }
            if (collected.isNotEmpty()) {
                subscriptionRepository.subscribeAll(collected.values)
            }
            return collected.size
        }

        private suspend fun fetchVideoPages(
            browseId: String,
            maxPages: Int = MAX_VIDEO_PAGES,
        ): List<Video> {
            val collected = linkedMapOf<String, Video>()
            var continuation: String? = null
            val seenTokens = mutableSetOf<String>()
            var pageCount = 0
            while (pageCount < maxPages) {
                pageCount++
                val json =
                    YouTube
                        .mainSiteBrowseJson(
                            browseId = if (continuation == null) browseId else null,
                            continuation = continuation,
                            setLogin = true,
                        ).getOrThrow()
                val page = YouTubeAccountFeedParser.parseVideoListPage(json)
                page.videos.forEach { collected.putIfAbsent(it.id, it) }
                val next = page.continuation
                if (next.isNullOrBlank() || !seenTokens.add(next)) break
                continuation = next
            }
            return collected.values.toList()
        }

        private suspend fun syncSubscriptionsFeedInternal(): Int {
            val now = System.currentTimeMillis()
            val videos =
                fetchVideoPages(SUBSCRIPTIONS_FEED_BROWSE_ID, maxPages = 3)
                    .mapIndexed { idx, video ->
                        // Ensure videos without parsed relative timestamps still show up in the recent feed window.
                        if (video.timestamp > 0L) video else video.copy(timestamp = now - (idx * 60_000L))
                    }
            if (videos.isNotEmpty()) {
                subscriptionFeedRepository.mergeChannelTabUploads(videos)
            }
            return videos.size
        }

        private suspend fun syncHistoryInternal(): Int {
            val videos = fetchVideoPages(HISTORY_BROWSE_ID, maxPages = MAX_VIDEO_PAGES)
            if (videos.isEmpty()) return 0
            val now = System.currentTimeMillis()
            val entities =
                videos.mapIndexed { idx, video ->
                    WatchHistoryEntity(
                        videoId = video.id,
                        position = 0L,
                        duration = if (video.duration > 0) video.duration * 1000L else 0L,
                        timestamp = now - (idx * 1000L),
                        title = video.title,
                        thumbnailUrl = video.thumbnailUrl,
                        channelName = video.channelName,
                        channelId = video.channelId,
                        isMusic = false,
                        isShort = video.isShort,
                        isLocal = false,
                    )
                }
            watchHistoryDao.insertAll(entities)
            return entities.size
        }

        private suspend fun syncLikedVideosInternal(): Int {
            val videos = fetchVideoPages(LIKED_PLAYLIST_BROWSE_ID, maxPages = MAX_VIDEO_PAGES)
            if (videos.isEmpty()) return 0
            val now = System.currentTimeMillis()
            // Insert oldest first so the newest YouTube like ends up at index 0.
            videos.asReversed().forEachIndexed { idx, video ->
                likedVideosRepository.likeVideo(
                    LikedVideoInfo(
                        videoId = video.id,
                        title = video.title,
                        thumbnail = video.thumbnailUrl,
                        channelName = video.channelName,
                        likedAt = now - ((videos.size - 1 - idx) * 1000L),
                        isMusic = false,
                        channelId = video.channelId.takeIf { it.isNotBlank() },
                        durationSeconds = video.duration,
                    ),
                )
            }
            return videos.size
        }

        private suspend fun syncWatchLaterInternal(): Int {
            val videos = fetchVideoPages(WATCH_LATER_BROWSE_ID, maxPages = 3)
            if (videos.isEmpty()) return 0
            videos.asReversed().forEach { video ->
                playlistRepository.addToWatchLater(video)
            }
            return videos.size
        }

        private suspend fun syncPlaylistsInternal(): Int {
            val summaries =
                runCatching {
                    val json = YouTube.mainSiteBrowseJson(browseId = PLAYLISTS_BROWSE_ID, setLogin = true).getOrThrow()
                    YouTubeAccountFeedParser.parsePlaylists(json)
                }.getOrDefault(emptyList())
                    .ifEmpty {
                        val json = YouTube.mainSiteBrowseJson(browseId = LIBRARY_BROWSE_ID, setLogin = true).getOrThrow()
                        YouTubeAccountFeedParser.parsePlaylists(json)
                    }.take(MAX_PLAYLISTS)

            var imported = 0
            for (summary in summaries) {
                runCatching {
                    val videos = fetchVideoPages("VL${summary.id}", maxPages = 2)
                    if (videos.isNotEmpty()) {
                        playlistRepository.saveExternalPlaylist(
                            id = summary.id,
                            name = summary.title,
                            description = "",
                            thumbnailUrl = summary.thumbnailUrl,
                            isMusic = false,
                            videos = videos,
                        )
                        imported++
                    }
                }.onFailure { Log.w(TAG, "Skipping playlist ${summary.id}", it) }
            }
            return imported
        }
    }
