package com.zequi.chargedisplay

/** What the screen is showing. */
enum class Mode { WAITING, CHARGING, TOP_SPEED, DONE, HEAT }

/** What should happen after the latest reading. */
class Decision(
    val mode: Mode,
    val playFullSound: Boolean,
    val playOverheatSound: Boolean,
    val turnScreenOff: Boolean
)

/** The rules: when it counts as overheating, top speed, fully charged, and when the sounds play. No Android code here. */
class ChargeLogic {
    private var fullSince = 0L
    private var fullSoundPlayed = false
    private var fullSoundAt = 0L
    private var screenOffDone = false
    private var overheating = false
    private var overheatSoundPlayed = false
    private var topSpeed = false

    /** True once the "fully charged" sequence has let the screen go off. */
    val screenOffFinished: Boolean get() = screenOffDone

    /**
     * @param charging true once the phone has been plugged in since the app opened
     * @param nowMs a clock in milliseconds that only moves forward
     */
    fun decide(r: Reading, charging: Boolean, overheatLimit: Float, nowMs: Long): Decision {
        var playFull = false
        var playHeat = false
        var screenOff = false

        // Sound once, 10 minutes after fully charged; screen off 5 minutes after that
        if (r.isFull) {
            if (fullSince == 0L) fullSince = nowMs
            if (!fullSoundPlayed && nowMs - fullSince >= Config.FULL_SOUND_DELAY_MS) {
                fullSoundPlayed = true
                fullSoundAt = nowMs
                playFull = true
            }
            if (fullSoundPlayed && !screenOffDone && nowMs - fullSoundAt >= Config.SCREEN_OFF_AFTER_SOUND_MS) {
                screenOffDone = true
                screenOff = true
            }
        } else {
            fullSince = 0L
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

        val done = fullSoundPlayed && r.isFull
        val mode = when {
            !charging -> Mode.WAITING
            overheating -> Mode.HEAT
            done -> Mode.DONE
            topSpeed -> Mode.TOP_SPEED
            else -> Mode.CHARGING
        }
        return Decision(mode, playFull, playHeat, screenOff)
    }
}
