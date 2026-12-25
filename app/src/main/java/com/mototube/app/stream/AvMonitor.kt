package com.mototube.app.stream

import android.app.ActivityManager
import android.media.MediaCodec
import android.os.Debug
import android.os.SystemClock
import com.mototube.app.MotoTubeApp
import com.pedro.library.util.AndroidMuxerRecordController
import java.nio.ByteBuffer

// Read encoded timestamps without copying the buffers or delaying either track.
class AvMonitor : AndroidMuxerRecordController() {
    private val health = MediaHealth()
    private var nextLog = 0L
    private fun now() = SystemClock.elapsedRealtime()

    override fun recordAudio(buffer: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0)
            health.audio(now(), info.presentationTimeUs)
        super.recordAudio(buffer, info)
    }
    override fun recordVideo(buffer: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0)
            health.video(now(), info.presentationTimeUs)
        super.recordVideo(buffer, info)
    }
    fun resetClock() {
        health.reset()
        nextLog = 0L
    }
    fun connected(frames: Long) {
        report("BEFORE_CONNECT")
        health.connected(now(), frames)
        nextLog = 0L
    }
    fun inspect(tag: String, frames: Long?, alert: (String) -> Unit) {
        val time = now()
        val change = health.poll(time, frames)
        if (time >= nextLog || change != null) {
            report(tag)
            nextLog = time + 10000
        }
        val message = when (change) {
            AudioIssue.ENCODER -> "Нет аудиокадров от кодера"
            AudioIssue.TRANSPORT -> "Аудиокадры не отправляются"
            AudioIssue.DRIFT -> "Устойчивое расхождение меток звука и видео"
            else -> return
        }
        alert(message)
    }
    fun snapshot() = health.report(now())
    fun report(tag: String) {
        val msg = "AV $tag " + health.report(now())
        StreamLog.note(msg)
        android.util.Log.i("MotoAV", msg)
    }
}

object MemoryCheck {
    val thermal = ThermalPolicy()
    private val manager by lazy { MotoTubeApp.instance.getSystemService(ActivityManager::class.java) }
    @Volatile var low=false
        private set
    private var last=-30000L
    @Synchronized fun sample(event:String="RUN") {
        val now=SystemClock.elapsedRealtime()
        if(event=="RUN" && now-last<15000) return
        last=now
        val mem=ActivityManager.MemoryInfo()
        manager.getMemoryInfo(mem)
        val rt=Runtime.getRuntime()
        val mb=1048576L
        val used=rt.totalMemory()-rt.freeMemory()
        low=mem.lowMemory || mem.availMem<maxOf(mem.threshold,120*mb) || used>rt.maxMemory()*85/100
        val msg="MEM $event availMB="+mem.availMem/mb+" heapMB="+used/mb+" nativeMB="+Debug.getNativeHeapAllocatedSize()/mb+" low=$low"
        StreamLog.note(msg)
        android.util.Log.i("MotoAV",msg)
    }
}
