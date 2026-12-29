package com.mototube.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioManager
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.webkit.WebViewClient
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.View
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.mototube.app.MotoTubeApp
import com.mototube.app.R
import com.mototube.app.data.LiveChatMessage
import com.mototube.app.data.ChatFeed
import com.mototube.app.data.ChatState
import com.mototube.app.data.LocalStore
import com.mototube.app.data.StreamProfile
import com.mototube.app.stream.*
import com.mototube.app.data.YouTubeApi
import com.mototube.app.databinding.ActivityStreamStudioBinding
import com.mototube.app.databinding.DialogStreamSettingsBinding
import com.mototube.app.stream.InteractiveEffectType
import com.mototube.app.stream.ScreenStreamService
import com.mototube.app.stream.StreamOverlayTheme
import com.mototube.app.stream.StreamThemeRenderer
import com.pedro.encoder.TimestampMode
import com.pedro.encoder.input.audio.CustomAudioEffect
import com.pedro.encoder.input.gl.render.filters.BeautyFilterRender
import com.mototube.app.data.StudioRules
import com.pedro.encoder.input.gl.render.filters.ContrastFilterRender
import com.pedro.encoder.input.gl.render.filters.GreyScaleFilterRender
import com.pedro.encoder.input.gl.render.filters.NoFilterRender
import com.pedro.encoder.input.gl.render.filters.SepiaFilterRender
import com.pedro.encoder.input.gl.render.filters.SharpnessFilterRender
import com.pedro.encoder.input.gl.render.filters.TemperatureFilterRender
import com.pedro.encoder.input.gl.render.filters.`object`.TextObjectFilterRender
import com.pedro.encoder.input.video.CameraHelper
import com.pedro.encoder.utils.gl.TranslateTo
import com.pedro.library.rtmp.RtmpCamera2

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class StreamStudioActivity : AppCompatActivity(), SurfaceHolder.Callback {

    private lateinit var b: ActivityStreamStudioBinding
    private lateinit var profile: StreamProfile
    private val avMonitor=AvMonitor()
    @Volatile
    private var rtmpCamera: RtmpCamera2? = null
    // Accessed only on cameraExecutor. The UI sees the camera only after preview starts.
    private var workerCamera: RtmpCamera2? = null
    private var preferredFacing = CameraHelper.Facing.BACK
    private var destroyedStudio = false

    private lateinit var chatAdapter: LiveChatAdapter

    private var isMicMuted = false
    private var isBrbMode = false
    private var isTorchOn = false
    private var isTestStreaming = false
    private var lastTestFile: File? = null
    private var currentFilterIdx = 0
    private var currentBitrateKbps = 0L
    private var streamStartElapsedMs = 0L
    private var timerJob: Job? = null
    private var chatJob: Job? = null
    private var likePollJob: Job? = null
    private var alertHideJob: Job? = null
    private var themeAnimJob: Job? = null
    private var motionDetectJob: Job? = null
    private var lastKnownLikes: Long = -1L
    private var activeChatId = ""
    private val celebrations = LikeQueue()
    private val playedMilestones by lazy { getSharedPreferences("snowman_v1", MODE_PRIVATE) }
    private var lastRecording: File? = null
    private var recordingCheck: Job? = null
    private var spaceWarned = false
    private var checkingTest = false
    private fun screenBusy() = ScreenStreamService.isStreamingScreen
    private fun cameraBusy() = watch!=null || isTestStreaming || rtmpCamera?.isStreaming == true || rtmpCamera?.isRecording == true
    private fun busyNotice() = Toast.makeText(
        this,
        localized(
            "Сначала завершите текущую запись, паузу или трансляцию",
            "Спочатку завершіть поточний запис, паузу або трансляцію",
            "Finish the current recording, pause, or broadcast first"
        ),
        Toast.LENGTH_SHORT
    ).show()

    private var themeFilter: OverlayFilter? = null
    private var themeRenderer: StreamThemeRenderer? = null
    private var currentTheme: StreamOverlayTheme = StreamOverlayTheme.NONE
    private var previousHeat = Heat.NORMAL
    private val sessions = SessionGate<StreamWatch>()
    private val watch get() = sessions.current
    private var radioTest:Job?=null
    private var showingScreen=false
    private var warning:android.widget.TextView?=null
    private fun isYouTube(url: String): Boolean {
        val host = android.net.Uri.parse(url).host?.lowercase() ?: return false
        return host == "youtube.com" || host.endsWith(".youtube.com")
    }
    private fun monitorId(url: String) =
        if (isYouTube(url)) YouTubeApi.extractVideoId(profile.monitorVideoId) else null
    private fun renderStream(label:String,time:Long,rate:Long,verified:Boolean) {
        currentBitrateKbps=rate
        b.tvLiveStatus.text=label
        b.tvLiveStatus.setTextColor(ContextCompat.getColor(this,if(verified) R.color.accent_red else R.color.warn_amber))
        b.tvTimer.text=String.format(Locale.US,"%02d:%02d:%02d",time/3600000,time/60000%60,time/1000%60)
    }
    private fun warnStream(message:String) {
        if(isDestroyed || isFinishing) return
        pulse(this)
        val text=localized("Внимание! ","Увага! ","Attention! ")+message
        ttsController.speakWarning(text)
        warning?.performClick()
        val view=android.widget.TextView(this)
        warning=view
        view.text="⚠ "+text
        view.textSize=26f
        view.setPadding(32,32,32,32)
        view.gravity=android.view.Gravity.CENTER
        view.setTextColor(android.graphics.Color.WHITE)
        view.setBackgroundColor(0xDD990000.toInt())
        addContentView(view,android.view.ViewGroup.LayoutParams(-1,-1))
        view.setOnClickListener {
            (view.parent as? android.view.ViewGroup)?.removeView(view)
            if(warning===view) warning=null
        }
        view.postDelayed({view.performClick()},6000)
    }
    private val ttsController by lazy {
        ChatTtsController(
            this,
            lifecycleScope,
            isChatTtsEnabled = { profile.chatTtsEnabled },
            isFunnyNicknamesEnabled = { profile.ttsFunnyNicknames }
        )
    }
    private val eventIds = RecentIds(2048)
    private val viewerScores = HashMap<String, Int>()
    private var currentMvpAuthor = ""
    private var lastChatFxMs = 0L
    private var chatState: ChatState? = null
    private var testChatLangIdx = 0

    private val filterNames = arrayOf(
        "Без фильтра", "Бьюти (сглаживание)", "Чёткость", "Чёрно-белый",
        "Сепия", "Контраст", "Тёплый свет"
    )

    private val exportLog = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) lifecycleScope.launch {
            val ok = kotlinx.coroutines.withContext(Dispatchers.IO) {
                runCatching {
                    val text = Diagnostics.export(StreamLog.recent())
                    requireNotNull(contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(text) }
                }.isSuccess
            }
            android.widget.Toast.makeText(this@StreamStudioActivity,
                if (ok) "Журнал сохранён" else "Ошибка записи журнала", 0).show()
        }
    }

    private fun showDiagnostics() {
        val view = android.widget.TextView(this).apply { setPadding(30,16,30,16); setTextIsSelectable(true) }
        val dialog = android.app.AlertDialog.Builder(this).setTitle("Диагностика")
            .setView(android.widget.ScrollView(this).apply { addView(view) })
            .setNeutralButton("Обезличенный экспорт") { _,_ -> exportLog.launch("MotoTube-diagnostics.txt") }
            .setPositiveButton("OK",null).show()
        val update = lifecycleScope.launch {
            while (isActive && dialog.isShowing) {
                val details = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    Diagnostics.device(applicationContext) + "\n\n" + StreamLog.recent()
                }
                view.text = Diagnostics.live.ifBlank { "Нет активной трансляции" } +
                    "\nH.264 · "+profile.height+"p · цель "+profile.fps+" FPS · AAC 48 кГц\n" +
                    "Микрофон "+(if (isMicMuted || isBrbMode) "выкл" else "разрешён")+" · "+(chatState?.label ?: "Чат —")+"\n$details"
                delay(2000)
            }
        }
        dialog.setOnDismissListener { update.cancel() }
    }

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        val camOk = granted[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val micOk = granted[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (camOk && micOk) {
            openCameraAsync()
        } else {
            Toast.makeText(this, "Нужны разрешения на камеру и микрофон для стрима", Toast.LENGTH_LONG).show()
        }
    }

    private val studioAutoFetchLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            val key = result.data?.getStringExtra("streamKey")?.trim() ?: ""
            val vid = result.data?.getStringExtra("videoId")?.trim() ?: ""
            if (key.isNotBlank() || vid.isNotBlank()) {
                profile = profile.copy(
                    streamKey = key.ifBlank { profile.streamKey },
                    chatVideoId = vid.ifBlank { profile.chatVideoId }
                )
                MotoTubeApp.instance.store.saveStreamProfile(profile)
                if (vid.isNotBlank()) {
                    b.chatOverlayPanel.visibility = View.VISIBLE
                    connectLiveChat(vid)
                }
                val parts = buildList {
                    if (key.isNotBlank()) add("Ключ стрима ✓")
                    if (vid.isNotBlank()) add("Чат эфира ✓")
                }.joinToString(" • ")
                Toast.makeText(this, "Подтянуто автоматически: $parts", Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(this, "Ключ не найден — нажмите «Копировать» в Studio и «Готово»", Toast.LENGTH_LONG).show()
            }
        }
    }

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            val fullUrl = buildFullRtmpUrl()
            if (fullUrl == null) {
                Toast.makeText(this, "Сначала укажите ключ трансляции в настройках", Toast.LENGTH_LONG).show()
                showSettingsDialog()
                return@registerForActivityResult
            }
            if (cameraBusy() || screenBusy() || isBrbMode) { busyNotice(); return@registerForActivityResult }
            val svcIntent = Intent(this, ScreenStreamService::class.java).apply {
                action = ScreenStreamService.ACTION_START
                putExtra(ScreenStreamService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenStreamService.EXTRA_DATA, result.data)
                putExtra(ScreenStreamService.EXTRA_URL, fullUrl)
            putExtra(ScreenStreamService.EXTRA_MUTED, isMicMuted)
                putExtra("monitorId",monitorId(fullUrl))
                putExtra(ScreenStreamService.EXTRA_WIDTH, profile.width)
                putExtra(ScreenStreamService.EXTRA_HEIGHT, profile.height)
                putExtra(ScreenStreamService.EXTRA_FPS, profile.fps)
                putExtra("adaptive",profile.adaptiveBitrate)
                putExtra("bufferAudio", profile.bufferAudioMode)
                putExtra("recoverySeconds", profile.recoverySeconds)
                putExtra("youtube", isYouTube(fullUrl))
                putExtra(ScreenStreamService.EXTRA_V_BITRATE, profile.videoBitrateKbps * 1024)
                putExtra(ScreenStreamService.EXTRA_A_BITRATE, profile.audioBitrateKbps * 1024)
            }
            ScreenStreamService.isStreamingScreen = true
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(svcIntent)
                else startService(svcIntent)
                Toast.makeText(this, "Подключение трансляции экрана…", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                ScreenStreamService.isStreamingScreen = false
                Toast.makeText(this, "Не удалось запустить службу экрана", Toast.LENGTH_LONG).show()
            }
            updateScreenModeButton()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isMicMuted = if (screenBusy()) ScreenStreamService.micMuted
            else savedInstanceState?.getBoolean("micMuted") ?: false
        b = ActivityStreamStudioBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.tvTelemetry.setOnLongClickListener {
            if(radioTest?.isActive==true) radioTest?.cancel()
            else if(!cameraBusy() && !screenBusy()) radioTest=lifecycleScope.launch {
                val radio=Radio()
                try {
                    StreamLog.note("TEST WiFi START")
                    radio.start(this, diagnostic = true)
                    repeat(60) {
                        if(cameraBusy() || screenBusy()) return@launch
                        b.tvTelemetry.text="TEST "+radio.label
                        delay(1000)
                    }
                } finally {
                    radio.close()
                    StreamLog.note("TEST WiFi STOP")
                    coroutineContext[Job]?.cancel()
                }
            }
            true
        }
        b.tvLiveStatus.setOnClickListener { showDiagnostics() }
        b.tvLiveStatus.setOnLongClickListener {
            if(!cameraBusy() && !screenBusy()) {
                val probe=StreamHealth(0)
                probe.accept(0,0)
                probe.bytes(1000,200000)
                probe.tick(1000,24)
                probe.tick(12000,24)
                if(probe.timeout(12000)) {
                    StreamLog.note("TEST TIMEOUT")
                    warnStream("TEST • "+localized("Трансляция прервана","Трансляцію перервано","Stream interrupted"))
                }
            }
            true
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        profile = MotoTubeApp.instance.store.getStreamProfile()
        currentTheme = StreamOverlayTheme.fromId(profile.overlayThemeId)
        applyOrientation()

        setupChatOverlay()
        setupDonationWidget()
        initTts()
        setupControls()
        b.surfaceView.holder.addCallback(this)

        b.surfaceView.setOnTouchListener { v, event ->
            val cam = rtmpCamera ?: return@setOnTouchListener false
            if (event.pointerCount > 1) {
                cam.setZoom(event)
            } else if (event.action == MotionEvent.ACTION_MOVE && currentTheme == StreamOverlayTheme.NEW_YEAR_INTERACTIVE_DRIFT) {
                themeRenderer?.onHandWave(1f)
            } else if (event.action == MotionEvent.ACTION_UP) {
                runCatching { cam.tapToFocus(event) }
            }
            true
        }

        requestRequiredPermissions()
        startTelemetryLoop()
    }

    private fun applyOrientation() {
        requestedOrientation = if (profile.landscape) {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    private fun requestRequiredPermissions() {
        val perms = mutableListOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO
        )
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            perms.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            if (b.surfaceView.holder.surface?.isValid == true) {
                openCameraAsync()
            }
        } else {
            permLauncher.launch(missing.toTypedArray())
        }
    }

    private fun openCameraAsync() {
        if (rtmpCamera != null || sessions.id != 0L || destroyedStudio || isFinishing ||
            b.surfaceView.holder.surface?.isValid != true) return
        val token = sessions.reserve()
        val checker = SessionChecker(sessions, token)
        val facing = preferredFacing
        val width = profile.width
        val height = profile.height
        cameraExecutor.execute {
            try {
                val cam = RtmpCamera2(b.surfaceView, checker)
                workerCamera = cam
                cam.setRecordController(avMonitor)
                cam.streamClient.setReTries(5)
                try {
                    cam.startPreview(facing, width, height)
                } catch (_: Exception) {
                    try { cam.startPreview(facing) }
                    catch (_: Exception) {
                        cam.startPreview(if (facing == CameraHelper.Facing.BACK)
                            CameraHelper.Facing.FRONT else CameraHelper.Facing.BACK)
                    }
                }
                runOnUiThread {
                    if (sessions.id != token || destroyedStudio || isFinishing) return@runOnUiThread
                    rtmpCamera = cam
                    if (isBrbMode) {
                        cam.glInterface.muteVideo()
                        cam.disableAudio()
                    } else {
                        cam.glInterface.unMuteVideo()
                        applyFilter(currentFilterIdx)
                    }
                    updateScreenModeButton()
                }
            } catch (_: Exception) {
                runOnUiThread {
                    if (sessions.id == token) {
                        retireCamera("OPEN_FAILED")
                        Toast.makeText(this, "Камера недоступна", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun retireCamera(reason: String) {
        // Invalidate callbacks before stopStream can emit a disconnect.
        sessions.invalidate()?.close(reason)
        rtmpCamera = null
        isTorchOn = false
        releaseOverlay()
        val unfinished = if (isTestStreaming) lastTestFile else lastRecording
        lastTestFile = null
        lastRecording = null
        recordingCheck?.cancel()
        cameraExecutor.execute {
            val cam = workerCamera ?: return@execute
            workerCamera = null
            val wasStreaming = cam.isStreaming
            if (wasStreaming) runCatching { MemoryCheck.sample("STOP_BEGIN") }
            shutdownCamera(
                {
                    if (cam.isRecording) {
                        val stopped = runCatching { cam.stopRecord() }.isSuccess
                        if (unfinished != null) Recording.verify(unfinished, stopped)
                        check(stopped)
                    }
                },
                {
                    if (cam.isStreaming) {
                        if (!cam.isRecording) runCatching { cam.streamClient.clearCache() }
                        cam.stopStream()
                    }
                },
                { if (cam.isOnPreview) cam.stopPreview() },
                { StreamLog.note("CAMERA STOP_FAILED $it") }
            )
            if (wasStreaming) runCatching { MemoryCheck.sample("STOP_DONE") }
        }
    }

    private fun renewCamera() {
        retireCamera("STOP")
        openCameraAsync()
    }

    private fun initTts() {
        ttsController.init()
    }

    override fun onPause() {
        radioTest?.cancel()
        stopDemo()
        super.onPause()
    }

    private fun stopDemo() {
        ttsController.stopDemo()
    }

    private fun previewSpeech() {
        android.util.Log.i("MotoCheck","test ready=${ttsController.isReady} chat=${chatJob?.isActive} recording=${rtmpCamera?.isRecording} speaking=${ttsController.isSpeaking}")
        if(!ttsController.isReady) {
            val note=localized(
                "Голос недоступен. Проверьте языковые пакеты Google TTS.",
                "Голос недоступний. Перевірте мовні пакети Google TTS.",
                "Voice unavailable. Check the Google TTS voice packs."
            )
            AlertDialog.Builder(this).setMessage(note).setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton("Google TTS") { _,_ ->
                    runCatching { startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).setPackage("com.google.android.tts")) }
                        .onFailure { Toast.makeText(this,note,Toast.LENGTH_LONG).show() }
                }.show()
            initTts()
            return
        }
        if (ttsController.isDemoActive()) {
            ttsController.stopDemo()
            return
        }
        if (ttsController.isSpeaking || rtmpCamera?.isRecording==true || rtmpCamera?.isStreaming==true || isTestStreaming || ScreenStreamService.isStreamingScreen) {
            Toast.makeText(this, "TTS: " + localized(
                "Проверьте голоса и закройте активный чат или трансляцию",
                "Перевірте голоси та закрийте активний чат або трансляцію",
                "Check voices and close any active chat or stream"
            ), Toast.LENGTH_LONG).show()
            return
        }
        ttsController.startDemo { rtmpCamera?.isStreaming == true || rtmpCamera?.isRecording == true }
    }

    private fun enqueueChatForTts(msg: LiveChatMessage) = ttsController.enqueue(msg)

    private fun attachSpeechDetector(cam: RtmpCamera2) = ttsController.attachSpeechDetector(cam)

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupDonationWidget() {
        val url = profile.donationWidgetUrl.trim()
        if (url.isBlank()) {
            b.wvDonationWidget.visibility = View.GONE
            return
        }
        b.wvDonationWidget.apply {
            setBackgroundColor(Color.TRANSPARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            webViewClient = WebViewClient()
            setOnTouchListener { _, _ -> false }
            visibility = View.VISIBLE
            loadUrl(url)
        }
    }

    private fun triggerDonationAlert(author: String, amount: String, message: String) {
        if (isBrbMode) return
        alertHideJob?.cancel()
        b.tvAlertTitle.text = "💰 $author • $amount"
        b.tvAlertMessage.text = message.ifBlank { "Спасибо за поддержку стрима!" }
        b.donationAlertBanner.visibility = View.VISIBLE
        b.donationAlertBanner.alpha = 0f
        b.donationAlertBanner.animate().alpha(1f).setDuration(300).start()

        // Play notification chime
        runCatching {
            val tg = ToneGenerator(AudioManager.STREAM_MUSIC, 85)
            tg.startTone(ToneGenerator.TONE_PROP_BEEP2, 350)
        }

        // Burn donation text into live RTMP stream via OpenGL
        rtmpCamera?.let { cam ->
            if (cam.isOnPreview) {
                runCatching {
                    val alertGl = TextObjectFilterRender()
                    cam.glInterface.addFilter(alertGl)
                    alertGl.setText("$author ($amount): ${message.take(48)}", 22f, Color.YELLOW)
                    alertGl.setDefaultScale(cam.streamWidth, cam.streamHeight)
                    alertGl.setPosition(TranslateTo.TOP)
                }
            }
        }

        // Speak donation message via TTS in detected language (RU / UK / EN)
        if (profile.ttsAlertsEnabled && ttsController.isReady) {
            val cleanAuthor = author.trim().trimStart('@').trim()
            val lang = ttsController.detectSpeechLocale(message.ifBlank { cleanAuthor }).language
            val sentWord = when (lang) {
                "uk" -> "надіслав"
                "en" -> "sent"
                else -> "отправил"
            }
            val spoken = "$cleanAuthor $sentWord $amount. $message"
            ttsController.speakWithDetectedLanguage(spoken, message.ifBlank { cleanAuthor }, "donate_${System.currentTimeMillis()}")
        }

        alertHideJob = lifecycleScope.launch {
            delay(8000L)
            b.donationAlertBanner.animate().alpha(0f).setDuration(350).withEndAction {
                b.donationAlertBanner.visibility = View.GONE
            }.start()
            // Restore normal filter + watermark without temporary donation text
            applyFilter(currentFilterIdx)
        }
    }

    private fun setupChatOverlay() {
        chatAdapter = LiveChatAdapter { msg -> pinChatMessageOnStream(msg) }
        b.rvStreamChat.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        b.rvStreamChat.adapter = chatAdapter
        b.rvStreamChat.itemAnimator = null
        b.tvChatHeader.setOnClickListener {
            profile = profile.copy(chatTtsEnabled = !profile.chatTtsEnabled)
            MotoTubeApp.instance.store.saveStreamProfile(profile)
            if (!profile.chatTtsEnabled) {
                resetSpeech()
            }
            updateChatHeaderLabel()
            Toast.makeText(
                this,
                if (profile.chatTtsEnabled) "🔊 Озвучка чата ВКЛ (ждёт тишины или 5с)" else "🔇 Озвучка чата ВЫКЛ",
                Toast.LENGTH_SHORT
            ).show()
        }
        updateChatHeaderLabel()
        if (profile.chatVideoId.isNotBlank()) {
            connectLiveChat(profile.chatVideoId)
        }
    }

    private fun updateChatHeaderLabel() {
        val ttsTag = if (profile.chatTtsEnabled) "🔊 TTS" else "🔇 TTS"
        b.tvChatHeader.text = "● ${chatState?.label ?: "Чат YouTube Live"}  •  $ttsTag"
    }

    private fun setupControls() {
        b.btnStreamClose.setOnClickListener {
            if (watch!=null || rtmpCamera?.isStreaming == true) {
                AlertDialog.Builder(this)
                    .setTitle("Завершить эфир?")
                    .setMessage("Трансляция сейчас активна. Остановить стрим и выйти?")
                    .setPositiveButton("Завершить") { _, _ ->
                        stopBroadcast(reopen = false)
                        finish()
                    }
                    .setNegativeButton("Остаться", null)
                    .show()
            } else {
                finish()
            }
        }

        b.btnGoLive.setOnClickListener { stopDemo();
            val cam = rtmpCamera
            if (cam == null) {
                requestRequiredPermissions()
                return@setOnClickListener
            }
            if (isTestStreaming) {
                Toast.makeText(this, "Сначала остановите тестовый стрим", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (watch!=null || cam.isStreaming) {
                stopBroadcast()
            } else {
                if (screenBusy() || isBrbMode || cam.isRecording) { busyNotice(); return@setOnClickListener }
                if (sessions.id == 0L) {
                    renewCamera()
                    return@setOnClickListener
                }
                try { startBroadcast() } catch (_: Exception) {
                    renewCamera()
                    renderStream("OFFLINE", 0L, 0L, false)
                    b.btnGoLive.text = "● В ЭФИР"
                    warnStream("Не удалось подготовить эфир")
                }
            }
        }

        b.btnTestStream.setOnLongClickListener { previewSpeech(); true }
        b.btnTestStream.contentDescription = when(Locale.getDefault().language) {
            "ru" -> "Тест записи. Удерживайте для проверки озвучки"
            "uk" -> "Тест запису. Утримуйте для перевірки озвучення"
            else -> "Test recording. Hold for speech preview"
        }
        b.btnTestStream.setOnClickListener { stopDemo();
            if (isTestStreaming) {
                stopTestStream()
            } else {
                startTestStream()
            }
        }

        b.btnSwitchCam.setOnClickListener {
            val cam = rtmpCamera ?: return@setOnClickListener
            runCatching {
                cam.switchCamera()
                preferredFacing = cam.cameraFacing
                isTorchOn = false
            }.onFailure {
                Toast.makeText(this, "Не удалось переключить камеру", Toast.LENGTH_SHORT).show()
            }
        }

        b.btnFlash.setOnClickListener {
            val cam = rtmpCamera ?: return@setOnClickListener
            runCatching {
                if (isTorchOn) {
                    cam.disableLantern()
                    isTorchOn = false
                } else {
                    cam.enableLantern()
                    isTorchOn = true
                }
            }.onFailure {
                Toast.makeText(this, "Фонарик недоступен для этой камеры", Toast.LENGTH_SHORT).show()
            }
        }

        b.btnMuteMic.setOnClickListener {
            if (screenBusy()) {
                val token = ScreenStreamService.sessionId
                if (token == 0L) return@setOnClickListener
                val command = Intent(this, ScreenStreamService::class.java).apply {
                    action = ScreenStreamService.ACTION_MIC
                    putExtra(ScreenStreamService.EXTRA_MUTED, !ScreenStreamService.micMuted)
                    putExtra(ScreenStreamService.EXTRA_SESSION, token)
                }
                runCatching { startService(command) }.onFailure {
                    warnStream("Не удалось переключить микрофон")
                }
                return@setOnClickListener
            }
            val cam = rtmpCamera ?: return@setOnClickListener
            if (isBrbMode) return@setOnClickListener
            isMicMuted = !isMicMuted
            if (isMicMuted) {
                cam.disableAudio()
                b.btnMuteMic.setImageResource(R.drawable.ic_mic_off)
            } else {
                cam.enableAudio()
                b.btnMuteMic.setImageResource(R.drawable.ic_mic)
            }
        }

        b.btnTheme.setOnClickListener { showThemeDialog() }
        b.btnFilter.setOnClickListener { showFilterDialog() }
        b.btnOverlayText.setOnClickListener { showWatermarkDialog() }

        b.btnBrb.setOnClickListener {
            val cam = rtmpCamera ?: return@setOnClickListener
            if (screenBusy()) { busyNotice(); return@setOnClickListener }
            isBrbMode = !isBrbMode
            if (isBrbMode) {
                cam.glInterface.muteVideo()
                cam.disableAudio()
                stopDemo()
                releaseOverlay()
                cam.glInterface.clearFilters()
                alertHideJob?.cancel()
                b.donationAlertBanner.visibility = View.GONE
            } else {
                applyFilter(currentFilterIdx)
                cam.glInterface.unMuteVideo()
                if (!isMicMuted) cam.enableAudio()
                playNextCelebration()
            }
            b.brbOverlay.visibility = if (isBrbMode) View.VISIBLE else View.GONE
            updateScreenModeButton()
        }

        b.btnRecord.setOnClickListener { stopDemo(); toggleLocalRecording() }

        b.btnScreenMode.setOnClickListener { stopDemo();
            if (ScreenStreamService.isStreamingScreen) {
                if (ScreenStreamService.sessionId == 0L) return@setOnClickListener
                startService(Intent(this, ScreenStreamService::class.java).apply {
                    action = ScreenStreamService.ACTION_STOP
                    putExtra(ScreenStreamService.EXTRA_SESSION, ScreenStreamService.sessionId)
                })
                Toast.makeText(this, "Стрим экрана остановлен", Toast.LENGTH_SHORT).show()
                updateScreenModeButton()
            } else {
                if (cameraBusy() || isBrbMode) {
                    busyNotice()
                    return@setOnClickListener
                }
                if (buildFullRtmpUrl()==null) { showSettingsDialog(); return@setOnClickListener }
                val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                screenCaptureLauncher.launch(mpm.createScreenCaptureIntent())
            }
        }

        b.btnStreamChat.setOnClickListener {
            if (b.chatOverlayPanel.visibility == View.VISIBLE) {
                b.chatOverlayPanel.visibility = View.GONE
            } else {
                if (profile.chatVideoId.isBlank()) {
                    showChatConnectDialog()
                } else {
                    b.chatOverlayPanel.visibility = View.VISIBLE
                }
            }
        }

        b.btnStreamSettings.setOnClickListener { showSettingsDialog() }
    }

    private fun buildFullRtmpUrl(): String? {
        val base = profile.rtmpUrl.trim().trimEnd('/')
        val key = profile.streamKey.trim()
        if (base.isBlank() || key.isBlank()) return null
        return "$base/$key"
    }

    private fun startBroadcast() {
        val cam = rtmpCamera ?: return
        val fullUrl = buildFullRtmpUrl()
        if (fullUrl == null) {
            Toast.makeText(this, "Укажите RTMP URL и ключ трансляции YouTube", Toast.LENGTH_LONG).show()
            showSettingsDialog()
            return
        }

        val rotation = CameraHelper.getCameraOrientation(this)
        avMonitor.resetClock()
        val tsMode = if (profile.bufferAudioMode) TimestampMode.BUFFER else TimestampMode.CLOCK
        val sampleRate = if (profile.bufferAudioMode) 44100 else 48000
        cam.setTimestampMode(tsMode, tsMode)
        val audioOk = cam.prepareAudio(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            profile.audioBitrateKbps * 1024,
            sampleRate,
            true,
            false,
            false
        )
        val videoOk = cam.prepareVideo(
            profile.width,
            profile.height,
            profile.fps,
            profile.videoBitrateKbps * 1024,
            rotation
        )

        if (!audioOk || !videoOk) {
            Toast.makeText(
                this,
                "Кодек не поддерживает ${profile.width}x${profile.height}@${profile.fps}fps. Снизьте качество.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        if (isMicMuted) cam.disableAudio() else cam.enableAudio()
        attachSpeechDetector(cam)

        renderStream("RTMP…",0,0,false)
        b.btnGoLive.text = "СТОП"
        sessions.bind(sessions.id, StreamWatch("CAMERA",cam.streamClient,monitorId(fullUrl),profile.videoBitrateKbps,profile.adaptiveBitrate,profile.height,profile.recoverySeconds,isYouTube(fullUrl),avMonitor,{cam.setVideoBitrateOnFly(it)},::renderStream,::warnStream,{ msg ->
            stopBroadcast()
            b.tvLiveStatus.text="⚠ STOP"
            warnStream(msg)
        }))
        watch?.begin()
        runCatching {
            cam.startStream(fullUrl)
            applyFilter(currentFilterIdx)
        }.onFailure { watch?.fail("BAD_URL") }
    }

    private fun stopBroadcast(reopen: Boolean = true) {
        val cam = rtmpCamera ?: return
        if (watch == null && !cam.isStreaming) return
        sessions.invalidate()?.close()
        avMonitor.report("STOP_BEGIN")
        if (!reopen) {
            retireCamera("EXIT")
        } else if (cam.isRecording) {
            // Keep the local MP4 running. Retire this transport when recording ends.
            try { cam.stopStream() } catch (_: Exception) {
                warnStream("Ошибка остановки эфира. Проверьте запись")
                renewCamera()
            }
        } else {
            renewCamera()
        }
        streamStartElapsedMs = 0L
        currentBitrateKbps = 0L
        b.tvLiveStatus.text = "● ОФЛАЙН"
        b.tvLiveStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
        b.tvTimer.text = "00:00:00"
        b.btnGoLive.text = "● В ЭФИР"
    }

    private fun prepareRecording(dir: File): Boolean {
        val ready = runCatching {
            (dir.isDirectory || dir.mkdirs()) && Recording.space(dir) == Space.OK
        }.getOrDefault(false)
        if (!ready) Toast.makeText(this, "Для записи нужно 64 МиБ свободного места и доступная папка",
            Toast.LENGTH_LONG).show()
        spaceWarned = false
        return ready
    }

    private fun monitorRecording(file: File) {
        recordingCheck?.cancel()
        recordingCheck = lifecycleScope.launch {
            while (isActive) {
                delay(3000)
                val space = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    Recording.space(file.parentFile!!)
                }
                if (file !== lastRecording && file !== lastTestFile) break
                val cam = rtmpCamera ?: break
                if (!cam.isRecording || space == Space.STOP) {
                    if (space == Space.STOP) warnStream("Мало места. Останавливаем запись")
                    if (isTestStreaming) stopTestStream() else stopLocalRecording(cam)
                    break
                }
                if (!spaceWarned && space == Space.LOW) {
                    spaceWarned = true
                    warnStream("Для записи осталось менее 64 МиБ")
                }
            }
        }
    }

    private fun startTestStream() {
        if (checkingTest) return
        val cam = rtmpCamera
        if (cam == null) {
            requestRequiredPermissions()
            return
        }
        if (watch!=null || cam.isStreaming) {
            Toast.makeText(this, "Нельзя запустить тест во время реального эфира", Toast.LENGTH_SHORT).show()
            return
        }
        if (screenBusy() || isBrbMode || cam.isRecording) { busyNotice(); return }
        if (!prepareRecording(cacheDir)) return
        val testFile = File(cacheDir, "test_stream_168.mp4")

        val rotation = CameraHelper.getCameraOrientation(this)
        avMonitor.resetClock()
        val tsMode = if (profile.bufferAudioMode) TimestampMode.BUFFER else TimestampMode.CLOCK
        val sampleRate = if (profile.bufferAudioMode) 44100 else 48000
        cam.setTimestampMode(tsMode, tsMode)
        val audioOk = cam.prepareAudio(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            profile.audioBitrateKbps * 1024,
            sampleRate,
            true,
            false,
            false
        )
        val videoOk = cam.prepareVideo(
            profile.width,
            profile.height,
            profile.fps,
            profile.videoBitrateKbps * 1024,
            rotation
        )
        if (!audioOk || !videoOk) {
            Toast.makeText(this, "Кодек не поддерживает выбранные параметры", Toast.LENGTH_LONG).show()
            return
        }
        if (isMicMuted) cam.disableAudio() else cam.enableAudio()
        attachSpeechDetector(cam)

        runCatching {
            MemoryCheck.sample("TEST_START")
            cam.startRecord(testFile.absolutePath)
            applyFilter(currentFilterIdx)
            lastTestFile = testFile
            isTestStreaming = true
            monitorRecording(testFile)
            updateScreenModeButton()
            streamStartElapsedMs = SystemClock.elapsedRealtime()
            b.tvLiveStatus.text = "● ТЕСТ ЭФИРА"
            b.tvLiveStatus.setTextColor(ContextCompat.getColor(this, R.color.warn_amber))
            b.btnTestStream.text = "СТОП"
            b.btnTestStream.setTextColor(ContextCompat.getColor(this, R.color.accent_red))
            Toast.makeText(this, "Тестовый стрим запущен (без выхода на YouTube)", Toast.LENGTH_SHORT).show()
        }.onFailure { err ->
            Toast.makeText(this, "Ошибка запуска теста: ${err.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun stopTestStream() {
        val cam = rtmpCamera
        recordingCheck?.cancel()
        val stopped = cam != null && cam.isRecording && runCatching { cam.stopRecord() }.isSuccess
        avMonitor.report("TEST_STOP")
        MemoryCheck.sample("TEST_STOP")
        isTestStreaming = false
        updateScreenModeButton()
        streamStartElapsedMs = 0L
        b.tvLiveStatus.text = "● ОФЛАЙН"
        b.tvLiveStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
        b.tvTimer.text = "00:00:00"
        b.btnTestStream.text = "ТЕСТ"
        b.btnTestStream.setTextColor(ContextCompat.getColor(this, R.color.warn_amber))

        val file = lastTestFile ?: return
        lastTestFile = null
        checkingTest = true
        lifecycleScope.launch {
            val duration = kotlinx.coroutines.withContext(Dispatchers.IO) {
                delay(200L)
                Recording.verify(file, stopped)
            }
            checkingTest = false
            if (isFinishing || isDestroyed) return@launch
            if (duration == null) {
                Toast.makeText(this@StreamStudioActivity, "Тестовая запись не прошла проверку MP4",
                    Toast.LENGTH_LONG).show()
                return@launch
            }
            if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return@launch
            AlertDialog.Builder(this@StreamStudioActivity)
                .setTitle("Тестовый стрим завершён")
                .setMessage("Видео и звук проверены. Длительность ${duration / 1000.0} с. Открыть запись?")
                .setPositiveButton("Смотреть") { _, _ ->
                    startActivity(Intent(this@StreamStudioActivity, PlayerActivity::class.java).apply {
                        putExtra("localFilePath", file.absolutePath)
                        putExtra("title", "Тестовый стрим")
                    })
                }
                .setNegativeButton("Закрыть", null).show()
        }
    }

    private fun stopLocalRecording(cam: RtmpCamera2) {
        recordingCheck?.cancel()
        val saved = lastRecording
        lastRecording = null
        val stopped = cam.isRecording && runCatching { cam.stopRecord() }.isSuccess
        if (sessions.id == 0L) renewCamera()
        updateScreenModeButton()
        b.btnRecord.alpha = 1f
        lifecycleScope.launch {
            val duration = kotlinx.coroutines.withContext(Dispatchers.IO) {
                saved?.let { Recording.verify(it, stopped) }
            }
            val status = if (duration != null) "Запись сохранена (${duration / 1000.0} с): ${saved?.absolutePath}"
                else "Не удалось подтвердить сохранение MP4"
            Toast.makeText(this@StreamStudioActivity, status, Toast.LENGTH_LONG).show()
        }
    }

    private fun toggleLocalRecording() {
        val cam = rtmpCamera ?: return
        if (isTestStreaming || screenBusy() || (isBrbMode && !cam.isRecording)) { busyNotice(); return }
        if (cam.isRecording) {
            stopLocalRecording(cam)
            return
        }

        val dir = File(
            getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: filesDir,
            "MotoTube"
        )
        if (!prepareRecording(dir)) return
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(dir, "stream_${stamp}_${java.util.UUID.randomUUID()}.mp4")

        runCatching {
            if (!cam.isStreaming) {
                val rotation = CameraHelper.getCameraOrientation(this)
                avMonitor.resetClock()
                val tsMode = if (profile.bufferAudioMode) TimestampMode.BUFFER else TimestampMode.CLOCK
                val sampleRate = if (profile.bufferAudioMode) 44100 else 48000
                cam.setTimestampMode(tsMode, tsMode)
                if (!cam.prepareAudio(MediaRecorder.AudioSource.VOICE_RECOGNITION, profile.audioBitrateKbps * 1024, sampleRate, true, false, false) ||
                    !cam.prepareVideo(profile.width, profile.height, profile.fps, profile.videoBitrateKbps * 1024, rotation)
                ) {
                    Toast.makeText(this, "Не удалось подготовить запись", Toast.LENGTH_SHORT).show()
                    return
                }
            }
            if (!cam.isStreaming) {
                if (isMicMuted) cam.disableAudio() else cam.enableAudio()
            }
            cam.startRecord(outFile.absolutePath)
            applyFilter(currentFilterIdx)
            lastRecording = outFile
            monitorRecording(outFile)
            updateScreenModeButton()
            b.btnRecord.alpha = 0.5f
            Toast.makeText(this, "Идёт локальная запись MP4…", Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(this, "Ошибка записи: ${it.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showFilterDialog() {
        val localizedFilters = arrayOf(
            localized("Без фильтра", "Без фільтра", "No filter"),
            localized("Бьюти (сглаживание)", "Б'юті (згладжування)", "Beauty (smooth)"),
            localized("Чёткость", "Чіткість", "Sharpen"),
            localized("Чёрно-белый", "Чорно-білий", "Black & White"),
            localized("Сепия", "Сепія", "Sepia"),
            localized("Контраст", "Контраст", "Contrast"),
            localized("Тёплый свет", "Тепле світло", "Warm light")
        )
        AlertDialog.Builder(this)
            .setTitle(localized("Видеофильтр камеры", "Відеофільтр камери", "Camera Video Filter"))
            .setSingleChoiceItems(localizedFilters, currentFilterIdx) { d, which ->
                currentFilterIdx = which
                applyFilter(which)
                d.dismiss()
            }
            .show()
    }

    private fun showThemeDialog() {
        val themes = StreamOverlayTheme.entries
        val labels = themes.map { it.localizedTitle() }.toTypedArray()
        val checkedIdx = themes.indexOf(currentTheme).coerceAtLeast(0)
        val gamesLabel = if (profile.interactiveGamesEnabled) {
            localized("🎮 Игры: ВКЛ ✓", "🎮 Ігри: УВІМК ✓", "🎮 Games: ON ✓")
        } else {
            localized("🎮 Игры: ВЫКЛ", "🎮 Ігри: ВИМК", "🎮 Games: OFF")
        }
        AlertDialog.Builder(this)
            .setTitle(localized("Темы и Игры со зрителями", "Теми та Ігри з глядачами", "Themes & Viewer Games"))
            .setSingleChoiceItems(labels, checkedIdx) { d, which ->
                val chosen = themes[which]
                currentTheme = chosen
                val enableGames = if (chosen.isWinter) true else profile.interactiveGamesEnabled
                profile = profile.copy(overlayThemeId = chosen.id, interactiveGamesEnabled = enableGames)
                MotoTubeApp.instance.store.saveStreamProfile(profile)
                applyFilter(currentFilterIdx)
                Toast.makeText(
                    this,
                    when {
                        chosen == StreamOverlayTheme.NONE -> localized("Оформление отключено", "Оформлення вимкнено", "Theme overlay disabled")
                        chosen.isWinter -> "${chosen.localizedTitle()}\n" + localized(
                            "❄️ Кнопка-подсказка снежков активна (❤️ или «снег» в чат)",
                            "❄️ Підказка сніжків активна (❤️ або «сніг» у чат)",
                            "❄️ Snowball badge active (❤️ or type snow in chat)"
                        )
                        else -> chosen.localizedTitle()
                    },
                    Toast.LENGTH_SHORT
                ).show()
                d.dismiss()
            }
            .setPositiveButton(gamesLabel) { _, _ ->
                profile = profile.copy(interactiveGamesEnabled = !profile.interactiveGamesEnabled)
                MotoTubeApp.instance.store.saveStreamProfile(profile)
                applyFilter(currentFilterIdx)
                Toast.makeText(
                    this,
                    if (profile.interactiveGamesEnabled)
                        localized(
                            "🎮 Игры ВКЛ: лайки и слова «снег/снежок/сердце/помидор/огонь» в чате!",
                            "🎮 Ігри УВІМК: лайки та слова «сніг/сніжок/серце/помідор/вогонь» у чаті!",
                            "🎮 Games ON: likes and chat triggers (snow, heart, tomato, fire)!"
                        )
                    else
                        localized("🎮 Интерактивные игры ВЫКЛ", "🎮 Інтерактивні ігри ВИМК", "🎮 Interactive games OFF"),
                    Toast.LENGTH_LONG
                ).show()
            }
            .setNeutralButton(localized("🎉 Тест лайков","🎉 Тест лайків","🎉 Test likes")) { _, _ ->
                val names=arrayOf(
                    localized("Снеговик-жонглёр","Сніговик-жонглер","Juggling snowman"),
                    localized("Танец на коньках","Танець на ковзанах","Skating snowman"),
                    localized("Пляшущая ёлка","Танцююча ялинка","Dancing tree"),
                    localized("Подарки Деда Мороза","Подарунки Діда Мороза","Father Frost’s gifts"),
                    localized("Вальс Снегурочки","Вальс Снігуроньки","Snow Maiden’s waltz"),
                    localized("Олень с санями","Олень із санями","Reindeer and sleigh"),
                    localized("Парад и салют","Парад і салют","Parade and fireworks")
                )
                val items=LikeQueue.levels.mapIndexed { i,n -> "$n ♥   "+names[i] }.toTypedArray()
                AlertDialog.Builder(this)
                    .setTitle(localized("Новогодние сцены","Новорічні сцени","Winter celebrations"))
                    .setItems(items) { _,i ->
                        if(isBrbMode) { busyNotice(); return@setItems }
                        if(!profile.interactiveGamesEnabled){
                            profile=profile.copy(interactiveGamesEnabled=true)
                            MotoTubeApp.instance.store.saveStreamProfile(profile)
                            applyFilter(currentFilterIdx)
                        }
                        triggerCelebration(LikeQueue.levels[i])
                    }.show()
            }
            .setNegativeButton(localized("✨ Тест эффектов", "✨ Тест ефектів", "✨ Test effects")) { _, _ ->
                if (!profile.interactiveGamesEnabled) {
                    profile = profile.copy(interactiveGamesEnabled = true)
                    MotoTubeApp.instance.store.saveStreamProfile(profile)
                    applyFilter(currentFilterIdx)
                }
                val fxLabels = arrayOf(
                    localized("❄️ Снежок (лайк)", "❄️ Сніжок (лайк)", "❄️ Snowball (like)"),
                    localized("🍅 Помидор", "🍅 Помідор", "🍅 Tomato"),
                    localized("🥒 Кабачок", "🥒 Кабачок", "🥒 Zucchini"),
                    localized("🍌 Банан", "🍌 Банан", "🍌 Banana"),
                    localized("🎆 Салют из чата", "🎆 Салют із чату", "🎆 Chat fireworks"),
                    localized("🧊 Заморозка экрана", "🧊 Заморозка екрану", "🧊 Freeze screen"),
                    localized("💋 Поцелуй в камеру", "💋 Поцілунок у камеру", "💋 Camera kiss"),
                    localized("👑 Снайпер эфира (MVP)", "👑 Снайпер ефіру (MVP)", "👑 Stream MVP crown"),
                    localized("💬 Закреп комментария", "💬 Закріп коментаря", "💬 Pin comment card"),
                    localized("👅 Кот лижет экран", "👅 Кіт лиже екран", "👅 Cat licks screen"),
                    localized("💨 Кот пукнул", "💨 Кіт пукнув", "💨 Cat farted")
                )
                val viewer = localized("Зритель", "Глядач", "Viewer")
                AlertDialog.Builder(this)
                    .setTitle(localized("Интерактивные эффекты", "Інтерактивні ефекти", "Interactive Effects"))
                    .setItems(fxLabels) { _, idx ->
                        when (idx) {
                            0 -> triggerInteractiveGameEffect(InteractiveEffectType.HEART_SNOWBALL, viewer)
                            1 -> triggerInteractiveGameEffect(InteractiveEffectType.TOMATO, viewer)
                            2 -> triggerInteractiveGameEffect(InteractiveEffectType.ZUCCHINI, viewer)
                            3 -> triggerInteractiveGameEffect(InteractiveEffectType.BANANA, viewer)
                            4 -> triggerInteractiveGameEffect(InteractiveEffectType.FIREWORKS, viewer)
                            5 -> triggerInteractiveGameEffect(InteractiveEffectType.FREEZE_GLASS, viewer)
                            6 -> triggerInteractiveGameEffect(InteractiveEffectType.KISS, viewer)
                            7 -> {
                                if (themeRenderer == null || themeFilter == null) applyFilter(currentFilterIdx)
                                themeRenderer?.showMvpLeader(viewer, 7)
                            }
                            8 -> pinChatMessageOnStream(
                                LiveChatMessage(
                                    "demo_pin",
                                    viewer,
                                    localized("Отличный стрим, картинка и звук супер!", "Чудовий стрім, картинка та звук супер!", "Awesome stream, crisp video and sound!")
                                )
                            )
                            9 -> {
                                if (profile.overlayThemeId != StreamOverlayTheme.NEW_YEAR_CAT.id) {
                                    profile = profile.copy(overlayThemeId = StreamOverlayTheme.NEW_YEAR_CAT.id)
                                    MotoTubeApp.instance.store.saveStreamProfile(profile)
                                    applyFilter(currentFilterIdx)
                                } else if (themeRenderer == null || themeFilter == null) {
                                    applyFilter(currentFilterIdx)
                                }
                                themeRenderer?.triggerCatScreenLick()
                            }
                            10 -> {
                                if (profile.overlayThemeId != StreamOverlayTheme.NEW_YEAR_CAT.id) {
                                    profile = profile.copy(overlayThemeId = StreamOverlayTheme.NEW_YEAR_CAT.id)
                                    MotoTubeApp.instance.store.saveStreamProfile(profile)
                                    applyFilter(currentFilterIdx)
                                } else if (themeRenderer == null || themeFilter == null) {
                                    applyFilter(currentFilterIdx)
                                }
                                themeRenderer?.triggerCatFart()
                            }
                        }
                    }.show()
            }
            .show()
    }

    private fun pinChatMessageOnStream(msg: LiveChatMessage) {
        if (isBrbMode || MemoryCheck.thermal.level == Heat.CRITICAL) return
        if (themeRenderer == null || themeFilter == null) {
            if (!profile.interactiveGamesEnabled) {
                profile = profile.copy(interactiveGamesEnabled = true)
                MotoTubeApp.instance.store.saveStreamProfile(profile)
            }
            applyFilter(currentFilterIdx)
        }
        val author = msg.author.trim().trimStart('@').ifBlank { localized("Зритель", "Глядач", "Viewer") }
        themeRenderer?.pinComment(author, msg.message)
        Toast.makeText(
            this,
            localized("💬 Закреплено в эфире: $author", "💬 Закріплено в ефірі: $author", "💬 Pinned on stream: $author"),
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun recordViewerReaction(author: String) {
        val clean = author.trim().trimStart('@')
        if (clean.isBlank() || clean == "Новый лайк!") return
        if (viewerScores.size > 500) viewerScores.clear()
        val score = (viewerScores[clean] ?: 0) + 1
        viewerScores[clean] = score
        val prevBest = viewerScores[currentMvpAuthor] ?: 0
        if (score >= 3 && score > prevBest && clean != currentMvpAuthor) {
            currentMvpAuthor = clean
            themeRenderer?.showMvpLeader(clean, score)
        }
    }

    private fun triggerCelebration(level:Int) {
        if (isBrbMode || MemoryCheck.thermal.level == Heat.CRITICAL) return
        if (themeRenderer == null || themeFilter == null) {
            if (!profile.interactiveGamesEnabled) {
                profile = profile.copy(interactiveGamesEnabled = true)
                MotoTubeApp.instance.store.saveStreamProfile(profile)
            }
            applyFilter(currentFilterIdx)
        }
        themeRenderer?.triggerMilestone(level)
    }

    private fun triggerInteractiveGameEffect(type: InteractiveEffectType, sender: String) {
        if (!profile.interactiveGamesEnabled || isBrbMode || MemoryCheck.thermal.level == Heat.CRITICAL) return
        if (themeRenderer == null || themeFilter == null) {
            applyFilter(currentFilterIdx)
        }
        themeRenderer?.launchInteractiveEffect(type, sender)
    }

    private fun handleInteractiveChatTrigger(msg: LiveChatMessage) {
        if (!profile.interactiveGamesEnabled) return
        val lower = msg.message.lowercase(Locale.ROOT)
        val author = msg.author.ifBlank { localized("Зритель", "Глядач", "Viewer") }
        val now = SystemClock.elapsedRealtime()
        when {
            lower.contains("салют") || lower.contains("фейерверк") || lower.contains("феєрверк") ||
                lower.contains("firework") || lower.contains("🎉") || lower.contains("🎆") -> {
                if (now - lastChatFxMs >= 4000L) {
                    lastChatFxMs = now
                    triggerInteractiveGameEffect(InteractiveEffectType.FIREWORKS, author)
                    recordViewerReaction(author)
                }
            }
            lower.contains("мороз") || lower.contains("лёд") || lower.contains("лед") ||
                lower.contains("лід") || lower.contains("freeze") || lower.contains("🧊") -> {
                if (now - lastChatFxMs >= 5000L) {
                    lastChatFxMs = now
                    triggerInteractiveGameEffect(InteractiveEffectType.FREEZE_GLASS, author)
                    recordViewerReaction(author)
                }
            }
            lower.contains("поцелу") || lower.contains("поцілу") ||
                lower.contains("kiss") || lower.contains("😘") || lower.contains("💋") -> {
                triggerInteractiveGameEffect(InteractiveEffectType.KISS, author)
                recordViewerReaction(author)
            }
            lower.contains("снеж") || lower.contains("снег") ||
                lower.contains("сніж") || lower.contains("сніг") ||
                lower.contains("snow") || lower.contains("❄") ||
                lower.contains("☃") || lower.contains("⛄") -> {
                triggerInteractiveGameEffect(InteractiveEffectType.SNOWBALL, author)
                recordViewerReaction(author)
            }
            lower.contains("лайк") || lower.contains("сердц") || lower.contains("сердеч") ||
                lower.contains("like") || lower.contains("love") ||
                lower.contains("❤") || lower.contains("♥") || lower.contains("💖") || lower.contains("💗") -> {
                triggerInteractiveGameEffect(InteractiveEffectType.HEART_SNOWBALL, author)
                recordViewerReaction(author)
            }
            lower.contains("помидор") || lower.contains("помідор") || lower.contains("томат") ||
                lower.contains("tomato") || lower.contains("🍅") -> {
                triggerInteractiveGameEffect(InteractiveEffectType.TOMATO, author)
                recordViewerReaction(author)
            }
            lower.contains("кабач") || lower.contains("цукин") || lower.contains("цукін") ||
                lower.contains("zucchini") || lower.contains("courgette") || lower.contains("🥒") -> {
                triggerInteractiveGameEffect(InteractiveEffectType.ZUCCHINI, author)
                recordViewerReaction(author)
            }
            lower.contains("банан") || lower.contains("banana") || lower.contains("🍌") -> {
                triggerInteractiveGameEffect(InteractiveEffectType.BANANA, author)
                recordViewerReaction(author)
            }
            lower.contains("огон") || lower.contains("вогон") ||
                lower.contains("fire") || lower.contains("🔥") -> {
                triggerInteractiveGameEffect(InteractiveEffectType.FIRE_BURST, author)
                recordViewerReaction(author)
            }
        }
    }

    private fun milestoneKey(id:String,level:Int)=if(level==50) id else "$id:$level"

    private fun playNextCelebration() {
        val level=celebrations.next() ?: return
        if(activeChatId.isBlank() || isBrbMode || themeRenderer?.isSnowmanActive()==true ||
            !profile.interactiveGamesEnabled || rtmpCamera?.isOnPreview != true) return
        triggerCelebration(level)
        if(themeRenderer?.isSnowmanActive()==true) {
            celebrations.started(level)
            playedMilestones.edit().putBoolean(milestoneKey(activeChatId,level),true).apply()
        }
    }

    private fun formatViewerCount(count: Long): String = when {
        count >= 1_000_000L -> String.format(Locale.US, "👁 %.1fM", count / 1_000_000.0)
        count >= 10_000L -> String.format(Locale.US, "👁 %.1fK", count / 1_000.0)
        else -> "👁 $count"
    }

    private fun startLikePolling(videoId: String) {
        likePollJob?.cancel()
        lastKnownLikes = -1L
        b.tvViewerCount.visibility = View.VISIBLE
        b.tvViewerCount.text = "👁 …"
        likePollJob = lifecycleScope.launch {
            while (isActive) {
                val stats = runCatching { MotoTubeApp.instance.api.fetchLiveStats(videoId) }.getOrNull()
                if (!isActive || activeChatId != videoId) return@launch
                if (stats != null) {
                    val viewers = stats.concurrentViewers
                    if (viewers != null) {
                        b.tvViewerCount.visibility = View.VISIBLE
                        b.tvViewerCount.text = formatViewerCount(viewers)
                    }
                    val reading = stats.likes
                    if (profile.interactiveGamesEnabled && reading != null) {
                        val likes = reading.total
                        val nextTarget = LikeQueue.levels.firstOrNull { it > likes } ?: 0
                        val nextLabel = when (nextTarget) {
                            25 -> localized("⛄ Жонглёр", "⛄ Жонглер", "⛄ Juggler")
                            50 -> localized("⛄ Тверк!", "⛄ Тверк!", "⛄ Twerk!")
                            75 -> localized("🎄 Ёлка", "🎄 Ялинка", "🎄 Tree")
                            100 -> localized("🎅 Подарки", "🎅 Подарунки", "🎅 Gifts")
                            125 -> localized("❄️ Вальс", "❄️ Вальс", "❄️ Waltz")
                            150 -> localized("🦌 Олень", "🦌 Олень", "🦌 Sleigh")
                            200 -> localized("🎆 Парад!", "🎆 Парад!", "🎆 Parade!")
                            else -> ""
                        }
                        themeRenderer?.updateLikeGoal(likes, nextTarget, nextLabel)
                        if (!reading.approximate) {
                            celebrations.observe(likes) { playedMilestones.getBoolean(milestoneKey(videoId, it), false) }
                            playNextCelebration()
                        }
                        if (!reading.approximate && lastKnownLikes >= 0L && likes > lastKnownLikes) {
                            repeat(MotoCore.reactions(likes - lastKnownLikes)) {
                                triggerInteractiveGameEffect(InteractiveEffectType.HEART_SNOWBALL, "Новый лайк!")
                                delay(420L)
                            }
                        }
                        lastKnownLikes = if (reading.approximate) -1L else likes
                    }
                }
                delay(9000L)
            }
        }
    }

    private fun releaseOverlay() {
        themeAnimJob?.cancel()
        motionDetectJob?.cancel()
        themeAnimJob = null
        motionDetectJob = null
        themeFilter?.frames?.close()
        themeFilter = null
        themeRenderer?.release()
        themeRenderer = null
    }

    private fun startThemeOverlayIfNeeded() {
        val cam = rtmpCamera ?: return
        val theme = currentTheme
        val enabled = (theme != StreamOverlayTheme.NONE || profile.interactiveGamesEnabled) &&
            !isBrbMode && MemoryCheck.thermal.level != Heat.CRITICAL
        b.btnTheme.alpha = if (enabled) 1f else 0.65f
        if (!enabled) return
        val small = getSystemService(android.app.ActivityManager::class.java).isLowRamDevice
        val short = minOf(profile.height, if (small && theme == StreamOverlayTheme.NONE) 432 else if (small) 540 else 720)
        val longSide = short * 16 / 9
        val rw = if (profile.landscape) longSide else short
        val rh = if (profile.landscape) short else longSide
        val renderer = StreamThemeRenderer(rw, rh)
        themeRenderer = renderer
        val filter = OverlayFilter()
        themeFilter = filter
        filter.setScale(100f, 100f)
        filter.setPosition(0f, 0f)
        val badge = theme.isWinter && profile.interactiveGamesEnabled
        cam.glInterface.addFilter(filter)
        themeAnimJob = lifecycleScope.launch(Dispatchers.Default) {
            var cost = 0
            var last = 0L
            var clearAfterEffect = false
            var logAt = 0L
            while (isActive) {
                val heat = MemoryCheck.thermal.level
                if (heat == Heat.CRITICAL || !filter.frames.writable) {
                    delay(32)
                    continue
                }
                val interactive = renderer.hasActiveInteractiveEffects() || theme == StreamOverlayTheme.NEW_YEAR_CAT
                if (!theme.isAnimated && !interactive && !clearAfterEffect && !filter.needsFrame) {
                    delay(120)
                    continue
                }
                val low = MemoryCheck.low
                val interval = maxOf(MotoCore.budget(heat.ordinal, cost),
                    frameInterval(heat, low, small, interactive))
                val wait = last + interval - SystemClock.elapsedRealtime()
                if (wait > 0) { delay(wait); continue }
                last = SystemClock.elapsedRealtime()
                val frame = renderer.renderFrame(theme, badge, low || heat >= Heat.WARM) ?: break
                if (!isActive || !filter.frames.publish(frame)) break
                clearAfterEffect = interactive
                val renderMs = (SystemClock.elapsedRealtime() - last).toInt()
                cost = (cost * 3 + renderMs + (filter.uploadMicros / 1000).toInt()) / 4
                if (last >= logAt) {
                    StreamLog.note("FX ${rw}x$rh heat=$heat renderMs=$renderMs uploadUs=${filter.uploadMicros} intervalMs=$interval")
                    logAt = last + 15000
                }
            }
        }
        if (theme == StreamOverlayTheme.NEW_YEAR_INTERACTIVE_DRIFT) startHandWaveDetector(cam, renderer)
    }

    private fun startHandWaveDetector(cam: RtmpCamera2, renderer: StreamThemeRenderer) {
        motionDetectJob?.cancel()
        motionDetectJob = lifecycleScope.launch(Dispatchers.Default) {
            var prevMotionGrid: IntArray? = null
            val pending = java.util.concurrent.atomic.AtomicBoolean()
            val detector = coroutineContext[Job]!!
            delay(800L)
            while (isActive) {
                delay(if (MemoryCheck.thermal.level >= Heat.WARM) 900L else 420L)
                if (!cam.isOnPreview || MemoryCheck.low || MemoryCheck.thermal.level >= Heat.HOT ||
                    !pending.compareAndSet(false, true)) continue
                runCatching {
                    cam.glInterface.takePhoto { bmp ->
                        if (bmp == null) { pending.set(false); return@takePhoto }
                        try {
                            if (!detector.isActive) return@takePhoto
                            val cols = 12
                            val rows = 6 // Sample ONLY upper 45% of frame so snow drift at bottom doesn't trigger itself
                            val curGrid = IntArray(cols * rows)
                            val w = bmp.width
                            val h = bmp.height
                            if (w > cols && h > rows * 2) {
                                var idx = 0
                                for (r in 0 until rows) {
                                    val y = (h * 0.06f + (h * 0.39f) * (r / rows.toFloat())).toInt().coerceIn(0, h - 1)
                                    for (c in 0 until cols) {
                                        val x = (w * 0.1f + (w * 0.8f) * (c / cols.toFloat())).toInt().coerceIn(0, w - 1)
                                        val px = bmp.getPixel(x, y)
                                        // Fast luma approximation
                                        curGrid[idx++] = ((px shr 16 and 0xFF) + (px shr 8 and 0xFF) + (px and 0xFF)) / 3
                                    }
                                }
                                val prev = prevMotionGrid
                                prevMotionGrid = curGrid
                                if (prev != null && prev.size == curGrid.size) {
                                    var totalDiff = 0
                                    var changedCells = 0
                                    for (i in curGrid.indices) {
                                        val d = kotlin.math.abs(curGrid[i] - prev[i])
                                        totalDiff += d
                                        if (d > 24) changedCells++
                                    }
                                    val avgDiff = totalDiff / curGrid.size
                                    // Hand wave across camera triggers broad motion in upper frame
                                    if (avgDiff >= 15 && changedCells >= 12) {
                                        renderer.onHandWave(1f)
                                    }
                                }
                            }
                        } finally {
                            if (!bmp.isRecycled) bmp.recycle()
                            pending.set(false)
                        }
                    }
                }.onFailure { pending.set(false) }
            }
        }
    }

    private fun applyFilter(idx: Int) {
        if (isBrbMode) return
        val cam = rtmpCamera ?: return
        runCatching {
            releaseOverlay()
            // Clear ALL previous filters/themes/overlays so old themes never get stuck!
            cam.glInterface.clearFilters()
            val filter = when (idx) {
                1 -> BeautyFilterRender()
                2 -> SharpnessFilterRender()
                3 -> GreyScaleFilterRender()
                4 -> SepiaFilterRender()
                5 -> ContrastFilterRender()
                6 -> TemperatureFilterRender()
                else -> NoFilterRender()
            }
            if (idx > 0) {
                cam.glInterface.addFilter(filter)
            }
            startThemeOverlayIfNeeded()
            applyWatermarkIfNeeded()
        }.onFailure {
            releaseOverlay()
            StreamLog.note("FX SETUP_FAILED")
        }
    }

    private fun showWatermarkDialog() {
        val et = EditText(this).apply {
            hint = "Например: LIVE • @MyChannel"
            setText(profile.watermarkText)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setPadding(40, 30, 40, 30)
        }
        AlertDialog.Builder(this)
            .setTitle("Текст / Водяной знак на стриме")
            .setView(et)
            .setPositiveButton("Применить") { _, _ ->
                profile = profile.copy(watermarkText = et.text.toString().trim())
                MotoTubeApp.instance.store.saveStreamProfile(profile)
                applyFilter(currentFilterIdx)
            }
            .setNeutralButton("Убрать") { _, _ ->
                profile = profile.copy(watermarkText = "")
                MotoTubeApp.instance.store.saveStreamProfile(profile)
                applyFilter(currentFilterIdx)
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun applyWatermarkIfNeeded() {
        val cam = rtmpCamera ?: return
        val text = profile.watermarkText
        if (text.isBlank()) return
        runCatching {
            val textFilter = TextObjectFilterRender()
            cam.glInterface.addFilter(textFilter)
            textFilter.setText(text, 24f, Color.WHITE)
            textFilter.setDefaultScale(cam.streamWidth, cam.streamHeight)
            textFilter.setPosition(TranslateTo.TOP_LEFT)
        }
    }

    private fun showChatConnectDialog() {
        val et = EditText(this).apply {
            hint = "Ссылка или ID эфира YouTube"
            setText(profile.chatVideoId)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setPadding(40, 30, 40, 30)
        }
        AlertDialog.Builder(this)
            .setTitle("Подключить Live-чат YouTube")
            .setMessage("Вставьте ссылку на ваш прямой эфир или 11-значный Video ID:")
            .setView(et)
            .setPositiveButton("Подключить") { _, _ ->
                val raw = et.text.toString().trim()
                val vid = YouTubeApi.extractVideoId(raw)
                if (vid != null) {
                    profile = profile.copy(chatVideoId = vid)
                    MotoTubeApp.instance.store.saveStreamProfile(profile)
                    b.chatOverlayPanel.visibility = View.VISIBLE
                    connectLiveChat(vid)
                } else {
                    Toast.makeText(this, "Некорректная ссылка или ID видео", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun resetSpeech() {
        ttsController.reset()
    }

    private fun connectLiveChat(videoId: String) {
        chatJob?.cancel()
        likePollJob?.cancel()
        if (videoId.isBlank()) {
            b.tvViewerCount.visibility = View.GONE
        }
        if (activeChatId != videoId || videoId.isBlank()) {
            activeChatId = videoId
            celebrations.reset()
            eventIds.clear()
            chatState = null
            alertHideJob?.cancel()
            b.donationAlertBanner.visibility = View.GONE
            resetSpeech()
            if (rtmpCamera?.isOnPreview == true) applyFilter(currentFilterIdx)
        }
        chatAdapter.clear()
        if (videoId.isBlank()) {
            b.chatOverlayPanel.visibility = View.GONE
            updateChatHeaderLabel()
            return
        }
        startLikePolling(videoId)
        chatJob = lifecycleScope.launch {
            ChatFeed(MotoTubeApp.instance.api, videoId).collect(null, { status ->
                chatState = status
                updateChatHeaderLabel()
            }) { messages, history ->
                if (chatAdapter.addMessages(messages)) {
                    b.rvStreamChat.scrollToPosition(chatAdapter.itemCount - 1)
                }
                for (m in messages) {
                    if (!eventIds.add(m.id) || history) continue
                    themeRenderer?.onChatActivity()
                    if (m.isSuperChat) {
                        triggerDonationAlert(m.author, m.superChatAmount, m.message)
                        repeat(3) { triggerInteractiveGameEffect(InteractiveEffectType.HEART_SNOWBALL, m.author) }
                    } else {
                        handleInteractiveChatTrigger(m)
                        enqueueChatForTts(m)
                    }
                }
            }
        }
    }

    private fun showSettingsDialog() {
        val db = DialogStreamSettingsBinding.inflate(LayoutInflater.from(this))
        db.etRtmpUrl.setText(profile.rtmpUrl)
        db.cbRememberKey.isChecked = profile.rememberKey
        db.etStreamKey.setText(profile.streamKey)
        db.etChatVideoId.setText(profile.chatVideoId)
        db.etMonitorVideoId.setText(profile.monitorVideoId)

        db.btnPresetPrimary.setOnClickListener { db.etRtmpUrl.setText(LocalStore.DEFAULT_YT_RTMPS) }
        db.btnPresetBackup.setOnClickListener { db.etRtmpUrl.setText(LocalStore.BACKUP_YT_RTMPS) }
        db.btnOpenYtStudio.setOnClickListener {
            startActivity(Intent(this, GoogleLoginActivity::class.java).apply {
                putExtra("url", "https://studio.youtube.com/channel/UC/livestreaming")
                putExtra("title", "YouTube Studio Live")
            })
        }

        val resOptions = listOf(
            "360p (640x360)" to (640 to 360),
            "480p (854x480)" to (854 to 480),
            "720p HD (1280x720)" to (1280 to 720),
            "1080p FullHD (1920x1080)" to (1920 to 1080)
        )
        db.spResolution.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, resOptions.map { it.first }
        )
        val resIdx = resOptions.indexOfFirst { it.second.second == profile.height }.coerceAtLeast(0)
        db.spResolution.setSelection(resIdx)

        val fpsOptions = listOf(24, 30, 60)
        db.spFps.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, fpsOptions.map { "$it FPS" }
        )
        db.spFps.setSelection(fpsOptions.indexOf(profile.fps).coerceAtLeast(0))

        val audioOptions = StudioRules.audioRates
        db.spAudioBitrate.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, audioOptions.map { "$it kbps AAC" }
        )
        db.spAudioBitrate.setSelection(StudioRules.audioIndex(profile.audioBitrateKbps))

        // Bitrate 500..8000 kbps in 500 kbps steps (0..15)
        val brStep = ((profile.videoBitrateKbps - 500) / 500).coerceIn(0, 15)
        db.sbBitrate.progress = brStep
        db.tvBitrateLabel.text = "Битрейт видео: ${500 + brStep * 500} kbps"
        db.sbBitrate.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                db.tvBitrateLabel.text = "Битрейт видео: ${500 + p * 500} kbps"
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        db.cbAbr.isChecked = profile.adaptiveBitrate
        db.cbBufferAudio.isChecked = profile.bufferAudioMode
        db.etRecoverySeconds.setText(profile.recoverySeconds.toString())
        db.cbLandscape.isChecked = profile.landscape
        db.etDonationUrl.setText(profile.donationWidgetUrl)
        db.cbTtsAlerts.isChecked = profile.ttsAlertsEnabled
        db.cbChatTts.isChecked = profile.chatTtsEnabled
        db.cbFunnyNicknames.isChecked = profile.ttsFunnyNicknames
        db.cbFunnyNicknames.text = localized(
            "😂 Шуточные прозвища к именам (прил. + сущ.)",
            "😂 Жартівливі прізвиська до імен (прикм. + ім.)",
            "😂 Funny nicknames for authors (adj. + noun)"
        )

        val dialog = AlertDialog.Builder(this)
            .setTitle("Настройки онлайн-стрима")
            .setView(db.root)
            .setPositiveButton("Сохранить") { _, _ ->
                val chosenRes = resOptions[db.spResolution.selectedItemPosition].second
                val chatIdRaw = db.etChatVideoId.text.toString().trim()
                val parsedChatId = if (chatIdRaw.isBlank()) "" else (YouTubeApi.extractVideoId(chatIdRaw) ?: chatIdRaw)
                val oldLandscape = profile.landscape

                profile = profile.copy(
                    rtmpUrl = db.etRtmpUrl.text.toString().trim().ifBlank { LocalStore.DEFAULT_YT_RTMPS },
                    rememberKey = db.cbRememberKey.isChecked,
                    streamKey = db.etStreamKey.text.toString().trim(),
                    width = chosenRes.first,
                    height = chosenRes.second,
                    fps = fpsOptions[db.spFps.selectedItemPosition],
                    videoBitrateKbps = 500 + db.sbBitrate.progress * 500,
                    audioBitrateKbps = audioOptions[db.spAudioBitrate.selectedItemPosition],
                    adaptiveBitrate = db.cbAbr.isChecked,
                    bufferAudioMode = db.cbBufferAudio.isChecked,
                    recoverySeconds = (db.etRecoverySeconds.text.toString().toIntOrNull() ?: 180).coerceIn(30, 600),
                    landscape = db.cbLandscape.isChecked,
                    chatVideoId = parsedChatId,
                    monitorVideoId = YouTubeApi.extractVideoId(db.etMonitorVideoId.text.toString().trim()).orEmpty(),
                    donationWidgetUrl = db.etDonationUrl.text.toString().trim(),
                    ttsAlertsEnabled = db.cbTtsAlerts.isChecked,
                    chatTtsEnabled = db.cbChatTts.isChecked,
                    ttsFunnyNicknames = db.cbFunnyNicknames.isChecked
                )
                MotoTubeApp.instance.store.saveStreamProfile(profile)
                setupDonationWidget()
                updateChatHeaderLabel()

                if (oldLandscape != profile.landscape) {
                    applyOrientation()
                }
                if (!profile.chatTtsEnabled) resetSpeech()
                if (parsedChatId.isNotBlank()) b.chatOverlayPanel.visibility = View.VISIBLE
                if (parsedChatId != activeChatId || chatJob?.isActive != true) connectLiveChat(parsedChatId)
                Toast.makeText(this, "Настройки стрима сохранены", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Отмена", null)
            .create()

        db.btnTestChatTts.setOnClickListener {
            dialog.dismiss()
            if (!profile.chatTtsEnabled || profile.ttsFunnyNicknames != db.cbFunnyNicknames.isChecked) {
                profile = profile.copy(
                    chatTtsEnabled = true,
                    ttsFunnyNicknames = db.cbFunnyNicknames.isChecked
                )
                MotoTubeApp.instance.store.saveStreamProfile(profile)
                updateChatHeaderLabel()
            }
            if (!ttsController.isReady) {
                initTts()
                Toast.makeText(this, localized(
                    "Инициализация голоса TTS… Попробуйте ещё раз через 1 сек",
                    "Ініціалізація голосу TTS… Спробуйте ще раз через 1 сек",
                    "Initializing TTS voice… Try again in 1 sec"
                ), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val samples = listOf(
                Triple("AlexGamer", "Привет! Отличный стрим, звук и картинка супер!", "EN nick + RU text"),
                Triple("MaxStream", "Привіт! Чудовий стрім, звук і картинка просто супер!", "EN nick + UK text"),
                Triple("Alex", "Hello! Great live stream, awesome video and audio quality!", "EN nick + EN text")
            )
            val (author, text, langTag) = samples[testChatLangIdx % samples.size]
            testChatLangIdx++
            val testMsg = LiveChatMessage(
                id = "test_chat_${System.currentTimeMillis()}",
                author = author,
                message = text
            )
            b.chatOverlayPanel.visibility = View.VISIBLE
            if (chatAdapter.addMessages(listOf(testMsg))) {
                b.rvStreamChat.scrollToPosition(chatAdapter.itemCount - 1)
            }
            enqueueChatForTts(testMsg)
            Toast.makeText(this, "Тест озвучки ($langTag)", Toast.LENGTH_SHORT).show()
        }

        db.btnAutoFetchStudio.setOnClickListener {
            dialog.dismiss()
            studioAutoFetchLauncher.launch(Intent(this, GoogleLoginActivity::class.java).apply {
                putExtra("autoFetchLiveKeys", true)
                putExtra("title", "Автоподхват YouTube Studio")
            })
        }

        db.btnPasteSmart.setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim() ?: ""
            if (clip.isBlank()) {
                Toast.makeText(this, "Буфер обмена пуст", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val keyMatch = Regex("\\b[a-z0-9]{4}-[a-z0-9]{4}-[a-z0-9]{4}-[a-z0-9]{4}(?:-[a-z0-9]{4})?\\b").find(clip)?.value
            val vidMatch = YouTubeApi.extractVideoId(clip)
            when {
                keyMatch != null -> {
                    db.etStreamKey.setText(keyMatch)
                    Toast.makeText(this, "✓ Вставлен ключ трансляции", Toast.LENGTH_SHORT).show()
                }
                vidMatch != null -> {
                    db.etChatVideoId.setText(vidMatch)
                    Toast.makeText(this, "✓ Вставлен ID чата ($vidMatch)", Toast.LENGTH_SHORT).show()
                }
                else -> {
                    db.etStreamKey.setText(clip)
                    Toast.makeText(this, "Вставлено в поле ключа", Toast.LENGTH_SHORT).show()
                }
            }
        }

        db.btnTestAlert.setOnClickListener {
            dialog.dismiss()
            triggerDonationAlert("Алексей", "500 ₽", "Отличный стрим на Motorola moto e20!")
        }
        dialog.show()
    }

    private fun startTelemetryLoop() {
        timerJob?.cancel()
        timerJob = lifecycleScope.launch {
            while (isActive) {
                val batteryIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
                val systemHeat = if (android.os.Build.VERSION.SDK_INT >= 29)
                    getSystemService(android.os.PowerManager::class.java).currentThermalStatus else -1
                val heat = MemoryCheck.thermal.sample(SystemClock.elapsedRealtime(), systemHeat, tempTenths)
                if (heat != previousHeat) {
                    val rebuild = heat == Heat.CRITICAL || previousHeat == Heat.CRITICAL
                    previousHeat = heat
                    StreamLog.note("HEAT $heat status=$systemHeat batteryDeciC=$tempTenths")
                    if (rebuild && !isBrbMode) applyFilter(currentFilterIdx)
                    if (heat == Heat.CRITICAL) {
                        Toast.makeText(this@StreamStudioActivity,
                            localized("Перегрев: эффекты приостановлены", "Перегрів: ефекти призупинено",
                                "Overheating: effects paused"), Toast.LENGTH_LONG).show()
                    }
                }

                val resTag = "${profile.height}p@${profile.fps}"
                if (screenBusy() && ScreenStreamService.sessionId != 0L) isMicMuted = ScreenStreamService.micMuted
                val micTag = if (isMicMuted || isBrbMode) "🔇" else "🎤48k"
                if (watch == null && rtmpCamera?.isRecording == true)
                    avMonitor.inspect("RECORD", null, ::warnStream)
                if(cameraBusy() || themeRenderer != null) MemoryCheck.sample()
                if(radioTest?.isActive!=true) b.tvTelemetry.text = String.format(
                    Locale.US,
                    "%s • %d kbps • %s • %d%%",
                    resTag, currentBitrateKbps, micTag, level
                )

                if(StreamWatch.networkLabel.isNotEmpty()) {
                    b.tvTelemetry.text="$currentBitrateKbps kbps • "+StreamWatch.networkLabel
                }
                if (heat != Heat.NORMAL && radioTest?.isActive != true) {
                    val temp = if (tempTenths > 0) " ${tempTenths / 10.0}°C" else ""
                    b.tvTelemetry.append(" • $heat$temp")
                }
                if(screenBusy()) {
                    showingScreen=true
                    renderStream(ScreenStreamService.status,ScreenStreamService.elapsed,ScreenStreamService.rate,ScreenStreamService.live)
                } else if(showingScreen) {
                    showingScreen=false
                    if(!cameraBusy()) renderStream("OFFLINE",0,0,false)
                }
                if (streamStartElapsedMs > 0L) {
                    val sec = (SystemClock.elapsedRealtime() - streamStartElapsedMs) / 1000L
                    val h = sec / 3600
                    val m = (sec % 3600) / 60
                    val s = sec % 60
                    b.tvTimer.text = String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
                }
                updateScreenModeButton()
                playNextCelebration()
                delay(1000L)
            }
        }
    }

    private fun updateScreenModeButton() {
        val screen = screenBusy()
        val cam = rtmpCamera
        val streaming = watch!=null || cam?.isStreaming == true
        val recording = cam?.isRecording == true
        val controls = !isBrbMode && !screen
        b.btnScreenMode.alpha = if (screen) 0.5f else 1f
        b.btnScreenMode.isEnabled = if (screen) ScreenStreamService.sessionId != 0L else !cameraBusy() && !isBrbMode
        b.btnBrb.isEnabled = !screen
        if (screen && ScreenStreamService.sessionId != 0L) isMicMuted = ScreenStreamService.micMuted
        b.btnMuteMic.isEnabled = if (screen) ScreenStreamService.sessionId != 0L else controls && cam != null
        b.btnMuteMic.setImageResource(if (isMicMuted || isBrbMode) R.drawable.ic_mic_off else R.drawable.ic_mic)
        b.btnTheme.isEnabled = controls
        b.btnFilter.isEnabled = controls
        b.btnSwitchCam.isEnabled = controls
        b.btnOverlayText.isEnabled = controls
        b.btnStreamSettings.isEnabled = controls && !cameraBusy()
        b.btnTestStream.isEnabled = isTestStreaming || (controls && !streaming && !recording)
        b.btnRecord.isEnabled = !isTestStreaming && !screen && (!isBrbMode || recording)
        b.btnGoLive.isEnabled = streaming || (controls && !isTestStreaming && !recording)
    }

    // --- SurfaceHolder.Callback ---
    override fun surfaceCreated(holder: SurfaceHolder) {
        val camOk = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (camOk && !isDestroyed) {
            openCameraAsync()
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        // Preview is already started once in surfaceCreated
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        val hadStream = watch != null
        retireCamera("SURFACE_LOST")
        if (hadStream) {
            renderStream("OFFLINE", 0L, 0L, false)
            b.btnGoLive.text = "● В ЭФИР"
            if (!isFinishing) warnStream(localized("Камера остановлена","Камеру зупинено","Camera stopped"))
        }
        if (isTestStreaming) {
            isTestStreaming = false
            streamStartElapsedMs = 0L
            b.btnTestStream.setText(R.string.test_stream)
            b.btnTestStream.setTextColor(ContextCompat.getColor(this,R.color.warn_amber))
            b.tvLiveStatus.text = "● ОФЛАЙН"
            b.tvTimer.text = "00:00:00"
        }
        b.btnRecord.alpha = 1f
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("micMuted", if (screenBusy()) ScreenStreamService.micMuted else isMicMuted)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        destroyedStudio = true
        retireCamera("DESTROY")
        timerJob?.cancel()
        chatJob?.cancel()
        likePollJob?.cancel()
        alertHideJob?.cancel()
        ttsController.release()
        b.wvDonationWidget.destroy()
        super.onDestroy()
    }

    companion object {
        // Serialize release and reopen even across Activity recreation.
        private val cameraExecutor = Executors.newSingleThreadExecutor()
    }
}
