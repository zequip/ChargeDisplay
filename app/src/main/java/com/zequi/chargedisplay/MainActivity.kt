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
import android.view.VelocityTracker
import android.view.ViewConfiguration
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
import kotlin.math.abs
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
    private lateinit var mediaReader: MediaReader
    private lateinit var screen: Screen
    private lateinit var placement: Placement
    private var shizuku: ShizukuHelper? = null

    private lateinit var hourFmt: SimpleDateFormat
    private val minuteFmt = SimpleDateFormat("mm", Locale.getDefault())
    private val dateFmt = SimpleDateFormat("MMM d, EEE", Locale.getDefault())

    private var wasPlugged = false
    private var chargingShown = false     // true once the phone has been plugged in since the app opened
    private var closing = false
    private var failed = false

    /** Listens for plug/unplug even while the screen is locked, so the app can close itself afterwards. */
    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_POWER_CONNECTED -> wasPlugged = true
                Intent.ACTION_POWER_DISCONNECTED -> if (wasPlugged) closeOnUnplug()
            }
        }
    }

    /** Places everything again when the window or a section changes size (turning the phone, "9 W" becoming "10 W"). */
    private val relayout = View.OnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
        if (!failed && ((r - l) != (oldR - oldL) || (b - t) != (oldB - oldT))) placement.update()
    }

    private val hideGear = Runnable { if (::screen.isInitialized) screen.hideGear() }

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
        mediaReader = MediaReader(this)
        screen = Screen(this)
        placement = Placement(this, screen)

        hourFmt = SimpleDateFormat(
            if (DateFormat.is24HourFormat(this)) "HH" else "hh",
            Locale.getDefault()
        )

        screen.gear.setOnClickListener {
            handler.removeCallbacks(hideGear)
            screen.hideGear()
            openSettings()
        }
        for (v in screen.layoutViews) v.addOnLayoutChangeListener(relayout)

        shizuku = ShizukuHelper(this)
        shizuku?.start()

        val filter = IntentFilter()
        filter.addAction(Intent.ACTION_POWER_CONNECTED)
        filter.addAction(Intent.ACTION_POWER_DISCONNECTED)
        ContextCompat.registerReceiver(this, powerReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        // First install, or an update that added a setting: show the settings once
        if (settings.seenSettingsVersion < Config.SETTINGS_VERSION) openSettings()
    }

    private fun openSettings() {
        startActivity(Intent(this, SettingsActivity::class.java))
    }

    override fun onResume() {
        super.onResume()
        if (failed) return
        applyBrightness()   // here so a change in the settings applies on the way back
        applyGraph()
        screen.far.showGraph = settings.showGraph
        // After a double tap turned the screen off, keep it on again once it wakes (unless the "you can unplug" notification already happened)
        if (chargingShown && !logic.screenReleased) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        handler.post(tick)
        handler.postDelayed(pixelShift, 60_000L)
    }

    private fun applyBrightness() {
        val lp = window.attributes
        lp.screenBrightness = if (settings.lowestBrightness) Config.DIM_BRIGHTNESS
        else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = lp
    }

    private fun applyGraph() {
        if (!chargingShown) return
        if (!settings.showGraph) {
            screen.graph.animate().cancel()
            screen.graph.visibility = View.INVISIBLE
        } else if (screen.graph.visibility != View.VISIBLE) {
            placement.slideGraphIn(0L)
        }
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
        handler.removeCallbacks(pixelShift)
        handler.removeCallbacks(hideGear)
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

        val player = mediaReader.read(screen.mediaShown)
        screen.setMediaAvailable(player != null)
        screen.media.show(player)

        val target = settings.notifyPercent
        val r = reader.read(target) ?: return
        screen.setPercent(r.pct)

        // Unplugged after having been plugged: close and leave no trace
        if (!r.plugged && wasPlugged) {
            closeOnUnplug()
            return
        }
        if (r.plugged) {
            wasPlugged = true
            if (!chargingShown) showCharging()
        }

        val nowMs = SystemClock.elapsedRealtime()
        val d = logic.decide(
            r, chargingShown, settings.overheatC, target, settings.extraTenMinutes, nowMs
        )
        screen.setFullInLabel(if (target >= 100) "Full in" else "To $target%")
        val extraLeft = logic.extraLeftMs(target, settings.extraTenMinutes, nowMs)
        val fullIn = when {
            !chargingShown -> "waiting"
            extraLeft > 0 -> ((extraLeft + 999) / 1000).let { String.format(Locale.US, "%d:%02d", it / 60, it % 60) }
            r.isFull -> "Full"
            r.pct >= target -> "Done"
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

        if (d.playFullSound) {
            sounds.play("battery_full", RingtoneManager.TYPE_NOTIFICATION, AudioAttributes.USAGE_NOTIFICATION)
        }
        if (d.playOverheatSound) {
            sounds.play("overheat", RingtoneManager.TYPE_ALARM, AudioAttributes.USAGE_ALARM)
        }
        if (d.releaseScreen) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        if (screen.applyMode(d.mode)) placement.update()
        screen.far.show(r.pct, fullIn, d.mode)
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
        if (settings.showGraph) placement.slideGraphIn(200L)
    }

    /** The charger was unplugged: close the app, and (if chosen) turn the screen off so the lock screen takes over. */
    private fun closeOnUnplug() {
        if (closing) return
        closing = true
        if (settings.lockOnUnplug && ShizukuHelper.isReady()) {
            Thread { ShizukuHelper.runShell("input keyevent 223") }.start()
        }
        finishAndRemoveTask()
    }

    // ----------------------------------------------------------------------
    // Touch: a tap shows the settings gear, a double tap turns the screen off
    // ----------------------------------------------------------------------
    private val gestures by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                screen.showGear()
                handler.removeCallbacks(hideGear)
                handler.postDelayed(hideGear, Config.GEAR_VISIBLE_MS)
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                doubleTapSleep()
                return true
            }
        })
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (failed) return super.dispatchTouchEvent(ev)
        // Touches on the media controls go straight to them: no swipe, gear or double tap
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            onControl = screen.mediaShown && screen.media.translationX == 0f &&
                screen.media.isControl(ev.x - screen.shiftLayer.translationX, ev.y - screen.shiftLayer.translationY)
        }
        if (onControl) return super.dispatchTouchEvent(ev)
        gestures.onTouchEvent(ev)
        if (drag(ev)) return true
        return super.dispatchTouchEvent(ev)
    }

    private var onControl = false
    private var touchX = 0f
    private var touchY = 0f
    private var dragging = false
    private var dragFrom = 0f
    private var speed: VelocityTracker? = null

    /** Sideways dragging between the modes. Returns true while the touch belongs to a drag. */
    private fun drag(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchX = ev.x
                touchY = ev.y
                dragging = false
                speed?.recycle()
                speed = VelocityTracker.obtain()
            }
        }
        val tracker = speed ?: return false
        tracker.addMovement(ev)
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.x - touchX
                if (!dragging && abs(dx) > slop && abs(dx) > 1.5f * abs(ev.y - touchY)) {
                    dragging = true
                    touchX = ev.x
                    dragFrom = screen.startDrag()
                    // The gear (or anything else under the finger) must not count this as a click
                    val cancel = MotionEvent.obtain(ev)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                }
                if (dragging) screen.dragTo(dragFrom + ev.x - touchX)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_UP -> {
                // Lifting a second finger doesn't end the drag, lifting the first one does
                if (ev.actionMasked == MotionEvent.ACTION_POINTER_UP && ev.actionIndex != 0) return dragging
                val was = dragging
                if (was) {
                    tracker.computeCurrentVelocity(1000)
                    screen.endDrag(tracker.xVelocity, dp(400).toFloat())
                }
                dragging = false
                tracker.recycle()
                speed = null
                return was
            }
        }
        return dragging
    }

    /** Double tap turns the screen off right away, so the phone's own screen-off charging boost can kick in. */
    private fun doubleTapSleep() {
        if (!ShizukuHelper.isReady()) {
            Toast.makeText(this, "Turning the screen off right away needs Shizuku", Toast.LENGTH_SHORT).show()
        }
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Thread { ShizukuHelper.runShell("input keyevent 223") }.start()
    }
}
