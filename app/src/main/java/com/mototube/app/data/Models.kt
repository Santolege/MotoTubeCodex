package com.mototube.app.data

data class VideoItem(
    val id: String,
    val title: String,
    val channelName: String,
    val channelId: String = "",
    val thumbnailUrl: String,
    val durationText: String = "",
    val viewsText: String = "",
    val publishedText: String = "",
    val isLive: Boolean = false
)

data class StreamOption(
    val qualityLabel: String,
    val height: Int,
    val videoUrl: String,
    val audioUrl: String?, // null if muxed/progressive or HLS
    val isHls: Boolean = false,
    val mimeType: String = ""
)

data class VideoPlaybackInfo(
    val id: String,
    val title: String,
    val channelName: String,
    val channelId: String,
    val description: String,
    val viewCountText: String,
    val publishDate: String,
    val isLive: Boolean,
    val hlsManifestUrl: String?,
    val streams: List<StreamOption>,
    val thumbnailUrl: String,
    val userAgent: String = "",
    val clientIndex: Int = 0
)

data class CommentItem(
    val author: String,
    val text: String,
    val timeText: String,
    val likesText: String
)

data class LiveChatMessage(
    val id: String,
    val author: String,
    val message: String,
    val isSuperChat: Boolean = false,
    val superChatAmount: String = "",
    val isModerator: Boolean = false,
    val isOwner: Boolean = false,
    val sentAtMs: Long = 0L
)

data class ChannelSubscription(
    val channelId: String,
    val channelName: String,
    val thumbnailUrl: String = ""
)

data class StreamProfile(
    val id: String,
    val name: String,
    val rtmpUrl: String,
    val streamKey: String,
    val width: Int = 1280,
    val height: Int = 720,
    val fps: Int = 24,
    val videoBitrateKbps: Int = 2000,
    val audioBitrateKbps: Int = 128,
    val adaptiveBitrate: Boolean = true,
    val recoverySeconds: Int = 180,
    val landscape: Boolean = false,
    val chatVideoId: String = "",
    val monitorVideoId: String = "",
    val watermarkText: String = "",
    val donationWidgetUrl: String = "",
    val ttsAlertsEnabled: Boolean = true,
    val chatTtsEnabled: Boolean = true,
    val ttsFunnyNicknames: Boolean = false,
    val overlayThemeId: String = "none",
    val rememberKey: Boolean = true,
    val interactiveGamesEnabled: Boolean = true,
    val bufferAudioMode: Boolean = false
)
