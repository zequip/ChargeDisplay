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

/** The rules: when it counts as overheating, top speed, fully charged, and when the sounds play. No Android code here. */
class ChargeLogic {
    private var fullSince = 0L
    private var fullSoundPlayed = false
    private var overheating = false
    private var overheatSoundPlayed = false
    private var topSpeed = false

    /** True once the "fully charged" sound has played: from then on the phone's own screen timeout applies. */
    val screenReleased: Boolean get() = fullSoundPlayed

    /**
     * @param charging true once the phone has been plugged in since the app opened
     * @param nowMs a clock in milliseconds that only moves forward
     */
    fun decide(r: Reading, charging: Boolean, overheatLimit: Float, nowMs: Long): Decision {
        var playFull = false
        var playHeat = false
        var release = false

        // Sound once, 10 minutes after fully charged. After it, the screen may go off at the phone's own timeout.
        if (r.isFull) {
            if (fullSince == 0L) fullSince = nowMs
            if (!fullSoundPlayed && nowMs - fullSince >= Config.FULL_SOUND_DELAY_MS) {
                fullSoundPlayed = true
                playFull = true
                release = true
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
        return Decision(mode, playFull, playHeat, release)
    }
}
