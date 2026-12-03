package edu.interview.data.adaptive

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import edu.interview.domain.model.RuntimeTelemetry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.ArrayDeque

/**
 * Data/Adaptive: Part C 状态监测器。
 * 实时监听网络连接事件，并采集电量、充电状态、温控等级与端侧/网络滑动均值。
 */
class RuntimeStateMonitor(private val context: Context) {

    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val batteryManager = context.getSystemService(BatteryManager::class.java)
    private val powerManager = context.getSystemService(PowerManager::class.java)

    private val recentRtt = ArrayDeque<Double>()
    private val recentLocalMs = ArrayDeque<Double>()
    private var simulatedLowBattery = false
    private var serverReachable = false

    private val _telemetry = MutableStateFlow(readSnapshot())
    val telemetry: StateFlow<RuntimeTelemetry> = _telemetry.asStateFlow()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            refresh()
        }

        override fun onLost(network: Network) {
            refresh()
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            refresh()
        }
    }

    fun start() {
        runCatching { connectivity.registerDefaultNetworkCallback(networkCallback) }
        refresh()
    }

    fun stop() {
        runCatching { connectivity.unregisterNetworkCallback(networkCallback) }
    }

    @Synchronized
    fun setSimulatedLowBattery(enabled: Boolean) {
        simulatedLowBattery = enabled
        refresh()
    }

    @Synchronized
    fun recordRttSample(rttMs: Double) {
        if (!rttMs.isFinite() || rttMs < 0.0) return
        serverReachable = true
        if (recentRtt.size >= WINDOW_SIZE) recentRtt.removeFirst()
        recentRtt.addLast(rttMs)
    }

    @Synchronized
    fun markServerUnreachable() {
        serverReachable = false
        recentRtt.clear()
    }

    @Synchronized
    fun recordLocalProcessingSample(ms: Double) {
        if (!ms.isFinite() || ms < 0.0) return
        if (recentLocalMs.size >= WINDOW_SIZE) recentLocalMs.removeFirst()
        recentLocalMs.addLast(ms)
    }

    @Synchronized
    fun refresh(): RuntimeTelemetry {
        val snapshot = readSnapshot()
        _telemetry.update { snapshot }
        return snapshot
    }

    private fun readSnapshot(): RuntimeTelemetry {
        val net = connectivity.activeNetwork
        val caps = net?.let { connectivity.getNetworkCapabilities(it) }
        val systemNetworkAvailable =
            caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true ||
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true ||
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true ||
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
        val networkAvailable = systemNetworkAvailable || serverReachable

        val batteryPct = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val isCharging = batteryManager.isCharging
        val thermal = if (Build.VERSION.SDK_INT >= 29) powerManager.currentThermalStatus else 0

        val avgRtt = if (recentRtt.isEmpty()) null else recentRtt.average()
        val avgLocal = if (recentLocalMs.isEmpty()) null else recentLocalMs.average()

        return RuntimeTelemetry(
            timestampMs = SystemClock.elapsedRealtime(),
            networkAvailable = networkAvailable,
            rttMs = avgRtt,
            batteryPct = batteryPct,
            isCharging = isCharging,
            thermalStatus = thermal,
            localAvgMs = avgLocal,
            simulatedLowBattery = simulatedLowBattery
        )
    }

    companion object {
        private const val WINDOW_SIZE = 5
    }
}
