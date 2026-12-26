package com.zequi.chargedisplay

/** Easy-to-tweak settings. */
object Config {
    const val DIM_BRIGHTNESS = 0f                              // 0.0 (lowest) - 1.0 screen brightness while the app is open
    const val EXTRA_CHARGE_MS = 10 * 60 * 1000L                // "charge for ten more minutes" after reaching 100%
    const val PIXEL_SHIFT_DP = 10                              // AMOLED burn-in protection, shifts the layout every minute
    const val CLOCK_SIZE_RATIO = 0.42f                         // clock text size as a fraction of screen width
    const val CLOCK_LINE = 0.92f                               // distance between the two clock rows, as a fraction of the text size
    const val SPIN_MS = 350L                                   // how long the elements take to spin upright after turning the phone
    const val GEAR_VISIBLE_MS = 5000L                          // how long the settings gear stays after a tap

    const val DEFAULT_OVERHEAT_C = 42f                         // default overheating limit
    const val OVERHEAT_MARGIN_C = 2f                           // the overheating state ends this many degrees below the limit
    const val DEFAULT_NOTIFY_PERCENT = 100                     // default level for the "you can unplug" notification
    const val TOP_SPEED_ON_W = 40f                             // "top speed" look above this charging power
    const val TOP_SPEED_OFF_W = 32f                            // and back to normal below this

    /** Raise this number whenever an update adds a new setting: the settings page then opens by itself once. */
    const val SETTINGS_VERSION = 1
}

object Colors {
    const val GREEN = 0xFF97C459.toInt()
    const val RED = 0xFFE24B4A.toInt()
    const val YELLOW = 0xFFF2C14E.toInt()
    const val LIGHT = 0xFFD0D0D0.toInt()
    const val SOFT = 0xFFD6D6D6.toInt()
    const val GRAY = 0xFF777777.toInt()
    const val DARK_GRAY = 0xFF555555.toInt()
    const val DARK_RED = 0xFF7A2E2D.toInt()
}
