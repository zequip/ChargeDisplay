package com.zequi.chargedisplay

/** What the screen is showing. */
enum class Mode { WAITING, CHARGING, TOP_SPEED, DONE, HEAT }

/** What should happen after the latest reading. */
class Decision(
    val mode: Mode,
    val playFullSound: Boolean,
    val playOverheatSound: Boolean,
    val releaseScreen: Boolean   // stop keeping the screen awake; the phone's own screen timeout takes over
)

/** The rules: when it counts as overheating, top speed, charging done, and when the sounds play. No Android code here. */
class ChargeLogic {
    private var reachedSince = 0L
    private var notified = false
    private var overheating = false
    private var overheatSoundPlayed = false
    private var topSpeed = false

    /** True once the "you can unplug" notification has happened: from then on the phone's own screen timeout applies. */
    val screenReleased: Boolean get() = notified

    /** Time left of the extra ten minutes, or 0 when no countdown is running. */
    fun extraLeftMs(notifyPercent: Int, extraCharge: Boolean, nowMs: Long): Long {
        if (notified || reachedSince == 0L || notifyPercent < 100 || !extraCharge) return 0L
        return (Config.EXTRA_CHARGE_MS - (nowMs - reachedSince)).coerceAtLeast(0L)
    }

    /**
     * @param charging true once the phone has been plugged in since the app opened
     * @param notifyPercent the level (80-100) where the "you can unplug" notification should happen
     * @param extraCharge at 100% only: wait ten more minutes before the notification
     * @param nowMs a clock in milliseconds that only moves forward
     */
    fun decide(
        r: Reading,
        charging: Boolean,
        overheatLimit: Float,
        notifyPercent: Int,
        extraCharge: Boolean,
        nowMs: Long
    ): Decision {
        var playFull = false
        var playHeat = false
        var release = false

        // The chosen level was reached (at 100% that means the phone says "full")
        val reached = r.plugged && (if (notifyPercent >= 100) r.isFull else r.pct >= notifyPercent)
        if (reached) {
            if (reachedSince == 0L) reachedSince = nowMs
            val wait = if (notifyPercent >= 100 && extraCharge) Config.EXTRA_CHARGE_MS else 0L
            if (!notified && nowMs - reachedSince >= wait) {
                notified = true
                playFull = true
                release = true
            }
        } else {
            reachedSince = 0L
        }

        // Overheating alarm at the limit you chose, with a margin so it doesn't flicker
        if (r.tempC >= overheatLimit) {
            overheating = true
        } else if (r.tempC < overheatLimit - Config.OVERHEAT_MARGIN_C) {
            overheating = false
        }
        if (overheating) {
            if (r.plugged && !overheatSoundPlayed) {
                overheatSoundPlayed = true
                playHeat = true
            }
        } else {
            overheatSoundPlayed = false
        }

        // "Top speed" charging is detected by the charging power
        if (r.watts >= Config.TOP_SPEED_ON_W) {
            topSpeed = true
        } else if (r.watts < Config.TOP_SPEED_OFF_W) {
            topSpeed = false
        }

        val done = notified && reached
        val mode = when {
            !charging -> Mode.WAITING
            overheating -> Mode.HEAT
            done -> Mode.DONE
            topSpeed -> Mode.TOP_SPEED
            else -> Mode.CHARGING
        }
        return Decision(mode, playFull, playHeat, release)
    }
}
