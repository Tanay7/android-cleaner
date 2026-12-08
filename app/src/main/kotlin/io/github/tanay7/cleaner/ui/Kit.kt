package io.github.tanay7.cleaner.ui

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import io.github.tanay7.cleaner.R
import io.github.tanay7.cleaner.sys.Prefs
import io.github.tanay7.photocleaner.Bridge
import kotlin.math.roundToInt

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/** The look: Budget Tracker's Kraft paper (or Walnut, its dark companion), as Task Tracker draws it. */
object Look {
    fun dark(c: Context): Boolean = when (Prefs(c).theme) {
        Prefs.THEME_WALNUT -> true
        Prefs.THEME_SYSTEM -> (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        else -> false
    }

    fun theme(c: Context): Int = if (dark(c)) R.style.Theme_Cleaner_Walnut else R.style.Theme_Cleaner_Kraft

    /** The app's colours for Photo Cleaner's screens. */
    fun hostColors(c: Context): Bridge.HostColors {
        val t = ContextThemeWrapper(c.applicationContext, theme(c))
        fun col(res: Int) = t.getColor(res)
        val primary = col(R.color.primary)
        return Bridge.HostColors(
            dark = dark(c), primary = primary, onPrimary = col(R.color.on_primary),
            primaryContainer = blend(col(R.color.primary_container), col(R.color.surface)), onPrimaryContainer = col(R.color.text),
            secondaryContainer = col(R.color.surface2), onSecondaryContainer = col(R.color.text),
            background = col(R.color.bg), surface = col(R.color.surface), surfaceHigh = col(R.color.surface2),
            onSurface = col(R.color.text), onSurfaceVariant = col(R.color.text2), outline = col(R.color.outline),
            danger = col(R.color.danger), keep = col(R.color.success),
        )
    }

    /** A translucent colour laid on an opaque one. */
    fun blend(top: Int, under: Int): Int {
        val a = (top ushr 24) / 255f
        fun ch(s: Int) = (((top shr s) and 0xFF) * a + ((under shr s) and 0xFF) * (1 - a)).roundToInt()
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}

/** Small builders for every screen's views, ported from Task Tracker's Kit. */
object Kit {
    fun dp(c: Context, v: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.resources.displayMetrics).roundToInt()
    fun dp(c: Context, v: Int): Int = dp(c, v.toFloat())
    fun color(c: Context, res: Int): Int = c.getColor(res)
    val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    fun lp(w: Int, h: Int) = LinearLayout.LayoutParams(w, h)
    fun weight(w: Float) = LinearLayout.LayoutParams(0, WRAP, w)
    fun margins(c: Context, w: Int, h: Int, l: Int, t: Int, r: Int, b: Int) =
        LinearLayout.LayoutParams(w, h).apply { setMargins(dp(c, l), dp(c, t), dp(c, r), dp(c, b)) }

    // ------------------------------------------------------------------ containers

    fun card(c: Context): LinearLayout = column(c).apply {
        setBackgroundResource(R.drawable.bg_card)
        setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14))
    }

    fun hero(c: Context): LinearLayout = column(c).apply {
        setBackgroundResource(R.drawable.bg_hero)
        val p = dp(c, 20)
        setPadding(p, p, p, p)
        elevation = dp(c, 2).toFloat()
    }

    fun row(c: Context): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun column(c: Context): LinearLayout = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }

    fun space(c: Context, h: Int) = View(c).apply { layoutParams = lp(MATCH, dp(c, h)) }
    fun hspace(c: Context, w: Int) = View(c).apply { layoutParams = lp(dp(c, w), 1) }

    fun divider(c: Context) = View(c).apply {
        setBackgroundColor(color(c, R.color.outline))
        layoutParams = lp(MATCH, dp(c, 0.7f).coerceAtLeast(1))
    }

    // ------------------------------------------------------------------ text

    fun text(c: Context, s: CharSequence, sp: Float, colorRes: Int = R.color.text): TextView = TextView(c).apply {
        text = s
        textSize = sp
        setTextColor(color(c, colorRes))
    }

    fun bold(c: Context, s: CharSequence, sp: Float, colorRes: Int = R.color.text): TextView =
        text(c, s, sp, colorRes).apply { typeface = medium }

    fun white(c: Context, s: CharSequence, sp: Float, bold: Boolean, alpha: Float): TextView = TextView(c).apply {
        text = s
        textSize = sp
        setTextColor(((alpha * 255).toInt() shl 24) or 0xFFFFFF)
        typeface = if (bold) medium else Typeface.DEFAULT
    }

    fun <T : TextView> single(t: T): T = t.apply {
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
    }

    fun <T : TextView> lines(t: T, max: Int): T = t.apply {
        maxLines = max
        ellipsize = TextUtils.TruncateAt.END
    }

    /** A card's title, with an optional action on the right ("Clean", "See all"). */
    fun header(c: Context, title: CharSequence, action: CharSequence? = null, onAction: (() -> Unit)? = null): LinearLayout = row(c).apply {
        setPadding(0, 0, 0, dp(c, 8))
        addView(single(bold(c, title, 16f)), weight(1f))
        if (action != null && onAction != null) {
            addView(bold(c, action, 14f, R.color.primary).apply {
                setPadding(dp(c, 8), dp(c, 4), dp(c, 4), dp(c, 4))
                setBackgroundResource(R.drawable.bg_drawer_item)
                setOnClickListener { onAction() }
            })
        }
    }

    /** A small caption above a section. */
    fun label(c: Context, s: CharSequence): TextView = bold(c, s.toString().uppercase(), 12f, R.color.text3).apply {
        letterSpacing = 0.05f
        setPadding(dp(c, 4), dp(c, 16), 0, dp(c, 8))
    }

    // ------------------------------------------------------------------ icons

    /** An icon in a tinted circle. */
    fun glyph(c: Context, drawable: Int, tint: Int, sizeDp: Int): ImageView = ImageView(c).apply {
        setImageResource(drawable)
        scaleType = ImageView.ScaleType.CENTER
        imageTintList = ColorStateList.valueOf(tint)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor((tint and 0x00FFFFFF) or 0x26000000)
        }
        layoutParams = lp(dp(c, sizeDp), dp(c, sizeDp))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun vector(c: Context, drawable: Int, tint: Int, sizeDp: Int): ImageView = ImageView(c).apply {
        setImageResource(drawable)
        imageTintList = ColorStateList.valueOf(tint)
        layoutParams = lp(dp(c, sizeDp), dp(c, sizeDp))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** A 48 dp icon button. */
    fun iconButton(c: Context, drawable: Int, description: String, onClick: (View) -> Unit): ImageButton = ImageButton(c).apply {
        setImageResource(drawable)
        imageTintList = ColorStateList.valueOf(color(c, R.color.text2))
        setBackgroundResource(R.drawable.bg_drawer_item)
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = description
        layoutParams = lp(dp(c, 48), dp(c, 48))
        setOnClickListener(onClick)
    }

    /** A small rounded label in a colour. */
    fun pill(c: Context, s: CharSequence, tint: Int): TextView = bold(c, s, 12f).apply {
        setTextColor(tint)
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        background = GradientDrawable().apply {
            cornerRadius = dp(c, 100).toFloat()
            setColor((tint and 0x00FFFFFF) or 0x2A000000)
        }
        setPadding(dp(c, 8), dp(c, 2), dp(c, 8), dp(c, 3))
    }

    // ------------------------------------------------------------------ rows

    /** Leading view, title and subtitle, and an optional value on the right. */
    fun listRow(c: Context, leading: View?, title: CharSequence, subtitle: CharSequence?, value: CharSequence?): LinearLayout = row(c).apply {
        setPadding(0, dp(c, 9), 0, dp(c, 9))
        minimumHeight = dp(c, 56)
        if (leading != null) {
            addView(leading)
            addView(hspace(c, 12))
        }
        val texts = column(c)
        texts.addView(lines(text(c, title, 16f), 2))
        if (!subtitle.isNullOrEmpty()) texts.addView(lines(text(c, subtitle, 13f, R.color.text3), 3))
        addView(texts, weight(1f))
        if (value != null) addView(bold(c, value, 15f, R.color.text2).apply { setPadding(dp(c, 8), 0, 0, 0) })
    }

    /** A titled card in a list of settings, to fill with [settingRow]. */
    fun section(c: Context, list: LinearLayout, title: CharSequence): LinearLayout {
        list.addView(label(c, title))
        val card = card(c)
        card.setPadding(dp(c, 14), dp(c, 4), dp(c, 14), dp(c, 4))
        list.addView(card, lp(MATCH, WRAP))
        return card
    }

    fun settingRow(c: Context, card: LinearLayout, icon: Int, title: CharSequence, subtitle: CharSequence?, value: CharSequence?, onClick: (() -> Unit)?): LinearLayout {
        val row = listRow(c, if (icon == 0) null else glyph(c, icon, color(c, R.color.primary), 36), title, subtitle, value)
        if (onClick != null) clickable(row) { onClick() }
        if (card.childCount > 0) card.addView(divider(c))
        card.addView(row)
        return row
    }

    fun settingSwitch(c: Context, card: LinearLayout, title: String, subtitle: String?, on: Boolean, changed: (Boolean) -> Unit): LinearLayout {
        if (card.childCount > 0) card.addView(divider(c))
        val row = listRow(c, null, title, subtitle, null)
        @Suppress("UseSwitchCompatOrMaterialCode")
        val sw = android.widget.Switch(c)
        sw.isChecked = on
        sw.contentDescription = title
        sw.setOnCheckedChangeListener { _, b -> changed(b) }
        row.addView(sw)
        clickable(row) { sw.toggle() }
        card.addView(row)
        return row
    }

    fun clickable(v: View, onClick: (View) -> Unit) {
        v.setBackgroundResource(R.drawable.bg_drawer_item)
        v.setOnClickListener(onClick)
    }

    // ------------------------------------------------------------------ controls

    fun chip(c: Context, s: CharSequence, selected: Boolean, onClick: ((View) -> Unit)?): TextView =
        bold(c, s, 14f, if (selected) R.color.primary else R.color.text2).apply {
            setBackgroundResource(R.drawable.bg_chip)
            isSelected = selected
            gravity = Gravity.CENTER
            minHeight = dp(c, 36)
            isSingleLine = true
            setPadding(dp(c, 14), 0, dp(c, 14), 0)
            if (onClick != null) setOnClickListener(onClick)
        }

    /** Material 3 style segmented switch. */
    fun segmented(c: Context, labels: Array<String>, selected: Int, changed: (Int) -> Unit): LinearLayout {
        val box = row(c)
        box.setBackgroundResource(R.drawable.bg_segment)
        val p = dp(c, 3)
        box.setPadding(p, p, p, p)
        for ((i, s) in labels.withIndex()) {
            val t = single(bold(c, s, 14f, if (i == selected) R.color.text else R.color.text2))
            t.gravity = Gravity.CENTER
            t.setBackgroundResource(R.drawable.bg_segment_item)
            t.isSelected = i == selected
            t.minHeight = dp(c, 36)
            fit(t, 9f)
            t.setOnClickListener {
                for (j in 0 until box.childCount) {
                    val o = box.getChildAt(j) as TextView
                    o.isSelected = j == i
                    o.setTextColor(color(c, if (j == i) R.color.text else R.color.text2))
                }
                changed(i)
            }
            box.addView(t, LinearLayout.LayoutParams(0, dp(c, 36), 1f))
        }
        return box
    }

    /** style 0 filled, 1 tonal, 2 text. */
    fun button(c: Context, s: CharSequence, style: Int, onClick: (View) -> Unit): TextView =
        bold(c, s, 15f, if (style == 0) R.color.on_primary else R.color.primary).apply {
            gravity = Gravity.CENTER
            minHeight = dp(c, 46)
            setPadding(dp(c, 18), 0, dp(c, 18), 0)
            setBackgroundResource(when (style) { 0 -> R.drawable.bg_button; 1 -> R.drawable.bg_button_tonal; else -> R.drawable.bg_drawer_item })
            setOnClickListener(onClick)
        }

    /** A white button for the hero card. */
    fun heroButton(c: Context, s: CharSequence, onClick: (View) -> Unit): TextView = bold(c, s, 15f).apply {
        setTextColor(color(c, R.color.primary))
        gravity = Gravity.CENTER
        minHeight = dp(c, 46)
        setPadding(dp(c, 20), 0, dp(c, 20), 0)
        background = android.graphics.drawable.RippleDrawable(
            ColorStateList.valueOf(color(c, R.color.ripple)),
            GradientDrawable().apply { cornerRadius = dp(c, 14).toFloat(); setColor(0xF2FFFFFF.toInt()) }, null,
        )
        setOnClickListener(onClick)
    }

    fun empty(c: Context, emoji: String, title: CharSequence, subtitle: CharSequence?, action: CharSequence? = null, onAction: (() -> Unit)? = null): LinearLayout =
        column(c).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            val p = dp(c, 24)
            setPadding(p, dp(c, 28), p, dp(c, 28))
            addView(text(c, emoji, 44f).apply { gravity = Gravity.CENTER })
            addView(bold(c, title, 17f).apply { gravity = Gravity.CENTER; setPadding(0, dp(c, 10), 0, dp(c, 4)) })
            if (subtitle != null) addView(text(c, subtitle, 14f, R.color.text2).apply { gravity = Gravity.CENTER })
            if (action != null && onAction != null) {
                addView(button(c, action, 1) { onAction() }, lp(WRAP, WRAP).apply { topMargin = dp(c, 16) })
            }
        }

    /** Shrinks a one-line text until it fits (not below [minSp]) instead of cutting it off. */
    fun fit(t: TextView, minSp: Float) {
        t.addOnLayoutChangeListener { _, l, _, r, _, _, _, _, _ ->
            val avail = r - l - t.paddingLeft - t.paddingRight
            val s = t.text
            if (avail <= 0 || s.isEmpty()) return@addOnLayoutChangeListener
            val need = t.paint.measureText(s.toString())
            val min = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, minSp, t.resources.displayMetrics)
            val px = t.textSize
            if (need > avail && px > min + 0.5f) {
                val next = maxOf(min, px * avail / need * 0.97f)
                t.post { t.setTextSize(TypedValue.COMPLEX_UNIT_PX, next) }
            }
        }
    }

    /** A number with a caption under it. */
    fun stat(c: Context, label: CharSequence, value: CharSequence, valueColor: Int): LinearLayout = column(c).apply {
        addView(single(bold(c, value, 20f)).apply { setTextColor(valueColor); fit(this, 10f) })
        addView(single(text(c, label, 12f, R.color.text3)).apply { fit(this, 8f) })
    }

    /** A thin rounded progress bar in the accent; max 1000. */
    fun bar(c: Context, heightDp: Int = 6): ProgressBar = ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal).apply {
        progressDrawable = c.getDrawable(R.drawable.bg_progress)
        max = 1000
        isIndeterminate = false
        layoutParams = lp(MATCH, dp(c, heightDp))
    }

    /** A spinning wheel in the accent. */
    fun spinner(c: Context, sizeDp: Int): ProgressBar = ProgressBar(c).apply {
        indeterminateTintList = ColorStateList.valueOf(color(c, R.color.primary))
        layoutParams = lp(dp(c, sizeDp), dp(c, sizeDp))
    }
}

/** A short message at the bottom of a screen, gone after a few seconds. */
object Snack {
    private val TAG = Any()
    var bottomInset = 0

    fun show(frame: FrameLayout?, text: CharSequence) {
        if (frame == null) return
        for (i in frame.childCount - 1 downTo 0) if (frame.getChildAt(i).tag === TAG) frame.removeViewAt(i)
        val c = frame.context
        val bar = Kit.row(c)
        bar.tag = TAG
        bar.setBackgroundResource(R.drawable.bg_snackbar)
        bar.elevation = Kit.dp(c, 6).toFloat()
        bar.setPadding(Kit.dp(c, 16), Kit.dp(c, 4), Kit.dp(c, 16), Kit.dp(c, 4))
        bar.minimumHeight = Kit.dp(c, 52)
        bar.addView(Kit.text(c, text, 15f, R.color.snackbar_text).apply { maxLines = 3 }, Kit.weight(1f))
        val lp = FrameLayout.LayoutParams(
            minOf(Kit.dp(c, 560), if (frame.width > 0) frame.width - Kit.dp(c, 24) else MATCH), WRAP,
        )
        lp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        lp.setMargins(Kit.dp(c, 12), 0, Kit.dp(c, 12), Kit.dp(c, 12) + bottomInset)
        frame.addView(bar, lp)
        bar.alpha = 0f
        bar.translationY = Kit.dp(c, 24).toFloat()
        bar.animate().alpha(1f).translationY(0f).setDuration(180).start()
        bar.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        bar.postDelayed({
            if (bar.parent != null) bar.animate().alpha(0f).setDuration(150).withEndAction { (bar.parent as? ViewGroup)?.removeView(bar) }.start()
        }, 3500)
    }
}
