package com.zequi.chargedisplay

import android.animation.Animator
import android.animation.Keyframe
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt
import kotlin.math.abs

/**
 * Everything you see: the views, what text they show, and their animations.
 * It does not decide anything and it does not know where things go (that is Placement).
 */
class Screen(private val activity: Activity) {

    // Sections
    val root: View = activity.findViewById(R.id.root)
    val shiftLayer: View = activity.findViewById(R.id.shiftLayer)
    val clockBlock: View = activity.findViewById(R.id.clockBlock)
    val pctText: TextView = activity.findViewById(R.id.pctText)
    val wattText: TextView = activity.findViewById(R.id.wattText)
    val boltBox: View = activity.findViewById(R.id.boltBox)
    val footerBlock: View = activity.findViewById(R.id.footerBlock)
    val graph: GraphView = activity.findViewById(R.id.graph)
    val gear: ImageView = activity.findViewById(R.id.gear)
    val far: FarView = activity.findViewById(R.id.far)
    private val normalLayer: View = activity.findViewById(R.id.normalLayer)
    val media: MediaView = activity.findViewById(R.id.media)

    // The modes sit side by side and cycle: normal, far away, and media while something plays
    private var current: View = normalLayer
    private var incoming: View? = null
    private var hasMedia = false

    val mediaShown: Boolean get() = current === media

    private fun pages() = if (hasMedia) listOf(normalLayer, far, media) else listOf(normalLayer, far)

    /** Media mode joins or leaves the rotation. */
    fun setMediaAvailable(available: Boolean) {
        hasMedia = available
        if (available || current !== media || incoming != null) return
        media.visibility = View.INVISIBLE
        current = normalLayer
        current.translationX = 0f
        current.visibility = View.VISIBLE
        graph.alpha = 1f
    }

    /** A finger started dragging sideways. Returns where the current mode is (it may still be sliding). */
    fun startDrag(): Float {
        for (v in listOf(normalLayer, far, media)) v.animate().cancel()
        return current.translationX
    }

    /** Moves the modes with the finger. [offset] is how far the current one is from its place. */
    fun dragTo(offset: Float) {
        val width = shiftLayer.width.toFloat()
        val x = offset.coerceIn(-width, width)
        val list = pages()
        val step = if (x > 0) list.size - 1 else 1
        val next = list[(list.indexOf(current) + step) % list.size]
        for (v in listOf(normalLayer, far, media)) if (v !== current && v !== next) v.visibility = View.INVISIBLE
        incoming = next
        current.translationX = x
        next.translationX = if (x > 0) x - width else x + width
        current.visibility = View.VISIBLE
        next.visibility = View.VISIBLE
        // The graph is not part of media mode: it fades as media comes in
        val part = abs(x) / width
        graph.alpha = if (current === media) part else if (next === media) 1f - part else 1f
    }

    /**
     * The finger was lifted. A flick goes where it points; otherwise whichever mode covers
     * more than half of the screen wins.
     */
    fun endDrag(velocity: Float, flickVelocity: Float) {
        val next = incoming ?: return
        incoming = null
        val width = shiftLayer.width.toFloat()
        val x = current.translationX
        val change = if (abs(velocity) > flickVelocity) velocity * x > 0 else abs(x) > width / 2f
        val side = if (x > 0) 1f else -1f
        val remaining = if (change) width - abs(x) else abs(x)
        val leaving = if (change) current else next
        if (change) current = next
        val away = if (change) side * width else -side * width
        val time = (Config.SLIDE_MS * remaining / width).toLong().coerceAtLeast(100L)
        current.animate().translationX(0f).setDuration(time)
            .setInterpolator(DecelerateInterpolator()).start()
        leaving.animate().translationX(away).setDuration(time)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction { leaving.visibility = View.INVISIBLE }
            .start()
        graph.alpha = if (current === media) 0f else 1f
    }

    private val date: TextView = activity.findViewById(R.id.date)
    private val clockH: TextView = activity.findViewById(R.id.clockH)
    private val clockM: TextView = activity.findViewById(R.id.clockM)
    private val boltRing: View = activity.findViewById(R.id.boltRing)
    private val bolt: ImageView = activity.findViewById(R.id.bolt)
    private val orbit: View = activity.findViewById(R.id.orbit)
    private val plug: View = activity.findViewById(R.id.plug)
    private val unplugBox: View = activity.findViewById(R.id.unplugBox)
    private val socketImg: ImageView = activity.findViewById(R.id.socketImg)
    private val plugPullImg: ImageView = activity.findViewById(R.id.plugPullImg)
    private val doneText: View = activity.findViewById(R.id.doneText)
    private val heatBox: View = activity.findViewById(R.id.heatBox)
    private val heatTitle: View = activity.findViewById(R.id.heatTitle)
    private val info: LinearLayout = activity.findViewById(R.id.info)

    private val values = mutableListOf<TextView>()   // 0 full in, 1 temp, 2 voltage, 3 current, 4 health, 5 cycles
    private val labelViews = mutableListOf<TextView>()

    private val chargeAnimators = mutableListOf<Animator>()
    private val waitAnimators = mutableListOf<Animator>()
    private var unplugAnim: Animator? = null
    private var heatAnim: Animator? = null
    private var fullInPulse: ValueAnimator? = null

    /** The mode currently shown (null before the first one). */
    var mode: Mode? = null
        private set

    /** Empty space under the clock digits, in pixels (Placement needs it). */
    var clockBlank = 0f
        private set

    /** Views whose size changes mean everything has to be placed again. */
    val layoutViews: List<View>
        get() = listOf(root, clockBlock, pctText, wattText, boltBox, footerBlock)

    /** The phone's width when held upright, in pixels. */
    val shortSide: Int
        get() = minOf(activity.resources.displayMetrics.widthPixels, activity.resources.displayMetrics.heightPixels)

    init {
        setupClock()
        setupGear()
        // The footer keeps the phone's upright width, whichever way the phone is held
        footerBlock.layoutParams.width = shortSide
        buildInfoGrid()
        startWaitingAnimations()
    }

    // ----------------------------------------------------------------------
    // Texts
    // ----------------------------------------------------------------------
    fun setClock(dateText: String, hour: String, minute: String) {
        date.text = dateText
        clockH.text = hour
        clockM.text = minute
    }

    fun setPercent(pct: Int) {
        pctText.text = "$pct%"
    }

    fun setWatts(text: String) {
        wattText.text = text
    }

    fun setInfo(fullIn: String, temp: String, tempHot: Boolean, volts: String, current: String, health: String, cycles: String) {
        values[0].text = fullIn
        values[1].text = temp
        values[1].setTextColor(if (tempHot) Colors.RED else Colors.LIGHT)
        values[2].text = volts
        values[3].text = current
        values[4].text = health
        values[5].text = cycles
    }

    /** The first label is "Full in" at 100%, or "To 80%" etc. when the level to wait for is lower. */
    fun setFullInLabel(text: String) {
        labelViews[0].text = text
    }

    fun healthShown(): CharSequence = values[4].text

    // ----------------------------------------------------------------------
    // The settings gear (top right, appears after a tap)
    // ----------------------------------------------------------------------
    fun showGear() {
        gear.animate().cancel()
        gear.visibility = View.VISIBLE
        gear.animate().alpha(1f).setDuration(250L).start()
    }

    fun hideGear() {
        gear.animate().cancel()
        gear.animate().alpha(0f).setDuration(400L).withEndAction { gear.visibility = View.GONE }.start()
    }

    fun pushGraph(amps: Float, tempC: Float) {
        graph.push(amps, tempC)
    }

    // ----------------------------------------------------------------------
    // Modes
    // ----------------------------------------------------------------------

    /** The phone was just plugged in: the plug animation goes away and the bolt starts pulsing. */
    fun startCharging() {
        waitAnimators.forEach { it.cancel() }
        loop(bolt, chargeAnimators,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.15f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.15f),
            duration = 900L, reverse = true
        )
        loop(boltRing, chargeAnimators,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 0.6f, 1.7f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.6f, 1.7f),
            PropertyValuesHolder.ofFloat(View.ALPHA, 0.7f, 0f),
            duration = 1800L, reverse = false
        )
    }

    /** Switches to a mode. Returns true if something changed (then the bar has to be placed again). */
    fun applyMode(m: Mode): Boolean {
        if (m == mode) return false
        mode = m
        val color = when (m) {
            Mode.TOP_SPEED -> Colors.YELLOW
            Mode.HEAT -> Colors.RED
            Mode.CHARGING, Mode.DONE -> Colors.GREEN
            Mode.WAITING -> Colors.SOFT
        }
        pctText.setTextColor(color)
        wattText.setTextColor(color)

        val charging = m == Mode.CHARGING || m == Mode.TOP_SPEED
        val waitingMode = m == Mode.WAITING
        orbit.visibility = if (waitingMode) View.VISIBLE else View.GONE
        plug.visibility = if (waitingMode) View.VISIBLE else View.GONE
        bolt.visibility = if (charging) View.VISIBLE else View.GONE
        boltRing.visibility = if (charging) View.VISIBLE else View.GONE
        unplugBox.visibility = if (charging || waitingMode) View.GONE else View.VISIBLE

        if (charging) {
            val top = m == Mode.TOP_SPEED
            bolt.setImageResource(if (top) R.drawable.ic_bolt_top else R.drawable.ic_bolt)
            resize(bolt, activity.dp(if (top) 37 else 30), activity.dp(if (top) 61 else 45))
            resize(boltRing, activity.dp(if (top) 84 else 66), activity.dp(if (top) 84 else 66))
            val ring = GradientDrawable()
            ring.shape = GradientDrawable.OVAL
            ring.setColor(0x00000000)
            ring.setStroke((1.5f * activity.resources.displayMetrics.density).roundToInt(), color)
            boltRing.background = ring
        } else if (!waitingMode) {
            socketImg.setColorFilter(if (m == Mode.HEAT) Colors.DARK_RED else Colors.DARK_GRAY)
            plugPullImg.setColorFilter(color)
            if (unplugAnim == null) startUnplugAnimation()
        }

        // "waiting" in the info grid pulses between white and gray while unplugged
        if (waitingMode) startFullInPulse() else stopFullInPulse()

        // footer: info grid normally, a message when full or overheating
        info.visibility = if (charging || waitingMode) View.VISIBLE else View.GONE
        doneText.visibility = if (m == Mode.DONE) View.VISIBLE else View.GONE
        heatBox.visibility = if (m == Mode.HEAT) View.VISIBLE else View.GONE
        if (m == Mode.DONE) fadeIn(doneText)
        if (m == Mode.HEAT) {
            fadeIn(heatBox)
            startHeatPulse()
        } else {
            stopHeatPulse()
        }
        return true
    }

    /** Stops every animation (the screen is closing). */
    fun stopAnimations() {
        chargeAnimators.forEach { it.cancel() }
        waitAnimators.forEach { it.cancel() }
        unplugAnim?.cancel()
        heatAnim?.cancel()
        fullInPulse?.cancel()
    }

    // ----------------------------------------------------------------------
    // Animations
    // ----------------------------------------------------------------------
    private fun fadeIn(v: View) {
        v.alpha = 0f
        v.animate().alpha(1f).setDuration(250L).start()
    }

    private fun resize(v: View, w: Int, h: Int) {
        val lp = v.layoutParams
        lp.width = w
        lp.height = h
        v.layoutParams = lp
    }

    private fun startFullInPulse() {
        if (fullInPulse != null) return
        val a = ValueAnimator.ofArgb(Colors.SOFT, Colors.DARK_GRAY)
        a.duration = 1100L
        a.repeatCount = ValueAnimator.INFINITE
        a.repeatMode = ValueAnimator.REVERSE
        a.addUpdateListener { values[0].setTextColor(it.animatedValue as Int) }
        a.start()
        fullInPulse = a
    }

    private fun stopFullInPulse() {
        fullInPulse?.cancel()
        fullInPulse = null
        values[0].setTextColor(Colors.LIGHT)
    }

    /** The plug pulls away from the socket and comes back, forever. */
    private fun startUnplugAnimation() {
        val d = activity.dp(18).toFloat()
        val ease = AccelerateDecelerateInterpolator()
        val ty = PropertyValuesHolder.ofKeyframe(
            View.TRANSLATION_Y,
            Keyframe.ofFloat(0f, 0f),
            Keyframe.ofFloat(0.2f, 0f),
            Keyframe.ofFloat(0.55f, d).apply { interpolator = ease },
            Keyframe.ofFloat(0.8f, d),
            Keyframe.ofFloat(1f, 0f).apply { interpolator = ease }
        )
        val al = PropertyValuesHolder.ofKeyframe(
            View.ALPHA,
            Keyframe.ofFloat(0f, 1f),
            Keyframe.ofFloat(0.2f, 1f),
            Keyframe.ofFloat(0.55f, 0.55f).apply { interpolator = ease },
            Keyframe.ofFloat(0.8f, 0.55f),
            Keyframe.ofFloat(1f, 1f).apply { interpolator = ease }
        )
        val a = ObjectAnimator.ofPropertyValuesHolder(plugPullImg, ty, al)
        a.duration = 2600L
        a.repeatCount = ObjectAnimator.INFINITE
        a.start()
        unplugAnim = a
    }

    private fun startHeatPulse() {
        if (heatAnim != null) return
        val a = ObjectAnimator.ofPropertyValuesHolder(
            heatTitle,
            PropertyValuesHolder.ofFloat(View.ALPHA, 1f, 0.35f),
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.04f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.04f)
        )
        a.duration = 1200L
        a.repeatCount = ObjectAnimator.INFINITE
        a.repeatMode = ObjectAnimator.REVERSE
        a.start()
        heatAnim = a
    }

    private fun stopHeatPulse() {
        heatAnim?.cancel()
        heatAnim = null
        heatTitle.alpha = 1f
        heatTitle.scaleX = 1f
        heatTitle.scaleY = 1f
    }

    private fun startWaitingAnimations() {
        loop(orbit, waitAnimators,
            PropertyValuesHolder.ofFloat(View.ROTATION, 0f, 360f),
            duration = 6000L, reverse = false, linear = true
        )
        loop(plug, waitAnimators,
            PropertyValuesHolder.ofFloat(View.ALPHA, 0.3f, 0.95f),
            duration = 1100L, reverse = true
        )
    }

    private fun loop(
        target: View,
        into: MutableList<Animator>,
        vararg props: PropertyValuesHolder,
        duration: Long,
        reverse: Boolean,
        linear: Boolean = false
    ) {
        val a = ObjectAnimator.ofPropertyValuesHolder(target, *props)
        a.duration = duration
        a.repeatCount = ObjectAnimator.INFINITE
        a.repeatMode = if (reverse) ObjectAnimator.REVERSE else ObjectAnimator.RESTART
        if (linear) a.interpolator = LinearInterpolator()
        into.add(a)
        a.start()
    }

    // ----------------------------------------------------------------------
    // Building parts
    // ----------------------------------------------------------------------

    /** The padding makes the gear easier to tap without changing where it is drawn. */
    private fun setupGear() {
        val pad = activity.dp(14)
        val w = shortSide.toFloat()
        val lp = gear.layoutParams as ViewGroup.MarginLayoutParams
        lp.width = (w * GearSpot.WIDTH).roundToInt() + 2 * pad
        lp.height = (w * GearSpot.HEIGHT).roundToInt() + 2 * pad
        lp.rightMargin = (w * GearSpot.RIGHT).roundToInt() - pad
        gear.setPadding(pad, pad, pad, pad)
        gear.layoutParams = lp
        placeGear(false)
    }

    /** Sideways, the gear is as far from the top as it is from the side. */
    fun placeGear(landscape: Boolean) {
        val top = (shortSide * if (landscape) GearSpot.RIGHT else GearSpot.TOP).roundToInt() - activity.dp(14)
        val lp = gear.layoutParams as ViewGroup.MarginLayoutParams
        if (lp.topMargin == top) return
        lp.topMargin = top
        gear.layoutParams = lp
    }

    /** Both clock rows use their natural height (nothing gets cut off); the second row is pulled up. */
    private fun setupClock() {
        val size = shortSide * Config.CLOCK_SIZE_RATIO
        for (t in listOf(clockH, clockM)) t.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        val fm = clockH.paint.fontMetrics
        val natural = fm.descent - fm.ascent
        clockBlank = fm.descent
        (clockM.layoutParams as LinearLayout.LayoutParams).topMargin = (size * Config.CLOCK_LINE - natural).roundToInt()
    }

    /** Info grid: 3 rows x 2 columns, centered text, no backgrounds. */
    private fun buildInfoGrid() {
        val labels = listOf("Full in", "Temp", "Voltage", "Current", "Health", "Cycles")
        for (r in 0 until 3) {
            val row = LinearLayout(activity)
            row.orientation = LinearLayout.HORIZONTAL
            val rp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            if (r > 0) rp.topMargin = activity.dp(22)
            row.layoutParams = rp
            for (c in 0 until 2) {
                val idx = r * 2 + c
                val cell = LinearLayout(activity)
                cell.orientation = LinearLayout.VERTICAL
                cell.gravity = Gravity.CENTER_HORIZONTAL
                cell.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)

                val label = TextView(activity)
                label.text = labels[idx]
                labelViews.add(label)
                label.setTextColor(Colors.GRAY)
                label.gravity = Gravity.CENTER_HORIZONTAL
                label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)

                val value = TextView(activity)
                value.text = "—"
                value.setTextColor(Colors.LIGHT)
                value.gravity = Gravity.CENTER_HORIZONTAL
                value.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
                value.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

                cell.addView(label)
                cell.addView(value)
                row.addView(cell)
                values.add(value)
            }
            info.addView(row)
        }
    }
}
