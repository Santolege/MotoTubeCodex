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
import com.pedro.common.ConnectChecker
import com.pedro.encoder.TimestampMode
import com.pedro.library.rtmp.RtmpDisplay

class ScreenStreamService : Service(), ConnectChecker {

    private var rtmpDisplay: RtmpDisplay? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                closing = false
                if (rtmpDisplay != null) return START_NOT_STICKY
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
                @Suppress("DEPRECATION")
                val data = intent.getParcelableExtra<Intent>(EXTRA_DATA)
                val fullUrl = intent.getStringExtra(EXTRA_URL) ?: ""
                val width = intent.getIntExtra(EXTRA_WIDTH, 1280)
                val height = intent.getIntExtra(EXTRA_HEIGHT, 720)
                val fps = intent.getIntExtra(EXTRA_FPS, 30)
                val vBitrate = intent.getIntExtra(EXTRA_V_BITRATE, 2500 * 1024)
                val aBitrate = intent.getIntExtra(EXTRA_A_BITRATE, 128 * 1024)

                startForeground(NOTIF_ID, buildNotification("Подключение трансляции экрана…"))

                if (data != null && fullUrl.isNotBlank()) {
                    startScreenStream(resultCode, data, fullUrl, width, height, fps, vBitrate, aBitrate)
                } else finishScreen("Нет данных для трансляции экрана")
            }
            ACTION_STOP -> {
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
            val display = RtmpDisplay(this, true, this)
            rtmpDisplay = display
            display.setTimestampMode(TimestampMode.BUFFER, TimestampMode.BUFFER)
            display.setIntentResult(resultCode, data)
            val dpi = resources.displayMetrics.densityDpi
            val prepared = display.prepareAudio(MediaRecorder.AudioSource.VOICE_RECOGNITION, aBitrate, 44100, true, false, false) &&
                display.prepareVideo(width, height, fps, vBitrate, 0, dpi)
            if (prepared) {
                isStreamingScreen = true
                display.startStream(fullUrl)
            } else {
                finishScreen("Ошибка подготовки кодека экрана")
            }
        } catch (_: Exception) {
            finishScreen("Не удалось запустить трансляцию экрана")
        }
    }

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var closing = false
    private fun finishScreen(message: String?) {
        handler.post {
            if (!closing) {
                stopScreenStream()
                stopForeground(true)
                stopSelf()
                if (message != null) android.widget.Toast.makeText(applicationContext, message, android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun stopScreenStream() {
        closing = true
        runCatching {
            if (rtmpDisplay?.isStreaming == true) {
                rtmpDisplay?.stopStream()
            }
        }
        rtmpDisplay = null
        isStreamingScreen = false
    }

    override fun onDestroy() {
        stopScreenStream()
        super.onDestroy()
    }

    override fun onConnectionStarted(url: String) {}
    override fun onConnectionSuccess() {
        updateNotification("● В ЭФИРЕ (трансляция экрана)")
    }

    override fun onConnectionFailed(reason: String) {
        finishScreen("Ошибка подключения трансляции экрана")
    }

    override fun onNewBitrate(bitrate: Long) {}
    override fun onDisconnect() {
        finishScreen(null)
    }

    override fun onAuthError() { finishScreen("Ошибка авторизации трансляции экрана. Проверьте ключ.") }
    override fun onAuthSuccess() {}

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

        val stopIntent = Intent(this, ScreenStreamService::class.java).apply { action = ACTION_STOP }
        val stopPi = PendingIntent.getService(this, 1, stopIntent, piFlags)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("MotoTube Live")
            .setContentText(text)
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
        @Volatile
        var isStreamingScreen: Boolean = false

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
