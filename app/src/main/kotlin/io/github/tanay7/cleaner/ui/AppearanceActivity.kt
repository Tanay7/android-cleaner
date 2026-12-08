package io.github.tanay7.cleaner.ui

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import io.github.tanay7.cleaner.R
import io.github.tanay7.cleaner.sys.Prefs

/**
 * Theme and colours, as Budget Tracker offers them: its backgrounds in three groups and its accent colours, with a
 * preview in the chosen look. Picking a background keeps your accent; the one it was designed with is a tap away.
 */
class AppearanceActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var scroll: ScrollView
    private lateinit var list: LinearLayout

    override fun onCreate(state: Bundle?) {
        prefs = Prefs(this)
        Look.apply(this)
        super.onCreate(state)
        window.setDecorFitsSystemWindows(false)

        val root = Kit.column(this)
        val bar = Kit.row(this)
        bar.minimumHeight = dp(60)
        bar.setPadding(dp(4), 0, dp(8), 0)
        bar.addView(Kit.iconButton(this, R.drawable.ic_back, "Back") { finish() })
        bar.addView(Kit.single(Kit.bold(this, "Theme and colours", 22f)), Kit.weight(1f).apply { marginStart = dp(6) })
        if (prefs.look != Look.KRAFT || prefs.accent != Look.TEAL) {
            bar.addView(Kit.iconButton(this, R.drawable.ic_undo, "Back to Kraft paper and Teal") { pick(Look.KRAFT, Look.TEAL) })
        }
        root.addView(bar, Kit.lp(MATCH, WRAP))
        scroll = ScrollView(this)
        scroll.clipToPadding = false
        list = Kit.column(this)
        list.setPadding(dp(16), 0, dp(16), dp(24))
        scroll.addView(list, FrameLayout.LayoutParams(MATCH, WRAP))
        root.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        setContentView(root)
        root.setOnApplyWindowInsetsListener { v, insets ->
            val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(b.left, b.top, b.right, 0)
            scroll.setPadding(0, 0, 0, b.bottom)
            insets
        }

        preview()
        backgrounds()
        accents()
        // Made again in the new look after each pick: at the same place.
        state?.getInt("scroll")?.let { y -> scroll.post { scroll.scrollTo(0, y) } }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("scroll", scroll.scrollY)
    }

    private fun dp(v: Int) = Kit.dp(this, v)

    private fun pick(look: Int = prefs.look, accent: Int = prefs.accent) {
        if (look == prefs.look && accent == prefs.accent) return
        prefs.look = look
        prefs.accent = accent
        recreate()
    }

    // ------------------------------------------------------------------ preview

    private fun preview() {
        list.addView(Kit.label(this, "Preview"))
        val hero = Kit.hero(this)
        val top = Kit.row(this)
        val ring = RingView(this, 0x40FFFFFF, 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0xD9FFFFFF.toInt())
        ring.set(0.64f, "64%", "used")
        top.addView(ring, Kit.lp(dp(80), dp(80)))
        val words = Kit.column(this)
        words.setPadding(dp(16), 0, 0, 0)
        words.addView(Kit.single(Kit.white(this, "Phone storage", 13f, false, 0.85f)))
        words.addView(Kit.single(Kit.white(this, "82 GB used", 22f, true, 1f)))
        words.addView(Kit.single(Kit.white(this, "1.4 GB of junk can go", 14f, false, 0.85f)))
        top.addView(words, Kit.weight(1f))
        hero.addView(top)
        hero.addView(Kit.heroButton(this, "Clean 1.4 GB") {}.apply { isClickable = false }, Kit.margins(this, MATCH, WRAP, 0, 16, 0, 0))
        list.addView(hero, Kit.lp(MATCH, WRAP).apply { bottomMargin = dp(10) })

        val card = Kit.card(this)
        card.addView(Kit.header(this, "Junk found", "See all") {})
        card.addView(Kit.listRow(this, Kit.glyph(this, R.drawable.ic_broom, Look.ink(this), 36), "Thumbnail caches", "62 items · safe to clean", "24 MB"))
        card.addView(Kit.divider(this))
        card.addView(Kit.listRow(this, Kit.glyph(this, R.drawable.ic_folder, getColor(R.color.warning), 36), "Leftovers of removed apps", "3 items · look first", "372 MB"))
        val controls = Kit.row(this)
        controls.setPadding(0, dp(10), 0, 0)
        controls.addView(Kit.chip(this, "Safe", true, null))
        controls.addView(Kit.hspace(this, 8))
        controls.addView(Kit.chip(this, "All", false, null))
        controls.addView(View(this), Kit.weight(1f))
        controls.addView(Kit.button(this, "Clean", 0) {}.apply { isClickable = false })
        card.addView(controls)
        list.addView(card, Kit.lp(MATCH, WRAP))
    }

    // ------------------------------------------------------------------ backgrounds

    private fun backgrounds() {
        list.addView(Kit.label(this, "Background"))
        val card = Kit.card(this)
        for ((g, group) in Look.GROUPS.withIndex()) {
            card.addView(Kit.bold(this, Look.GROUP_NAMES[g], 13f, R.color.text2).apply {
                setPadding(dp(4), dp(if (g == 0) 2 else 16), 0, dp(6))
                isAccessibilityHeading = true
            })
            val grid = Grid(this, dp(80), dp(8))
            for (look in group) grid.addView(tile(look))
            card.addView(grid, Kit.lp(MATCH, WRAP))
        }
        // The accent the background was made with, when you have another.
        val own = Look.MATCHING[prefs.look]
        if (own >= 0 && own != prefs.accent) {
            val row = Kit.row(this)
            row.setPadding(dp(4), dp(14), 0, 0)
            row.addView(Kit.text(this, Look.NAMES[prefs.look] + " was made with the " + Look.ACCENT_NAMES[own] + " accent.", 13f, R.color.text3), Kit.weight(1f))
            row.addView(Kit.button(this, "Use " + Look.ACCENT_NAMES[own], 1) { pick(accent = own) }, Kit.lp(WRAP, dp(40)).apply { marginStart = dp(8) })
            card.addView(row)
        }
        list.addView(card, Kit.lp(MATCH, WRAP))
    }

    private fun tile(look: Int): View {
        val selected = prefs.look == look
        val accent = prefs.accent
        val tile = Kit.column(this)
        tile.gravity = Gravity.CENTER_HORIZONTAL
        tile.setPadding(dp(2), dp(4), dp(2), dp(4))
        val box = FrameLayout(this)
        val sw = Look.swatch(this, if (look == Look.SYSTEM) Look.KRAFT else look, accent)
        val bg = GradientDrawable().apply { cornerRadius = dp(14).toFloat() }
        if (look == Look.SYSTEM) {
            // Kraft paper by day, Walnut at night: half of each.
            val night = Look.swatch(this, Look.WALNUT, accent)
            bg.orientation = GradientDrawable.Orientation.TL_BR
            bg.colors = intArrayOf(sw[0], sw[0], night[0], night[0])
        } else {
            bg.setColor(sw[0])
        }
        bg.setStroke(dp(if (selected) 3 else 1), if (selected) Look.ink(this) else 0x33808080)
        box.background = bg
        box.addView(View(this).apply {
            background = GradientDrawable().apply { cornerRadius = dp(6).toFloat(); setColor(sw[1]) }
        }, FrameLayout.LayoutParams(dp(48), dp(13), Gravity.CENTER_HORIZONTAL or Gravity.TOP).apply { topMargin = dp(10) })
        box.addView(View(this).apply { setBackgroundColor((sw[2] and 0x00FFFFFF) or 0x66000000) },
            FrameLayout.LayoutParams(dp(30), dp(3), Gravity.CENTER_HORIZONTAL or Gravity.TOP).apply { topMargin = dp(15) })
        box.addView(View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(sw[3]) }
        }, FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM).apply { bottomMargin = dp(9) })
        tile.addView(box, Kit.lp(dp(68), dp(54)))
        val name = Kit.lines(Kit.text(this, Look.NAMES[look], 12f, if (selected) R.color.text else R.color.text2), 2)
        name.gravity = Gravity.CENTER
        if (selected) name.typeface = Kit.medium
        name.setPadding(0, dp(5), 0, 0)
        tile.addView(name, Kit.lp(dp(76), WRAP))
        tile.layoutParams = ViewGroup.LayoutParams(dp(78), WRAP)
        tile.contentDescription = Look.NAMES[look] + " background"
        tile.isSelected = selected
        Kit.clickable(tile) { pick(look = look) }
        return tile
    }

    // ------------------------------------------------------------------ accents

    private fun accents() {
        list.addView(Kit.label(this, "Accent colour"))
        val card = Kit.card(this)
        val grid = Grid(this, dp(48), dp(10))
        for ((i, color) in Look.ACCENTS.withIndex()) grid.addView(swatch(i, color))
        card.addView(grid, Kit.lp(MATCH, WRAP))
        card.addView(Kit.text(this, "Selected: " + Look.ACCENT_NAMES[prefs.accent] + if (prefs.accent == Look.TEAL) " (the default)" else "", 14f, R.color.text2).apply {
            setPadding(dp(4), dp(12), 0, 0)
        })
        list.addView(card, Kit.lp(MATCH, WRAP))
    }

    private fun swatch(index: Int, color: Int): View {
        val selected = index == prefs.accent
        val v = FrameLayout(this)
        v.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            if (selected) setStroke(dp(3), getColor(R.color.text))
        }
        if (selected) {
            v.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_check)
                imageTintList = ColorStateList.valueOf(Look.readable(0xFFFFFFFF.toInt(), color, ratio = 3.0))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
        }
        v.layoutParams = ViewGroup.LayoutParams(dp(38), dp(38))
        v.contentDescription = Look.ACCENT_NAMES[index] + " accent"
        v.isSelected = selected
        v.setOnClickListener { pick(accent = index) }
        return v
    }
}
