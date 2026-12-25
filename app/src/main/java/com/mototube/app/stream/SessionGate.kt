package com.mototube.app.stream

import java.util.concurrent.atomic.AtomicLong

// Only the main thread owns the gate. Each transport captures its own immutable id.
class SessionGate<T : Any> {
    private companion object { val sequence = AtomicLong() }
    var id = 0L
        private set
    var current: T? = null
        private set

    fun reserve(): Long {
        check(id == 0L)
        id = sequence.incrementAndGet()
        return id
    }

    fun bind(token: Long, value: T) {
        check(token != 0L && token == id && current == null)
        current = value
    }

    fun deliver(token: Long, action: (T) -> Unit) {
        if (token == id) current?.let(action)
    }

    fun invalidate(): T? {
        val previous = current
        id = 0L
        current = null
        return previous
    }
}

// Stop all remaining stages even when a codec failed to finalize the recording.
fun shutdownCamera(record: () -> Unit, stream: () -> Unit, preview: () -> Unit,
                   failed: (String) -> Unit) {
    fun step(name: String, block: () -> Unit) {
        try { block() } catch (_: Exception) { failed(name) }
    }
    step("RECORD", record)
    step("STREAM", stream)
    step("PREVIEW", preview)
}

fun applyMicrophone(muted: Boolean, setMuted: (Boolean) -> Unit, readMuted: () -> Boolean) {
    setMuted(muted)
    check(readMuted() == muted) { "Microphone state mismatch" }
}
