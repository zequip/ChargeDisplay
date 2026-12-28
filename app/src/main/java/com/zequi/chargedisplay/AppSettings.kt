package com.zequi.chargedisplay

import android.content.ContentResolver
import android.content.Context
import android.provider.Settings

/** The settings this app saves on the phone. */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Temperature (°C) where the overheating alarm and warning start. */
    var overheatC: Float
        get() = prefs.getFloat("overheat_c", Config.DEFAULT_OVERHEAT_C)
        set(value) {
            prefs.edit().putFloat("overheat_c", value).apply()
        }

    /** Battery level (80-100) where the "you can unplug" notification and sound happen. */
    var notifyPercent: Int
        get() = prefs.getInt("notify_percent", Config.DEFAULT_NOTIFY_PERCENT)
        set(value) {
            prefs.edit().putInt("notify_percent", value).apply()
        }

    /** At 100%: charge for ten more minutes before the notification. */
    var extraTenMinutes: Boolean
        get() = prefs.getBoolean("extra_ten_minutes", true)
        set(value) {
            prefs.edit().putBoolean("extra_ten_minutes", value).apply()
        }

    /** Turn the screen off when the charger is unplugged, so the lock screen takes over. */
    var lockOnUnplug: Boolean
        get() = prefs.getBoolean("lock_on_unplug", false)
        set(value) {
            prefs.edit().putBoolean("lock_on_unplug", value).apply()
        }

    /** Dim the screen as far as possible while the app is open. Off: follow the phone's brightness. */
    var lowestBrightness: Boolean
        get() = prefs.getBoolean("lowest_brightness", false)
        set(value) {
            prefs.edit().putBoolean("lowest_brightness", value).apply()
        }

    /** The live graph along the bottom edge. */
    var showGraph: Boolean
        get() = prefs.getBoolean("show_graph", true)
        set(value) {
            prefs.edit().putBoolean("show_graph", value).apply()
        }

    /** The newest settings version the user has seen (see Config.SETTINGS_VERSION). */
    var seenSettingsVersion: Int
        get() = prefs.getInt("seen_settings_version", 0)
        set(value) {
            prefs.edit().putInt("seen_settings_version", value).apply()
        }
}

/** Reads a phone setting by name. Looks in all three system tables; every app may read them. */
object SystemSettings {
    fun read(resolver: ContentResolver, key: String): String? {
        try { Settings.Global.getString(resolver, key)?.let { return it } } catch (_: Exception) {}
        try { Settings.Secure.getString(resolver, key)?.let { return it } } catch (_: Exception) {}
        try { Settings.System.getString(resolver, key)?.let { return it } } catch (_: Exception) {}
        return null
    }
}
