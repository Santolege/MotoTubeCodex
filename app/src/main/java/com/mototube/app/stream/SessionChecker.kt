package com.mototube.app.stream

import android.os.Handler
import android.os.Looper
import com.pedro.common.ConnectChecker

// Always post, even for a synchronous callback from startStream/stopStream.
class SessionChecker(private val gate: SessionGate<StreamWatch>, private val token: Long,
                     private val connected: (StreamWatch) -> Unit = { it.success() }) : ConnectChecker {
    private val main = Handler(Looper.getMainLooper())
    private fun post(action: (StreamWatch) -> Unit) {
        main.post { gate.deliver(token, action) }
    }

    override fun onConnectionStarted(url: String) {}
    override fun onConnectionSuccess() = post(connected)
    override fun onConnectionFailed(reason: String) = post {
        it.fail(failureCode(reason))
    }
    override fun onDisconnect() = post { it.disconnect() }
    override fun onAuthError() = post { it.fail("AUTH") }
    override fun onNewBitrate(bitrate: Long) = post { it.bitrate(bitrate) }
    override fun onAuthSuccess() {}
}
