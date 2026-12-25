package com.mototube.app.stream

class RecentIds(private val limit: Int = 1024) : LinkedHashSet<String>() {
    override fun add(element: String): Boolean {
        val fresh = super.add(element)
        if (size > limit) {
            val oldest = iterator()
            oldest.next()
            oldest.remove()
        }
        return fresh
    }
}

// Keep only the visible tail even when a single response is larger than the window.
class ChatWindow<T>(private val key: (T) -> String) {
    private val ids = RecentIds(2048)
    private val rows = ArrayList<T>(150)
    private val incoming = java.util.ArrayDeque<T>(150)
    val size get() = rows.size
    val remembered get() = ids.size
    operator fun get(index: Int) = rows[index]

    fun append(batch: List<T>, removed: (Int) -> Unit, inserted: (Int, Int) -> Unit): Boolean {
        for (item in batch) {
            if (!ids.add(key(item))) continue
            if (incoming.size == 150) incoming.removeFirst()
            incoming.addLast(item)
        }
        if (incoming.isEmpty()) return false
        val trim = rows.size + incoming.size - 150
        if (trim > 0) {
            rows.subList(0, trim).clear()
            removed(trim)
        }
        val start = rows.size
        while (incoming.isNotEmpty()) rows.add(incoming.removeFirst())
        inserted(start, rows.size - start)
        return true
    }

    fun clear(): Int {
        val count = rows.size
        rows.clear()
        ids.clear()
        return count
    }
}

enum class Heat { NORMAL, WARM, HOT, CRITICAL }

// Battery readings are tenths of a degree. Independent of Android thermal status.
// Escalate immediately, require ten seconds below the threshold to restore quality.
class ThermalPolicy {
    @Volatile var level = Heat.NORMAL
        private set
    private var coolerSince = -1L
    fun sample(now: Long, status: Int, battery: Int): Heat {
        val next = when {
            status >= 4 || battery >= 470 -> Heat.CRITICAL
            status >= 3 || battery >= 450 -> Heat.HOT
            status >= 2 || battery >= 410 -> Heat.WARM
            else -> Heat.NORMAL
        }
        if (next >= level) {
            level = next
            coolerSince = -1
        } else if (coolerSince < 0) coolerSince = now
        else if (now - coolerSince >= 10000) {
            level = Heat.entries[level.ordinal - 1]
            coolerSince = -1
        }
        return level
    }
}

fun frameInterval(heat: Heat, lowMemory: Boolean, small: Boolean, interactive: Boolean): Int =
    when {
        heat == Heat.CRITICAL -> 1000
        lowMemory || heat == Heat.HOT -> 250
        heat == Heat.WARM -> 150
        interactive -> 66
        small -> 100
        else -> 83
    }

// Producer and GL consumer share one canvas. A pending frame must be consumed
// before the producer can write again. Closing fences the last upload.
class FrameSlot<T : Any> {
    @Volatile private var pending: T? = null
    @Volatile private var closed = false
    val writable get() = !closed && pending == null
    @Synchronized fun publish(frame: T): Boolean {
        if (!writable) return false
        pending = frame
        return true
    }
    @Synchronized fun consume(upload: (T) -> Unit) {
        val frame = pending ?: return
        try { upload(frame) } finally { pending = null }
    }
    @Synchronized fun close() {
        closed = true
        pending = null
    }
}
