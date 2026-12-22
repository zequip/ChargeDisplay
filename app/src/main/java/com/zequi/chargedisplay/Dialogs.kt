package com.zequi.chargedisplay

import android.app.Activity
import android.app.AlertDialog
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt

/** The two popup windows. */
object Dialogs {

    private const val BOOST_KEY = "pc_low_battery_fast_charge"

    /** Overheating limit (35-50 °C) and the "low battery boost" box. Opened by a long-press on the green bar. */
    fun showLimit(activity: Activity, settings: AppSettings) {
        val box = LinearLayout(activity)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(activity.dp(24), activity.dp(8), activity.dp(24), 0)

        val desc = TextView(activity)
        desc.text = "Warn me when the device reaches this temperature"
        desc.setTextColor(0xFFA9A9A9.toInt())
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        box.addView(desc)

        val big = TextView(activity)
        big.gravity = Gravity.CENTER
        big.setTextColor(Colors.RED)
        big.setTextSize(TypedValue.COMPLEX_UNIT_SP, 40f)
        big.setPadding(0, activity.dp(12), 0, activity.dp(4))
        box.addView(big)

        val seek = SeekBar(activity)
        seek.max = 15
        seek.progress = (settings.overheatC - 35f).roundToInt().coerceIn(0, 15)
        big.text = "${35 + seek.progress} °C"
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                big.text = "${35 + p} °C"
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        box.addView(seek)

        val labels = LinearLayout(activity)
        labels.orientation = LinearLayout.HORIZONTAL
        fun label(text: String, g: Int): TextView {
            val t = TextView(activity)
            t.text = text
            t.gravity = g
            t.setTextColor(Colors.GRAY)
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            t.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            return t
        }
        labels.addView(label("35 °C", Gravity.START))
        labels.addView(label("Default: ${Config.DEFAULT_OVERHEAT_C.roundToInt()} °C", Gravity.CENTER_HORIZONTAL))
        labels.addView(label("50 °C", Gravity.END))
        box.addView(labels)

        val boost = CheckBox(activity)
        boost.setTextColor(Colors.LIGHT)
        boost.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        boost.setPadding(activity.dp(8), activity.dp(16), 0, activity.dp(8))
        val boostBefore = SystemSettings.read(activity.contentResolver, BOOST_KEY) == "1"
        val shizukuOk = ShizukuHelper.isReady()
        boost.isChecked = boostBefore
        if (shizukuOk) {
            boost.text = "Enable low battery boost"
        } else {
            boost.text = "Enable low battery boost (needs Shizuku)"
            boost.isEnabled = false
        }
        box.addView(boost)

        AlertDialog.Builder(activity, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Overheating limit")
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                settings.overheatC = (35 + seek.progress).toFloat()
                if (shizukuOk && boost.isChecked != boostBefore) {
                    val v = if (boost.isChecked) 1 else 0
                    Thread {
                        ShizukuHelper.runShell("settings put secure $BOOST_KEY $v")
                        val ok = SystemSettings.read(activity.contentResolver, BOOST_KEY) == "$v"
                        activity.runOnUiThread {
                            Toast.makeText(
                                activity,
                                if (ok) "Saved" else "Couldn't change the low battery boost",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }.start()
                }
            }
            .show()
    }

    /** A small window with technical details. Opened by a long-press on the clock. */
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
