package com.mototube.app.stream

import android.content.*
import android.net.*
import android.net.wifi.WifiManager
import android.os.*
import com.mototube.app.MotoTubeApp
import kotlinx.coroutines.*
import java.net.Inet4Address

@Suppress("DEPRECATION")
class Radio {
    private val app=MotoTubeApp.instance
    private val wifi=app.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val net=app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val power=app.getSystemService(Context.POWER_SERVICE) as PowerManager
    private var lock:WifiManager.WifiLock?=null
    private val samples=java.util.ArrayDeque<Int>()
    private var gateway=""
    private var answered=false
    var hot=false
        private set
    var slow=false
        private set
    var label=""
        private set

    fun start(scope:CoroutineScope) {
        lock=runCatching {
            wifi?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF,"MotoTube:stream")?.apply { acquire() }
        }.getOrNull()
        StreamLog.note("WiFi lock="+(lock?.isHeld==true))
        scope.launch {
            while(isActive) {
                try { measure() } catch(e:CancellationException){throw e}
                catch(_:Exception){ label="WiFi ?"; slow=false }
                delay(4000)
            }
        }
    }
    private suspend fun measure() {
        val network=net.activeNetwork
        val connected=net.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)==true
        val info=if(connected) wifi?.connectionInfo else null
        val addr=if(connected) net.getLinkProperties(network)?.routes?.firstOrNull {
            it.isDefaultRoute && it.gateway is Inet4Address && it.gateway?.isSiteLocalAddress==true
        }?.gateway?.hostAddress.orEmpty() else ""
        if(gateway!=addr) { gateway=addr; samples.clear(); answered=false }
        val thermal=if(Build.VERSION.SDK_INT>=29) power.currentThermalStatus else -1
        val temp=app.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,-1) ?: -1
        hot=thermal>=3 || temp>=450
        val ms=if(addr.isEmpty()) null else withContext(Dispatchers.IO) {
            runCatching {
                val proc=ProcessBuilder("/system/bin/ping","-c","1","-W","1",addr).redirectErrorStream(true).start()
                try {
                    val output=proc.inputStream.bufferedReader().use { it.readText() }
                    when(proc.waitFor()){
                        0 -> Regex("time[=<]([0-9.]+)").find(output)?.groupValues?.get(1)?.toDoubleOrNull()?.toInt()
                        1 -> -1
                        else -> null
                    }
                } finally { proc.destroy() }
            }.getOrNull()
        }
        if(ms!=null) {
            if(ms>=0) answered=true
            samples.addLast(ms)
            if(samples.size>10) samples.removeFirst()
        }
        val loss=if(answered && samples.isNotEmpty()) samples.count{it<0}*100/samples.size else null
        slow=answered && samples.takeLastTwoBad()
        label=(if(hot) "⚠ " else "")+when {
            !connected -> "NET"
            loss==null || ms==null -> "WiFi "+(info?.rssi ?: "?")
            else -> (if(ms<0) "WiFi !" else "$ms ms")+" $loss%"
        }
        StreamLog.note("NET rssi="+info?.rssi+" MHz="+info?.frequency+" pingMs=$ms lossPct=$loss n="+samples.size+" batteryDeciC=$temp thermal=$thermal")
    }
    private fun java.util.ArrayDeque<Int>.takeLastTwoBad()=size>=2 && toList().takeLast(2).all{it<0 || it>180}
    fun close() {
        runCatching { lock?.let{if(it.isHeld) it.release()} }
        lock=null
    }
}
