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
