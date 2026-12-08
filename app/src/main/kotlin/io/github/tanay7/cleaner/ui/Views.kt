package io.github.tanay7.cleaner.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

/** A progress ring with a big number in the middle and a caption under it (Task Tracker's). Made in code only. */
@SuppressLint("ViewConstructor")
class RingView(c: Context, trackColor: Int, arcColor: Int, textColor: Int, captionColor: Int) : View(c) {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG)
    private val big = Paint(Paint.ANTI_ALIAS_FLAG)
    private val small = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private var fraction = 0f
    private var center = ""
    private var caption = ""

    init {
        val sw = Kit.dp(c, 9).toFloat()
        for (p in arrayOf(track, arc)) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = sw
            p.strokeCap = Paint.Cap.ROUND
        }
        track.color = trackColor
        arc.color = arcColor
        big.color = textColor
        big.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        big.textAlign = Paint.Align.CENTER
        small.color = captionColor
        small.textAlign = Paint.Align.CENTER
    }

    fun set(fraction: Float, center: String, caption: String) {
        this.fraction = fraction.coerceIn(0f, 1f)
        this.center = center
        this.caption = caption
        contentDescription = "$center $caption"
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        var size = minOf(MeasureSpec.getSize(w), MeasureSpec.getSize(h))
        if (MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED) size = MeasureSpec.getSize(w)
        setMeasuredDimension(size, size)
    }

    override fun onDraw(c: Canvas) {
        val s = minOf(width, height).toFloat()
        val pad = arc.strokeWidth / 2f + 1
        r.set(pad, pad, s - pad, s - pad)
        c.drawArc(r, 0f, 360f, false, track)
        if (fraction > 0) c.drawArc(r, -90f, 360 * fraction, false, arc)
        big.textSize = s * (if (center.length > 4) 0.2f else 0.24f)
        small.textSize = s * 0.105f
        val cy = s / 2f + big.textSize * (if (caption.isEmpty()) 0.35f else 0.2f)
        c.drawText(center, s / 2f, cy, big)
        if (caption.isNotEmpty()) c.drawText(caption, s / 2f, cy + small.textSize * 1.45f, small)
    }
}

/** A rounded bar split into coloured parts (what fills the storage), on a track. Made in code only. */
@SuppressLint("ViewConstructor")
class StackBar(c: Context, private val trackColor: Int) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private var parts: List<Pair<Float, Int>> = emptyList()
    private val clip = android.graphics.Path()

    fun set(parts: List<Pair<Float, Int>>) {
        this.parts = parts
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val h = height.toFloat()
        val w = width.toFloat()
        val rad = h / 2
        paint.color = trackColor
        r.set(0f, 0f, w, h)
        c.drawRoundRect(r, rad, rad, paint)
        val save = c.save()
        clip.rewind()
        clip.addRoundRect(r, rad, rad, android.graphics.Path.Direction.CW)
        c.clipPath(clip)
        var x = 0f
        for ((f, color) in parts) {
            val pw = (f.coerceIn(0f, 1f) * w)
            if (pw <= 0) continue
            paint.color = color
            c.drawRect(x, 0f, minOf(w, x + pw), h, paint)
            x += pw
        }
        c.restoreToCount(save)
    }
}
