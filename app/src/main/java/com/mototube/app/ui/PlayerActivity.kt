package com.mototube.app.ui

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.recyclerview.widget.LinearLayoutManager
import com.mototube.app.MotoTubeApp
import com.mototube.app.R
import com.mototube.app.data.ChannelSubscription
import com.mototube.app.data.StreamOption
import com.mototube.app.data.VideoItem
import com.mototube.app.data.VideoPlaybackInfo
import com.mototube.app.databinding.ActivityPlayerBinding
import com.mototube.app.player.BackgroundPlaybackService
import com.mototube.app.player.PlayerHolder
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class PlayerActivity : AppCompatActivity() {

    private lateinit var b: ActivityPlayerBinding
    private var player: ExoPlayer? = null
    private lateinit var relatedAdapter: VideoAdapter
    private lateinit var chatAdapter: LiveChatAdapter

    private var videoId = ""
    private var playbackInfo: VideoPlaybackInfo? = null
    private var currentStream: StreamOption? = null
    private var currentClientIndex = 0
    private var triedProgressiveFallback = false
    private var currentSpeed = 1.0f
    private var isFullscreen = false
    private var showingChat = false
    private var chatJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(b.root)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setupRecyclerViews()
        setupControls()
        initPlayer()

        loadIntentVideo(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        loadIntentVideo(intent)
    }

    private fun loadIntentVideo(intent: Intent) {
        val localFile = intent.getStringExtra("localFilePath")
        if (!localFile.isNullOrBlank()) {
            b.tvVideoTitle.text = intent.getStringExtra("title") ?: "Тестовый стрим (запись)"
            b.tvChannelName.text = "Локальный тест камеры и микрофона"
            b.tvVideoStats.text = "Проверка звука и видео без выхода на YouTube"
            b.btnSubscribe.visibility = View.GONE
            b.btnSave.visibility = View.GONE
            b.btnQuality.text = "MP4"
            b.pbPlayer.visibility = View.GONE
            val exo = player ?: return
            exo.setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(java.io.File(localFile))))
            exo.prepare()
            exo.playWhenReady = true
            return
        }

        val newId = intent.getStringExtra("videoId") ?: return
        playbackRequest.cancel()
        relatedRequest.cancel()
        val resumeExisting = intent.getBooleanExtra("resumeExisting", false)
        if (resumeExisting && newId == PlayerHolder.currentVideoId && PlayerHolder.get() != null) {
            videoId = newId
            b.pbPlayer.visibility = View.GONE
            b.tvVideoTitle.text = PlayerHolder.currentTitle
            b.tvChannelName.text = PlayerHolder.currentChannel
            return
        }
        videoId = newId
        currentClientIndex = 0
        triedProgressiveFallback = false
        hideWebFallback()
        PlayerHolder.currentVideoId = newId
        b.tvVideoTitle.text = intent.getStringExtra("title") ?: "Загрузка…"
        b.tvChannelName.text = intent.getStringExtra("channelName") ?: ""
        b.pbPlayer.visibility = View.VISIBLE
        b.btnToggleChat.visibility = View.GONE
        showingChat = false
        b.rvLiveChat.visibility = View.GONE
        b.rvRelated.visibility = View.VISIBLE
        chatJob?.cancel()
        chatAdapter.clear()

        loadVideo(videoId)
    }

    private fun setupRecyclerViews() {
        relatedAdapter = VideoAdapter { v ->
            val i = Intent(this, PlayerActivity::class.java).apply {
                putExtra("videoId", v.id)
                putExtra("title", v.title)
                putExtra("channelName", v.channelName)
                putExtra("channelId", v.channelId)
                putExtra("isLive", v.isLive)
            }
            loadIntentVideo(i)
        }
        b.rvRelated.layoutManager = LinearLayoutManager(this)
        b.rvRelated.adapter = relatedAdapter

        chatAdapter = LiveChatAdapter()
        b.rvLiveChat.layoutManager = LinearLayoutManager(this).apply {
            stackFromEnd = true
        }
        b.rvLiveChat.adapter = chatAdapter
        b.rvLiveChat.itemAnimator = null
    }

    private fun setupControls() {
        b.btnBack.setOnClickListener {
            if (isFullscreen) toggleFullscreen() else finish()
        }

        b.btnFullscreen.setOnClickListener { toggleFullscreen() }
        b.btnQuality.setOnClickListener { showQualityDialog() }
        b.btnSpeed.setOnClickListener { showSpeedDialog() }

        b.btnToggleDesc.setOnClickListener {
            b.tvDescription.visibility =
                if (b.tvDescription.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }

        updateBgModeButton()
        b.btnBgMode.setOnClickListener {
            PlayerHolder.backgroundEnabled = !PlayerHolder.backgroundEnabled
            updateBgModeButton()
            if (!PlayerHolder.backgroundEnabled) {
                BackgroundPlaybackService.stop(this)
            }
            Toast.makeText(
                this,
                if (PlayerHolder.backgroundEnabled)
                    "Фоновый режим ВКЛ — звук продолжит играть при выключенном экране"
                else
                    "Фоновый режим ВЫКЛ",
                Toast.LENGTH_SHORT
            ).show()
        }

        b.btnToggleChat.setOnClickListener {
            showingChat = !showingChat
            b.rvLiveChat.visibility = if (showingChat) View.VISIBLE else View.GONE
            b.rvRelated.visibility = if (showingChat) View.GONE else View.VISIBLE
            b.btnToggleChat.text = if (showingChat) "Похожие" else "Чат эфира"
        }

        b.btnShare.setOnClickListener {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, "https://youtu.be/$videoId")
            }
            startActivity(Intent.createChooser(shareIntent, "Поделиться видео"))
        }

        b.btnSave.setOnClickListener {
            val info = playbackInfo ?: return@setOnClickListener
            val saved = MotoTubeApp.instance.store.toggleSaved(
                VideoItem(
                    id = info.id,
                    title = info.title,
                    channelName = info.channelName,
                    channelId = info.channelId,
                    thumbnailUrl = info.thumbnailUrl,
                    isLive = info.isLive
                )
            )
            updateSaveButton(saved)
        }

        b.btnSubscribe.setOnClickListener {
            val info = playbackInfo ?: return@setOnClickListener
            if (info.channelId.isNotBlank()) {
                val sub = MotoTubeApp.instance.store.toggleSubscription(
                    ChannelSubscription(info.channelId, info.channelName)
                )
                updateSubButton(sub)
            }
        }

        b.tvChannelName.setOnClickListener {
            val info = playbackInfo ?: return@setOnClickListener
            if (info.channelId.isNotBlank()) {
                startActivity(Intent(this, ChannelActivity::class.java).apply {
                    putExtra("channelId", info.channelId)
                    putExtra("channelName", info.channelName)
                })
            }
        }
    }

    private val exoListener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            android.util.Log.d("MotoTube", "Player state=$state isPlaying=${player?.isPlaying}")
            b.pbPlayer.visibility =
                if (state == Player.STATE_BUFFERING) View.VISIBLE else View.GONE
        }

        override fun onPlayerError(error: PlaybackException) {
            android.util.Log.e("MotoTube", "Player error: ${error.errorCodeName}")
            b.pbPlayer.visibility = View.GONE
            val exo = player ?: return
            val pos = exo.currentPosition
            val info = playbackInfo

            // 1) Try progressive MP4 from current client first
            if (!triedProgressiveFallback) {
                val fallback = info?.streams?.firstOrNull { it != currentStream && it.audioUrl == null }
                if (fallback != null) {
                    triedProgressiveFallback = true
                    playStream(fallback, pos)
                    return
                }
            }

            // 2) Rotate to next InnerTube client (fresh URL + matching User-Agent)
            if (currentClientIndex < 3 && videoId.isNotBlank()) {
                currentClientIndex++
                triedProgressiveFallback = false
                loadVideo(videoId, currentClientIndex, pos)
                return
            }

            // 3) Seamless WebView embed fallback so PoToken/403 videos still play
            if (videoId.isNotBlank()) {
                showWebFallback(videoId)
            } else {
                Toast.makeText(
                    this@PlayerActivity,
                    getString(R.string.playback_error, error.errorCodeName),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun initPlayer() {
        player = PlayerHolder.getOrCreate(this).also { exo ->
            b.playerView.player = exo
            exo.addListener(exoListener)
        }
    }

    @android.annotation.SuppressLint("SetJavaScriptEnabled")
    private fun showWebFallback(vid: String) {
        player?.pause()
        b.playerView.visibility = View.GONE
        b.wvFallbackPlayer.visibility = View.VISIBLE
        b.wvFallbackPlayer.setBackgroundColor(android.graphics.Color.BLACK)
        android.webkit.CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(b.wvFallbackPlayer, true)
        }
        b.wvFallbackPlayer.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            userAgentString =
                "Mozilla/5.0 (Linux; Android 10; Pixel 4) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        }
        b.wvFallbackPlayer.webChromeClient = android.webkit.WebChromeClient()
        b.wvFallbackPlayer.webViewClient = object : android.webkit.WebViewClient() {
            override fun shouldInterceptRequest(
                view: android.webkit.WebView?,
                request: android.webkit.WebResourceRequest?
            ): android.webkit.WebResourceResponse? {
                val url = request?.url?.toString()?.lowercase() ?: return null
                if (isAdUrl(url)) {
                    return android.webkit.WebResourceResponse(
                        "text/plain",
                        "utf-8",
                        java.io.ByteArrayInputStream(ByteArray(0))
                    )
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageFinished(view: android.webkit.WebView?, url: String?) {
                super.onPageFinished(view, url)
                // Keep only the video player visible & block/skip all YouTube ads automatically
                view?.evaluateJavascript(
                    """
                    (function(){
                      var st = document.createElement('style');
                      st.innerHTML = 'header, ytm-mobile-topbar-renderer, .mobile-topbar-header, .watch-below-the-player, ytm-watch-metadata, ytm-item-section-renderer, ytm-pivot-bar-renderer, .ytp-ad-module, .ytp-ad-overlay-container, .ytp-ad-player-overlay, ytm-promoted-sparkles-web-renderer, ytm-companion-ad-renderer, .video-ads { display:none !important; } body, html { background:#000 !important; margin:0 !important; padding:0 !important; overflow:hidden !important; } .player-container, #player-container-id, #movie_player, video { position:fixed !important; top:0 !important; left:0 !important; width:100vw !important; height:100vh !important; max-height:100vh !important; z-index:99999 !important; background:#000 !important; }';
                      document.head.appendChild(st);
                      setInterval(function(){
                        var ad = document.querySelector('.ad-showing, .ad-interrupting');
                        var v = document.querySelector('video');
                        if (ad && v) {
                          v.muted = true;
                          v.playbackRate = 16;
                          if (isFinite(v.duration) && v.duration > 0) {
                            v.currentTime = v.duration;
                          }
                          var skip = document.querySelector('.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button, button[class*="skip"]');
                          if (skip) skip.click();
                        } else if (v) {
                          if (v.playbackRate > 4) v.playbackRate = 1;
                          if (v.muted) v.muted = false;
                          if (v.paused && v.currentTime === 0) v.play().catch(function(){});
                        }
                      }, 300);
                    })();
                    """.trimIndent(),
                    null
                )
            }
        }
        b.wvFallbackPlayer.loadUrl("https://m.youtube.com/watch?v=$vid")
        b.btnQuality.text = "WEB"
    }

    private fun isAdUrl(url: String): Boolean {
        return url.contains("doubleclick.net") ||
            url.contains("googlesyndication.com") ||
            url.contains("googleadservices.com") ||
            url.contains("adservice.google.") ||
            url.contains("/pagead/") ||
            url.contains("/api/stats/ads") ||
            url.contains("/ptracking") ||
            url.contains("get_midroll_info") ||
            url.contains("ad_break") ||
            url.contains("adunit=")
    }

    private fun hideWebFallback() {
        b.wvFallbackPlayer.visibility = View.GONE
        b.wvFallbackPlayer.loadUrl("about:blank")
        b.playerView.visibility = View.VISIBLE
    }

    private val playbackRequest = LatestRequest()
    private val relatedRequest = LatestRequest()

    private fun loadVideo(id: String, startClientIdx: Int = 0, seekMs: Long = 0L) {
        playbackRequest.submit(lifecycleScope, { MotoTubeApp.instance.api.fetchPlaybackInfo(id, startClientIdx) }) { result ->
            if (id != videoId) return@submit
            result
                .onSuccess { info ->
                    playbackInfo = info
                    if (id == videoId && info.isLive && chatJob?.isActive != true) startLiveChatPolling(id, null)
                    currentClientIndex = info.clientIndex
                    PlayerHolder.currentVideoId = info.id
                    PlayerHolder.currentTitle = info.title
                    PlayerHolder.currentChannel = info.channelName
                    b.tvVideoTitle.text = info.title
                    b.tvChannelName.text = info.channelName
                    val stats = buildList {
                        if (info.isLive) add(getString(R.string.live_now_dot))
                        if (info.viewCountText.isNotBlank()) add(info.viewCountText)
                        if (info.publishDate.isNotBlank()) add(info.publishDate)
                    }
                    b.tvVideoStats.text = stats.joinToString(" • ")
                    b.tvDescription.text = info.description.ifBlank { getString(R.string.no_description) }

                    val store = MotoTubeApp.instance.store
                    store.addToHistory(
                        VideoItem(
                            id = info.id,
                            title = info.title,
                            channelName = info.channelName,
                            channelId = info.channelId,
                            thumbnailUrl = info.thumbnailUrl,
                            durationText = if (info.isLive) getString(R.string.live_badge) else "",
                            viewsText = info.viewCountText,
                            isLive = info.isLive
                        )
                    )
                    updateSaveButton(store.isSaved(info.id))
                    updateSubButton(store.isSubscribed(info.channelId))

                    // Pick HLS for live, or 720p default for fastest smooth playback on Android 6.0
                    val chosen = info.streams.firstOrNull { it.isHls }
                        ?: info.streams.firstOrNull { it.height <= 720 }
                        ?: info.streams.firstOrNull()

                    if (chosen != null) {
                        playStream(chosen, seekMs)
                    } else {
                        showWebFallback(id)
                    }
                }
                .onFailure { err ->
                    android.util.Log.e("MotoTube", "Playback failure: ${err.javaClass.simpleName}")
                    b.pbPlayer.visibility = View.GONE
                    showWebFallback(id)
                }
        }

        if (startClientIdx == 0) {
            // Load related videos & live chat continuation in parallel
            relatedRequest.submit(lifecycleScope, { MotoTubeApp.instance.api.fetchNextData(id) }) { result ->
                result
                    .onSuccess { next ->
                        if (id != videoId) return@onSuccess
                        android.util.Log.d("MotoTube", "Related videos loaded: ${next.relatedVideos.size}")
                        relatedAdapter.submitList(next.relatedVideos)
                        if (!next.liveChatContinuation.isNullOrBlank() && chatJob?.isActive != true) {
                            b.btnToggleChat.visibility = View.VISIBLE
                            startLiveChatPolling(id, next.liveChatContinuation)
                        }
                    }
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun playStream(option: StreamOption, seekMs: Long) {
        val exo = player ?: return
        currentStream = option
        b.btnQuality.text = option.qualityLabel
        b.pbPlayer.visibility = View.VISIBLE

        val ua = playbackInfo?.userAgent?.takeIf { it.isNotBlank() }
            ?: "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
        val dataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(ua)
            .setAllowCrossProtocolRedirects(true)

        val mediaSource = when {
            option.isHls -> HlsMediaSource.Factory(dataSourceFactory)
                .createMediaSource(MediaItem.fromUri(option.videoUrl))
            option.audioUrl != null -> {
                val videoSource = ProgressiveMediaSource.Factory(dataSourceFactory)
                    .createMediaSource(MediaItem.fromUri(option.videoUrl))
                val audioSource = ProgressiveMediaSource.Factory(dataSourceFactory)
                    .createMediaSource(MediaItem.fromUri(option.audioUrl))
                MergingMediaSource(videoSource, audioSource)
            }
            else -> ProgressiveMediaSource.Factory(dataSourceFactory)
                .createMediaSource(MediaItem.fromUri(option.videoUrl))
        }

        exo.setMediaSource(mediaSource)
        exo.prepare()
        if (seekMs > 0) exo.seekTo(seekMs)
        exo.playbackParameters = PlaybackParameters(currentSpeed)
        exo.playWhenReady = true
    }

    private fun startLiveChatPolling(id: String, initial: String?) {
        chatJob?.cancel()
        chatJob = lifecycleScope.launch {
            com.mototube.app.data.ChatFeed(MotoTubeApp.instance.api, id).collect(initial, { status ->
                if (id == videoId) {
                    b.btnToggleChat.visibility = View.VISIBLE
                    b.btnToggleChat.text = if (showingChat) "Похожие" else status.label
                }
            }) { messages, _ ->
                if (id == videoId && chatAdapter.addMessages(messages)) {
                    b.rvLiveChat.scrollToPosition(chatAdapter.itemCount - 1)
                }
            }
        }
    }

    private fun showQualityDialog() {
        val streams = playbackInfo?.streams ?: return
        if (streams.isEmpty()) return
        val labels = streams.map { it.qualityLabel }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Качество видео")
            .setItems(labels) { _, which ->
                val pos = player?.currentPosition ?: 0L
                playStream(streams[which], pos)
            }
            .show()
    }

    private fun showSpeedDialog() {
        val speeds = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        val labels = speeds.map { "${it}x" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Скорость воспроизведения")
            .setItems(labels) { _, which ->
                currentSpeed = speeds[which]
                b.btnSpeed.text = "${currentSpeed}x"
                player?.playbackParameters = PlaybackParameters(currentSpeed)
            }
            .show()
    }

    private fun toggleFullscreen() {
        isFullscreen = !isFullscreen
        requestedOrientation = if (isFullscreen) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        applyFullscreenLayout(isFullscreen)
    }

    private fun applyFullscreenLayout(full: Boolean) {
        b.detailsContainer.visibility = if (full) View.GONE else View.VISIBLE
        val lp = b.videoContainer.layoutParams
        lp.height = if (full) {
            ViewGroup.LayoutParams.MATCH_PARENT
        } else {
            (220 * resources.displayMetrics.density).toInt()
        }
        b.videoContainer.layoutParams = lp

        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (full) {
            View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        } else {
            View.SYSTEM_UI_FLAG_VISIBLE
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val land = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        isFullscreen = land
        applyFullscreenLayout(land)
    }

    private fun updateSaveButton(saved: Boolean) {
        b.btnSave.text = getString(if (saved) R.string.saved else R.string.save)
    }

    private fun updateSubButton(sub: Boolean) {
        b.btnSubscribe.text = getString(if (sub) R.string.subscribed else R.string.subscribe)
        b.btnSubscribe.setBackgroundResource(
            if (sub) R.drawable.bg_pill_button else R.drawable.bg_go_live_btn
        )
    }

    private fun updateBgModeButton() {
        b.btnBgMode.text = getString(if (PlayerHolder.backgroundEnabled) R.string.bg_mode_on else R.string.bg_mode_off)
        b.btnBgMode.setTextColor(
            if (PlayerHolder.backgroundEnabled)
                android.graphics.Color.parseColor("#00E676")
            else
                android.graphics.Color.parseColor("#AAAAAA")
        )
    }

    override fun onStop() {
        super.onStop()
        val exo = player
        if (PlayerHolder.backgroundEnabled && exo != null && exo.isPlaying) {
            BackgroundPlaybackService.start(this)
        } else {
            exo?.pause()
        }
    }

    override fun onDestroy() {
        chatJob?.cancel()
        player?.removeListener(exoListener)
        b.playerView.player = null
        b.wvFallbackPlayer.destroy()
        if (!PlayerHolder.backgroundEnabled) {
            BackgroundPlaybackService.stop(this)
            PlayerHolder.release()
        }
        player = null
        super.onDestroy()
    }
}
