package com.mototube.app.stream

enum class RecoveryStep { MONITOR, WAIT_NETWORK, WAIT_DELAY, RECONNECT, EXPIRED, EXHAUSTED }

// All timestamps are monotonic milliseconds. A missing route never consumes a retry.
// A successful handshake alone cannot reset the recovery deadline.
class Recovery(private val health: StreamHealth, seconds: Int) {
    private val limit = seconds.coerceIn(30, 600) * 1000L
    private val delays = longArrayOf(2000, 4000, 8000, 15000, 30000)
    private var started: Long? = null
    private var due: Long? = null
    private var offline = false
    val waiting get() = due != null
    fun remaining(now: Long) = ((due ?: now) - now).coerceAtLeast(0L)

    fun interrupt(now: Long) {
        if (waiting) return
        if (started == null) started = now
        health.suspendSending(now)
        due = now + (delays.getOrNull(health.retries) ?: 0L)
    }

    fun poll(now: Long, available: Boolean, switched: Boolean = false): RecoveryStep {
        if (!available || switched) interrupt(now)
        if (available && (offline || switched)) due = now
        offline = !available
        if (health.sending(now)) started = null
        val origin = started ?: return RecoveryStep.MONITOR
        if (now - origin >= limit) return RecoveryStep.EXPIRED
        if (offline) return RecoveryStep.WAIT_NETWORK
        val next = due ?: return RecoveryStep.MONITOR
        if (health.retries >= delays.size) return RecoveryStep.EXHAUSTED
        if (now < next) return RecoveryStep.WAIT_DELAY
        due = null
        check(health.retry(now))
        return RecoveryStep.RECONNECT
    }
}

// Keep a working connection even if Android loses internet validation. Only
// gate new YouTube retries. Local RTMP endpoints can work without internet.
fun routeReady(available: Boolean, validated: Boolean, youtube: Boolean, retrying: Boolean) =
    available && (!youtube || !retrying || validated)

fun failureCode(reason: String): String = when {
    reason.contains("Endpoint malformed", true) -> "BAD_URL"
    reason.contains("unauthorized", true) || reason.contains("authentication failed", true) ||
        reason.contains("invalid stream key", true) -> "AUTH"
    reason.contains("SSLPeerUnverifiedException", true) ||
        reason.contains("CertPathValidatorException", true) ||
        reason.contains("certificate verify failed", true) -> "TLS_CERT"
    else -> "RTMP"
}
