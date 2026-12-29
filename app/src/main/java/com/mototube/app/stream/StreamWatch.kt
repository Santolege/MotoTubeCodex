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
    @Volatile private var owner:StreamWatch? = null
    fun attach(watch: StreamWatch) { owner = watch }
    @Volatile private var until = 0L
    fun detach(watch:StreamWatch) {
        if (owner===watch) { until=SystemClock.elapsedRealtime()+10000; owner=null }
    }
    fun install() {
        val fallback = Thread.getDefaultUncaughtExceptionHandler() ?: return
        val main = Looper.getMainLooper()
        Thread.setDefaultUncaughtExceptionHandler { thread, cause ->
            val session=owner
            if (StreamHealth.handleClosedWriter(cause, thread === main.thread,
                    session != null, SystemClock.elapsedRealtime(), until)) {
                StreamLog.note("TLS_WRITE_CLOSED ${cause.message?.take(48) ?: cause.javaClass.simpleName}")
                // No client identity on this exception. The transport watchdog handles stalls.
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
    maxKbps:Int, private val adaptive:Boolean, height:Int, recoverySeconds:Int, private val youtube:Boolean, private val av: AvMonitor, private val change:(Int)->Unit,
    private val display:(String,Long,Long,Boolean)->Unit,
    private val alarm:(String)->Unit, private val end:(String)->Unit
) {
    private val radio=Radio()
    private val control=RateControl(maxKbps, height)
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
    private val recovery = Recovery(h, recoverySeconds)
    private val stats = FrameStats()
    private var lastDropped = 0L
    private var pendingCause = "NETWORK"
    private var previousStatus=""
    private var lastWarning=-100000L
    private var unverifiedSince=start
    private var unverifiedWarned=false
    private var endedWarned=false
    private var rate=0L
    private var active=true
    private var transportWarning=false
    private var firstConnect=false
    private val interrupted get()=localized("Передача прервана","Передавання перервано","Stream interrupted")
    private val ended get()=localized("Видео по указанному ID завершено. Проверьте эфир","Відео за вказаним ID завершено. Перевірте ефір","Monitored video ended. Check your broadcast")
    private val unknown get()=localized("YouTube не подтвердил эфир. Проверьте ID и Studio.",
        "YouTube не підтвердив ефір. Перевірте ID та Studio.","Broadcast unconfirmed. Check the video ID and Studio.")
    fun begin() {
        TlsWriteGuard.attach(this)
        radio.start(scope) { if (active) driveRecovery(now()) }
        StreamLog.note("$mode START videoIdPresent=${id!=null}")
        scope.launch {
            while (isActive && active) {
                delay(1000)
                val t=now()
                MemoryCheck.sample()
                av.inspect(mode, if (h.sending(t)) client.getSentAudioFrames() else null, alarm)
                if (driveRecovery(t)) continue
                val frames=client.getSentVideoFrames()
                h.tick(t,frames)
                networkLabel=radio.label
                val queued=client.getItemsInCache()
                val stale=h.connected && t-h.since>=3000 && (t-h.lastBytes>=3000 || t-h.lastVideo>=3000)
                backlog=if(h.connected && queued>=150) backlog+1 else 0
                val dropped = client.getDroppedVideoFrames()
                val losingFrames = dropped > lastDropped
                stats.dropped += (dropped-lastDropped).coerceAtLeast(0)
                if (h.connected) stats.sample(t, frames)
                lastDropped = dropped
                if(h.connected) adjust(t,stale || queued>=60 || losingFrames || radio.hot || MemoryCheck.low,
                    h.sending(t) && queued<20 && rate>0)
                if(backlog>=2) { fail("BACKLOG"); continue }
                if(h.timeout(t)) { fail("TIMEOUT"); continue }
                val sending=h.sending(t)
                if(sending && t-h.since>=10000) transportWarning=false
                if(h.evidence==Evidence.LIVE) {
                    unverifiedSince=t
                    unverifiedWarned=false
                } else if (sending && !unverifiedWarned &&
                    id!=null && h.evidence!=Evidence.ENDED && t-unverifiedSince>=30000) {
                    unverifiedWarned=warn(unknown)
                }
                val label=when {
                    !h.connected -> if (h.retries>0) "↻ ${h.retries}/5" else "RTMP…"
                    !sending -> if (t-h.since<5000) "RTMP…" else "⚠ 0 kbps"
                    stale || rate==0L || queued>=60 -> "⚠ RTMP"
                    id==null -> "RTMP"
                    h.observedVideoEnded() -> "RTMP · YT END?"
                    h.evidence==Evidence.LIVE -> "RTMP · ID LIVE"
                    h.evidence==Evidence.WAITING -> "YT …"
                    else -> "RTMP · YT?"
                }
                Diagnostics.live = "$mode · $label · "+h.elapsed/1000+" с · YT "+h.evidence+"\n"+
                    (if(sending) rate else 0)+"/$applied кбит/с · очередь $queued\n"+stats.summary()+"\n"+
                    radio.label+" · max ping "+(radio.peakPing.takeIf { it>=0 } ?: "—")+" мс\n"+av.snapshot()
                if(label!=previousStatus || t-lastLog>=10000) {
                    StreamLog.note("$mode $label frames=$frames kbps=${if(sending) rate else 0} yt=${h.evidence} queue=$queued target=$applied fps=${stats.fps} dropped=${stats.dropped} errors=${stats.errors} peakPingMs=${radio.peakPing}")
                    previousStatus=label
                    lastLog=t
                }
                display(label,h.elapsed,if(sending) rate else 0L,sending && !stale && rate>0 && queued<60)
            }
        }
        if(id!=null) scope.launch {
            while(isActive && active) {
                if (!radio.available) { delay(1000); continue }
                val before=now()
                val result=try { MotoTubeApp.instance.api.broadcastEvidence(id) }
                catch(e:CancellationException) { throw e }
                catch(_:Exception) { Evidence.UNKNOWN }
                if(!active) break
                h.observe(now(),result)
                if (h.observedVideoEnded() && !endedWarned) {
                    endedWarned = warn(ended)
                } else if (result == Evidence.LIVE) {
                    endedWarned = false
                }
                delay((10000L-(now()-before)).coerceAtLeast(1000L))
            }
        }
    }
    fun success() {
        if(!active || h.connected || recovery.waiting) return
        lastDropped = client.getDroppedVideoFrames()
        firstConnect=true
        av.connected(client.getSentAudioFrames())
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
    private fun warn(msg:String): Boolean {
        if(now()-lastWarning<10000) return false
        lastWarning=now()
        alarm(msg)
        return true
    }
    private fun interruptedAt(t: Long, code: String) {
        if (recovery.waiting) return
        stats.errors++
        stats.reset()
        Diagnostics.live = "$mode · $code\n"+stats.summary()
        pendingCause = code
        recovery.interrupt(t)
        adjust(t,true,false)
        backlog = 0
        rate = 0
        StreamLog.note("$mode INTERRUPTED $code retries=${h.retries}")
        if (!transportWarning) {
            transportWarning = true
            alarm(if (firstConnect) interrupted else localized("Нет связи с сервером","Немає зв’язку із сервером","Server unavailable"))
        }
    }

    // Runs only on Main, on each watchdog tick and on a default route event.
    // The library receives zero delay so it never holds an uncancellable backoff.
    private fun driveRecovery(t: Long): Boolean {
        val switched = radio.refresh()
        networkLabel = radio.label
        if (!radio.available || switched) interruptedAt(t, if (switched) "HANDOVER" else "OFFLINE")
        val ready = routeReady(radio.available, radio.validated, youtube, recovery.waiting)
        val label = when (recovery.poll(t, ready, switched)) {
            RecoveryStep.MONITOR -> return false
            RecoveryStep.WAIT_NETWORK -> localized("Ждём сеть", "Чекаємо мережу", "Waiting for network")
            RecoveryStep.WAIT_DELAY -> "↻ ${h.retries+1}/5 · ${(recovery.remaining(t)+999)/1000}s"
            RecoveryStep.EXPIRED -> {
                finish(localized("Истекло время восстановления","Час відновлення вичерпано","Recovery timed out"), "DEADLINE")
                return true
            }
            RecoveryStep.EXHAUSTED -> {
                finish(interrupted, "RETRIES_EXHAUSTED")
                return true
            }
            RecoveryStep.RECONNECT -> {
                runCatching { client.clearCache() }
                val accepted = runCatching {
                    // Our policy owns the budget, including reset after 30 stable seconds.
                    client.setReTries(1)
                    client.reTry(0L, pendingCause, null)
                }.getOrDefault(false)
                if (!accepted) {
                    finish(interrupted, "RETRY_REJECTED")
                    return true
                }
                stats.retries++
                StreamLog.note("$mode RETRY ${h.retries}/5 cause=$pendingCause")
                "↻ ${h.retries}/5"
            }
        }
        if (previousStatus != label) {
            previousStatus = label
            display(label,h.elapsed,0,false)
        }
        return true
    }

    fun fail(code: String) {
        if (!active) return
        val terminal = when (code) {
            "AUTH" -> localized("Ошибка авторизации","Помилка авторизації","Authentication failed")
            "BAD_URL" -> "RTMP URL"
            "TLS_CERT" -> localized("Ошибка проверки TLS","Помилка перевірки TLS","TLS verification failed")
            else -> null
        }
        if (terminal != null) {
            finish(terminal, code)
            return
        }
        val t = now()
        interruptedAt(t, code)
        driveRecovery(t)
    }

    private fun finish(message:String,code:String) {
        close(code)
        end(message)
    }
    fun close(code:String="STOP") {
        if(!active) return
        active=false
        Diagnostics.stop(MotoTubeApp.instance,code)
        av.report("$mode STOP")
        TlsWriteGuard.detach(this)
        scope.cancel()
        radio.close()
        networkLabel=""
        StreamLog.note("$mode STOP $code elapsedMs=${h.elapsed}")
    }
}
