package com.zequi.chargedisplay

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.format.DateFormat
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * BatteryPeep: the always-on charging screen. This file only connects the pieces:
 *   BatteryReader -> ChargeLogic -> Screen (what you see) + Placement (where it goes) + Sounds
 */
class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private val logic = ChargeLogic()
    private lateinit var settings: AppSettings
    private lateinit var reader: BatteryReader
    private lateinit var sounds: Sounds
    private lateinit var screen: Screen
    private lateinit var placement: Placement
    private var shizuku: ShizukuHelper? = null

    private lateinit var hourFmt: SimpleDateFormat
    private val minuteFmt = SimpleDateFormat("mm", Locale.getDefault())
    private val dateFmt = SimpleDateFormat("MMM d, EEE", Locale.getDefault())

    private var wasPlugged = false
    private var chargingShown = false     // true once the phone has been plugged in since the app opened
    private var failed = false
    private var lastReading: Reading? = null

    /** Listens for plug/unplug even while the screen is locked, so the app can close itself afterwards. */
    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_POWER_CONNECTED -> wasPlugged = true
                Intent.ACTION_POWER_DISCONNECTED -> if (wasPlugged) finishAndRemoveTask()
            }
        }
    }

    /** Places everything again when the window or a section changes size (turning the phone, "9 W" becoming "10 W"). */
    private val relayout = View.OnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
        if (!failed && ((r - l) != (oldR - oldL) || (b - t) != (oldB - oldT))) placement.update()
    }

    // ----------------------------------------------------------------------
    // Start and stop
    // ----------------------------------------------------------------------
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            setup()
        } catch (e: Throwable) {
            showError(e)
        }
    }

    private fun setup() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val lp = window.attributes
        lp.screenBrightness = Config.DIM_BRIGHTNESS
        // Turning the phone switches instantly; the elements then spin upright by themselves
        lp.rotationAnimation = WindowManager.LayoutParams.ROTATION_ANIMATION_JUMPCUT
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        window.attributes = lp

        // Stay visible above the lock screen while the phone is locked (HyperOS may ask for the "Show on lock screen" permission)
        if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(true)

        setContentView(R.layout.activity_main)
        hideSystemBars()

        settings = AppSettings(this)
        reader = BatteryReader(this)
        sounds = Sounds(this)
        screen = Screen(this)
        placement = Placement(this, screen)

        hourFmt = SimpleDateFormat(
            if (DateFormat.is24HourFormat(this)) "HH" else "hh",
            Locale.getDefault()
        )

        // Long-press the green bar for the settings, the clock for the debug window
        val openLimit = View.OnLongClickListener { Dialogs.showLimit(this, settings); true }
        for (v in listOf<View>(screen.pctText, screen.wattText, screen.boltBox)) v.setOnLongClickListener(openLimit)
        screen.clockBlock.setOnLongClickListener { Dialogs.showDebug(this, debugText()); true }

        for (v in screen.layoutViews) v.addOnLayoutChangeListener(relayout)

        shizuku = ShizukuHelper(this)
        shizuku?.start()

        val filter = IntentFilter()
        filter.addAction(Intent.ACTION_POWER_CONNECTED)
        filter.addAction(Intent.ACTION_POWER_DISCONNECTED)
        ContextCompat.registerReceiver(this, powerReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onResume() {
        super.onResume()
        if (failed) return
        // After a double tap turned the screen off, keep it on again once it wakes (unless the "fully charged" sound already played)
        if (chargingShown && !logic.screenReleased) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        handler.post(tick)
        handler.postDelayed(pixelShift, 60_000L)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
        handler.removeCallbacks(pixelShift)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::screen.isInitialized) screen.stopAnimations()
        if (::sounds.isInitialized) sounds.release()
        shizuku?.stop()
        try { unregisterReceiver(powerReceiver) } catch (_: Exception) {}
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        val c = WindowInsetsControllerCompat(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
    }

    /** Shows the error on screen (selectable text) instead of crashing, so it can be reported. */
    private fun showError(e: Throwable) {
        failed = true
        handler.removeCallbacksAndMessages(null)
        val tv = TextView(this)
        tv.text = "BatteryPeep error:\n\n" + android.util.Log.getStackTraceString(e)
        tv.setTextColor(0xFFFFFFFF.toInt())
        tv.textSize = 12f
        tv.setTextIsSelectable(true)
        tv.setPadding(dp(16), dp(48), dp(16), dp(16))
        val sv = ScrollView(this)
        sv.setBackgroundColor(0xFF000000.toInt())
        sv.addView(tv)
        setContentView(sv)
    }

    // ----------------------------------------------------------------------
    // Main loop, once per second
    // ----------------------------------------------------------------------
    private val tick = object : Runnable {
        override fun run() {
            try {
                update()
            } catch (e: Throwable) {
                showError(e)
                return
            }
            handler.postDelayed(this, 1000L)
        }
    }

    /** AMOLED burn-in protection: nudges everything a few pixels every minute. */
    private val pixelShift = object : Runnable {
        override fun run() {
            val max = dp(Config.PIXEL_SHIFT_DP)
            screen.shiftLayer.animate()
                .translationX(Random.nextInt(-max, max + 1).toFloat())
                .translationY(Random.nextInt(-max, max + 1).toFloat())
                .setDuration(1500L)
                .start()
            handler.postDelayed(this, 60_000L)
        }
    }

    private fun update() {
        val now = Date()
        screen.setClock(dateFmt.format(now), hourFmt.format(now), minuteFmt.format(now))

        val r = reader.read() ?: return
        lastReading = r
        screen.setPercent(r.pct)

        // Unplugged after having been plugged: close and leave no trace
        if (!r.plugged && wasPlugged) {
            finishAndRemoveTask()
            return
        }
        if (r.plugged) {
            wasPlugged = true
            if (!chargingShown) showCharging()
        }

        val fullIn = when {
            !chargingShown -> "waiting"
            r.isFull -> "Full"
            r.minutesToFull > 0 -> "~" + BatteryReader.formatMinutes(r.minutesToFull)
            else -> "—"
        }
        screen.setInfo(
            fullIn = fullIn,
            temp = String.format(Locale.getDefault(), "%.1f °C", r.tempC),
            tempHot = r.tempC >= settings.overheatC,
            volts = String.format(Locale.getDefault(), "%.1f V", r.volts),
            current = "${(r.signedAmps * 1000f).roundToInt()} mA",
            health = r.health,
            cycles = r.cycles
        )
        if (chargingShown) screen.pushGraph(r.amps, r.tempC)

        val d = logic.decide(r, chargingShown, settings.overheatC, SystemClock.elapsedRealtime())
        if (d.playFullSound) {
            sounds.play("battery_full", RingtoneManager.TYPE_NOTIFICATION, AudioAttributes.USAGE_NOTIFICATION)
        }
        if (d.playOverheatSound) {
            sounds.play("overheat", RingtoneManager.TYPE_ALARM, AudioAttributes.USAGE_ALARM)
        }
        if (d.releaseScreen) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        if (screen.applyMode(d.mode)) placement.update()
        screen.setWatts(
            when (d.mode) {
                Mode.DONE -> "Full"
                Mode.HEAT -> String.format(Locale.getDefault(), "%.1f °C", r.tempC)
                else -> BatteryReader.formatWatts(r.signedWatts)
            }
        )
    }

    /** The phone was just plugged in. */
    private fun showCharging() {
        chargingShown = true
        // From now on the screen stays on; while unplugged it follows the normal screen timeout
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        screen.startCharging()
        placement.slideGraphIn(200L)
    }

    // ----------------------------------------------------------------------
    // Screen off: double tap
    // ----------------------------------------------------------------------
    private val gestures by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                doubleTapSleep()
                return true
            }
        })
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (!failed) gestures.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    /** Double tap turns the screen off right away, so the phone's own screen-off charging boost can kick in. */
    private fun doubleTapSleep() {
        if (!ShizukuHelper.isReady()) {
            Toast.makeText(this, "Turning the screen off right away needs Shizuku", Toast.LENGTH_SHORT).show()
        }
        turnScreenOff()
    }

    private fun turnScreenOff() {
        // Stop keeping the screen awake; with Shizuku the screen is also put to sleep right away
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Thread { ShizukuHelper.runShell("input keyevent 223") }.start()
    }

    // ----------------------------------------------------------------------
    // Debug window
    // ----------------------------------------------------------------------
    private fun debugText(): String {
        val sb = StringBuilder()
        sb.append("Shizuku: ").append(ShizukuHelper.statusText()).append('\n')
        sb.append("Mode: ").append(screen.mode).append('\n')
        sb.append("Screen rotation: ").append(placement.rotation).append('\n')
        sb.append("Overheating limit: ").append(settings.overheatC.roundToInt()).append(" °C\n")
        lastReading?.let {
            sb.append("Battery status code: ").append(it.status).append('\n')
            sb.append("Plugged in: ").append(it.plugged).append('\n')
            sb.append("Power: ").append(BatteryReader.formatWatts(it.signedWatts)).append('\n')
            sb.append("Minutes to full: ").append(it.minutesToFull).append('\n')
        }
        sb.append("Low battery boost setting: ")
            .append(SystemSettings.read(contentResolver, "pc_low_battery_fast_charge")).append('\n')
        sb.append("Xiaomi health setting: ")
            .append(SystemSettings.read(contentResolver, "pc_sec_user0_ui_soh")).append('\n')
        sb.append("Health shown: ").append(screen.healthShown()).append('\n')
        return sb.toString()
    }
}
