package com.mototube.app.data

import kotlinx.coroutines.ensureActive

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import com.mototube.app.stream.Evidence

class YouTubeApi(private val appContext: Context, cacheDir: File) {

    private val client = OkHttpClient.Builder()
        .cache(Cache(File(cacheDir, "yt_http_cache"), 16L * 1024 * 1024))
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    @Volatile
    private var cachedVisitorData: String? = null
    @Volatile
    private var preferredClientIndex: Int = 0

    private fun currentLang(): String = java.util.Locale.getDefault().language.let {
        when (it) {
            "ru", "uk", "en" -> it
            else -> "en"
        }
    }

    private fun currentCountry(): String = when (currentLang()) {
        "uk" -> "UA"
        "ru" -> "RU"
        else -> "US"
    }

    private fun webContext(): JSONObject = JSONObject().apply {
        put("client", JSONObject().apply {
            put("clientName", "WEB")
            put("clientVersion", "2.20250101.00.00")
            put("hl", currentLang())
            put("gl", currentCountry())
        })
    }

    private fun androidVrContext(version: String = "1.60.19", visitorData: String? = null): JSONObject =
        JSONObject().apply {
            put("client", JSONObject().apply {
                put("clientName", "ANDROID_VR")
                put("clientVersion", version)
                put("androidSdkVersion", 32)
                put("hl", currentLang())
                put("gl", currentCountry())
                if (!visitorData.isNullOrBlank()) put("visitorData", visitorData)
            })
        }

    suspend fun broadcastEvidence(id:String):Evidence = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val result=postInnerTube("player",JSONObject().put("context",webContext()).put("videoId",id),noCache=true,monitor=true)
        val details=result.optJSONObject("videoDetails")
        val info=result.optJSONObject("microformat")?.optJSONObject("playerMicroformatRenderer")?.optJSONObject("liveBroadcastDetails")
        val end=info?.optString("endTimestamp","").orEmpty()
        when {
            details==null || details.optString("videoId")!=id -> Evidence.UNKNOWN
            info?.optBoolean("isLiveNow")==true || details.optBoolean("isLive") -> Evidence.LIVE
            end.isNotBlank() && end!="null" -> Evidence.ENDED
            info?.has("isLiveNow")==true -> Evidence.WAITING
            else -> Evidence.UNKNOWN
        }
    }

    private fun postInnerTube(
        endpoint: String,
        body: JSONObject,
        userAgent: String = WEB_UA,
        clientNameId: String? = null,
        clientVersion: String? = null,
        visitorData: String? = null,
        noCache: Boolean = false, monitor:Boolean=false
    ): JSONObject {
        val builder = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/$endpoint?prettyPrint=false")
            .post(body.toString().toRequestBody(jsonMediaType))
            .header("User-Agent", userAgent)
        if (noCache) {
            builder.cacheControl(CacheControl.FORCE_NETWORK)
        }
        if (!visitorData.isNullOrBlank()) {
            builder.header("X-Goog-Visitor-Id", visitorData)
        }
        if (clientNameId != null && clientVersion != null) {
            builder.header("X-YouTube-Client-Name", clientNameId)
            builder.header("X-YouTube-Client-Version", clientVersion)
        } else {
            builder.header("Origin", "https://www.youtube.com")
            builder.header("Referer", "https://www.youtube.com/")
            val cookie = AuthManager.getCookie(appContext)
            if (!cookie.isNullOrBlank()) {
                builder.header("Cookie", cookie)
                AuthManager.buildSapisidHash(cookie)?.let { auth ->
                    builder.header("Authorization", auth)
                    builder.header("X-Origin", "https://www.youtube.com")
                }
            }
        }
        val call=client.newCall(builder.build())
        if(monitor) call.timeout().timeout(8,TimeUnit.SECONDS)
        call.execute().use { resp ->
            val str = resp.body?.string() ?: "{}"
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}: ${str.take(180)}")
            }
            val parsed = JSONObject(str)
            parsed.optJSONObject("responseContext")?.optString("visitorData", "")
                ?.takeIf { it.isNotBlank() }
                ?.let { cachedVisitorData = it }
            return parsed
        }
    }

    suspend fun fetchHomeFeed(categoryKey: String): List<VideoItem> = withContext(Dispatchers.IO) {
        when (categoryKey) {
            "popular" -> {
                val body = JSONObject().apply {
                    put("context", webContext())
                    put("browseId", "FEwhat_to_watch")
                }
                val items = runCatching {
                    val json = postInnerTube("browse", body)
                    extractVideos(json)
                }.getOrDefault(emptyList())
                if (items.size >= 5) items else searchVideos("trending videos 2026", false)
            }
            "subs" -> {
                val body = JSONObject().apply {
                    put("context", webContext())
                    put("browseId", "FEsubscriptions")
                }
                runCatching {
                    val json = postInnerTube("browse", body)
                    extractVideos(json)
                }.getOrDefault(emptyList())
            }
            "live" -> searchVideos("live stream", liveOnly = true)
            "music" -> searchVideos("music video hits", liveOnly = false)
            "gaming" -> searchVideos("gaming live gameplay", liveOnly = false)
            "tech" -> searchVideos("smartphone tech review", liveOnly = false)
            "news" -> searchVideos("world news today", liveOnly = false)
            "sports" -> searchVideos("sports highlights", liveOnly = false)
            else -> searchVideos(categoryKey, liveOnly = false)
        }
    }

    suspend fun searchVideos(query: String, liveOnly: Boolean = false): List<VideoItem> =
        withContext(Dispatchers.IO) {
            val body = JSONObject().apply {
                put("context", webContext())
                put("query", query)
                if (liveOnly) {
                    put("params", "EgJAAQ%3D%3D")
                }
            }
            val json = postInnerTube("search", body)
            extractVideos(json)
        }

    suspend fun fetchChannelVideos(channelId: String): List<VideoItem> = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("context", webContext())
            put("browseId", channelId)
            put("params", "EgZ2aWRlb3PyBgQKAjoA")
        }
        val json = postInnerTube("browse", body)
        extractVideos(json)
    }

    private fun androidContext(visitorData: String? = null): JSONObject = JSONObject().apply {
        put("client", JSONObject().apply {
            put("clientName", "ANDROID")
            put("clientVersion", "20.10.38")
            put("androidSdkVersion", 34)
            put("hl", currentLang())
            put("gl", currentCountry())
            if (!visitorData.isNullOrBlank()) put("visitorData", visitorData)
        })
    }

    private fun iosContext(visitorData: String? = null): JSONObject = JSONObject().apply {
        put("client", JSONObject().apply {
            put("clientName", "IOS")
            put("clientVersion", "20.10.4")
            put("deviceModel", "iPhone16,2")
            put("osName", "iPhone")
            put("osVersion", "18.3.2.22D82")
            put("hl", currentLang())
            put("gl", currentCountry())
            if (!visitorData.isNullOrBlank()) put("visitorData", visitorData)
        })
    }

    suspend fun fetchPlaybackInfo(videoId: String, startClientIndex: Int = 0): VideoPlaybackInfo =
        withContext(Dispatchers.IO) {
            val vd = cachedVisitorData
            val candidates = listOf(
                Triple(iosContext(null), IOS_UA, "5" to "20.10.4"),
                Triple(androidVrContext("1.60.19", null), ANDROID_VR_UA, "28" to "1.60.19"),
                Triple(iosContext(vd), IOS_UA, "5" to "20.10.4"),
                Triple(androidContext(vd), ANDROID_UA, "3" to "20.10.38")
            )
            var finalJson: JSONObject? = null
            var chosenUa = ANDROID_VR_UA
            var chosenIdx = startClientIndex
            var lastError = "Video unavailable"
            val order = if (startClientIndex == 0 && preferredClientIndex in candidates.indices && preferredClientIndex != 0) {
                buildList {
                    add(preferredClientIndex)
                    for (i in candidates.indices) if (i != preferredClientIndex) add(i)
                }
            } else {
                (startClientIndex until candidates.size).toList()
            }
            for (idx in order) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val (ctx, ua, ids) = candidates[idx]
                val body = JSONObject().apply {
                    put("context", ctx)
                    put("videoId", videoId)
                    put("contentCheckOk", true)
                    put("racyCheckOk", true)
                }
                val resp = runCatching {
                    postInnerTube("player", body, ua, ids.first, ids.second, if (idx > 0) vd else null, noCache = true)
                }.onFailure { lastError = it.message ?: lastError }.getOrNull() ?: continue

                val status = resp.optJSONObject("playabilityStatus")?.optString("status") ?: ""
                val sd = resp.optJSONObject("streamingData")
                val hasStreams = sd != null && (
                    (sd.optJSONArray("adaptiveFormats")?.length() ?: 0) > 0 ||
                        (sd.optJSONArray("formats")?.length() ?: 0) > 0 ||
                        sd.optString("hlsManifestUrl", "").isNotBlank()
                    )
                if (status == "OK" && hasStreams) {
                    finalJson = resp
                    chosenUa = ua
                    chosenIdx = idx
                    preferredClientIndex = idx
                    break
                } else {
                    lastError = resp.optJSONObject("playabilityStatus")?.optString("reason")
                        ?.takeIf { it.isNotBlank() } ?: "Status: $status"
                }
            }
            if (finalJson == null) {
                throw IllegalStateException(lastError)
            }

        val details = finalJson.optJSONObject("videoDetails") ?: JSONObject()
        val microformat = finalJson.optJSONObject("microformat")
            ?.optJSONObject("playerMicroformatRenderer")

        val streamingData = finalJson.optJSONObject("streamingData") ?: JSONObject()
        val hlsUrl = streamingData.optString("hlsManifestUrl", "").takeIf { it.isNotBlank() }

        val adaptive = streamingData.optJSONArray("adaptiveFormats") ?: JSONArray()
        val progressive = streamingData.optJSONArray("formats") ?: JSONArray()

        // Best audio stream (prefer mp4a / AAC for hardware compatibility on Android 6.0)
        var bestAudioUrl: String? = null
        var bestAudioBitrate = -1
        var fallbackAudioUrl: String? = null
        var fallbackAudioBitrate = -1

        for (i in 0 until adaptive.length()) {
            val f = adaptive.optJSONObject(i) ?: continue
            val url = f.optString("url", "")
            val mime = f.optString("mimeType", "")
            if (url.isBlank() || !mime.startsWith("audio/")) continue
            val bitrate = f.optInt("bitrate", 0)
            if (mime.contains("mp4a")) {
                if (bitrate > bestAudioBitrate) {
                    bestAudioBitrate = bitrate
                    bestAudioUrl = url
                }
            } else if (bitrate > fallbackAudioBitrate) {
                fallbackAudioBitrate = bitrate
                fallbackAudioUrl = url
            }
        }
        val chosenAudio = bestAudioUrl ?: fallbackAudioUrl

        val streamMap = LinkedHashMap<Int, StreamOption>()

        // Adaptive video streams — prefer H.264 (avc1) for Unisoc T606 hardware decoder
        for (i in 0 until adaptive.length()) {
            val f = adaptive.optJSONObject(i) ?: continue
            val url = f.optString("url", "")
            val mime = f.optString("mimeType", "")
            if (url.isBlank() || !mime.startsWith("video/")) continue
            val height = f.optInt("height", 0)
            if (height <= 0 || height > 1080) continue // Cap at 1080p for Motorola moto e20 screen
            val label = f.optString("qualityLabel", "${height}p")
            val isAvc = mime.contains("avc1")
            val existing = streamMap[height]
            if (existing == null || (isAvc && !existing.mimeType.contains("avc1"))) {
                streamMap[height] = StreamOption(
                    qualityLabel = label,
                    height = height,
                    videoUrl = url,
                    audioUrl = chosenAudio,
                    isHls = false,
                    mimeType = mime
                )
            }
        }

        // Progressive fallback formats (muxed video+audio)
        for (i in 0 until progressive.length()) {
            val f = progressive.optJSONObject(i) ?: continue
            val url = f.optString("url", "")
            if (url.isBlank()) continue
            val height = f.optInt("height", 360)
            val label = f.optString("qualityLabel", "${height}p")
            if (!streamMap.containsKey(height) || chosenAudio == null) {
                streamMap[height] = StreamOption(
                    qualityLabel = "$label (MP4)",
                    height = height,
                    videoUrl = url,
                    audioUrl = null,
                    isHls = false,
                    mimeType = f.optString("mimeType", "video/mp4")
                )
            }
        }

        val sortedStreams = streamMap.values.sortedByDescending { it.height }.toMutableList()
        if (hlsUrl != null) {
            sortedStreams.add(
                0,
                StreamOption(
                    qualityLabel = "Auto (HLS)",
                    height = 1080,
                    videoUrl = hlsUrl,
                    audioUrl = null,
                    isHls = true,
                    mimeType = "application/x-mpegURL"
                )
            )
        }

        val viewsRaw = details.optString("viewCount", "")
        val viewsFormatted = viewsRaw.toLongOrNull()?.let { formatViews(it) } ?: ""

        VideoPlaybackInfo(
            id = videoId,
            title = details.optString("title", "Untitled"),
            channelName = details.optString("author", ""),
            channelId = details.optString("channelId", ""),
            description = details.optString("shortDescription", ""),
            viewCountText = viewsFormatted,
            publishDate = microformat?.optString("publishDate", "") ?: "",
            isLive = details.optBoolean("isLiveContent", false) && hlsUrl != null,
            hlsManifestUrl = hlsUrl,
            streams = sortedStreams,
            thumbnailUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
            userAgent = chosenUa,
            clientIndex = chosenIdx
        )
    }

    data class NextData(
        val relatedVideos: List<VideoItem>,
        val liveChatContinuation: String?
    )

    suspend fun fetchNextData(videoId: String): NextData = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("context", webContext())
            put("videoId", videoId)
        }
        val json = postInnerTube("next", body)
        val related = extractVideos(json).filterNot { it.id == videoId }
        val liveCont = findLiveChatContinuation(json)
        NextData(relatedVideos = related, liveChatContinuation = liveCont)
    }

    data class LiveChatPage(
        val messages: List<LiveChatMessage>,
        val nextContinuation: String?,
        val pollDelayMs: Long
    )

    data class LiveStats(
        val likes: LikeReading?,
        val concurrentViewers: Long?
    )

    suspend fun fetchLiveStats(videoId: String): LiveStats? = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("context", webContext())
            put("videoId", videoId)
        }
        val json = runCatching { postInnerTube("next", body, noCache = true) }.getOrNull()
            ?: return@withContext null
        val entity = findObjectByKey(json, "likeCountEntity")
        val readings = listOfNotNull(
            entity?.optJSONObject("likeCountIfDislikedNumber"),
            entity?.optJSONObject("expandedLikeCountIfDisliked"),
            findObjectByKey(json, "likeCountIfDisliked")
        ).mapNotNull { StudioRules.parseLikes(it.optString("content"), false) } +
            listOfNotNull(entity?.optJSONObject("likeCountIfLikedNumber"),
                entity?.optJSONObject("expandedLikeCountIfLiked")).mapNotNull {
                StudioRules.parseLikes(it.optString("content"), true)
            }
        val likes = readings.firstOrNull { !it.approximate } ?: readings.firstOrNull()
        val viewers = extractConcurrentViewers(json)
        LiveStats(likes = likes, concurrentViewers = viewers)
    }

    suspend fun fetchLikeCount(videoId: String): LikeReading? =
        fetchLiveStats(videoId)?.likes

    private fun extractConcurrentViewers(json: JSONObject): Long? {
        val vc = findObjectByKey(json, "videoViewCountRenderer")
        if (vc != null) {
            val isLive = vc.optBoolean("isLive", false)
            val viewText = textOf(vc.optJSONObject("viewCount"))
            val shortText = textOf(vc.optJSONObject("shortViewCount"))
            val origRaw = vc.optString("originalViewCount", "").trim()
            val looksLive = isLive ||
                viewText.contains("watching", ignoreCase = true) ||
                viewText.contains("смотр", ignoreCase = true) ||
                viewText.contains("дивл", ignoreCase = true)
            if (looksLive) {
                parseViewerNumber(origRaw)?.let { return it }
                parseViewerNumber(viewText)?.let { return it }
                parseViewerNumber(shortText)?.let { return it }
                return 0L
            }
        }
        val vct = findObjectByKey(json, "viewCountText")
        if (vct != null) {
            val txt = textOf(vct)
            if (txt.contains("watching", ignoreCase = true) ||
                txt.contains("смотр", ignoreCase = true) ||
                txt.contains("дивл", ignoreCase = true)
            ) {
                return parseViewerNumber(txt) ?: 0L
            }
        }
        return null
    }

    private fun parseViewerNumber(raw: String): Long? {
        if (raw.isBlank()) return null
        val cleaned = raw.replace('\u00A0', ' ').replace('\u202F', ' ').trim()
        // Check compact formats first (e.g. "1.2K", "1,5 тыс.", "2.3M", "1,1 млн")
        val compact = Regex("""(\d+(?:[.,]\d+)?)\s*(k|тыс|m|млн)""", RegexOption.IGNORE_CASE).find(cleaned)
        if (compact != null) {
            val num = compact.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
            val mult = when (compact.groupValues[2].lowercase()) {
                "m", "млн" -> 1_000_000.0
                else -> 1_000.0
            }
            return (num * mult).toLong()
        }
        // Plain exact integer with optional grouping spaces/commas (e.g. "1 234 watching now", "12")
        val exact = Regex("""\d[\d\s,.]*\d|\d""").find(cleaned)?.value ?: return null
        val digits = exact.filter { it.isDigit() }
        return digits.toLongOrNull()
    }

    suspend fun fetchLiveChat(continuation: String): LiveChatPage = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("context", webContext())
            put("continuation", continuation)
        }
        val json = postInnerTube("live_chat/get_live_chat", body, noCache = true, monitor = true)
        val liveChatCont = json.optJSONObject("continuationContents")
            ?.optJSONObject("liveChatContinuation")
            ?: return@withContext LiveChatPage(emptyList(), null, 4000L)

        val messages = mutableListOf<LiveChatMessage>()
        val actions = liveChatCont.optJSONArray("actions")
        if (actions != null) {
            for (i in 0 until actions.length()) {
                val action = actions.optJSONObject(i) ?: continue
                val item = action.optJSONObject("addChatItemAction")?.optJSONObject("item") ?: continue

                item.optJSONObject("liveChatTextMessageRenderer")?.let { r ->
                    val author = textOf(r.optJSONObject("authorName"))
                    val msg = textOf(r.optJSONObject("message"))
                    val id = r.optString("id").ifBlank { "chat:${r.toString().hashCode()}" }
                    val badges = r.optJSONArray("authorBadges")
                    var isMod = false
                    var isOwner = false
                    if (badges != null) {
                        for (b in 0 until badges.length()) {
                            val iconType = badges.optJSONObject(b)
                                ?.optJSONObject("liveChatAuthorBadgeRenderer")
                                ?.optJSONObject("icon")
                                ?.optString("iconType", "") ?: ""
                            if (iconType == "MODERATOR") isMod = true
                            if (iconType == "OWNER") isOwner = true
                        }
                    }
                    if (author.isNotBlank() || msg.isNotBlank()) {
                        messages.add(LiveChatMessage(id, author, msg, false, "", isMod, isOwner, r.optLong("timestampUsec", 0L) / 1000))
                    }
                }

                item.optJSONObject("liveChatPaidMessageRenderer")?.let { r ->
                    val author = textOf(r.optJSONObject("authorName"))
                    val msg = textOf(r.optJSONObject("message"))
                    val amount = textOf(r.optJSONObject("purchaseAmountText"))
                    val id = r.optString("id").ifBlank { "paid:${r.toString().hashCode()}" }
                    messages.add(LiveChatMessage(id, author, msg, true, amount))
                }
            }
        }

        var nextCont: String? = null
        var timeoutMs = 3500L
        val conts = liveChatCont.optJSONArray("continuations")
        for (i in 0 until (conts?.length() ?: 0)) {
            val c0 = conts?.optJSONObject(i)
            val data = c0?.optJSONObject("invalidationContinuationData")
                ?: c0?.optJSONObject("timedContinuationData")
            if (data != null) {
                nextCont = data.optString("continuation", "").takeIf { it.isNotBlank() }
                timeoutMs = data.optLong("timeoutMs", 3500L).coerceIn(1500L, 8000L)
                if (nextCont != null) break
            }
        }

        LiveChatPage(messages, nextCont, timeoutMs)
    }

    private fun findLiveChatContinuation(root: JSONObject): String? {
        val liveChat = findObjectByKey(root, "liveChatRenderer") ?: return null
        val conts = liveChat.optJSONArray("continuations") ?: return null
        for (i in 0 until conts.length()) {
            val c = conts.optJSONObject(i) ?: continue
            val reload = c.optJSONObject("reloadContinuationData")
                ?: c.optJSONObject("invalidationContinuationData")
                ?: c.optJSONObject("timedContinuationData")
            val token = reload?.optString("continuation", "")
            if (!token.isNullOrBlank()) return token
        }
        return null
    }

    suspend fun freshChatToken(videoId: String): String? = withContext(Dispatchers.IO) {
        val body = JSONObject().put("context", webContext()).put("videoId", videoId)
        findLiveChatContinuation(postInnerTube("next", body, noCache = true, monitor = true))
    }

    private fun findObjectByKey(node: Any?, targetKey: String): JSONObject? {
        when (node) {
            is JSONObject -> {
                if (node.has(targetKey)) {
                    node.optJSONObject(targetKey)?.let { return it }
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val found = findObjectByKey(node.opt(k), targetKey)
                    if (found != null) return found
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    val found = findObjectByKey(node.opt(i), targetKey)
                    if (found != null) return found
                }
            }
        }
        return null
    }

    private fun extractVideos(root: JSONObject): List<VideoItem> {
        val result = ArrayList<VideoItem>(32)
        val seen = HashSet<String>()
        walkForVideos(root, result, seen)
        return result
    }

    private fun walkForVideos(node: Any?, out: MutableList<VideoItem>, seen: MutableSet<String>) {
        if (out.size >= 40) return
        when (node) {
            is JSONObject -> {
                // Skip sponsored/ad renderers in feed, search, and related videos
                if (node.has("adSlotRenderer") ||
                    node.has("promotedSparklesWebRenderer") ||
                    node.has("promotedVideoRenderer") ||
                    node.has("inFeedAdLayoutRenderer") ||
                    node.has("displayAdRenderer")
                ) {
                    return
                }
                val vr = node.optJSONObject("videoRenderer")
                    ?: node.optJSONObject("compactVideoRenderer")
                    ?: node.optJSONObject("gridVideoRenderer")
                if (vr != null) {
                    parseVideoRenderer(vr)?.let { v ->
                        if (seen.add(v.id)) out.add(v)
                    }
                    return
                }
                val lockup = node.optJSONObject("lockupViewModel")
                if (lockup != null) {
                    parseLockupViewModel(lockup)?.let { v ->
                        if (seen.add(v.id)) out.add(v)
                    }
                    return
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    walkForVideos(node.opt(k), out, seen)
                    if (out.size >= 40) return
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    walkForVideos(node.opt(i), out, seen)
                    if (out.size >= 40) return
                }
            }
        }
    }

    private fun parseLockupViewModel(lvm: JSONObject): VideoItem? {
        val id = lvm.optString("contentId", "")
        if (id.length != 11) return null
        val meta = lvm.optJSONObject("metadata")?.optJSONObject("lockupMetadataViewModel")
            ?: return null
        val title = meta.optJSONObject("title")?.optString("content", "") ?: ""
        if (title.isBlank()) return null

        val rows = meta.optJSONObject("metadata")
            ?.optJSONObject("contentMetadataViewModel")
            ?.optJSONArray("metadataRows")
        var channelName = ""
        var views = ""
        if (rows != null && rows.length() > 0) {
            channelName = rows.optJSONObject(0)
                ?.optJSONArray("metadataParts")
                ?.optJSONObject(0)
                ?.optJSONObject("text")
                ?.optString("content", "") ?: ""
            if (rows.length() > 1) {
                views = rows.optJSONObject(1)
                    ?.optJSONArray("metadataParts")
                    ?.optJSONObject(0)
                    ?.optJSONObject("text")
                    ?.optString("content", "") ?: ""
            }
        }
        return VideoItem(
            id = id,
            title = title,
            channelName = channelName,
            thumbnailUrl = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
            viewsText = views
        )
    }

    private fun parseVideoRenderer(vr: JSONObject): VideoItem? {
        val id = vr.optString("videoId", "")
        if (id.length != 11) return null
        val title = textOf(vr.optJSONObject("title"))
        if (title.isBlank()) return null

        val ownerObj = vr.optJSONObject("ownerText")
            ?: vr.optJSONObject("longBylineText")
            ?: vr.optJSONObject("shortBylineText")
        val channelName = textOf(ownerObj)
        val channelId = ownerObj?.optJSONArray("runs")
            ?.optJSONObject(0)
            ?.optJSONObject("navigationEndpoint")
            ?.optJSONObject("browseEndpoint")
            ?.optString("browseId", "") ?: ""

        val duration = textOf(vr.optJSONObject("lengthText"))
        val views = textOf(vr.optJSONObject("shortViewCountText"))
            .ifBlank { textOf(vr.optJSONObject("viewCountText")) }
        val published = textOf(vr.optJSONObject("publishedTimeText"))

        var isLive = duration.isBlank()
        val badges = vr.optJSONArray("badges")
        if (badges != null) {
            for (i in 0 until badges.length()) {
                val style = badges.optJSONObject(i)
                    ?.optJSONObject("metadataBadgeRenderer")
                    ?.optString("style", "") ?: ""
                if (style.contains("LIVE", ignoreCase = true)) {
                    isLive = true
                }
            }
        }
        val overlays = vr.optJSONArray("thumbnailOverlays")
        if (overlays != null) {
            for (i in 0 until overlays.length()) {
                val style = overlays.optJSONObject(i)
                    ?.optJSONObject("thumbnailOverlayTimeStatusRenderer")
                    ?.optString("style", "") ?: ""
                if (style.equals("LIVE", ignoreCase = true)) {
                    isLive = true
                }
            }
        }

        val thumb = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
        return VideoItem(
            id = id,
            title = title,
            channelName = channelName,
            channelId = channelId,
            thumbnailUrl = thumb,
            durationText = if (isLive) "ЭФИР" else duration,
            viewsText = views,
            publishedText = published,
            isLive = isLive
        )
    }

    private fun textOf(obj: JSONObject?): String {
        if (obj == null) return ""
        val simple = obj.optString("simpleText", "")
        if (simple.isNotEmpty()) return simple
        val runs = obj.optJSONArray("runs") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            sb.append(runs.optJSONObject(i)?.optString("text", "") ?: "")
        }
        return sb.toString()
    }

    private fun formatViews(count: Long): String = when {
        count >= 1_000_000 -> String.format("%.1f млн просм.", count / 1_000_000.0)
        count >= 1_000 -> String.format("%.1f тыс. просм.", count / 1_000.0)
        else -> "$count просм."
    }

    companion object {
        private const val WEB_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val ANDROID_UA =
            "com.google.android.youtube/20.10.38 (Linux; U; Android 14) gzip"
        private const val ANDROID_VR_UA =
            "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
        private const val ANDROID_VR_165_UA =
            "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
        private const val IOS_UA =
            "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"

        fun extractVideoId(input: String): String? {
            val trimmed = input.trim()
            if (trimmed.matches(Regex("^[a-zA-Z0-9_-]{11}$"))) return trimmed
            val patterns = listOf(
                Regex("[?&]v=([a-zA-Z0-9_-]{11})"),
                Regex("youtu\\.be/([a-zA-Z0-9_-]{11})"),
                Regex("youtube\\.com/live/([a-zA-Z0-9_-]{11})"),
                Regex("youtube\\.com/shorts/([a-zA-Z0-9_-]{11})")
            )
            for (p in patterns) {
                p.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
            }
            return null
        }
    }
}
