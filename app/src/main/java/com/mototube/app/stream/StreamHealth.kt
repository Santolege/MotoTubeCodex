package com.mototube.app.stream

enum class Evidence { LIVE, ENDED, WAITING, UNKNOWN }

class StreamHealth(start: Long) {
    var connected = false
        private set
    var since = start
        private set
    var lastVideo = start
        private set
    var lastBytes = start
        private set
    var evidence = Evidence.UNKNOWN
        private set
    var wasLive = false
        private set
    private var ends = 0
    private var checked = start
    private var video = 0L
    var retries = 0
        private set
    var everSent = false
        private set
    var elapsed = 0L
        private set
    private var previous = start
    private var healthySince = -1L

    fun accept(now: Long, frames: Long) {
        connected = true
        since = now
        previous = now
        video = frames
        lastVideo = now
        lastBytes = now
        everSent = false
        healthySince = -1L
    }

    fun observe(now: Long, result: Evidence) {
        checked = now
        evidence = result
        if (result == Evidence.LIVE) wasLive = true
        ends = if (result == Evidence.ENDED && wasLive) ends+1 else 0
    }

    fun observedVideoEnded() = ends >= 2
    fun bytes(now: Long, rate: Long) { if (connected && rate > 0) lastBytes = now }
    fun tick(now: Long, frames: Long) {
        if (now-checked > 22000) { evidence = Evidence.UNKNOWN; ends = 0 }
        if (connected && frames > video) { lastVideo = now; everSent = true }
        video = frames
        if (sending(now)) {
            elapsed += (now-previous).coerceIn(0L,2000L)
            if (healthySince < 0) healthySince = now
            if (now-healthySince >= 30000L) retries = 0
        } else healthySince = -1
        previous = now
    }
    fun sending(now: Long) = connected && everSent && lastBytes > since &&
        now-lastVideo < 5000 && now-lastBytes < 5000
    fun timeout(now: Long) = if (!connected) now-since >= 13000
        else now-lastVideo >= 8000 || now-lastBytes >= 8000
    fun suspendSending(now: Long) {
        connected = false
        since = now
        everSent = false
        healthySince = -1
    }

    fun retry(now: Long): Boolean {
        if (retries >= 5) return false
        retries++
        suspendSending(now)
        return true
    }
    companion object {
        fun handleClosedWriter(error: Throwable, main: Boolean, active: Boolean,
                               now: Long, until: Long): Boolean =
            !main && (active || now < until) && isClosedTlsWrite(error)

        fun isClosedTlsWrite(error: Throwable): Boolean {
            if (error !is java.io.IOException) return false
            val trace = error.stackTrace
            val inKtorTls = trace.any { it.className.startsWith("io.ktor.network.tls.") }
            val inKtorIo = trace.any {
                it.className.startsWith("io.ktor.utils.io.") ||
                    it.className.startsWith("io.ktor.network.sockets.")
            }
            if (!inKtorTls || !inKtorIo) return false
            val msg = error.message.orEmpty().lowercase()
            return msg.contains("closed") ||
                msg.contains("abort") ||
                msg.contains("broken pipe") ||
                msg.contains("reset") ||
                msg.contains("eof") ||
                msg.contains("timed out") ||
                msg.contains("network is unreachable") ||
                msg.contains("no route to host")
        }
    }
}

class RateControl(private val max:Int, height:Int) {
    private val floor = minOf(max, when {
        height >= 1080 -> 1500
        height >= 720 -> 800
        height >= 480 -> 550
        else -> 350
    })
    var target=max
        private set
    private var stable=0
    private var lastCut=-5000L
    fun update(now:Long,bad:Boolean,healthy:Boolean):Int {
        if(bad || !healthy) stable=0
        if(bad && now-lastCut>=5000) {
            target=maxOf(floor,target*7/10)
            lastCut=now
        } else if(!bad && healthy && ++stable>=15) {
            stable=0
            target=minOf(max,target+maxOf(50,max/20))
        }
        return target
    }
}
