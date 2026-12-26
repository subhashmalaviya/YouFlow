package io.github.aedev.flow.data.account

import io.github.aedev.flow.data.local.ChannelSubscription
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.innertube.pages.arrayOrNull
import io.github.aedev.flow.innertube.pages.objectOrNull
import io.github.aedev.flow.innertube.pages.renderer.FeedItem
import io.github.aedev.flow.innertube.pages.renderer.FeedItemOwner
import io.github.aedev.flow.innertube.pages.renderer.largestImageUrl
import io.github.aedev.flow.innertube.pages.renderer.toFeedItem
import io.github.aedev.flow.innertube.pages.stringOrNull
import io.github.aedev.flow.innertube.pages.youtubeText
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

data class AccountHomeFeedPage(
    val videos: List<Video>,
    val shorts: List<Video>,
    val continuation: String?,
)

data class AccountProfileInfo(
    val name: String?,
    val handle: String?,
    val email: String?,
    val avatarUrl: String?,
)

data class AccountSubscriptionsPage(
    val channels: List<ChannelSubscription>,
    val continuation: String?,
)

data class AccountVideoListPage(
    val videos: List<Video>,
    val continuation: String?,
)

data class AccountPlaylistSummary(
    val id: String,
    val title: String,
    val thumbnailUrl: String,
)

data class AccountFullSyncSummary(
    val subscriptions: Int = 0,
    val subscriptionFeedVideos: Int = 0,
    val historyVideos: Int = 0,
    val likedVideos: Int = 0,
    val watchLaterVideos: Int = 0,
    val playlists: Int = 0,
) {
    val totalItems: Int
        get() = subscriptions + subscriptionFeedVideos + historyVideos + likedVideos + watchLaterVideos + playlists
}

internal object YouTubeAccountFeedParser {
    private val emptyOwner = FeedItemOwner()

    fun parseHomeFeed(root: JsonElement): AccountHomeFeedPage {
        val obj = root.objectOrNull() ?: return AccountHomeFeedPage(emptyList(), emptyList(), null)
        val items = extractHomeItemsArray(obj) ?: return AccountHomeFeedPage(emptyList(), emptyList(), null)
        val videos = mutableListOf<Video>()
        val shorts = mutableListOf<Video>()
        var continuation: String? = null

        for (element in items) {
            val node = element.objectOrNull() ?: continue
            // Continuation token at bottom of richGridRenderer
            node["continuationItemRenderer"]?.extractContinuationToken()?.let { token ->
                continuation = token
                continue
            }
            // Shorts / shelf sections
            val richSection = node["richSectionRenderer"].objectOrNull()?.get("content").objectOrNull()
            if (richSection != null) {
                parseShelf(richSection, shorts, videos)
                continue
            }
            if (node["reelShelfRenderer"] != null || node["shelfRenderer"] != null) {
                parseShelf(node, shorts, videos)
                continue
            }
            // Regular feed card (richItemRenderer wrapping lockupViewModel / videoRenderer / etc.)
            when (val parsed = node.toFeedItem(emptyOwner)) {
                is FeedItem.VideoItem -> if (parsed.video.isShort) shorts += parsed.video else videos += parsed.video
                is FeedItem.ShortItem -> shorts += parsed.video
                else -> Unit
            }
        }

        return AccountHomeFeedPage(
            videos = videos.distinctBy { it.id },
            shorts = shorts.distinctBy { it.id },
            continuation = continuation,
        )
    }

    private fun extractHomeItemsArray(root: JsonObject): JsonArray? {
        // Initial load: contents.twoColumnBrowseResultsRenderer.tabs[].tabRenderer.content.richGridRenderer.contents
        val tabs =
            root["contents"]
                .objectOrNull()
                ?.get("twoColumnBrowseResultsRenderer")
                .objectOrNull()
                ?.get("tabs")
                .arrayOrNull()
        val selectedTabContent =
            tabs
                ?.firstOrNull { tab ->
                    tab
                        .objectOrNull()
                        ?.get("tabRenderer")
                        .objectOrNull()
                        ?.get("selected")
                        ?.stringOrNull() == "true"
                }?.objectOrNull()
                ?.get("tabRenderer")
                .objectOrNull()
                ?.get("content")
                .objectOrNull()
                ?: tabs
                    ?.firstOrNull()
                    ?.objectOrNull()
                    ?.get("tabRenderer")
                    .objectOrNull()
                    ?.get("content")
                    .objectOrNull()
        selectedTabContent
            ?.get("richGridRenderer")
            .objectOrNull()
            ?.get("contents")
            .arrayOrNull()
            ?.let { return it }

        // Continuation load: onResponseReceivedActions[].appendContinuationItemsAction.continuationItems
        val actions = root["onResponseReceivedActions"].arrayOrNull()
        actions?.forEach { action ->
            action
                .objectOrNull()
                ?.get("appendContinuationItemsAction")
                .objectOrNull()
                ?.get("continuationItems")
                .arrayOrNull()
                ?.let { return it }
            action
                .objectOrNull()
                ?.get("reloadContinuationItemsCommand")
                .objectOrNull()
                ?.get("continuationItems")
                .arrayOrNull()
                ?.let { return it }
        }

        // Single-column mobile fallback
        root["contents"]
            .objectOrNull()
            ?.get("singleColumnBrowseResultsRenderer")
            .objectOrNull()
            ?.get("tabs")
            .arrayOrNull()
            ?.firstOrNull()
            ?.objectOrNull()
            ?.get("tabRenderer")
            .objectOrNull()
            ?.get("content")
            .objectOrNull()
            ?.get("richGridRenderer")
            .objectOrNull()
            ?.get("contents")
            .arrayOrNull()
            ?.let { return it }

        return null
    }

    private fun parseShelf(
        shelfContainer: JsonObject,
        shorts: MutableList<Video>,
        videos: MutableList<Video>,
    ) {
        val richShelf = shelfContainer["richShelfRenderer"].objectOrNull()
        if (richShelf != null) {
            val contents = richShelf["contents"].arrayOrNull().orEmpty()
            for (item in contents) {
                when (val parsed = item.toFeedItem(emptyOwner)) {
                    is FeedItem.ShortItem -> shorts += parsed.video
                    is FeedItem.VideoItem -> if (parsed.video.isShort) shorts += parsed.video else videos += parsed.video
                    else -> Unit
                }
            }
            return
        }
        val reelShelf = shelfContainer["reelShelfRenderer"].objectOrNull()
        if (reelShelf != null) {
            val items = reelShelf["items"].arrayOrNull().orEmpty()
            for (item in items) {
                when (val parsed = item.toFeedItem(emptyOwner)) {
                    is FeedItem.ShortItem -> shorts += parsed.video
                    is FeedItem.VideoItem -> shorts += parsed.video.copy(isShort = true)
                    else -> Unit
                }
            }
            return
        }
        val shelf = shelfContainer["shelfRenderer"].objectOrNull()
        if (shelf != null) {
            val listItems =
                shelf["content"]
                    .objectOrNull()
                    ?.get("expandedShelfContentsRenderer")
                    .objectOrNull()
                    ?.get("items")
                    .arrayOrNull()
                    ?: shelf["content"]
                        .objectOrNull()
                        ?.get("horizontalListRenderer")
                        .objectOrNull()
                        ?.get("items")
                        .arrayOrNull()
                    ?: return
            for (item in listItems) {
                when (val parsed = item.toFeedItem(emptyOwner)) {
                    is FeedItem.VideoItem -> if (parsed.video.isShort) shorts += parsed.video else videos += parsed.video
                    is FeedItem.ShortItem -> shorts += parsed.video
                    else -> Unit
                }
            }
        }
    }

    fun parseAccountMenu(root: JsonElement): AccountProfileInfo? {
        val obj = root.objectOrNull() ?: return null
        val header =
            obj["actions"]
                .arrayOrNull()
                ?.firstNotNullOfOrNull { action ->
                    action
                        .objectOrNull()
                        ?.get("openPopupAction")
                        .objectOrNull()
                        ?.get("popup")
                        .objectOrNull()
                        ?.get("multiPageMenuRenderer")
                        .objectOrNull()
                        ?.get("header")
                        .objectOrNull()
                        ?.get("activeAccountHeaderRenderer")
                        .objectOrNull()
                } ?: return null

        return AccountProfileInfo(
            name = header["accountName"].youtubeText()?.takeIf { it.isNotBlank() },
            handle = header["channelHandle"].youtubeText()?.takeIf { it.isNotBlank() },
            email = header["email"].youtubeText()?.takeIf { it.isNotBlank() },
            avatarUrl = header["accountPhoto"].largestImageUrl(),
        )
    }

    fun parseSubscriptions(root: JsonElement): AccountSubscriptionsPage {
        val obj = root.objectOrNull() ?: return AccountSubscriptionsPage(emptyList(), null)
        val channels = mutableListOf<ChannelSubscription>()
        var continuation: String? = null

        fun visit(element: JsonElement) {
            when (element) {
                is JsonObject -> {
                    val channelRenderer = element["channelRenderer"].objectOrNull()
                    if (channelRenderer != null) {
                        val channelId = channelRenderer["channelId"].stringOrNull()?.takeIf { it.isNotBlank() }
                        val title = channelRenderer["title"].youtubeText()?.takeIf { it.isNotBlank() }
                        if (channelId != null && title != null) {
                            channels +=
                                ChannelSubscription(
                                    channelId = channelId,
                                    channelName = title,
                                    channelThumbnail = channelRenderer["thumbnail"].largestImageUrl().orEmpty(),
                                )
                        }
                        return
                    }
                    val gridChannel = element["gridChannelRenderer"].objectOrNull()
                    if (gridChannel != null) {
                        val channelId = gridChannel["channelId"].stringOrNull()?.takeIf { it.isNotBlank() }
                        val title = gridChannel["title"].youtubeText()?.takeIf { it.isNotBlank() }
                        if (channelId != null && title != null) {
                            channels +=
                                ChannelSubscription(
                                    channelId = channelId,
                                    channelName = title,
                                    channelThumbnail = gridChannel["thumbnail"].largestImageUrl().orEmpty(),
                                )
                        }
                        return
                    }
                    element["continuationItemRenderer"]?.extractContinuationToken()?.let { token ->
                        if (continuation == null) continuation = token
                        return
                    }
                    element.values.forEach(::visit)
                }

                is JsonArray -> {
                    element.forEach(::visit)
                }

                else -> Unit
            }
        }

        visit(obj)
        return AccountSubscriptionsPage(
            channels = channels.distinctBy { it.channelId },
            continuation = continuation,
        )
    }

    fun parseVideoListPage(root: JsonElement): AccountVideoListPage {
        val obj = root.objectOrNull() ?: return AccountVideoListPage(emptyList(), null)
        val videos = mutableListOf<Video>()
        var continuation: String? = null

        fun visit(element: JsonElement) {
            when (element) {
                is JsonObject -> {
                    element["continuationItemRenderer"]?.extractContinuationToken()?.let { token ->
                        if (continuation == null) continuation = token
                        return
                    }
                    // Playlist video items (VLWL / VLLL / user playlists)
                    val playlistVideo = element["playlistVideoRenderer"].objectOrNull()
                    if (playlistVideo != null) {
                        val videoId = playlistVideo["videoId"].stringOrNull()?.takeIf { it.isNotBlank() }
                        val title = playlistVideo["title"].youtubeText()?.takeIf { it.isNotBlank() }
                        if (videoId != null && title != null) {
                            val durationSec =
                                playlistVideo["lengthSeconds"].stringOrNull()?.toIntOrNull()
                                    ?: parseLengthText(playlistVideo["lengthText"].youtubeText())
                            val channelText = playlistVideo["shortBylineText"].youtubeText().orEmpty()
                            val channelId =
                                playlistVideo["shortBylineText"]
                                    .objectOrNull()
                                    ?.get("runs")
                                    .arrayOrNull()
                                    ?.firstOrNull()
                                    ?.objectOrNull()
                                    ?.get("navigationEndpoint")
                                    .objectOrNull()
                                    ?.get("browseEndpoint")
                                    .objectOrNull()
                                    ?.get("browseId")
                                    .stringOrNull()
                                    .orEmpty()
                            videos +=
                                Video(
                                    id = videoId,
                                    title = title,
                                    channelName = channelText,
                                    channelId = channelId,
                                    thumbnailUrl = playlistVideo["thumbnail"].largestImageUrl().orEmpty(),
                                    duration = durationSec,
                                    viewCount = 0L,
                                    uploadDate = playlistVideo["videoInfo"].youtubeText().orEmpty(),
                                )
                        }
                        return
                    }
                    // Standard video / lockup / richItem / gridVideo renderers
                    if (
                        element["videoRenderer"] != null ||
                        element["gridVideoRenderer"] != null ||
                        element["lockupViewModel"] != null ||
                        element["reelItemRenderer"] != null ||
                        element["shortsLockupViewModel"] != null
                    ) {
                        when (val parsed = element.toFeedItem(emptyOwner)) {
                            is FeedItem.VideoItem -> videos += parsed.video
                            is FeedItem.ShortItem -> videos += parsed.video
                            else -> Unit
                        }
                        return
                    }
                    element.values.forEach(::visit)
                }

                is JsonArray -> element.forEach(::visit)
                else -> Unit
            }
        }

        visit(obj)
        return AccountVideoListPage(
            videos = videos.distinctBy { it.id },
            continuation = continuation,
        )
    }

    fun parsePlaylists(root: JsonElement): List<AccountPlaylistSummary> {
        val obj = root.objectOrNull() ?: return emptyList()
        val playlists = linkedMapOf<String, AccountPlaylistSummary>()

        fun addIfValid(
            id: String?,
            title: String?,
            thumbnail: String?,
        ) {
            val cleanId = id?.trim()?.removePrefix("VL")?.takeIf { it.isNotBlank() } ?: return
            val cleanTitle = title?.trim()?.takeIf { it.isNotBlank() } ?: return
            // Skip special playlists handled separately (Liked Videos, Watch Later)
            if (cleanId == "LL" || cleanId == "WL") return
            playlists.putIfAbsent(
                cleanId,
                AccountPlaylistSummary(
                    id = cleanId,
                    title = cleanTitle,
                    thumbnailUrl = thumbnail.orEmpty(),
                ),
            )
        }

        fun visit(element: JsonElement) {
            when (element) {
                is JsonObject -> {
                    val pl = element["playlistRenderer"].objectOrNull() ?: element["gridPlaylistRenderer"].objectOrNull()
                    if (pl != null) {
                        addIfValid(
                            id = pl["playlistId"].stringOrNull(),
                            title = pl["title"].youtubeText(),
                            thumbnail = pl["thumbnails"].arrayOrNull()?.firstOrNull()?.largestImageUrl()
                                ?: pl["thumbnail"].largestImageUrl(),
                        )
                        return
                    }
                    val lockup = element["lockupViewModel"].objectOrNull()
                    if (lockup != null && lockup["contentType"].stringOrNull() == "LOCKUP_CONTENT_TYPE_PLAYLIST") {
                        val parsed = element.toFeedItem(emptyOwner) as? FeedItem.PlaylistItem
                        parsed?.playlist?.let { p ->
                            addIfValid(p.id, p.name, p.thumbnailUrl)
                        }
                        return
                    }
                    element.values.forEach(::visit)
                }

                is JsonArray -> element.forEach(::visit)
                else -> Unit
            }
        }

        visit(obj)
        return playlists.values.toList()
    }

    private fun parseLengthText(text: String?): Int {
        if (text.isNullOrBlank()) return 0
        val parts = text.trim().split(":").mapNotNull { it.toIntOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> 0
        }
    }

    private fun JsonElement.extractContinuationToken(): String? {
        val renderer = objectOrNull() ?: return null
        val endpoint = renderer["continuationEndpoint"].objectOrNull() ?: return null
        return endpoint["continuationCommand"]
            .objectOrNull()
            ?.get("token")
            .stringOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: endpoint["commandExecutorCommand"]
                .objectOrNull()
                ?.get("commands")
                .arrayOrNull()
                ?.firstNotNullOfOrNull { cmd ->
                    cmd
                        .objectOrNull()
                        ?.get("continuationCommand")
                        .objectOrNull()
                        ?.get("token")
                        .stringOrNull()
                        ?.takeIf { it.isNotBlank() }
                }
    }
}
