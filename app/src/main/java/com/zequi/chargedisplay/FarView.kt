package com.zequi.chargedisplay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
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
 * The "far away" mode: a big battery with the percentage inside, in the half next to the camera (it
 * fills from the left, red to green) and the time left, or a warning, in the other half. The graph stays separate.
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
    private val digits = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    private val wave = Path()
    private val clip = Path()
    private val minutesOnly = Regex("\\d+m")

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
        section(canvas, number) { drawBattery(canvas, number) }
        section(canvas, other) { drawOther(canvas, other) }
    }

    private inline fun section(canvas: Canvas, r: RectF, draw: () -> Unit) {
        val save = canvas.save()
        canvas.rotate(spin, r.centerX(), r.centerY())
        draw()
        canvas.restoreToCount(save)
    }

    /** A battery lying on its side, filled from the left, with the percentage inside. */
    private fun drawBattery(canvas: Canvas, r: RectF) {
        // Everything below is drawn on a 560 x 236 grid, scaled to fit the half
        val scale = min(r.width() * 0.92f / 560f, r.height() / 236f)
        val save = canvas.save()
        canvas.translate(r.centerX() - 280f * scale, r.centerY() - 118f * scale)
        canvas.scale(scale, scale)

        val level = pct.coerceIn(0, 100)
        val inside = RectF(8f, 8f, 512f, 228f)
        val edge = inside.left + inside.width() * level / 100f
        val hue = level * 1.2f    // red when empty, green when full
        val front = Color.HSVToColor(floatArrayOf(hue, 1f, 0.72f))
        val back = Color.HSVToColor(floatArrayOf(hue, 1f, 0.44f))

        clip.reset()
        clip.addRoundRect(inside, 34f, 34f, Path.Direction.CW)
        val clipped = canvas.save()
        canvas.clipPath(clip)
        paint.style = Paint.Style.FILL
        // The liquid only moves while plugged in; unplugged it has a flat edge
        if (level >= 100 || level <= 0 || mode == Mode.WAITING) {
            paint.color = front
            canvas.drawRect(inside.left, inside.top, edge, inside.bottom, paint)
        } else {
            val now = SystemClock.uptimeMillis()
            val slosh = 9f * sin(PI * (now % 3600L) / 1800.0).toFloat()
            drawWave(canvas, edge + slosh, 9f, (now % 2400L) / -2400f, back)
            drawWave(canvas, edge + slosh, 15f, (now % 1600L) / 1600f, front)
        }
        canvas.restoreToCount(clipped)

        // Outline and the terminal on the right
        paint.style = Paint.Style.STROKE
        paint.color = Colors.WHITE
        paint.strokeWidth = 6f
        canvas.drawRoundRect(3f, 3f, 517f, 233f, 40f, 40f, paint)
        paint.strokeWidth = 10f
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(538f, 82f, 538f, 154f, paint)

        // The percentage, with a dark edge so it reads on any color
        val text = "$level%"
        val usual = paint.typeface
        paint.typeface = digits
        paint.textSize = 134f
        paint.textAlign = Paint.Align.CENTER
        paint.strokeWidth = 7f
        paint.color = Color.BLACK
        canvas.drawText(text, 260f, 164f, paint)
        paint.style = Paint.Style.FILL
        paint.color = Colors.WHITE
        canvas.drawText(text, 260f, 164f, paint)
        paint.textAlign = Paint.Align.LEFT
        paint.typeface = usual
        canvas.restoreToCount(save)
    }

    /** The liquid up to a wavy edge around [x]. [shift] moves the wave along the edge, in wave periods. */
    private fun drawWave(canvas: Canvas, x: Float, amp: Float, shift: Float, color: Int) {
        wave.reset()
        wave.moveTo(0f, 0f)
        var y = 0f
        while (y <= 236f) {
            wave.lineTo(x + amp * sin(2.0 * PI * (y / 100f + shift)).toFloat(), y)
            y += 4f
        }
        wave.lineTo(0f, 236f)
        wave.close()
        paint.color = color
        canvas.drawPath(wave, paint)
    }

    private fun drawOther(canvas: Canvas, r: RectF) {
        when (mode) {
            Mode.WAITING -> drawLines(canvas, r, listOf("Waiting", "for charger."), Colors.WHITE, 60f)
            Mode.DONE -> drawLines(canvas, r, listOf("Unplug", "your", "device"), Colors.WHITE, 72f)
            Mode.HEAT -> {
                // Slow pulse, one per wave period
                val alpha = (170 + 85 * abs(sin(PI * time))).toInt()
                drawLines(canvas, r, listOf("Device is", "overheating", "Please unplug"), Colors.RED, 58f, alpha)
            }
            else -> {
                // "42m" shows as "42 m"; with hours, "1h 25m" goes on two lines
                val lines = fullIn.split(" ")
                val shown = if (lines.size == 1 && minutesOnly.matches(fullIn)) listOf(fullIn.dropLast(1) + " m") else lines
                drawLines(canvas, r, shown, Colors.WHITE, 104f)
            }
        }
    }

    /** Centered lines sharing one text size, the largest at which all of them fit. */
    private fun drawLines(canvas: Canvas, r: RectF, lines: List<String>, color: Int, largest: Float, alpha: Int = 255) {
        paint.textSize = 100f
        var widest = 1f
        for (line in lines) widest = max(widest, paint.measureText(line))
        // [largest] is in units of a 412-wide screen, so it looks the same on every phone
        val cap = largest * min(width, height) / 412f
        val size = minOf(cap, 100f * r.width() / widest, r.height() / (lines.size * 0.92f))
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
