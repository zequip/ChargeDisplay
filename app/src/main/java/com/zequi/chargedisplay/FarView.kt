package com.zequi.chargedisplay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.Surface
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The "far away" mode: a huge battery percentage in the half next to the camera (it fills with green
 * from the bottom up) and the time left, or a warning, in the other half. The graph stays separate.
 */
class FarView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    private var pct = 0
    private var fullIn = ""
    private var mode = Mode.WAITING
    private var rotationNow = Surface.ROTATION_0
    private var spin = 0f
    private var spinAnim: ValueAnimator? = null
    private var time = 0f     // 0..1, one wave period

    /** Keeps room for the graph along the bottom edge. */
    var showGraph = true
        set(value) { field = value; invalidate() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }
    private val bounds = Rect()
    private val wave = Path()

    private val waveAnim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 3000L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { time = it.animatedValue as Float; invalidate() }
    }

    /** The animation only runs while this mode is actually on screen. */
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) { if (!waveAnim.isStarted) waveAnim.start() } else waveAnim.cancel()
    }

    fun show(pct: Int, fullIn: String, mode: Mode) {
        this.pct = pct
        this.fullIn = fullIn.removePrefix("~")
        this.mode = mode
        invalidate()
    }

    fun setScreenRotation(rot: Int) {
        rotationNow = rot
        invalidate()
    }

    /** Both halves first look turned with the phone, then spin upright in place. */
    fun spinFrom(degrees: Float) {
        spinAnim?.cancel()
        spinAnim = ValueAnimator.ofFloat(degrees, 0f).apply {
            duration = Config.SPIN_MS
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { spin = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val long = max(w, h)
        val camera = long * 0.05f
        val graph = if (showGraph) context.dp(64).toFloat() else 0f
        val number: RectF
        val other: RectF
        when (rotationNow) {
            Surface.ROTATION_90 -> {      // camera on the left
                number = RectF(camera, 0f, w / 2f, h - graph)
                other = RectF(w / 2f, 0f, w, h - graph)
            }
            Surface.ROTATION_270 -> {     // camera on the right
                number = RectF(w / 2f, 0f, w - camera, h - graph)
                other = RectF(0f, 0f, w / 2f, h - graph)
            }
            Surface.ROTATION_180 -> {     // camera at the bottom
                number = RectF(0f, h / 2f, w, h - max(camera, graph))
                other = RectF(0f, 0f, w, h / 2f)
            }
            else -> {
                number = RectF(0f, camera, w, h / 2f)
                other = RectF(0f, h / 2f, w, h - graph)
            }
        }
        val pad = context.dp(16).toFloat()
        number.inset(pad, pad)
        other.inset(pad, pad)
        section(canvas, number) { drawPercent(canvas, number) }
        section(canvas, other) { drawOther(canvas, other) }
    }

    private inline fun section(canvas: Canvas, r: RectF, draw: () -> Unit) {
        val save = canvas.save()
        canvas.rotate(spin, r.centerX(), r.centerY())
        draw()
        canvas.restoreToCount(save)
    }

    private fun drawPercent(canvas: Canvas, r: RectF) {
        val text = "$pct%"
        paint.textSize = 500f
        paint.getTextBounds(text, 0, text.length, bounds)
        // As big as possible; the digits may be stretched a little to use the space
        val fitX = r.width() / bounds.width()
        val fitY = r.height() / bounds.height()
        val sx = min(fitX, fitY * 1.15f)
        val sy = min(fitY, fitX * 1.35f)

        val height = bounds.height() * sy
        val top = r.centerY() - height / 2f
        val bottom = top + height

        fun number(color: Int) {
            val save = canvas.save()
            canvas.translate(r.centerX(), r.centerY())
            canvas.scale(sx, sy)
            paint.color = color
            canvas.drawText(text, -bounds.exactCenterX(), -bounds.exactCenterY(), paint)
            canvas.restoreToCount(save)
        }

        if (pct >= 100) {
            number(Colors.GREEN)
            return
        }
        number(Colors.EMPTY)
        if (pct <= 0) return

        // Everything under a gently moving wave is drawn again in green
        val level = bottom - height * pct / 100f
        val amp = context.dp(4).toFloat()
        val length = context.dp(90).toFloat()
        val step = context.dp(4).toFloat()
        wave.reset()
        wave.moveTo(r.left, bottom + amp * 2f)
        var x = r.left
        while (x < r.right + step) {
            val angle = 2.0 * PI * (x / length - time)
            wave.lineTo(x, level + amp * sin(angle).toFloat())
            x += step
        }
        wave.lineTo(x, bottom + amp * 2f)
        wave.close()
        val save = canvas.save()
        canvas.clipPath(wave)
        number(Colors.GREEN)
        canvas.restoreToCount(save)
    }

    private fun drawOther(canvas: Canvas, r: RectF) {
        when (mode) {
            Mode.DONE -> drawLines(canvas, r, listOf("Unplug", "your", "device"), Colors.GREEN)
            Mode.HEAT -> {
                // Slow pulse, one per wave period
                val alpha = (170 + 85 * abs(sin(PI * time))).toInt()
                drawLines(canvas, r, listOf("Device is", "overheating", "Please unplug"), Colors.RED, alpha)
            }
            else -> drawLines(canvas, r, fullIn.split(" "), Colors.LIGHT)
        }
    }

    /** Centered lines sharing one text size, the largest at which all of them fit. */
    private fun drawLines(canvas: Canvas, r: RectF, lines: List<String>, color: Int, alpha: Int = 255) {
        paint.textSize = 100f
        var widest = 1f
        for (line in lines) widest = max(widest, paint.measureText(line))
        val size = min(100f * r.width() / widest, r.height() / (lines.size * 0.92f))
        paint.textSize = size
        paint.color = color
        paint.alpha = alpha
        val step = size * 0.92f
        var y = r.centerY() - step * lines.size / 2f + size * 0.78f
        for (line in lines) {
            canvas.drawText(line, r.centerX() - paint.measureText(line) / 2f, y, paint)
            y += step
        }
    }
}
