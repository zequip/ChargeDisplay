package com.zequi.chargedisplay

import android.app.Activity
import android.view.Surface
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import kotlin.math.roundToInt

/** A center point (in pixels, window coordinates) and a scale. */
private class P(val x: Float, val y: Float, val s: Float = 1f)

/** Where every section goes for the current way of holding the phone. */
private class Lay(
    val clock: P,
    val bolt: P,
    val pct: P,
    val watt: P,
    val foot: P,
    val graphCx: Float,
    val graphCy: Float,
    val graphW: Float
)

/**
 * Where everything goes. Every element keeps its place ON THE PHONE. When the phone is turned,
 * the system rotates the window and each element spins upright around its own center.
 */
class Placement(private val activity: Activity, private val screen: Screen) {

    /** Last known screen rotation (Surface.ROTATION_*), -1 before the first layout. */
    var rotation = -1
        private set

    private val root: View get() = screen.root

    private val winW: Float
        get() = if (root.width > 0) root.width.toFloat() else activity.resources.displayMetrics.widthPixels.toFloat()
    private val winH: Float
        get() = if (root.height > 0) root.height.toFloat() else activity.resources.displayMetrics.heightPixels.toFloat()
    private val natW: Float get() = minOf(winW, winH)   // the phone's width when held upright
    private val natH: Float get() = maxOf(winW, winH)   // the phone's height when held upright
    private val graphHeight: Float get() = activity.dp(64).toFloat()

    @Suppress("DEPRECATION")
    private fun currentRotation(): Int = try {
        activity.windowManager.defaultDisplay.rotation
    } catch (_: Exception) {
        Surface.ROTATION_0
    }

    /** Converts a point on the phone (as when held upright) into window coordinates for the given rotation. */
    private fun natToWin(x: Float, y: Float, rot: Int): Pair<Float, Float> = when (rot) {
        Surface.ROTATION_90 -> Pair(y, natW - x)
        Surface.ROTATION_180 -> Pair(natW - x, natH - y)
        Surface.ROTATION_270 -> Pair(natH - y, x)
        else -> Pair(x, y)
    }

    private fun barGap(): Float = if (screen.mode == Mode.TOP_SPEED) activity.dp(52).toFloat() else activity.dp(42).toFloat()

    private fun computeLayout(rot: Int): Lay {
        val nw = natW
        val nh = natH
        val landscape = rot == Surface.ROTATION_90 || rot == Surface.ROTATION_270
        val clockPx = maxOf(1f, screen.clockBlock.height.toFloat())

        val c = natToWin(nw / 2f, 0.085f * nh + clockPx / 2f, rot)
        var clock = P(c.first, c.second, 1f)
        if (landscape) {
            // Only the digits count, not the empty space under them. The clock moves only as far as needed to clear the graph.
            val limit = winH - graphHeight - activity.dp(6)
            val topMargin = activity.dp(12).toFloat()
            val effH = maxOf(1f, clockPx - screen.clockBlank)
            val sc = minOf(1f, (limit - topMargin) / effH)
            var center = c.second
            val visBottom = center + (clockPx / 2f - screen.clockBlank) * sc
            if (visBottom > limit) center -= (visBottom - limit)
            val top = center - clockPx / 2f * sc
            if (top < topMargin) center += (topMargin - top)
            clock = P(c.first, center, sc)
        }

        val barY = 0.557f * nh
        val gap = barGap()
        val b = natToWin(nw / 2f, barY, rot)
        val p = natToWin(nw / 2f - gap - screen.pctText.width / 2f, barY, rot)
        val w = natToWin(nw / 2f + gap + screen.wattText.width / 2f, barY, rot)
        val f = natToWin(nw / 2f, 0.78f * nh, rot)
        return Lay(
            clock = clock,
            bolt = P(b.first, b.second),
            pct = P(p.first, p.second),
            watt = P(w.first, w.second),
            foot = P(f.first, f.second),
            graphCx = winW / 2f,
            graphCy = winH - graphHeight / 2f,
            graphW = winW
        )
    }

    private fun place(v: View, p: P) {
        val w = v.width.toFloat()
        val h = v.height.toFloat()
        if (w <= 0f || h <= 0f) return
        v.animate().cancel()
        v.translationX = p.x - w / 2f
        v.translationY = p.y - h / 2f
        v.rotation = 0f
        v.scaleX = p.s
        v.scaleY = p.s
    }

    private fun applyLayout(l: Lay) {
        place(screen.clockBlock, l.clock)
        place(screen.footerBlock, l.foot)
        place(screen.boltBox, l.bolt)
        place(screen.pctText, l.pct)
        place(screen.wattText, l.watt)
    }

    /** Places everything. Call it whenever the window or a section changes size, or the mode changes. */
    fun update() {
        val rot = currentRotation()
        val l = computeLayout(rot)
        applyLayout(l)
        if (rot != rotation) {
            val old = rotation
            rotation = rot
            fitGraph(l, if (screen.graph.visibility == View.VISIBLE) graphHeight * 1.6f else 0f)
            if (old != -1) spinUpright(old, rot, l)
        }
    }

    /** After turning the phone, each element first looks turned with the phone, then spins upright in place. */
    private fun spinUpright(oldRot: Int, newRot: Int, l: Lay) {
        var d = ((oldRot - newRot) * 90) % 360
        if (d > 180) d -= 360
        if (d <= -180) d += 360
        for (v in listOf(screen.clockBlock, screen.footerBlock, screen.boltBox, screen.pctText, screen.wattText)) {
            v.rotation = d.toFloat()
            v.animate()
                .rotation(0f)
                .setDuration(Config.SPIN_MS)
                .setInterpolator(AccelerateDecelerateInterpolator())
                .start()
        }
        if (screen.graph.visibility == View.VISIBLE) {
            val (tx, ty) = graphTarget(l)
            screen.graph.animate()
                .translationX(tx).translationY(ty)
                .setStartDelay(120L)
                .setDuration(250L)
                .setInterpolator(DecelerateInterpolator(2f))
                .start()
        }
    }

    private fun graphTarget(l: Lay): Pair<Float, Float> =
        Pair(l.graphCx - l.graphW / 2f, l.graphCy - graphHeight / 2f)

    /** Puts the graph along the bottom edge, pushed out of the screen by `hiddenBy` pixels. */
    private fun fitGraph(l: Lay, hiddenBy: Float) {
        val graph = screen.graph
        val lp = graph.layoutParams
        if (lp.width != l.graphW.roundToInt()) {
            lp.width = l.graphW.roundToInt()
            graph.layoutParams = lp
        }
        val (tx, ty) = graphTarget(l)
        graph.animate().cancel()
        graph.translationX = tx
        graph.translationY = ty + hiddenBy
    }

    /** The graph appears by sliding in from the bottom edge. */
    fun slideGraphIn(delay: Long) {
        val graph = screen.graph
        val l = computeLayout(currentRotation())
        fitGraph(l, graphHeight * 1.6f)
        graph.alpha = 1f
        graph.visibility = View.VISIBLE
        val (tx, ty) = graphTarget(l)
        graph.animate()
            .translationX(tx).translationY(ty)
            .setStartDelay(delay)
            .setDuration(500L)
            .setInterpolator(DecelerateInterpolator(2f))
            .start()
    }
}
