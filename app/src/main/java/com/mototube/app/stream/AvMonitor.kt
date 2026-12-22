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
    @Volatile private var audio=-1L
    @Volatile private var video=-1L
    private var next=0L
    private var count=0
    private var sum=0L
    private var peak=0L
    override fun recordAudio(buffer:ByteBuffer, info:MediaCodec.BufferInfo) {
        if(info.size>0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG==0) audio=info.presentationTimeUs
        super.recordAudio(buffer,info)
    }
    override fun recordVideo(buffer:ByteBuffer, info:MediaCodec.BufferInfo) {
        if(info.size>0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG==0) {
            val v=info.presentationTimeUs
            video=v
            val a=audio
            if(a>=0 && v>=0) {
                val diff=(v-a)/1000
                count++
                sum+=diff
                peak=maxOf(peak,kotlin.math.abs(diff))
                if(v>=next && count>=24) {
                    val msg="AV videoMs="+v/1000+" audioMs="+a/1000+" meanMs="+sum/count+" peakMs=$peak n=$count"
                    StreamLog.note(msg)
                    android.util.Log.i("MotoAV",msg)
                    next=v+10000000L
                    count=0
                    peak=0
                    sum=0
                }
            }
        }
        super.recordVideo(buffer,info)
    }
    fun resetClock() {
        audio=-1L
        video=-1L
        next=0
        count=0
        peak=0
        sum=0
    }
    fun report(tag:String) {
        val msg="AV $tag videoMs="+video/1000+" audioMs="+audio/1000
        StreamLog.note(msg)
        android.util.Log.i("MotoAV",msg)
    }
}

object MemoryCheck {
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

class RecentIds(private val limit:Int=1024):LinkedHashSet<String>() {
    override fun add(element:String):Boolean {
        val fresh=super.add(element)
        if(size>limit) { val i=iterator(); i.next(); i.remove() }
        return fresh
    }
}
