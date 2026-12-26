package com.zequi.chargedisplay

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt

/** The settings page. Every change is saved right away. */
class SettingsActivity : Activity() {

    private lateinit var settings: AppSettings
    private var applying = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = AppSettings(this)
        // Opening this page counts as having seen the newest settings
        settings.seenSettingsVersion = Config.SETTINGS_VERSION
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(24), dp(12), dp(24), dp(40))

        // Header
        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        val back = text("←", 30f, Colors.LIGHT)
        back.setPadding(dp(4), dp(8), dp(20), dp(8))
        back.setOnClickListener { finish() }
        header.addView(back)
        header.addView(text("Settings", 28f, Color.WHITE))
        col.addView(header)

        addDisplay(col)
        addOverheat(col)
        addNotify(col)
        addPhoneOptions(col)
        addFooter(col)

        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Color.BLACK)
        scroll.addView(col)
        setContentView(scroll)
    }

    // ----------------------------------------------------------------------
    // Sections
    // ----------------------------------------------------------------------
    private fun addDisplay(col: LinearLayout) {
        section(col, "Display")
        val dim = checkbox("Open at lowest brightness")
        dim.isChecked = settings.lowestBrightness
        dim.setOnCheckedChangeListener { _, checked -> settings.lowestBrightness = checked }
        col.addView(dim)
        col.addView(text("When unticked, the app follows your phone's brightness setting.", 13f, Colors.GRAY))
    }

    private fun addOverheat(col: LinearLayout) {
        section(col, "Overheating limit")
        col.addView(text("Warn me when the device reaches this temperature", 14f, 0xFFA9A9A9.toInt()))
        val big = bigValue(Colors.RED)
        val seek = SeekBar(this)
        seek.max = 15
        seek.progress = (settings.overheatC - 35f).roundToInt().coerceIn(0, 15)
        big.text = "${35 + seek.progress} °C"
        seek.setOnSeekBarChangeListener(listener { p ->
            big.text = "${35 + p} °C"
            settings.overheatC = (35 + p).toFloat()
        })
        col.addView(big)
        col.addView(seek)
        col.addView(labelsRow("35 °C", "Default: ${Config.DEFAULT_OVERHEAT_C.roundToInt()} °C", "50 °C"))
    }

    private fun addNotify(col: LinearLayout) {
        section(col, "Charging done")
        col.addView(
            text(
                "Play the sound and show \"You can now unplug your device\" when the battery reaches this level. " +
                    "The \"Full in\" time counts down to it.",
                14f, 0xFFA9A9A9.toInt()
            )
        )
        val big = bigValue(Colors.GREEN)
        val seek = SeekBar(this)
        seek.max = 20
        seek.progress = (settings.notifyPercent - 80).coerceIn(0, 20)
        big.text = "${80 + seek.progress}%"

        val extra = checkbox("Charge for ten more minutes")
        extra.isChecked = settings.extraTenMinutes
        extra.visibility = if (seek.progress == 20) View.VISIBLE else View.GONE
        extra.setOnCheckedChangeListener { _, checked -> settings.extraTenMinutes = checked }

        seek.setOnSeekBarChangeListener(listener { p ->
            big.text = "${80 + p}%"
            settings.notifyPercent = 80 + p
            extra.visibility = if (p == 20) View.VISIBLE else View.GONE
        })
        col.addView(big)
        col.addView(seek)
        col.addView(labelsRow("80%", "Default: ${Config.DEFAULT_NOTIFY_PERCENT}%", "100%"))
        col.addView(extra)
    }

    private fun addPhoneOptions(col: LinearLayout) {
        section(col, "Shizuku options")
        val ready = ShizukuHelper.isReady()
        if (!ready) {
            col.addView(text("Shizuku is not running or not allowed, so these two are switched off.", 14f, 0xFFA9A9A9.toInt()))
        }

        val boost = checkbox("Enable low battery boost")
        boost.isChecked = SystemSettings.read(contentResolver, BOOST_KEY) == "1"
        boost.isEnabled = ready
        boost.setOnCheckedChangeListener { _, checked ->
            if (applying) return@setOnCheckedChangeListener
            val v = if (checked) 1 else 0
            Thread {
                ShizukuHelper.runShell("settings put secure $BOOST_KEY $v")
                val ok = SystemSettings.read(contentResolver, BOOST_KEY) == "$v"
                runOnUiThread {
                    if (!ok) {
                        Toast.makeText(this, "Couldn't change the low battery boost", Toast.LENGTH_SHORT).show()
                        applying = true
                        boost.isChecked = !checked
                        applying = false
                    }
                }
            }.start()
        }
        col.addView(boost)

        val lock = checkbox("Lock the phone when unplugged")
        lock.isChecked = settings.lockOnUnplug
        lock.isEnabled = ready
        lock.setOnCheckedChangeListener { _, checked -> settings.lockOnUnplug = checked }
        col.addView(lock)
        col.addView(
            text(
                "Turns the screen off when you unplug. Your phone then locks the way it normally does after the screen goes off.",
                13f, Colors.GRAY
            )
        )
    }

    private fun addFooter(col: LinearLayout) {
        section(col, "About")
        val debug = Button(this)
        debug.text = "Show debug info"
        debug.setOnClickListener { Dialogs.showDebug(this, DebugInfo.build(this, settings)) }
        col.addView(debug)
        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (_: Exception) {
            "?"
        }
        val v = text("BatteryPeep $version", 13f, Colors.GRAY)
        v.setPadding(0, dp(12), 0, 0)
        col.addView(v)
    }

    // ----------------------------------------------------------------------
    // Small building blocks
    // ----------------------------------------------------------------------
    private fun text(t: String, sp: Float, color: Int): TextView {
        val v = TextView(this)
        v.text = t
        v.setTextColor(color)
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        return v
    }

    private fun section(col: LinearLayout, title: String) {
        val v = text(title, 18f, Colors.GREEN)
        v.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        v.setPadding(0, dp(32), 0, dp(6))
        col.addView(v)
    }

    private fun bigValue(color: Int): TextView {
        val v = text("", 40f, color)
        v.gravity = Gravity.CENTER
        v.setPadding(0, dp(12), 0, dp(4))
        return v
    }

    private fun checkbox(label: String): CheckBox {
        val c = CheckBox(this)
        c.text = label
        c.setTextColor(Colors.LIGHT)
        c.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        c.setPadding(dp(8), dp(12), 0, dp(12))
        return c
    }

    private fun labelsRow(left: String, middle: String, right: String): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        fun cell(t: String, g: Int): TextView {
            val v = text(t, 12f, Colors.GRAY)
            v.gravity = g
            v.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            return v
        }
        row.addView(cell(left, Gravity.START))
        row.addView(cell(middle, Gravity.CENTER_HORIZONTAL))
        row.addView(cell(right, Gravity.END))
        return row
    }

    private fun listener(onChange: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
            onChange(p)
        }
        override fun onStartTrackingTouch(s: SeekBar?) {}
        override fun onStopTrackingTouch(s: SeekBar?) {}
    }

    private companion object {
        const val BOOST_KEY = "pc_low_battery_fast_charge"
    }
}
