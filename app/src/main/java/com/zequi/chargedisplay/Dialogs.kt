package com.zequi.chargedisplay

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Build
import android.widget.ScrollView
import android.widget.TextView

/** The debug window. */
object Dialogs {
    /** A small window with technical details, easy to copy into a bug report. */
    fun showDebug(activity: Activity, text: String) {
        val tv = TextView(activity)
        tv.setTextIsSelectable(true)
        tv.textSize = 12f
        tv.setPadding(activity.dp(16), activity.dp(8), activity.dp(16), activity.dp(8))
        tv.text = text
        val sv = ScrollView(activity)
        sv.addView(tv)
        AlertDialog.Builder(activity, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Debug info")
            .setView(sv)
            .setPositiveButton("Close", null)
            .show()
    }
}

/** Collects the details that help when something goes wrong. */
object DebugInfo {
    fun build(context: Context, settings: AppSettings): String {
        val sb = StringBuilder()
        val version = try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        } catch (_: Exception) {
            "?"
        }
        sb.append("BatteryPeep ").append(version).append('\n')
        sb.append("Phone: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
            .append(", Android ").append(Build.VERSION.RELEASE)
            .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
        sb.append("Shizuku: ").append(ShizukuHelper.statusText()).append('\n')

        val r = BatteryReader(context).read(settings.notifyPercent)
        if (r != null) {
            sb.append("Battery: ").append(r.pct).append("%, status code ").append(r.status)
                .append(", plugged in: ").append(r.plugged).append('\n')
            sb.append("Power: ").append(BatteryReader.formatWatts(r.signedWatts))
                .append(", ").append(String.format(java.util.Locale.US, "%.1f", r.tempC)).append(" °C\n")
            sb.append("Health: ").append(r.health).append(", cycles: ").append(r.cycles).append('\n')
        }
        sb.append("Overheating limit: ").append(settings.overheatC.toInt()).append(" °C\n")
        sb.append("Notify at: ").append(settings.notifyPercent).append("%, ten more minutes: ")
            .append(settings.extraTenMinutes).append('\n')
        sb.append("Lock on unplug: ").append(settings.lockOnUnplug).append('\n')
        sb.append("Low battery boost setting: ")
            .append(SystemSettings.read(context.contentResolver, "pc_low_battery_fast_charge")).append('\n')
        sb.append("Xiaomi health setting: ")
            .append(SystemSettings.read(context.contentResolver, "pc_sec_user0_ui_soh")).append('\n')
        return sb.toString()
    }
}
