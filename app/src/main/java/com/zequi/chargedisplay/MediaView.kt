package com.zequi.chargedisplay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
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

private const val SHADOW_SQUARE = 160f
private const val SHADOW_MARGIN = 48f
private const val NONE = 0
private const val VOLUME = 1
private const val SEEK = 2
private const val PREVIOUS = 3
private const val PLAY = 4
private const val NEXT = 5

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
    private val shadow = makeShadow()
    private val gray = Color.rgb(196, 196, 198)

    // The controls are drawn on a 627 x 498 grid (x from 731, y from 123), measured from the reference design.
    // This is where that grid was last drawn.
    private var originX = 0f
    private var originY = 0f
    private var unit = 1f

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

    /** A blurred rounded square, drawn once and then stretched behind the cover. */
    private fun makeShadow(): Bitmap {
        val side = (SHADOW_SQUARE + 2 * SHADOW_MARGIN).toInt()
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val brush = Paint(Paint.ANTI_ALIAS_FLAG)
        brush.color = Color.argb(75, 0, 0, 0)
        brush.maskFilter = BlurMaskFilter(SHADOW_MARGIN / 2f, BlurMaskFilter.Blur.NORMAL)
        val end = SHADOW_MARGIN + SHADOW_SQUARE
        Canvas(bitmap).drawRoundRect(SHADOW_MARGIN, SHADOW_MARGIN, end, end, 8f, 8f, brush)
        return bitmap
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
        val coverBox: RectF
        val controlsBox: RectF
        if (w > h) {
            // Cover and controls are equally tall, 88 grid units apart, and centered together beside the camera
            val k = min(h * 0.748f / 498f, (w - camera - h * 0.1f) / 1213f)
            val left = (w - 1213f * k) / 2f
            val top = (h - 498f * k) / 2f
            val cameraRight = rotationNow == Surface.ROTATION_270
            val x = if (cameraRight) left - camera / 2f else left + camera / 2f
            val coverX = if (cameraRight) x + 715f * k else x
            val controlsX = if (cameraRight) x else x + 586f * k
            coverBox = RectF(coverX, top, coverX + 498f * k, top + 498f * k)
            controlsBox = RectF(controlsX, top, controlsX + 627f * k, top + 498f * k)
        } else {
            // Cover and controls are equally wide, one in each half
            val size = min(w * 0.84f, h * 0.4f)
            val tall = size * 498f / 627f
            val flipped = rotationNow == Surface.ROTATION_180
            val upper = if (flipped) h * 0.25f else camera + (h / 2f - camera) / 2f
            val lower = if (flipped) h / 2f + (h / 2f - camera) / 2f else h * 0.75f
            val coverY = if (flipped) lower else upper
            val controlsY = if (flipped) upper else lower
            coverBox = RectF((w - size) / 2f, coverY - size / 2f, (w + size) / 2f, coverY + size / 2f)
            controlsBox = RectF((w - size) / 2f, controlsY - tall / 2f, (w + size) / 2f, controlsY + tall / 2f)
        }
        drawCover(canvas, coverBox)
        drawControls(canvas, controlsBox)
        if (playing() && isShown) postInvalidateDelayed(500L)
    }

    private fun drawCover(canvas: Canvas, box: RectF) {
        val size = box.width()
        val corner = size * 0.045f
        val save = canvas.save()
        canvas.rotate(spin, box.centerX(), box.centerY())
        paint.style = Paint.Style.FILL
        // A wide, soft shadow that fades out with no visible end
        val spread = size * SHADOW_MARGIN / SHADOW_SQUARE
        val drop = size * 0.02f
        paint.color = Color.BLACK
        canvas.drawBitmap(shadow, null, RectF(box.left - spread, box.top - spread + drop, box.right + spread, box.bottom + spread + drop), paint)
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

    private fun drawControls(canvas: Canvas, box: RectF) {
        unit = box.width() / 627f
        originX = box.left
        originY = box.top

        val save = canvas.save()
        canvas.rotate(spin, box.centerX(), box.centerY())
        canvas.translate(originX, originY)
        canvas.scale(unit, unit)
        canvas.translate(-731f, -123f)

        val info = player?.playbackInfo
        val volume = if (held == VOLUME) heldAt
        else if (info != null && info.maxVolume > 0) info.currentVolume.toFloat() / info.maxVolume else 0f
        drawSpeaker(canvas)
        drawBar(canvas, 822f, 1358f, 148f, volume)

        val meta = player?.metadata
        line(canvas, meta?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Unknown title", 262f, 50f, true, Color.rgb(244, 244, 244))
        line(canvas, meta?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "", 310f, 36f, false, Color.argb(115, 255, 255, 255))

        // Previous and next are mirror images, so play/pause sits exactly between them
        triangle(canvas, 854f, 815f, 23f)
        triangle(canvas, 903f, 864f, 23f)
        triangle(canvas, 1187f, 1226f, 23f)
        triangle(canvas, 1236f, 1275f, 23f)
        if (playing()) {
            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            canvas.drawRoundRect(1010f, 393f, 1037f, 487f, 9f, 9f, paint)
            canvas.drawRoundRect(1053f, 393f, 1080f, 487f, 9f, 9f, paint)
        } else {
            // Same center as the pause bars
            triangle(canvas, 1006f, 1084f, 43f)
        }

        val total = duration()
        val now = if (held == SEEK) (heldAt * total).toLong() else position()
        drawBar(canvas, 731f, 1358f, 569f, if (total > 0) now.toFloat() / total else 0f)
        text.typeface = Typeface.DEFAULT_BOLD
        text.textSize = 27f
        text.color = Color.argb(166, 255, 255, 255)
        text.textAlign = Paint.Align.LEFT
        canvas.drawText(time(now), 731f, 616f, text)
        text.textAlign = Paint.Align.RIGHT
        if (total > 0) canvas.drawText("−" + time(total - now), 1358f, 616f, text)
        canvas.restoreToCount(save)
    }

    private fun time(ms: Long) = String.format(Locale.US, "%d:%02d", ms / 60000, ms / 1000 % 60)

    private fun line(canvas: Canvas, s: String, baseline: Float, size: Float, bold: Boolean, color: Int) {
        text.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        text.textSize = size
        text.color = color
        text.textAlign = Paint.Align.CENTER
        val fits = TextUtils.ellipsize(s, text, 627f, TextUtils.TruncateAt.END).toString()
        canvas.drawText(fits, 1045f, baseline, text)
    }

    /** A rounded bar, a little grayer than the buttons. */
    private fun drawBar(canvas: Canvas, from: Float, to: Float, y: Float, level: Float) {
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(56, 255, 255, 255)
        canvas.drawRoundRect(from, y - 10f, to, y + 10f, 10f, 10f, paint)
        val save = canvas.save()
        canvas.clipRect(from, y - 10f, from + (to - from) * level.coerceIn(0f, 1f), y + 10f)
        paint.color = gray
        canvas.drawRoundRect(from, y - 10f, to, y + 10f, 10f, 10f, paint)
        canvas.restoreToCount(save)
    }

    /** A button triangle with soft corners, from its flat side at [back] to its point at [tip]. */
    private fun triangle(canvas: Canvas, back: Float, tip: Float, half: Float) {
        path.reset()
        path.moveTo(back, 440f - half)
        path.lineTo(tip, 440f)
        path.lineTo(back, 440f + half)
        path.close()
        paint.color = Color.WHITE
        paint.style = Paint.Style.FILL_AND_STROKE
        paint.strokeWidth = 10f
        paint.strokeJoin = Paint.Join.ROUND
        canvas.drawPath(path, paint)
    }

    private fun drawSpeaker(canvas: Canvas) {
        paint.color = gray
        paint.style = Paint.Style.FILL_AND_STROKE
        paint.strokeWidth = 5f
        paint.strokeJoin = Paint.Join.ROUND
        path.reset()
        path.moveTo(745f, 141f)
        path.lineTo(757f, 141f)
        path.lineTo(772f, 129f)
        path.lineTo(772f, 167f)
        path.lineTo(757f, 155f)
        path.lineTo(745f, 155f)
        path.close()
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawArc(768f, 134f, 790f, 162f, -55f, 110f, false, paint)
        canvas.drawArc(766f, 126f, 802f, 170f, -52f, 104f, false, paint)
        paint.strokeCap = Paint.Cap.BUTT
    }

    /** Which control is at this point of the view. */
    private fun controlAt(px: Float, py: Float): Int {
        val x = (px - originX) / unit + 731f
        val y = (py - originY) / unit + 123f
        return when {
            x < 700f || x > 1390f -> NONE
            y in 103f..193f -> if (x >= 800f) VOLUME else NONE
            y in 370f..510f -> when (x) {
                in 769f..949f -> PREVIOUS
                in 960f..1130f -> PLAY
                in 1141f..1321f -> NEXT
                else -> NONE
            }
            y in 530f..625f -> SEEK
            else -> NONE
        }
    }

    /** True if a touch here belongs to a control, so it must not swipe modes or turn the screen off. */
    fun isControl(x: Float, y: Float) = player != null && controlAt(x, y) != NONE

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val c = player ?: return false
        val x = (event.x - originX) / unit + 731f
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
        if (held == SEEK) heldAt = ((x - 731f) / 627f).coerceIn(0f, 1f)
        if (held == VOLUME) {
            heldAt = ((x - 822f) / 536f).coerceIn(0f, 1f)
            val max = c.playbackInfo?.maxVolume ?: return
            c.setVolumeTo(Math.round(heldAt * max), 0)
        }
    }
}
