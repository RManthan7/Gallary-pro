package com.amoled.gallery.util

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Lightweight runtime guard keeping scrolling locked at 60/120fps on mid/low-RAM devices:
 * - Pauses background AI indexing while the user is actively scrolling/flinging (bounded timeout prevents deadlocks).
 * - Throttles work under Power Saver, low battery (<15% unplugged), or thermal stress.
 * - Lowers worker thread priority to THREAD_PRIORITY_BACKGROUND.
 */
object DevicePerfGuard {

    private val _isScrolling = MutableStateFlow(false)

    fun setScrolling(scrolling: Boolean) {
        if (_isScrolling.value != scrolling) {
            _isScrolling.value = scrolling
        }
    }

    fun isScrolling(): Boolean = _isScrolling.value

    fun lowerThreadPriority() {
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
    }

    fun isThermalOrBatteryConstrained(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (pm != null) {
            if (pm.isPowerSaveMode) return true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                if (pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE) return true
            }
        }
        val batteryIntent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        if (batteryIntent != null) {
            val status = batteryIntent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            if (!charging) {
                val level = batteryIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = batteryIntent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                if (level >= 0 && (level * 100f / scale) < 15f) return true
            }
        }
        return false
    }

    /**
     * Suspends briefly until scrolling stops (max 1.8s so leaving a screen mid-fling can never deadlock scans)
     * and applies a tiny thermal/battery yield if needed.
     */
    suspend fun awaitSmoothWindow(context: Context) {
        if (_isScrolling.value) {
            val settled = withTimeoutOrNull(1800L) {
                _isScrolling.first { !it }
                true
            } ?: false
            if (!settled) {
                _isScrolling.value = false
            } else {
                delay(120L)
            }
        }
        if (isThermalOrBatteryConstrained(context)) {
            delay(150L)
        }
    }
}
