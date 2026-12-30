package com.zequi.chargedisplay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

private const val NONE = 0
private const val VOLUME = 1
private const val SEEK = 2
private const val PREVIOUS = 3
private const val PLAY = 4
private const val NEXT = 5
private const val CAST = 6

/** Media mode: cover art on the camera side, controls on the other, over a blurred copy of the cover. */
class MediaView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private var player: MediaController? = null
    private var art: Bitmap? = null
    private var blurred: Bitmap? = null
    private var artKey = ""
    private var rotationNow = Surface.ROTATION_0
    private var spin = 0f
    private var spinAnim: ValueAnimator? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    // Where the controls block was last drawn, and its width in its own units
    private var originX = 0f
    private var originY = 0f
    private var unit = 1f
    private var blockW = 340f
    private var gap = 36f

    private var held = NONE
    private var heldAt = 0f    // 0..1 while dragging a bar

    fun show(controller: MediaController?) {
        player = controller ?: return
        val meta = controller.metadata
        val cover = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        // Blurring is only redone when the track or its cover changes
        val key = "${meta?.getString(MediaMetadata.METADATA_KEY_TITLE)}|${meta?.getString(MediaMetadata.METADATA_KEY_ALBUM)}|${cover != null}"
        if (key != artKey) {
            artKey = key
            art = cover
            blurred = cover?.let { blur(it) }
        }
        invalidate()
    }

    /** Shrinks the cover to a few pixels and smooths them; drawn large, that is a soft blur. */
    private fun blur(source: Bitmap): Bitmap {
        val n = 48
        val soft = source.copy(Bitmap.Config.ARGB_8888, false) ?: source
        val small = Bitmap.createScaledBitmap(soft, n, n, true)
        var px = IntArray(n * n)
        small.getPixels(px, 0, n, 0, 0, n, n)
        repeat(6) { pass ->
            val out = IntArray(n * n)
            for (y in 0 until n) for (x in 0 until n) {
                var r = 0
                var g = 0
                var b = 0
                for (d in -3..3) {
                    val c = if (pass % 2 == 0) px[y * n + (x + d).coerceIn(0, n - 1)]
                    else px[(y + d).coerceIn(0, n - 1) * n + x]
                    r += Color.red(c); g += Color.green(c); b += Color.blue(c)
                }
                out[y * n + x] = Color.rgb(r / 7, g / 7, b / 7)
            }
            px = out
        }
        return Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
    }

    fun setScreenRotation(rot: Int) {
        rotationNow = rot
        invalidate()
    }

    /** The cover spins upright in place; all the controls turn together as one block. */
    fun spinFrom(degrees: Float) {
        spinAnim?.cancel()
        spinAnim = ValueAnimator.ofFloat(degrees, 0f).apply {
            duration = Config.SPIN_MS
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { spin = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    private fun playing() = player?.playbackState?.state == PlaybackState.STATE_PLAYING

    private fun duration() = player?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L

    private fun position(): Long {
        val s = player?.playbackState ?: return 0L
        var p = s.position
        if (s.state == PlaybackState.STATE_PLAYING && s.lastPositionUpdateTime > 0) {
            p += ((SystemClock.elapsedRealtime() - s.lastPositionUpdateTime) * s.playbackSpeed).toLong()
        }
        return p.coerceIn(0L, max(0L, duration()))
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawColor(Color.BLACK)
        blurred?.let {
            val side = max(w, h) * 1.2f
            paint.alpha = 115    // dimmed so the controls stay readable
            canvas.drawBitmap(it, null, RectF((w - side) / 2f, (h - side) / 2f, (w + side) / 2f, (h + side) / 2f), paint)
            paint.alpha = 255
        }

        val camera = max(w, h) * 0.05f
        val first: RectF    // the half next to the camera
        val second: RectF
        when (rotationNow) {
            Surface.ROTATION_90 -> { first = RectF(camera, 0f, w / 2f, h); second = RectF(w / 2f, 0f, w, h) }
            Surface.ROTATION_270 -> { first = RectF(w / 2f, 0f, w - camera, h); second = RectF(0f, 0f, w / 2f, h) }
            Surface.ROTATION_180 -> { first = RectF(0f, h / 2f, w, h - camera); second = RectF(0f, 0f, w, h / 2f) }
            else -> { first = RectF(0f, camera, w, h / 2f); second = RectF(0f, h / 2f, w, h) }
        }
        drawCover(canvas, first)
        drawControls(canvas, second, w > h)
        if (playing() && isShown) postInvalidateDelayed(500L)
    }

    private fun drawCover(canvas: Canvas, r: RectF) {
        val size = min(r.width(), r.height()) * 0.84f
        val box = RectF(r.centerX() - size / 2f, r.centerY() - size / 2f, r.centerX() + size / 2f, r.centerY() + size / 2f)
        val corner = size * 0.055f
        val save = canvas.save()
        canvas.rotate(spin, r.centerX(), r.centerY())
        paint.style = Paint.Style.FILL
        // Soft shadow: faint layers, each a bit larger than the last
        val step = size * 0.008f
        paint.color = Color.argb(14, 0, 0, 0)
        for (i in 1..10) {
            val grow = i * step
            canvas.drawRoundRect(box.left - grow, box.top - grow + step * 4, box.right + grow, box.bottom + grow + step * 4, corner + grow, corner + grow, paint)
        }
        path.reset()
        path.addRoundRect(box, corner, corner, Path.Direction.CW)
        canvas.clipPath(path)
        paint.color = Color.rgb(40, 40, 46)
        canvas.drawRect(box, paint)
        art?.let {
            // Wide or tall pictures are cropped to a square, not stretched
            val s = min(it.width, it.height)
            val x = (it.width - s) / 2
            val y = (it.height - s) / 2
            paint.color = Color.WHITE
            canvas.drawBitmap(it, Rect(x, y, x + s, y + s), box, paint)
        }
        canvas.restoreToCount(save)
    }

    private fun drawControls(canvas: Canvas, r: RectF, land: Boolean) {
        blockW = if (land) 440f else 340f
        gap = if (land) 30f else 36f
        val blockH = 202f + 3 * gap
        unit = min(min(r.width() / (blockW + 30f), r.height() / (blockH + 20f)), min(width, height) / 394f)
        originX = r.centerX() - blockW * unit / 2f
        originY = r.centerY() - blockH * unit / 2f

        val save = canvas.save()
        canvas.rotate(spin, r.centerX(), r.centerY())
        canvas.translate(originX, originY)
        canvas.scale(unit, unit)

        // Volume row: speaker, bar, cast
        val info = player?.playbackInfo
        val volume = if (held == VOLUME) heldAt
        else if (info != null && info.maxVolume > 0) info.currentVolume.toFloat() / info.maxVolume else 0f
        drawSpeaker(canvas, 0f, 4f)
        drawBar(canvas, 40f, blockW - 38f, 11f, volume)
        drawCast(canvas, blockW - 24f, 6f)

        var y = 32f + gap
        val meta = player?.metadata
        line(canvas, meta?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Unknown title", y + 32f, 34f, true, Color.WHITE)
        line(canvas, meta?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "", y + 62f, 22f, false, Color.argb(150, 255, 255, 255))

        y += 66f + gap
        val mid = blockW / 2f
        paint.color = Color.WHITE
        paint.style = Paint.Style.FILL
        triangle(canvas, mid - 116f, y + 32f, -26f)
        triangle(canvas, mid - 90f, y + 32f, -26f)
        triangle(canvas, mid + 90f, y + 32f, 26f)
        triangle(canvas, mid + 116f, y + 32f, 26f)
        if (playing()) {
            canvas.drawRoundRect(mid - 22f, y + 6f, mid - 7f, y + 58f, 4f, 4f, paint)
            canvas.drawRoundRect(mid + 7f, y + 6f, mid + 22f, y + 58f, 4f, 4f, paint)
        } else {
            triangle(canvas, mid - 18f, y + 32f, 42f)
        }

        y += 64f + gap
        val total = duration()
        val now = if (held == SEEK) (heldAt * total).toLong() else position()
        drawBar(canvas, 0f, blockW, y + 5f, if (total > 0) now.toFloat() / total else 0f)
        text.typeface = Typeface.DEFAULT
        text.textSize = 16f
        text.color = Color.argb(180, 255, 255, 255)
        text.textAlign = Paint.Align.LEFT
        canvas.drawText(time(now), 0f, y + 34f, text)
        text.textAlign = Paint.Align.RIGHT
        if (total > 0) canvas.drawText("−" + time(total - now), blockW, y + 34f, text)
        canvas.restoreToCount(save)
    }

    private fun time(ms: Long) = String.format(Locale.US, "%d:%02d", ms / 60000, ms / 1000 % 60)

    private fun line(canvas: Canvas, s: String, baseline: Float, size: Float, bold: Boolean, color: Int) {
        text.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        text.textSize = size
        text.color = color
        text.textAlign = Paint.Align.CENTER
        val fits = TextUtils.ellipsize(s, text, blockW, TextUtils.TruncateAt.END).toString()
        canvas.drawText(fits, blockW / 2f, baseline, text)
    }

    private fun drawBar(canvas: Canvas, from: Float, to: Float, y: Float, level: Float) {
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(64, 255, 255, 255)
        canvas.drawRoundRect(from, y - 5f, to, y + 5f, 5f, 5f, paint)
        val save = canvas.save()
        canvas.clipRect(from, y - 5f, from + (to - from) * level.coerceIn(0f, 1f), y + 5f)
        paint.color = Color.WHITE
        canvas.drawRoundRect(from, y - 5f, to, y + 5f, 5f, 5f, paint)
        canvas.restoreToCount(save)
    }

    /** A triangle starting at [x], pointing right for a positive width and left for a negative one. */
    private fun triangle(canvas: Canvas, x: Float, y: Float, w: Float) {
        path.reset()
        val back = if (w > 0) x else x - w
        path.moveTo(back, y - 22f)
        path.lineTo(back + w, y)
        path.lineTo(back, y + 22f)
        path.close()
        canvas.drawPath(path, paint)
    }

    private fun drawSpeaker(canvas: Canvas, x: Float, y: Float) {
        paint.color = Color.WHITE
        paint.style = Paint.Style.FILL
        path.reset()
        path.moveTo(x, y + 4f)
        path.lineTo(x + 6f, y + 4f)
        path.lineTo(x + 13f, y - 2f)
        path.lineTo(x + 13f, y + 16f)
        path.lineTo(x + 6f, y + 10f)
        path.lineTo(x, y + 10f)
        path.close()
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.5f
        canvas.drawArc(x + 9f, y + 1f, x + 20f, y + 13f, -60f, 120f, false, paint)
        canvas.drawArc(x + 7f, y - 4f, x + 26f, y + 18f, -55f, 110f, false, paint)
    }

    /** The cast symbol. It doesn't do anything yet. */
    private fun drawCast(canvas: Canvas, x: Float, y: Float) {
        paint.color = Color.WHITE
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        path.reset()
        path.moveTo(x + 2f, y + 3f)
        path.lineTo(x + 2f, y)
        path.lineTo(x + 22f, y)
        path.lineTo(x + 22f, y + 16f)
        path.lineTo(x + 14f, y + 16f)
        canvas.drawPath(path, paint)
        canvas.drawArc(x - 8f, y + 6f, x + 12f, y + 26f, -90f, 90f, false, paint)
        canvas.drawArc(x - 4f, y + 10f, x + 8f, y + 22f, -90f, 90f, false, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(x + 3f, y + 15f, 2f, paint)
    }

    /** Which control is at this point of the view. */
    private fun controlAt(px: Float, py: Float): Int {
        val x = (px - originX) / unit
        val y = (py - originY) / unit
        val mid = blockW / 2f
        val buttons = 98f + 2 * gap
        val bar = buttons + 64f + gap
        return when {
            x < -12f || x > blockW + 12f -> NONE
            y in -14f..36f -> if (x > blockW - 34f) CAST else if (x >= 30f) VOLUME else NONE
            y in (buttons - 8f)..(buttons + 72f) -> when (x) {
                in (mid - 150f)..(mid - 60f) -> PREVIOUS
                in (mid - 45f)..(mid + 45f) -> PLAY
                in (mid + 60f)..(mid + 150f) -> NEXT
                else -> NONE
            }
            y in (bar - 16f)..(bar + 30f) -> SEEK
            else -> NONE
        }
    }

    /** True if a touch here belongs to a control, so it must not swipe modes or turn the screen off. */
    fun isControl(x: Float, y: Float) = player != null && controlAt(x, y) != NONE

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val c = player ?: return false
        val x = (event.x - originX) / unit
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                held = controlAt(event.x, event.y)
                val seekable = ((c.playbackState?.actions ?: 0L) and PlaybackState.ACTION_SEEK_TO) != 0L
                if (held == SEEK && (!seekable || duration() <= 0)) held = NONE
                if (held == NONE) return false
                drag(c, x)
            }
            MotionEvent.ACTION_MOVE -> drag(c, x)
            MotionEvent.ACTION_UP -> {
                val same = controlAt(event.x, event.y) == held
                when (held) {
                    SEEK -> c.transportControls.seekTo((heldAt * duration()).toLong())
                    PREVIOUS -> if (same) c.transportControls.skipToPrevious()
                    NEXT -> if (same) c.transportControls.skipToNext()
                    PLAY -> if (same) {
                        if (playing()) c.transportControls.pause() else c.transportControls.play()
                    }
                }
                held = NONE
                postInvalidateDelayed(200L)
            }
            MotionEvent.ACTION_CANCEL -> held = NONE
        }
        invalidate()
        return true
    }

    private fun drag(c: MediaController, x: Float) {
        if (held == SEEK) heldAt = (x / blockW).coerceIn(0f, 1f)
        if (held == VOLUME) {
            heldAt = ((x - 40f) / (blockW - 78f)).coerceIn(0f, 1f)
            val max = c.playbackInfo?.maxVolume ?: return
            c.setVolumeTo(Math.round(heldAt * max), 0)
        }
    }
}
