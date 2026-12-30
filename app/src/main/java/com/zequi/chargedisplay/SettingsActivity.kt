package com.zequi.chargedisplay

import android.content.Intent
import android.app.Activity
import kotlin.math.min
import android.widget.Switch
import android.graphics.drawable.StateListDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.ClipDrawable
import android.graphics.Path
import android.graphics.Paint
import android.graphics.Canvas
import android.content.res.ColorStateList
import android.app.KeyguardManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.roundToInt

// The page is black, white and gray only
private const val WHITE = 0xFFF2F2F2.toInt()
private const val MUTED = 0xFF8E8E8E.toInt()
private const val FAINT = 0xFF707070.toInt()
private const val PANEL = 0xFF141414.toInt()
private const val EDGE = 0xFF262626.toInt()
private const val BACK = "back"
private const val NEXT = "next"
private const val MUSIC = "music"
private const val INFO = "info"

/** The settings page. Every change is saved right away. */
class SettingsActivity : Activity() {

    private lateinit var settings: AppSettings
    private var lockBox: Switch? = null
    private var lockRow: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Usable while the phone is locked, like the charging screen
        if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(true)
        settings = AppSettings(this)
        // Opening this page counts as having seen the newest settings
        settings.seenSettingsVersion = Config.SETTINGS_VERSION
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(16), dp(12), dp(16), dp(40))

        // Header
        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        val back = icon(BACK, WHITE)
        back.setPadding(dp(4), dp(10), dp(14), dp(10))
        back.layoutParams = LinearLayout.LayoutParams(dp(42), dp(44))
        back.contentDescription = "Back"
        back.setOnClickListener { finish() }
        header.addView(back)
        header.addView(text("Settings", 28f, WHITE))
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
        val card = card(col, "Display")
        val dim = toggle(settings.lowestBrightness)
        dim.setOnCheckedChangeListener { _, checked -> settings.lowestBrightness = checked }
        card.addView(row("Open at lowest brightness", dim))

        divider(card)
        val graph = toggle(settings.showGraph)
        graph.setOnCheckedChangeListener { _, checked -> settings.showGraph = checked }
        card.addView(row("Show graph at the bottom", graph))
    }

    private fun addOverheat(col: LinearLayout) {
        val box = padded(card(col, "Overheating limit"))
        box.addView(text("Warn me when the device reaches this temperature", 13f, MUTED))
        val big = bigValue()
        val seek = slider(15, (settings.overheatC - 35f).roundToInt().coerceIn(0, 15))
        big.text = "${35 + seek.progress} °C"
        seek.setOnSeekBarChangeListener(listener { p ->
            big.text = "${35 + p} °C"
            settings.overheatC = (35 + p).toFloat()
        })
        box.addView(big)
        box.addView(seek)
        box.addView(labelsRow("35 °C", "Default: ${Config.DEFAULT_OVERHEAT_C.roundToInt()} °C", "50 °C"))
    }

    private fun addNotify(col: LinearLayout) {
        val card = card(col, "Charging notification")
        val box = padded(card)
        box.addView(text("Plays a notification when the battery reaches this level", 13f, MUTED))
        val big = bigValue()
        val seek = slider(20, (settings.notifyPercent - 80).coerceIn(0, 20))
        big.text = "${80 + seek.progress}%"
        box.addView(big)
        box.addView(seek)
        box.addView(labelsRow("80%", "Default: ${Config.DEFAULT_NOTIFY_PERCENT}%", "100%"))

        // Only offered when the level is 100%
        val extraPart = LinearLayout(this)
        extraPart.orientation = LinearLayout.VERTICAL
        divider(extraPart)
        val extra = toggle(settings.extraTenMinutes)
        extra.setOnCheckedChangeListener { _, checked -> settings.extraTenMinutes = checked }
        extraPart.addView(row("Trickle charge for 10 more minutes", extra))
        extraPart.visibility = if (seek.progress == 20) View.VISIBLE else View.GONE
        card.addView(extraPart)

        seek.setOnSeekBarChangeListener(listener { p ->
            big.text = "${80 + p}%"
            settings.notifyPercent = 80 + p
            extraPart.visibility = if (p == 20) View.VISIBLE else View.GONE
        })
    }

    private fun addPhoneOptions(col: LinearLayout) {
        val media = card(col, "Media mode")
        media.addView(button(MUSIC, "Allow media controls", "Needs notification access to see what is playing") {
            startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })

        val shizuku = card(col, "Shizuku option")
        if (!ShizukuHelper.isReady()) {
            val note = text("Shizuku is not running or not allowed, so this is switched off.", 13f, MUTED)
            note.setPadding(dp(18), dp(16), dp(18), 0)
            shizuku.addView(note)
        }
        val lock = toggle(settings.lockOnUnplug)
        lock.setOnCheckedChangeListener { _, checked ->
            // Checked again here in case the phone was locked while this page was open
            if (protectLockOption()) lock.isChecked = true
            else settings.lockOnUnplug = checked
        }
        lockBox = lock
        lockRow = row("Lock the phone when unplugged", lock)
        shizuku.addView(lockRow)
    }

    /** Over the lock screen, "Lock the phone when unplugged" can't be switched off by whoever holds the phone. */
    private fun protectLockOption(): Boolean =
        settings.lockOnUnplug && getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private fun refreshLockOption() {
        val box = lockBox ?: return
        box.isEnabled = ShizukuHelper.isReady() && !protectLockOption()
        lockRow?.isEnabled = box.isEnabled
        lockRow?.alpha = if (box.isEnabled) 1f else 0.4f
    }

    override fun onResume() {
        super.onResume()
        refreshLockOption()
    }

    // Also covers unlocking the phone while this page stays open
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) refreshLockOption()
    }

    private fun addFooter(col: LinearLayout) {
        card(col, "About").addView(button(INFO, "Debug info", null) {
            Dialogs.showDebug(this, DebugInfo.build(this, settings))
        })
        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (_: Exception) {
            "?"
        }
        val v = text("BatteryPeep $version", 12f, FAINT)
        v.gravity = Gravity.CENTER
        v.setPadding(0, dp(18), 0, 0)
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

    private fun shape(color: Int, radius: Int, w: Int = 0, h: Int = 0) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (w > 0) setSize(dp(w), dp(h))
    }

    /** A titled, rounded panel holding one section. */
    private fun card(col: LinearLayout, title: String): LinearLayout {
        val heading = text(title.uppercase(), 12f, MUTED)
        heading.letterSpacing = 0.12f
        heading.setPadding(dp(6), dp(22), 0, dp(8))
        col.addView(heading)
        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.background = shape(PANEL, 20).apply { setStroke(dp(1), EDGE) }
        card.setPadding(dp(1), dp(1), dp(1), dp(1))
        col.addView(card)
        return card
    }

    private fun padded(card: LinearLayout): LinearLayout {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(17), dp(15), dp(17), dp(15))
        card.addView(box)
        return box
    }

    private fun divider(parent: LinearLayout) {
        val line = View(this)
        line.setBackgroundColor(EDGE)
        parent.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
    }

    private fun baseRow(): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(17), dp(16), dp(17), dp(16))
        // Flashes faintly when pressed
        row.background = RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), null, shape(Color.WHITE, 19))
        return row
    }

    private fun fill() = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)

    /** A label with a switch; tapping anywhere on the row flips it. */
    private fun row(label: String, toggle: Switch): LinearLayout {
        val row = baseRow()
        row.addView(text(label, 16f, WHITE), fill())
        toggle.contentDescription = label
        row.addView(toggle)
        row.setOnClickListener { if (toggle.isEnabled) toggle.toggle() }
        return row
    }

    /** A full-width button: icon, label and an arrow. */
    private fun button(shape: String, label: String, note: String?, onClick: () -> Unit): LinearLayout {
        val row = baseRow()
        row.addView(icon(shape, WHITE), LinearLayout.LayoutParams(dp(22), dp(22)))
        val words = LinearLayout(this)
        words.orientation = LinearLayout.VERTICAL
        words.setPadding(dp(14), 0, dp(10), 0)
        words.addView(text(label, 16f, WHITE))
        if (note != null) words.addView(text(note, 13f, MUTED))
        row.addView(words, fill())
        row.addView(icon(NEXT, FAINT), LinearLayout.LayoutParams(dp(18), dp(18)))
        row.setOnClickListener { onClick() }
        return row
    }

    /** A line icon drawn on a 24 x 24 grid. */
    private fun icon(shape: String, color: Int): View = object : View(this) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.8f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            this.color = color
        }

        override fun onDraw(canvas: Canvas) {
            val side = min(width - paddingLeft - paddingRight, height - paddingTop - paddingBottom)
            canvas.translate(paddingLeft.toFloat(), paddingTop.toFloat())
            canvas.scale(side / 24f, side / 24f)
            val path = Path()
            when (shape) {
                BACK -> { path.moveTo(15f, 5f); path.lineTo(8f, 12f); path.lineTo(15f, 19f) }
                NEXT -> { path.moveTo(9f, 5f); path.lineTo(16f, 12f); path.lineTo(9f, 19f) }
                MUSIC -> {
                    path.moveTo(9f, 18f); path.lineTo(9f, 5f); path.lineTo(20f, 3f); path.lineTo(20f, 16f)
                    path.addCircle(6f, 18f, 3f, Path.Direction.CW)
                    path.addCircle(17f, 16f, 3f, Path.Direction.CW)
                }
                else -> {
                    path.addCircle(12f, 12f, 9f, Path.Direction.CW)
                    path.moveTo(12f, 11f); path.lineTo(12f, 17f)
                    path.moveTo(12f, 7.5f); path.lineTo(12f, 8f)
                }
            }
            canvas.drawPath(path, paint)
        }
    }

    private fun states(on: Int, off: Int) = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_checked), shape(on, 14, 46, 28))
        addState(intArrayOf(), shape(off, 14, 46, 28))
    }

    private fun knob(color: Int) = InsetDrawable(shape(color, 11, 22, 22), dp(3))

    private fun toggle(checked: Boolean): Switch {
        val s = Switch(this)
        s.showText = false
        s.trackDrawable = states(WHITE, 0xFF333333.toInt())
        s.thumbDrawable = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_checked), knob(Color.BLACK))
            addState(intArrayOf(), knob(0xFF888888.toInt()))
        }
        s.switchMinWidth = dp(46)
        s.background = null
        s.isChecked = checked
        return s
    }

    private fun slider(steps: Int, at: Int): SeekBar {
        val seek = SeekBar(this)
        seek.max = steps
        seek.progress = at
        val track = LayerDrawable(
            arrayOf(shape(0xFF333333.toInt(), 2), ClipDrawable(shape(WHITE, 2), Gravity.START, ClipDrawable.HORIZONTAL))
        )
        track.setId(0, android.R.id.background)
        track.setId(1, android.R.id.progress)
        for (i in 0..1) {
            track.setLayerHeight(i, dp(4))
            track.setLayerGravity(i, Gravity.CENTER_VERTICAL or Gravity.FILL_HORIZONTAL)
        }
        seek.progressDrawable = track
        // A new drawable starts empty; this fills it to where the slider is
        track.getDrawable(1).level = 10000 * at / steps
        seek.thumb = shape(WHITE, 10, 20, 20)
        seek.splitTrack = false
        seek.setPadding(dp(10), dp(6), dp(10), dp(6))
        return seek
    }

    private fun bigValue(): TextView {
        val v = text("", 28f, WHITE)
        v.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        v.gravity = Gravity.CENTER
        v.setPadding(0, dp(8), 0, dp(6))
        return v
    }

    private fun labelsRow(left: String, middle: String, right: String): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        fun cell(t: String, g: Int): TextView {
            val v = text(t, 12f, FAINT)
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

}
