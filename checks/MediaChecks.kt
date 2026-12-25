import com.mototube.app.stream.*

fun main() {
    val h = MediaHealth()
    h.connected(0, 0)
    for (t in 0L..4900L step 100L) {
        h.video(t, t * 1000)
        check(h.poll(t, t) == null)
    }
    h.video(5000, 5000000)
    check(h.poll(5000, 5000) == AudioIssue.ENCODER)
    check(h.poll(5100, 5100) == null)
    h.audio(5200, 5200000)
    h.video(5200, 5200000)
    check(h.poll(5200, 5200) == AudioIssue.OK)
    repeat(50) {
        val now = 5300L + it * 100
        h.audio(now, now * 1000)
        h.video(now, now * 1000)
    }
    check(h.poll(10200, 5200) == AudioIssue.TRANSPORT)
    check(h.poll(10300, 5300) == AudioIssue.OK)
    h.connected(10400, 0)
    check("segment=2 " in h.report(10400) && "n=0 " in h.report(10400))
    for (i in 0..160) {
        val t = 10500L + i*40
        h.audio(t, (t-400)*1000)
        h.video(t, t*1000)
    }
    check(h.poll(16900, 500) == AudioIssue.DRIFT)
    check("meanMs=400 " in h.report(16900) && "n=120 " in h.report(16900))
    for (i in 1..120) {
        val t = 16900L + i*40
        h.audio(t, t*1000)
        h.video(t, t*1000)
    }
    check(h.poll(21700, 600) == AudioIssue.OK)
    h.reset()
    check(h.poll(90000) == null)
    h.audio(0, 0)
    h.audio(5100, 0)
    h.video(0, 0)
    h.video(5100, 5100000)
    check(h.poll(5100) == AudioIssue.ENCODER)
    val mb = 1024L*1024
    check(recordingSpace(64*mb) == Space.OK)
    check(recordingSpace(64*mb-1) == Space.LOW)
    check(recordingSpace(32*mb) == Space.LOW)
    check(recordingSpace(32*mb-1) == Space.STOP)
    val item = SpeechEntry("test", 1000)
    check(item.fresh(30999) && !item.fresh(31000))
    println("Media OK: encoder and network stalls, drift, reconnect, free space, TTS expiry")
}
