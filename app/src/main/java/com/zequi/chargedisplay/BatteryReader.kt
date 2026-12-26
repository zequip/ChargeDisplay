package com.zequi.chargedisplay

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Everything the app knows about the battery at one moment. */
class Reading(
    val pct: Int,
    val plugged: Boolean,
    val status: Int,
    val tempC: Float,
    val volts: Float,
    val amps: Float,            // size of the current, always positive
    val signedAmps: Float,      // negative while the battery is draining (not plugged in)
    val watts: Float,           // size of the power, always positive
    val signedWatts: Float,
    val isFull: Boolean,
    val health: String,
    val cycles: String,
    val minutesToFull: Int      // -1 when unknown
)

/** Reads the battery. All the guessing about this phone's quirks lives here. */
class BatteryReader(private val context: Context) {
    private var avgAmps = 0f
    private var healthPercent: Int? = null
    private var healthReadAt = 0L
    private var standardHealthOk = Build.VERSION.SDK_INT >= 34

    /** @param targetPct the level the user wants to reach; the time estimate counts down to it */
    fun read(targetPct: Int): Reading? {
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager

        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val pct = if (level >= 0 && scale > 0) (level * 100f / scale).roundToInt() else 0
        val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val tempC = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
        val volts = i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) / 1000f

        // Some phones report the current in microamps, others in milliamps, and the sign varies
        val rawInt = try {
            bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        } catch (_: Exception) {
            Int.MIN_VALUE
        }
        val raw = if (rawInt == Int.MIN_VALUE) 0f else abs(rawInt.toFloat())
        val amps = if (raw > 20000f) raw / 1_000_000f else raw / 1000f
        val watts = volts * amps
        avgAmps = if (avgAmps == 0f) amps else avgAmps * 0.9f + amps * 0.1f

        val isFull = plugged && (status == BatteryManager.BATTERY_STATUS_FULL || pct >= 100)

        return Reading(
            pct = pct,
            plugged = plugged,
            status = status,
            tempC = tempC,
            volts = volts,
            amps = amps,
            signedAmps = if (plugged) amps else -amps,
            watts = watts,
            signedWatts = if (plugged) watts else -watts,
            isFull = isFull,
            health = healthText(bm, i),
            cycles = cyclesText(i),
            minutesToFull = if (plugged && !isFull) minutesToTarget(bm, pct, targetPct) else -1
        )
    }

    // -- Health ---------------------------------------------------------------

    private fun healthText(bm: BatteryManager, i: Intent): String {
        val now = SystemClock.elapsedRealtime()
        if (healthReadAt == 0L || now - healthReadAt > 60_000L) {
            healthReadAt = now
            // Xiaomi/HyperOS keeps its own battery health % in a system setting that any app can read
            val p = SystemSettings.read(context.contentResolver, "pc_sec_user0_ui_soh")?.toIntOrNull()
            healthPercent = if (p != null && p in 1..100) p else null
        }
        healthPercent?.let { return "$it%" }
        // Other phones: the standard Android 14+ value, if the phone provides it
        if (standardHealthOk) {
            try {
                val h = bm.getIntProperty(10) // 10 = BATTERY_PROPERTY_STATE_OF_HEALTH
                if (h in 1..100) return "$h%"
            } catch (_: Exception) {
            }
            standardHealthOk = false
        }
        // Last resort: the status word
        return when (i.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Overvolt"
            else -> "—"
        }
    }

    private fun cyclesText(i: Intent): String {
        if (Build.VERSION.SDK_INT >= 34) {
            val c = i.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1)
            if (c > 0) return "$c"
        }
        return "—"
    }

    // -- Time to the chosen level ------------------------------------------------

    private fun minutesToTarget(bm: BatteryManager, pct: Int, target: Int): Int {
        if (pct >= target) return -1
        // Our own estimate first: from the remaining charge and the current
        val counter = try {
            bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        } catch (_: Exception) {
            Int.MIN_VALUE
        }
        val own = estimateMinutes(pct, target, counter, avgAmps)
        if (own > 0) return own
        // The phone's own estimate (it is for 100%), only when it is believable
        // (HyperOS has been seen giving hundreds of hours)
        if (target >= 100 && Build.VERSION.SDK_INT >= 28) {
            val ms = try { bm.computeChargeTimeRemaining() } catch (_: Exception) { -1L }
            if (ms > 0) {
                val minutes = (ms / 60000L).toInt()
                if (minutes in 1..360) return minutes
            }
        }
        return -1
    }

    /** Rough time to reach `target`. Charging slows down above 80%, so that part is counted as slower. */
    private fun estimateMinutes(pct: Int, target: Int, counterUah: Int, amps: Float): Int {
        if (pct <= 0 || pct >= target || counterUah <= 0 || amps < 0.2f) return -1
        val fullUah = counterUah / (pct / 100f)
        val p = pct / 100f
        val t = target / 100f
        val fast = maxOf(0f, minOf(t, 0.8f) - p) * fullUah
        val slow = maxOf(0f, t - maxOf(p, 0.8f)) * fullUah
        val ua = amps * 1_000_000f
        val slowCurrent = if (pct >= 80) ua * 0.7f else ua * 0.5f
        val minutes = ((fast / ua) + (slow / slowCurrent)) * 60f
        return if (minutes in 1f..1440f) minutes.roundToInt() else -1
    }

    companion object {
        fun formatMinutes(total: Int): String =
            if (total < 60) "${total}m" else "${total / 60}h ${total % 60}m"

        fun formatWatts(w: Float): String =
            String.format(Locale.getDefault(), "%.1f W", if (abs(w) < 0.05f) 0f else w)
    }
}
