package com.mototube.app.stream

import android.content.Context
import android.os.*
import com.mototube.app.MotoTubeApp
import com.pedro.library.util.streamclient.RtmpStreamClient
import kotlinx.coroutines.*
import java.io.File
import java.util.concurrent.Executors
import java.util.Locale

fun localized(ru:String, uk:String, en:String) = when(Locale.getDefault().language) {
    "ru" -> ru
    "uk" -> uk
    else -> en
}

object StreamLog {
    private val writer = Executors.newSingleThreadExecutor()
    private val dir get() = File(MotoTubeApp.instance.filesDir,"broadcasts")
    private val name get() = File(dir,"recent.log")
    fun note(event:String) {
        val stamp = System.currentTimeMillis()
        writer.execute {
            runCatching {
                dir.mkdirs()
                if (name.length() > 256000) {
                    val old = File(dir,"previous.log")
                    old.delete()
                    name.renameTo(old)
                }
                name.appendText(String.format(Locale.US,"%1\$tF %1\$tT %2\$s%n",stamp,event))
            }
        }
    }
    fun recent():String = runCatching { name.useLines { lines -> val tail=ArrayDeque<String>(); lines.forEach { if(tail.size>=100) tail.removeFirst(); tail.addLast(it.replace("\u0000","")) }; tail.toList() }.reversed().joinToString("\n") }.getOrDefault("")
}

// RootEncoder's Ktor TLS writer runs outside the app's coroutine scopes.
// Only handle the observed failure during a stream or its short teardown window.
object TlsWriteGuard {
    @Volatile var owner:StreamWatch? = null
    @Volatile private var until = 0L
    fun detach(watch:StreamWatch) {
        if (owner===watch) { until=SystemClock.elapsedRealtime()+10000; owner=null }
    }
    fun install() {
        val fallback = Thread.getDefaultUncaughtExceptionHandler() ?: return
        val main = Handler(Looper.getMainLooper())
        Thread.setDefaultUncaughtExceptionHandler { thread, cause ->
            val session=owner
            if (thread !== main.looper.thread && (session!=null || SystemClock.elapsedRealtime()<until) &&
                StreamHealth.isClosedTlsWrite(cause)) {
                StreamLog.note("TLS_WRITE_CLOSED")
                if (session!=null) main.post { if(owner===session) session.fail("TLS") }
            } else fallback.uncaughtException(thread,cause)
        }
    }
}

@Suppress("DEPRECATION")
fun pulse(context:Context) {
    runCatching { (context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)
        .vibrate(longArrayOf(0,400,200,400,200,600),-1) }
}

class StreamWatch(
    private val mode:String, private val client:RtmpStreamClient, private val id:String?,
    maxKbps:Int, private val adaptive:Boolean, private val change:(Int)->Unit,
    private val display:(String,Long,Long,Boolean)->Unit,
    private val alarm:(String)->Unit, private val end:(String)->Unit
) {
    private val radio=Radio()
    private val control=RateControl(maxKbps)
    private var applied=maxKbps
    private var backlog=0
    private fun adjust(t:Long,bad:Boolean,good:Boolean) {
        if(!adaptive) return
        val target=control.update(t,bad,good)
        if(applied!=target) runCatching {
            change(target*1024)
            applied=target
            StreamLog.note("$mode TARGET $target kbps")
        }
    }
    companion object { @Volatile var networkLabel="" }
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private fun now()=SystemClock.elapsedRealtime()
    private val start=now()
    private val h=StreamHealth(start)
    private var lastLog=start-10000
    private var lastAttempt=-10000L
    private var previousStatus=""
    private var lastWarning=-100000L
    private var unverifiedSince=start
    private var unverifiedWarned=false
    private var rate=0L
    private var active=true
    private var transportWarning=false
    private var firstConnect=false
    private val interrupted get()=localized("Передача прервана","Передавання перервано","Stream interrupted")
    private val ended get()=localized("YouTube завершил эфир","YouTube завершив ефір","YouTube broadcast ended")
    private val unknown get()=localized("YouTube не подтвердил эфир. Проверьте ID и Studio.",
        "YouTube не підтвердив ефір. Перевірте ID та Studio.","Broadcast unconfirmed. Check the video ID and Studio.")
    fun begin() {
        TlsWriteGuard.owner=this
        radio.start(scope)
        StreamLog.note("$mode START videoIdPresent=${id!=null}")
        scope.launch {
            while (isActive && active) {
                delay(1000)
                val t=now()
                MemoryCheck.sample()
                val frames=client.getSentVideoFrames()
                h.tick(t,frames)
                if (h.confirmedEnd()) { finish(ended,"ENDED"); break }
                networkLabel=radio.label
                val queued=client.getItemsInCache()
                val stale=h.connected && t-h.since>=3000 && (t-h.lastBytes>=3000 || t-h.lastVideo>=3000)
                backlog=if(h.connected && queued>=150) backlog+1 else 0
                if(h.connected) adjust(t,stale || queued>=60 || radio.slow || radio.hot || MemoryCheck.low,h.sending(t) && queued<20)
                if(backlog>=2) { fail("BACKLOG"); continue }
                if(h.timeout(t)) { fail("TIMEOUT"); continue }
                val sending=h.sending(t)
                if(sending && t-h.since>=10000) transportWarning=false
                if(h.evidence==Evidence.LIVE) {
                    unverifiedSince=t
                    unverifiedWarned=false
                } else if (sending && !unverifiedWarned &&
                    (h.evidence==Evidence.ENDED || t-unverifiedSince>=30000)) {
                    unverifiedWarned=true
                    warn(unknown)
                }
                val label=when {
                    !h.connected -> if (h.retries>0) "↻ ${h.retries}/5" else "RTMP…"
                    !sending -> if (t-h.since<5000) "RTMP…" else "⚠ 0 kbps"
                    stale || rate==0L || queued>=60 -> "⚠ RTMP"
                    h.evidence==Evidence.LIVE -> "● YT LIVE"
                    h.evidence==Evidence.WAITING -> "YT …"
                    else -> "RTMP · YT?"
                }
                if(label!=previousStatus || t-lastLog>=10000) {
                    StreamLog.note("$mode $label frames=$frames kbps=${if(sending) rate else 0} yt=${h.evidence} queue=$queued target=$applied")
                    previousStatus=label
                    lastLog=t
                }
                display(label,h.elapsed,if(sending) rate else 0L,label=="● YT LIVE")
            }
        }
        if(id!=null) scope.launch {
            while(isActive && active) {
                val before=now()
                val result=try { MotoTubeApp.instance.api.broadcastEvidence(id) }
                catch(e:CancellationException) { throw e }
                catch(_:Exception) { Evidence.UNKNOWN }
                if(!active) break
                h.observe(now(),result)
                if(h.confirmedEnd()) { finish(ended,"ENDED"); break }
                delay((10000L-(now()-before)).coerceAtLeast(1000L))
            }
        }
    }
    fun success() {
        if(!active || h.connected) return
        firstConnect=true
        h.accept(now(),client.getSentVideoFrames())
        StreamLog.note("$mode RTMP_CONNECTED")
    }
    fun bitrate(value:Long) {
        if(!active || !h.connected) return
        rate=value/1024
        h.bytes(now(),value)
    }
    fun disconnect() {
        if(!active || (!h.connected && h.retries>0)) return
        fail("DISCONNECTED")
    }
    private fun warn(msg:String) {
        if(now()-lastWarning<10000) return
        lastWarning=now()
        alarm(msg)
    }
    fun fail(code:String) {
        if(!active) return
        val t=now()
        if(code=="AUTH" || code=="BAD_URL") {
            finish(if(code=="AUTH") localized("Ошибка авторизации","Помилка авторизації","Authentication failed") else "RTMP URL", code)
            return
        }
        if(!h.connected && t-lastAttempt<2500) return
        if(h.confirmedEnd()) { finish(ended,"ENDED"); return }
        lastAttempt=t
        adjust(t,true,false)
        backlog=0
        rate=0
        if(!h.retry(t) || !runCatching { client.reTry(1800,code,null) }.getOrDefault(false)) {
            finish(interrupted,code)
            return
        }
        StreamLog.note("$mode $code RETRY ${h.retries}/5")
        display("↻ ${h.retries}/5",h.elapsed,0,false)
        if(!transportWarning) {
            transportWarning=true
            alarm(if(firstConnect) interrupted else localized("Нет связи с сервером","Немає зв’язку із сервером","Server unavailable"))
        }
    }
    private fun finish(message:String,code:String) {
        close(code)
        end(message)
    }
    fun close(code:String="STOP") {
        if(!active) return
        active=false
        TlsWriteGuard.detach(this)
        scope.cancel()
        radio.close()
        networkLabel=""
        StreamLog.note("$mode STOP $code elapsedMs=${h.elapsed}")
    }
}
