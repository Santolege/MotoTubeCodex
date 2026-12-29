import com.mototube.app.stream.*
import com.mototube.app.stream.RecoveryStep.*

fun main() {
    check(!routeReady(false, true, false, true))
    check(!routeReady(true, false, true, true))
    check(routeReady(true, false, true, false))
    check(routeReady(true, false, false, true))
    check(routeReady(true, true, true, true))
    check(failureCode("SSLHandshakeException: connection reset") == "RTMP")
    check(failureCode("invalid stream key") == "AUTH")
    val shortLoss = StreamHealth(0)
    val wifi = Recovery(shortLoss, 180)
    shortLoss.accept(0, 0)
    repeat(10) { check(wifi.poll(1000L * it, false) == WAIT_NETWORK) }
    check(shortLoss.retries == 0 && wifi.poll(10000, true) == RECONNECT)
    shortLoss.accept(10100, 0)
    shortLoss.bytes(11000, 2048)
    shortLoss.tick(11000, 24)
    check(shortLoss.sending(11000))
    check(wifi.poll(11000, true) == MONITOR)
    val health = StreamHealth(0)
    val policy = Recovery(health, 180)
    var t = 0L
    for ((index, wait) in listOf(2, 4, 8, 15, 30).withIndex()) {
        policy.interrupt(t)
        policy.interrupt(t + 500) // duplicate failure cannot postpone the retry
        t += wait * 1000
        check(policy.poll(t - 1, true) == WAIT_DELAY)
        check(health.retries == index)
        check(policy.poll(t, true) == RECONNECT)
        check(policy.poll(t, true) == MONITOR)
        check(!health.timeout(t + 12999) && health.timeout(t + 13000))
    }
    policy.interrupt(t)
    check(policy.poll(t, true) == EXHAUSTED)

    val network = StreamHealth(0)
    val r = Recovery(network, 180)
    network.accept(0, 0)
    network.bytes(1000, 10)
    network.tick(1000, 10)
    for (second in 2..61) {
        check(r.poll(second * 1000L, false) == WAIT_NETWORK)
        check(!network.sending(second * 1000L) && network.retries == 0)
    }
    check(r.poll(62000, true) == RECONNECT)
    check(r.poll(62000, true) == MONITOR)
    check(network.retries == 1)
    network.accept(63000, 0)
    for (second in 64L..94L) {
        network.bytes(second * 1000, 1000)
        network.tick(second * 1000, second)
        check(r.poll(second * 1000, true) == MONITOR)
    }
    check(network.retries == 0)
    check(r.poll(95000, true, switched = true) == RECONNECT)
    check(r.poll(95001, true) == MONITOR)
    r.interrupt(96000)
    check(r.poll(97000, false) == WAIT_NETWORK)
    check(r.poll(98000, true) == RECONNECT)
    check(network.retries == 2)
    network.accept(99000, 0)
    check(r.poll(275000, true) == EXPIRED) // handshake, no media
    val offline = Recovery(StreamHealth(0), 30)
    check(offline.poll(0,false) == WAIT_NETWORK)
    check(offline.poll(29999,false) == WAIT_NETWORK)
    check(offline.poll(30000,true) == EXPIRED)

    for ((height, floor) in listOf(360 to 350, 480 to 550, 720 to 800, 1080 to 1500)) {
        val rate = RateControl(4500, height)
        repeat(30) { rate.update(it * 5000L, true, false) }
        check(rate.target == floor)
        repeat(500) { rate.update(150000 + it * 1000L, false, true) }
        check(rate.target == 4500)
        check(RateControl(300, height).update(0,true,false) == 300)
    }
    check(failureCode("Endpoint malformed") == "BAD_URL")
    check(failureCode("Invalid stream key") == "AUTH")
    check(failureCode("javax.net.ssl.SSLHandshakeException: certificate verify failed") == "TLS_CERT")
    check(failureCode("Connection reset") == "RTMP")
    val tls = java.io.IOException("Channel is closed for write")
    tls.stackTrace = arrayOf("io.ktor.utils.io.ByteChannel", "io.ktor.network.tls.RenderKt")
        .map { StackTraceElement(it, "write", "file", 1) }.toTypedArray()
    check(StreamHealth.handleClosedWriter(tls, false, true, 0, 0))
    val abort = java.io.IOException("Software caused connection abort")
    abort.stackTrace = tls.stackTrace
    check(StreamHealth.handleClosedWriter(abort, false, true, 0, 0))
    check(StreamHealth.handleClosedWriter(tls, false, false, 99, 100))
    check(!StreamHealth.handleClosedWriter(tls, false, false, 100, 100))
    check(!StreamHealth.handleClosedWriter(tls, true, true, 99, 100))
    check(!StreamHealth.handleClosedWriter(java.io.IOException("other"), false, true, 0, 0))
    println("Recovery OK: 5 delays, offline 60s, handover, deadlines, reset, 4 ABR profiles, TLS")
}
