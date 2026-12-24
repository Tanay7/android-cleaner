package io.github.tanay7.cleaner.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup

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
        if (this.fraction == fraction.coerceIn(0f, 1f) && this.center == center && this.caption == caption) return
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

/**
 * Children in rows of equal cells, as many as fit (each at least [cell] wide), each child centred in its cell: tiles
 * and swatches spread evenly at any width.
 */
@SuppressLint("ViewConstructor")
class Grid(c: Context, private val cell: Int, private val rowGap: Int) : ViewGroup(c) {
    private fun columns(width: Int) = ((width - paddingLeft - paddingRight) / cell).coerceAtLeast(1)

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val width = MeasureSpec.getSize(widthSpec)
        val cols = columns(width)
        val cellSpec = MeasureSpec.makeMeasureSpec((width - paddingLeft - paddingRight) / cols, MeasureSpec.AT_MOST)
        var height = 0
        var rowHeight = 0
        var shown = 0
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            if (v.visibility == GONE) continue
            // Each child's own height (a swatch is 38 dp with nothing inside it): an empty view measured without one is 0 high.
            v.measure(getChildMeasureSpec(cellSpec, 0, v.layoutParams.width), getChildMeasureSpec(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), 0, v.layoutParams.height))
            if (shown % cols == 0 && shown > 0) {
                height += rowHeight + rowGap
                rowHeight = 0
            }
            rowHeight = maxOf(rowHeight, v.measuredHeight)
            shown++
        }
        setMeasuredDimension(width, resolveSize(height + rowHeight + paddingTop + paddingBottom, heightSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val cols = columns(r - l)
        val cellWidth = (r - l - paddingLeft - paddingRight) / cols
        var y = paddingTop
        var rowHeight = 0
        var shown = 0
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            if (v.visibility == GONE) continue
            val col = shown % cols
            if (col == 0 && shown > 0) {
                y += rowHeight + rowGap
                rowHeight = 0
            }
            val x = paddingLeft + col * cellWidth + (cellWidth - v.measuredWidth) / 2
            v.layout(x, y, x + v.measuredWidth, y + v.measuredHeight)
            rowHeight = maxOf(rowHeight, v.measuredHeight)
            shown++
        }
    }

    override fun generateDefaultLayoutParams() = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
}
