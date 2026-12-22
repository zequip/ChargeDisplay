package com.zequi.chargedisplay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import kotlin.math.max

/**
 * Edge-to-edge graph: green = charging current (priority, drawn on top), red = battery temperature.
 * Each line has its own scale so both stay visible. Both lines have a light fill underneath;
 * where the fills overlap the colors mix, and where the lines overlap the green one wins.
 * Call push() once per sample (about 1 per second).
 */
class GraphView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val maxSamples = 60          // ~1 minute at 1 sample/second
    private val minRangeAmps = 0.8f      // minimum amps shown on the Y axis, avoids amplifying noise
    private val minRangeTemp = 4f        // minimum degrees shown on the Y axis

    private val amps = ArrayDeque<Float>()
    private val temps = ArrayDeque<Float>()

    private val greenLine = Path()
    private val greenArea = Path()
    private val redLine = Path()
    private val redArea = Path()

    private val density = resources.displayMetrics.density

    private val greenStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF97C459.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val greenFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF97C459.toInt()
        alpha = 36
        style = Paint.Style.FILL
    }
    private val redStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE24B4A.toInt()
        alpha = 230
        style = Paint.Style.STROKE
        strokeWidth = 1.75f * density
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val redFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE24B4A.toInt()
        alpha = 48
        style = Paint.Style.FILL
    }

    fun push(ampsNow: Float, tempNow: Float) {
        amps.addLast(ampsNow)
        temps.addLast(tempNow)
        while (amps.size > maxSamples) {
            amps.removeFirst()
            temps.removeFirst()
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val n = amps.size
        if (n < 2) return
        val w = width.toFloat()
        val h = height.toFloat()
        val step = w / (maxSamples - 1)
        val xs = FloatArray(n) { i -> w - (n - 1 - i) * step }
        val yg = scaled(amps, minRangeAmps, h)
        val yr = scaled(temps, minRangeTemp, h)

        greenLine.reset()
        greenArea.reset()
        redLine.reset()
        for (i in 0 until n) {
            if (i == 0) {
                greenLine.moveTo(xs[i], yg[i])
                redLine.moveTo(xs[i], yr[i])
            } else {
                greenLine.lineTo(xs[i], yg[i])
                redLine.lineTo(xs[i], yr[i])
            }
        }
        greenArea.addPath(greenLine)
        greenArea.lineTo(xs[n - 1], h)
        greenArea.lineTo(xs[0], h)
        greenArea.close()

        redArea.reset()
        redArea.addPath(redLine)
        redArea.lineTo(xs[n - 1], h)
        redArea.lineTo(xs[0], h)
        redArea.close()

        canvas.drawPath(redArea, redFill)       // light red fill
        canvas.drawPath(greenArea, greenFill)   // light green fill on top, colors mix where they overlap
        canvas.drawPath(redLine, redStroke)
        canvas.drawPath(greenLine, greenStroke) // green line has priority
    }

    private fun scaled(d: ArrayDeque<Float>, minRange: Float, h: Float): FloatArray {
        val lo = d.minOrNull() ?: 0f
        val hi = d.maxOrNull() ?: 0f
        val range = max(hi - lo, minRange)
        val mid = (hi + lo) / 2f
        val top = h * 0.12f
        val bottom = h * 0.88f
        return FloatArray(d.size) { i ->
            (top + bottom) / 2f - ((d[i] - mid) / range) * (bottom - top)
        }
    }
}
