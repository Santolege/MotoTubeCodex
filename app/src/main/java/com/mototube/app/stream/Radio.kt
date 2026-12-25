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
    @Volatile var peakPing = -1
        private set
    private var answered=false
    var hot=false
        private set
    var label=""
        private set
    var available = true
        private set
    var validated = false
        private set
    private var route: Network? = null
    private var transport = "NET"
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var closed = false
    private var diagnostic = false

    // Default network only. An unvalidated LAN can still host a local RTMP server.
    // Fall back to polling on API 23 and when callback registration fails.
    fun refresh(): Boolean {
        if (closed) return false
        val network = try { net.activeNetwork } catch (_: SecurityException) { return false }
        val caps = network?.let { runCatching { net.getNetworkCapabilities(it) }.getOrNull() }
        validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val kind = when {
            network == null -> "OFFLINE"
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true -> "VPN"
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "WiFi"
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "Mobile"
            else -> "NET"
        }
        val switched = route != null && network != null && route != network
        if (route != network || transport != kind) {
            StreamLog.note("ROUTE $transport -> $kind")
            label = kind
        }
        route = network
        transport = kind
        available = network != null
        if (kind == "WiFi" && lock == null) {
            lock = runCatching {
                wifi?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF,"MotoTube:stream")?.apply { acquire() }
            }.getOrNull()
        } else if (kind != "WiFi") releaseLock()
        return switched
    }

    fun start(scope: CoroutineScope, diagnostic: Boolean = false, onChange: () -> Unit = {}) {
        this.diagnostic = diagnostic
        refresh()
        if (!diagnostic && Build.VERSION.SDK_INT >= 24) {
            val cb = object : ConnectivityManager.NetworkCallback() {
                private fun changed() { scope.launch(Dispatchers.Main) { if (!closed) onChange() } }
                override fun onAvailable(network: Network) = changed()
                override fun onLost(network: Network) = changed()
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = changed()
            }
            runCatching { net.registerDefaultNetworkCallback(cb) }
                .onSuccess { callback = cb }
                .onFailure { StreamLog.note("ROUTE polling") }
        }
        scope.launch {
            while (isActive && !closed) {
                try {
                    if (diagnostic) refresh()
                    measure()
                } catch(e:CancellationException) { throw e }
                catch(_:Exception) { label=transport }
                delay(4000)
            }
        }
    }
    private suspend fun measure() {
        val network=route
        val connected=transport=="WiFi"
        val info=if(connected) runCatching { wifi?.connectionInfo }.getOrNull() else null
        val addr=if(diagnostic && connected && network != null) net.getLinkProperties(network)?.routes?.firstOrNull {
            it.isDefaultRoute && it.gateway is Inet4Address && it.gateway?.isSiteLocalAddress==true
        }?.gateway?.hostAddress.orEmpty() else ""
        if(gateway!=addr) { gateway=addr; samples.clear(); answered=false }
        val thermal=if(Build.VERSION.SDK_INT>=29) power.currentThermalStatus else -1
        val temp=app.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,-1) ?: -1
        hot=MemoryCheck.thermal.sample(SystemClock.elapsedRealtime(), thermal, temp) >= Heat.HOT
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
            if(ms>=0) { answered=true; peakPing=maxOf(peakPing,ms) }
            samples.addLast(ms)
            if(samples.size>10) samples.removeFirst()
        }
        val loss=if(answered && samples.isNotEmpty()) samples.count{it<0}*100/samples.size else null
        label=(if(hot) "⚠ " else "")+when {
            !connected -> transport
            loss==null || ms==null -> "WiFi "+(info?.rssi ?: "?")
            else -> (if(ms<0) "WiFi !" else "$ms ms")+" $loss%"
        }
        StreamLog.note("NET rssi="+info?.rssi+" MHz="+info?.frequency+" pingMs=$ms lossPct=$loss n="+samples.size+" batteryDeciC=$temp thermal=$thermal")
    }
    fun close() {
        closed = true
        callback?.let { runCatching { net.unregisterNetworkCallback(it) } }
        callback = null
        releaseLock()
    }
    private fun releaseLock() {
        runCatching { lock?.let{if(it.isHeld) it.release()} }
        lock=null
    }
}
