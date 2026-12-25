package com.mototube.app.stream

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Debug

object Diagnostics {
    @Volatile var live = ""
    private val events = setOf("CAMERA","SCREEN","MEM","AV","NET","ROUTE","MP4","FX","TEST","HEAT","TLS_WRITE_CLOSED")
    private val codes = setOf("START","STOP","RTMP_CONNECTED","INTERRUPTED","RETRY","TARGET","BACKLOG",
        "TIMEOUT","DISCONNECTED","HANDOVER","OFFLINE","AUTH","BAD_URL","TLS_CERT","DEADLINE",
        "RETRIES_EXHAUSTED","RETRY_REJECTED","STOP_FAILED","ENCODER","DRIFT","TRANSPORT","NONE","LIVE","ENDED","UNKNOWN","WAITING")
    private val metric = Regex("""(frames|kbps|queue|target|elapsedMs|retries|audioAgeMs|meanMs|peakMs|driftMs|availMB|heapMB|nativeMB|pingMs|lossPct|thermal|batteryDeciC|durationMs|renderMs|uploadUs|dropped|fps|errors|peakPingMs)=-?[0-9]{1,12}""")
    private fun safe(line: String): String {
        val words = line.drop(20).split(' ')
        if (words.first() !in events) return ""
        return words.take(1).plus(words.drop(1).filter {
            it in codes || metric.matches(it) ||
                (it.substringBefore('=') in setOf("issue","yt","cause") && it.substringAfter('=') in codes)
        }).joinToString(" ")
    }

    fun export(log: String) = log.lineSequence().map(::safe)
        .filter { it.isNotEmpty() }.joinToString("\n", "MotoTubeCodex 1.6.8\n")

    fun stop(context: Context, code: String) {
        live = ""
        context.getSharedPreferences("diagnostics", 0).edit()
            .putString("stop", if (code in codes) code else "OTHER").apply()
    }

    fun device(context: Context): String {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val temp = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val stop = context.getSharedPreferences("diagnostics", 0).getString("stop", "—")
        return "RAM (PSS) "+Debug.getPss()/1024+" МиБ · "+level*100/maxOf(scale,1)+"% · "+temp?.div(10f)+" °C\nПоследняя остановка  $stop"
    }
}

class FrameStats {
    private var previous = -1L
    private var last = 0L
    private var total = 0L
    private var time = 0L
    private var min = Int.MAX_VALUE
    var dropped = 0L
    var retries = 0
    var errors = 0
    var fps = 0
    fun reset() { previous = -1; fps = 0 }
    fun sample(now: Long, frames: Long) {
        if (previous >= 0 && frames >= previous && now > last) {
            total += frames - previous
            time += now - last
            fps = ((frames - previous)*1000/(now-last)).toInt()
            min = minOf(min, fps)
        }
        previous = frames
        last = now
    }
    fun summary() = "FPS $fps · min "+(if(time==0L) 0 else min)+" · avg "+total*1000/maxOf(1L,time)+
        " · пропуски $dropped\nПовторы $retries · обрывы $errors"
}
