package com.mototube.app.stream

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.mototube.app.R
import com.mototube.app.ui.StreamStudioActivity
import com.pedro.encoder.TimestampMode
import com.pedro.library.rtmp.RtmpDisplay

class ScreenStreamService : Service() {

    private val sessions = SessionGate<StreamWatch>()
    private val watch get() = sessions.current
    private var adaptive=false
    private var recoverySeconds = 180
    private var youtube = false
    private var bufferAudio = false
    private var videoId:String?=null
    private fun alert(msg:String) {
        pulse(this)
        android.widget.Toast.makeText(applicationContext,msg,android.widget.Toast.LENGTH_LONG).show()
    }
    private var rtmpDisplay: RtmpDisplay? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_MIC -> {
                val display = rtmpDisplay
                if (display == null) {
                    stopSelf(startId)
                } else if (intent.getLongExtra(EXTRA_SESSION, 0L) == sessions.id) {
                    setMicrophone(display, intent.getBooleanExtra(EXTRA_MUTED, true))
                }
            }
            ACTION_START -> {
                if (sessions.id != 0L) return START_NOT_STICKY
                sessionId = sessions.reserve()
                micMuted = intent.getBooleanExtra(EXTRA_MUTED, true)
                adaptive=intent.getBooleanExtra("adaptive",false)
                bufferAudio = intent.getBooleanExtra("bufferAudio", false)
                recoverySeconds = intent.getIntExtra("recoverySeconds", 180)
                youtube = intent.getBooleanExtra("youtube", false)
                videoId=intent.getStringExtra("monitorId")
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
                @Suppress("DEPRECATION")
                val data = intent.getParcelableExtra<Intent>(EXTRA_DATA)
                val fullUrl = intent.getStringExtra(EXTRA_URL) ?: ""
                val width = intent.getIntExtra(EXTRA_WIDTH, 1280)
                val height = intent.getIntExtra(EXTRA_HEIGHT, 720)
                val fps = intent.getIntExtra(EXTRA_FPS, 30)
                val vBitrate = intent.getIntExtra(EXTRA_V_BITRATE, 2500 * 1024)
                val aBitrate = intent.getIntExtra(EXTRA_A_BITRATE, 128 * 1024)

                try {
                    startForeground(NOTIF_ID, buildNotification("Подключение трансляции экрана…"))
                } catch (_: Exception) {
                    finishScreen("Не удалось запустить службу экрана")
                    return START_NOT_STICKY
                }

                if (data != null && fullUrl.isNotBlank()) {
                    startScreenStream(resultCode, data, fullUrl, width, height, fps, vBitrate, aBitrate)
                } else finishScreen("Нет данных для трансляции экрана")
            }
            ACTION_STOP -> {
                if (sessions.id != 0L && intent.getLongExtra(EXTRA_SESSION, 0L) != sessions.id)
                    return START_NOT_STICKY
                stopScreenStream()
                stopForeground(true)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startScreenStream(
        resultCode: Int,
        data: Intent,
        fullUrl: String,
        width: Int,
        height: Int,
        fps: Int,
        vBitrate: Int,
        aBitrate: Int
    ) {
        try {
            val token = sessions.id
            val checker = SessionChecker(sessions, token) { session ->
                val active = rtmpDisplay ?: return@SessionChecker
                if (setMicrophone(active, micMuted)) session.success()
            }
            val display = RtmpDisplay(this, true, checker)
            rtmpDisplay = display
            val av = AvMonitor()
            display.setRecordController(av)
            val tsMode = if (bufferAudio) TimestampMode.BUFFER else TimestampMode.CLOCK
            val sampleRate = if (bufferAudio) 44100 else 48000
            display.setTimestampMode(tsMode, tsMode)
            display.setIntentResult(resultCode, data)
            val dpi = resources.displayMetrics.densityDpi
            val prepared = display.prepareAudio(MediaRecorder.AudioSource.VOICE_RECOGNITION, aBitrate, sampleRate, true, false, false) &&
                display.prepareVideo(width, height, fps, vBitrate, 0, dpi)
            if (prepared) {
                isStreamingScreen = true
                display.streamClient.setReTries(5)
                if (!setMicrophone(display, micMuted)) return
                sessions.bind(token, StreamWatch("SCREEN",display.streamClient,videoId,vBitrate/1024,adaptive,height,recoverySeconds,youtube,av,{display.setVideoBitrateOnFly(it)},{ label,time,kbps,verified ->
                    elapsed=time
                    rate=kbps
                    live=verified
                    if(status!=label) { status=label; updateNotification(label) }
                },::alert,{ msg -> if (sessions.id == token) finishScreen(msg) }))
                watch?.begin()
                display.startStream(fullUrl)
            } else {
                finishScreen("Ошибка подготовки кодека экрана")
            }
        } catch (_: Exception) {
            finishScreen("Не удалось запустить трансляцию экрана")
        }
    }

    private fun setMicrophone(display: RtmpDisplay, muted: Boolean): Boolean {
        return try {
            applyMicrophone(muted, { if (it) display.disableAudio() else display.enableAudio() },
                { display.isAudioMuted })
            micMuted = muted
            updateNotification(status)
            true
        } catch (_: Exception) {
            finishScreen("Не удалось подтвердить состояние микрофона")
            false
        }
    }

    private fun finishScreen(message: String) {
        stopScreenStream()
        stopForeground(true)
        stopSelf()
        alert(message)
    }

    private fun stopScreenStream() {
        sessionId = 0L
        sessions.invalidate()?.close()
        status="RTMP…"
        elapsed=0L
        live=false
        rate=0L
        runCatching {
            if (rtmpDisplay?.isStreaming == true) {
                runCatching { MemoryCheck.sample("SCREEN_STOP") }
                runCatching { rtmpDisplay?.streamClient?.clearCache() }
                rtmpDisplay?.stopStream()
            }
        }.onFailure { StreamLog.note("SCREEN STOP_FAILED") }
        rtmpDisplay = null
        isStreamingScreen = false
    }

    override fun onDestroy() {
        stopScreenStream()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Стрим экрана MotoTube",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = Intent(this, StreamStudioActivity::class.java)
        val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val openPi = PendingIntent.getActivity(this, 0, openIntent, piFlags)

        val stopIntent = Intent(this, ScreenStreamService::class.java).apply {
            action = ACTION_STOP
            putExtra(EXTRA_SESSION, sessions.id)
        }
        val stopPi = PendingIntent.getService(this, sessions.id.toInt(), stopIntent, piFlags)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("MotoTube Live")
            .setContentText(text + if (micMuted) " · MIC OFF" else " · MIC ON")
            .setSmallIcon(R.drawable.ic_live)
            .setContentIntent(openPi)
            .addAction(0, "Остановить эфир", stopPi)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification(text))
    }

    companion object {
        @Volatile var status="RTMP…"
        @Volatile var elapsed=0L
        @Volatile var rate=0L
        @Volatile var live=false
        @Volatile
        var isStreamingScreen: Boolean = false

        @Volatile var micMuted = true
            private set
        @Volatile var sessionId = 0L
            private set
        const val ACTION_MIC = "com.mototube.app.SCREEN_MIC"
        const val EXTRA_MUTED = "muted"
        const val EXTRA_SESSION = "session"
        const val ACTION_START = "com.mototube.app.SCREEN_STREAM_START"
        const val ACTION_STOP = "com.mototube.app.SCREEN_STREAM_STOP"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "data"
        const val EXTRA_URL = "url"
        const val EXTRA_WIDTH = "width"
        const val EXTRA_HEIGHT = "height"
        const val EXTRA_FPS = "fps"
        const val EXTRA_V_BITRATE = "v_bitrate"
        const val EXTRA_A_BITRATE = "a_bitrate"

        private const val CHANNEL_ID = "MotoTube_screen_stream"
        private const val NOTIF_ID = 7001
    }
}
