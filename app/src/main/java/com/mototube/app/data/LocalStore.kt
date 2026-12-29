package com.mototube.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class LocalStore(context: Context) {
    private val prefs = context.getSharedPreferences("MotoTube_store", Context.MODE_PRIVATE)

    // --- Watch History ---
    fun addToHistory(video: VideoItem) {
        val list = getHistory().filterNot { it.id == video.id }.toMutableList()
        list.add(0, video)
        if (list.size > 100) list.subList(100, list.size).clear()
        saveVideoList(KEY_HISTORY, list)
    }

    fun getHistory(): List<VideoItem> = loadVideoList(KEY_HISTORY)

    fun clearHistory() {
        prefs.edit().remove(KEY_HISTORY).apply()
    }

    // --- Saved / Favorites ---
    fun isSaved(videoId: String): Boolean = getSaved().any { it.id == videoId }

    fun toggleSaved(video: VideoItem): Boolean {
        val list = getSaved().toMutableList()
        val idx = list.indexOfFirst { it.id == video.id }
        val nowSaved = if (idx >= 0) {
            list.removeAt(idx)
            false
        } else {
            list.add(0, video)
            true
        }
        saveVideoList(KEY_SAVED, list)
        return nowSaved
    }

    fun getSaved(): List<VideoItem> = loadVideoList(KEY_SAVED)

    // --- Subscriptions ---
    fun isSubscribed(channelId: String): Boolean =
        channelId.isNotBlank() && getSubscriptions().any { it.channelId == channelId }

    fun toggleSubscription(sub: ChannelSubscription): Boolean {
        if (sub.channelId.isBlank()) return false
        val list = getSubscriptions().toMutableList()
        val idx = list.indexOfFirst { it.channelId == sub.channelId }
        val subscribed = if (idx >= 0) {
            list.removeAt(idx)
            false
        } else {
            list.add(0, sub)
            true
        }
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().apply {
                put("channelId", it.channelId)
                put("channelName", it.channelName)
                put("thumbnailUrl", it.thumbnailUrl)
            })
        }
        prefs.edit().putString(KEY_SUBS, arr.toString()).apply()
        return subscribed
    }

    fun getSubscriptions(): List<ChannelSubscription> {
        val raw = prefs.getString(KEY_SUBS, null) ?: return emptyList()
        val res = mutableListOf<ChannelSubscription>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                res.add(
                    ChannelSubscription(
                        channelId = o.optString("channelId"),
                        channelName = o.optString("channelName"),
                        thumbnailUrl = o.optString("thumbnailUrl")
                    )
                )
            }
        }
        return res
    }

    // --- Search History ---
    fun addSearchQuery(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        val list = getSearchHistory().filterNot { it.equals(q, ignoreCase = true) }.toMutableList()
        list.add(0, q)
        if (list.size > 15) list.subList(15, list.size).clear()
        val arr = JSONArray()
        list.forEach { arr.put(it) }
        prefs.edit().putString(KEY_SEARCHES, arr.toString()).apply()
    }

    fun getSearchHistory(): List<String> {
        val raw = prefs.getString(KEY_SEARCHES, null) ?: return emptyList()
        val res = mutableListOf<String>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) res.add(arr.getString(i))
        }
        return res
    }

    // --- Stream Profile ---
    fun getStreamProfile(): StreamProfile {
        val raw = Vault.read(prefs, KEY_STREAM_PROFILE)
        if (raw != null) {
            runCatching {
                val o = JSONObject(raw)
                return StreamProfile(
                    id = o.optString("id", "default"),
                    name = o.optString("name", "YouTube Live"),
                    rtmpUrl = o.optString("rtmpUrl", DEFAULT_YT_RTMPS),
                    rememberKey = o.optBoolean("rememberKey", true),
                    streamKey = o.optString("streamKey", ""),
                    width = o.optInt("width", 1280),
                    height = o.optInt("height", 720),
                    fps = o.optInt("fps", 30),
                    videoBitrateKbps = o.optInt("videoBitrateKbps", 2500),
                    audioBitrateKbps = o.optInt("audioBitrateKbps", 128),
                    adaptiveBitrate = o.optBoolean("adaptiveBitrate", true),
                    recoverySeconds = o.optInt("recoverySeconds", 180).coerceIn(30, 600),
                    landscape = o.optBoolean("landscape", false),
                    chatVideoId = o.optString("chatVideoId", ""),
                    monitorVideoId = o.optString("monitorVideoId", ""),
                    watermarkText = o.optString("watermarkText", ""),
                    donationWidgetUrl = o.optString("donationWidgetUrl", ""),
                    ttsAlertsEnabled = o.optBoolean("ttsAlertsEnabled", true),
                    chatTtsEnabled = o.optBoolean("chatTtsEnabled", true),
                    ttsFunnyNicknames = o.optBoolean("ttsFunnyNicknames", false),
                    overlayThemeId = o.optString("overlayThemeId", "none"),
                    interactiveGamesEnabled = o.optBoolean("interactiveGamesEnabled", true),
                    bufferAudioMode = o.optBoolean("bufferAudioMode", false)
                )
            }
        }
        return StreamProfile(
            id = "default",
            name = "YouTube Live",
            rtmpUrl = DEFAULT_YT_RTMPS,
            streamKey = ""
        )
    }

    fun saveStreamProfile(p: StreamProfile) {
        val o = JSONObject().apply {
            put("id", p.id)
            put("name", p.name)
            put("rtmpUrl", p.rtmpUrl)
            put("rememberKey", p.rememberKey)
            put("streamKey", if (p.rememberKey) p.streamKey else "")
            put("width", p.width)
            put("height", p.height)
            put("fps", p.fps)
            put("videoBitrateKbps", p.videoBitrateKbps)
            put("audioBitrateKbps", p.audioBitrateKbps)
            put("adaptiveBitrate", p.adaptiveBitrate)
            put("recoverySeconds", p.recoverySeconds)
            put("landscape", p.landscape)
            put("chatVideoId", p.chatVideoId)
            put("monitorVideoId", p.monitorVideoId)
            put("watermarkText", p.watermarkText)
            put("donationWidgetUrl", p.donationWidgetUrl)
            put("ttsAlertsEnabled", p.ttsAlertsEnabled)
            put("chatTtsEnabled", p.chatTtsEnabled)
            put("ttsFunnyNicknames", p.ttsFunnyNicknames)
            put("overlayThemeId", p.overlayThemeId)
            put("interactiveGamesEnabled", p.interactiveGamesEnabled)
            put("bufferAudioMode", p.bufferAudioMode)
        }
        if ((prefs.contains(KEY_STREAM_PROFILE) && Vault.read(prefs, KEY_STREAM_PROFILE) == null) ||
            !Vault.write(prefs, KEY_STREAM_PROFILE, o.toString())) {
            android.widget.Toast.makeText(com.mototube.app.MotoTubeApp.instance,
                "Не удалось сохранить настройки. Проверьте доступ к хранилищу ключей", 1).show()
        }
    }

    private fun saveVideoList(key: String, list: List<VideoItem>) {
        val arr = JSONArray()
        list.forEach { v ->
            arr.put(JSONObject().apply {
                put("id", v.id)
                put("title", v.title)
                put("channelName", v.channelName)
                put("channelId", v.channelId)
                put("thumbnailUrl", v.thumbnailUrl)
                put("durationText", v.durationText)
                put("viewsText", v.viewsText)
                put("publishedText", v.publishedText)
                put("isLive", v.isLive)
            })
        }
        prefs.edit().putString(key, arr.toString()).apply()
    }

    private fun loadVideoList(key: String): List<VideoItem> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        val res = mutableListOf<VideoItem>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                res.add(
                    VideoItem(
                        id = o.optString("id"),
                        title = o.optString("title"),
                        channelName = o.optString("channelName"),
                        channelId = o.optString("channelId"),
                        thumbnailUrl = o.optString("thumbnailUrl"),
                        durationText = o.optString("durationText"),
                        viewsText = o.optString("viewsText"),
                        publishedText = o.optString("publishedText"),
                        isLive = o.optBoolean("isLive", false)
                    )
                )
            }
        }
        return res
    }

    companion object {
        const val DEFAULT_YT_RTMPS = "rtmps://a.rtmps.youtube.com/live2"
        const val BACKUP_YT_RTMPS = "rtmps://b.rtmps.youtube.com/live2?backup=1"
        private const val KEY_HISTORY = "watch_history"
        private const val KEY_SAVED = "saved_videos"
        private const val KEY_SUBS = "subscriptions"
        private const val KEY_SEARCHES = "search_history"
        private const val KEY_STREAM_PROFILE = "stream_profile"
    }
}
