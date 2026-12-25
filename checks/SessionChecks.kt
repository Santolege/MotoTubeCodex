import com.mototube.app.stream.*

fun main() {
    // Reproduce delivery after close, after a replacement and before bind.
    val gate = SessionGate<MutableList<String>>()
    val delayed = mutableListOf<() -> Unit>()
    val events = listOf("connect", "disconnect", "auth", "error", "rate")
    repeat(100) {
        val token = gate.reserve()
        check(runCatching { gate.reserve() }.isFailure)
        val log = mutableListOf<String>()
        gate.deliver(token) { error("unbound") }
        gate.bind(token, log)
        check(runCatching { gate.bind(token, log) }.isFailure)
        delayed.forEach { it() }
        check(log.isEmpty())
        for (event in events) {
            val callback = { gate.deliver(token) { it.add(event) } }
            callback()
            delayed.add(callback)
        }
        check(log == events)
        check(gate.invalidate() === log)
        check(gate.invalidate() == null)
        delayed.last()()
        check(log == events)
        check(runCatching { gate.bind(token, log) }.isFailure)
    }
    val other = SessionGate<String>()
    val first = gate.reserve()
    check(other.reserve() != first)
    gate.invalidate()

    var mic = false
    for (requested in listOf(true, false, true, true, false)) {
        applyMicrophone(requested, { mic = it }, { mic })
        check(mic == requested)
        mic = !requested // encoder reset during reconnection
        applyMicrophone(requested, { mic = it }, { mic })
        check(mic == requested)
    }
    check(runCatching { applyMicrophone(true, {}, { false }) }.isFailure)

    val health = StreamHealth(0)
    health.accept(0, 0)
    health.observe(100, Evidence.LIVE)
    health.observe(10100, Evidence.ENDED)
    health.observe(20100, Evidence.ENDED)
    health.bytes(20101, 4096)
    health.tick(20102, 7)
    check(health.observedVideoEnded())
    check(health.sending(20102) && !health.timeout(20102))
    check(health.retry(20103))
    health.accept(21100, 0)
    health.observe(21101, Evidence.LIVE)
    check(!health.observedVideoEnded())

    val names = listOf("RECORD", "STREAM", "PREVIEW")
    for (mask in 0..7) {
        val calls = mutableListOf<String>()
        val failures = mutableListOf<String>()
        fun step(i: Int) {
            calls.add(names[i])
            if ((mask and (1 shl i)) != 0) error("simulated failure")
        }
        shutdownCamera({ step(0) }, { step(1) }, { step(2) }, { failures.add(it) })
        check(calls == names)
        check(failures == names.filterIndexed { i, _ -> (mask and (1 shl i)) != 0 })
    }
    println("P0 passed: 100 sessions, microphone, advisory video status, 8 shutdown paths")
}
