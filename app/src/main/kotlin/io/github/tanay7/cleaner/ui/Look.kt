package io.github.tanay7.cleaner.ui

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.util.TypedValue
import android.view.ContextThemeWrapper
import io.github.tanay7.cleaner.R
import io.github.tanay7.cleaner.sys.Prefs
import io.github.tanay7.photocleaner.Bridge
import kotlin.math.roundToInt

/**
 * The look, from Budget Tracker (as Task Tracker draws it): its 58 backgrounds by the same numbers, and its 52 accent
 * colours laid over them. Kraft paper with Teal is the default; "Like the phone" is Kraft paper by day and Walnut at
 * night. Accent text is darkened (or, on dark backgrounds, lightened) just enough to read; fills keep the accent.
 */
object Look {
    const val SYSTEM = Prefs.LOOK_SYSTEM
    const val WALNUT = Prefs.LOOK_WALNUT
    const val KRAFT = Prefs.LOOK_KRAFT
    const val TEAL = Prefs.ACCENT_TEAL

    /** Each background's name, by number. */
    val NAMES = arrayOf(
        "Like the phone",
        "Light", "Dark", "AMOLED black", "Midnight blue", "Sepia", "Off-white", "Sage green", "Mist blue",
        "Parchment", "Old paper", "Walnut", "Blush", "Peach", "Clay", "Butter", "Moss", "Mint", "Seafoam",
        "Powder blue", "Lavender", "Orchid", "Stone", "Dove", "Forest", "Deep sea", "Plum", "Burgundy", "Olive night",
        "Graphite", "Seashell", "Pistachio", "Adobe", "Glacier", "Periwinkle", "Wisteria", "Rose quartz", "Fog",
        "Twilight", "Pine", "Ember", "Aubergine", "Storm", "Fern", "Navy", "Aged paper", "Antique paper",
        "Kraft paper", "Rose clay", "Apricot", "Celadon", "Sea mist", "Khaki", "Sage leaf", "Lilac", "Dusty rose",
        "Cornflower", "Iris", "High contrast",
    )

    private val STYLES = intArrayOf(
        0,
        R.style.Theme_Cleaner_Light, R.style.Theme_Cleaner_Dark, R.style.Theme_Cleaner_Black,
        R.style.Theme_Cleaner_Midnight, R.style.Theme_Cleaner_Sepia, R.style.Theme_Cleaner_OffWhite,
        R.style.Theme_Cleaner_Sage, R.style.Theme_Cleaner_Mist, R.style.Theme_Cleaner_Parchment,
        R.style.Theme_Cleaner_OldPaper, R.style.Theme_Cleaner_Walnut, R.style.Theme_Cleaner_Blush,
        R.style.Theme_Cleaner_Peach, R.style.Theme_Cleaner_Clay, R.style.Theme_Cleaner_Butter,
        R.style.Theme_Cleaner_Moss, R.style.Theme_Cleaner_Mint, R.style.Theme_Cleaner_Seafoam,
        R.style.Theme_Cleaner_PowderBlue, R.style.Theme_Cleaner_Lavender, R.style.Theme_Cleaner_Orchid,
        R.style.Theme_Cleaner_Stone, R.style.Theme_Cleaner_Dove, R.style.Theme_Cleaner_Forest,
        R.style.Theme_Cleaner_DeepSea, R.style.Theme_Cleaner_Plum, R.style.Theme_Cleaner_Burgundy,
        R.style.Theme_Cleaner_OliveNight, R.style.Theme_Cleaner_Graphite, R.style.Theme_Cleaner_Seashell,
        R.style.Theme_Cleaner_Pistachio, R.style.Theme_Cleaner_Adobe, R.style.Theme_Cleaner_Glacier,
        R.style.Theme_Cleaner_Periwinkle, R.style.Theme_Cleaner_Wisteria, R.style.Theme_Cleaner_RoseQuartz,
        R.style.Theme_Cleaner_Fog, R.style.Theme_Cleaner_Twilight, R.style.Theme_Cleaner_Pine,
        R.style.Theme_Cleaner_Ember, R.style.Theme_Cleaner_Aubergine, R.style.Theme_Cleaner_Storm,
        R.style.Theme_Cleaner_Fern, R.style.Theme_Cleaner_Navy, R.style.Theme_Cleaner_AgedPaper,
        R.style.Theme_Cleaner_AntiquePaper, R.style.Theme_Cleaner_KraftPaper, R.style.Theme_Cleaner_RoseClay,
        R.style.Theme_Cleaner_Apricot, R.style.Theme_Cleaner_Celadon, R.style.Theme_Cleaner_SeaMist,
        R.style.Theme_Cleaner_Khaki, R.style.Theme_Cleaner_SageLeaf, R.style.Theme_Cleaner_Lilac,
        R.style.Theme_Cleaner_DustyRose, R.style.Theme_Cleaner_Cornflower, R.style.Theme_Cleaner_Iris,
        R.style.Theme_Cleaner_HighContrast,
    )

    private val DARK = setOf(2, 3, 4, WALNUT, 24, 25, 26, 27, 28, 29, 38, 39, 40, 41, 42, 43, 44, 58)

    /** How the picker groups them. */
    val GROUPS = arrayOf(
        intArrayOf(0, 1, 2, 3, 4, 5),
        intArrayOf(
            6, 7, 8, 9, 10, 45, 46, 47, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 30, 31, 32, 33, 34, 35, 36,
            37, 48, 49, 50, 51, 52, 53, 54, 55, 56, 57,
        ),
        intArrayOf(11, 24, 25, 26, 27, 28, 29, 38, 39, 40, 41, 42, 43, 44, 58),
    )
    val GROUP_NAMES = arrayOf("Classic", "Light and pastel", "Dark")

    val ACCENTS = intArrayOf(
        0xFF2F6BFF.toInt(), 0xFF4F46E5.toInt(), 0xFF7C3AED.toInt(), 0xFF9333EA.toInt(), 0xFFDB2777.toInt(),
        0xFFE11D48.toInt(), 0xFFDC2626.toInt(), 0xFFEA580C.toInt(), 0xFFB45309.toInt(), 0xFFA16207.toInt(),
        0xFF4D7C0F.toInt(), 0xFF16A34A.toInt(), 0xFF059669.toInt(), 0xFF0D9488.toInt(), 0xFF0891B2.toInt(),
        0xFF0284C7.toInt(), 0xFF1D4ED8.toInt(), 0xFF475569.toInt(), 0xFF92400E.toInt(), 0xFFBE185D.toInt(),
        0xFFA44C2E.toInt(), 0xFFA0680C.toInt(), 0xFF4C6D52.toInt(), 0xFF2A6A6C.toInt(), 0xFF2F4A6E.toInt(),
        0xFF9C3B54.toInt(), 0xFF2E7D62.toInt(), 0xFFB9503E.toInt(), 0xFF1F7889.toInt(), 0xFF8656B0.toInt(),
        0xFFA8183F.toInt(), 0xFF7A1F45.toInt(), 0xFF7D3426.toInt(), 0xFF6E4B38.toInt(), 0xFF7E5A12.toInt(),
        0xFF5F6A1C.toInt(), 0xFF2E6040.toInt(), 0xFF1E5A5A.toInt(), 0xFF1773B8.toInt(), 0xFF3A3F9E.toInt(),
        0xFF5B2D8E.toInt(), 0xFF7442A8.toInt(), 0xFFBC20B4.toInt(), 0xFF925E82.toInt(), 0xFF33363D.toInt(),
        0xFF2A386E.toInt(), 0xFF5A2E2F.toInt(), 0xFF623C27.toInt(), 0xFF6B2F55.toInt(), 0xFF362E95.toInt(),
        0xFF511F5A.toInt(), 0xFF1F63E0.toInt(),
    )

    val ACCENT_NAMES = arrayOf(
        "Blue", "Indigo", "Violet", "Purple", "Pink", "Rose", "Red", "Orange", "Amber", "Gold", "Lime", "Green",
        "Emerald", "Teal", "Cyan", "Sky", "Ocean", "Slate", "Coffee", "Berry", "Terracotta", "Ochre", "Sage",
        "Peacock", "Ink", "Rosewood", "Jade", "Coral", "Lagoon", "Lilac", "Ruby", "Wine", "Mahogany", "Cocoa",
        "Bronze", "Olive", "Evergreen", "Spruce", "Cerulean", "Royal", "Grape", "Amethyst", "Fuchsia", "Mauve",
        "Onyx", "Navy ink", "Oxblood", "Walnut", "Plum", "Deep indigo", "Deep plum", "Signal blue",
    )

    private val ACCENT_STYLES = intArrayOf(
        R.style.Accent_Blue, R.style.Accent_Indigo, R.style.Accent_Violet, R.style.Accent_Purple, R.style.Accent_Pink,
        R.style.Accent_Rose, R.style.Accent_Red, R.style.Accent_Orange, R.style.Accent_Amber, R.style.Accent_Gold,
        R.style.Accent_Lime, R.style.Accent_Green, R.style.Accent_Emerald, R.style.Accent_Teal, R.style.Accent_Cyan,
        R.style.Accent_Sky, R.style.Accent_Ocean, R.style.Accent_Slate, R.style.Accent_Coffee, R.style.Accent_Berry,
        R.style.Accent_Terracotta, R.style.Accent_Ochre, R.style.Accent_Sage, R.style.Accent_Peacock,
        R.style.Accent_Ink, R.style.Accent_Rosewood, R.style.Accent_Jade, R.style.Accent_Coral, R.style.Accent_Lagoon,
        R.style.Accent_Lilac, R.style.Accent_Ruby, R.style.Accent_Wine, R.style.Accent_Mahogany, R.style.Accent_Cocoa,
        R.style.Accent_Bronze, R.style.Accent_Olive, R.style.Accent_Evergreen, R.style.Accent_Spruce,
        R.style.Accent_Cerulean, R.style.Accent_Royal, R.style.Accent_Grape, R.style.Accent_Amethyst,
        R.style.Accent_Fuchsia, R.style.Accent_Mauve, R.style.Accent_Onyx, R.style.Accent_NavyInk,
        R.style.Accent_Oxblood, R.style.Accent_Walnut, R.style.Accent_Plum, R.style.Accent_DeepIndigo,
        R.style.Accent_DeepPlum, R.style.Accent_SignalBlue,
    )

    /** The accent each background was designed with (one tap away in the picker), or -1. */
    val MATCHING = intArrayOf(
        -1, -1, -1, -1, -1, -1, 24, 22, 23, 20, 18, 21, 25, 20, 18, 24, 22, 26, 23, 16, 29, 19, 17, 1, 26, 28, 29, 27,
        21, 27, 30, 35, 32, 38, 39, 40, 31, 37, 42, 27, 8, 43, 28, 10, 9, 18, 18, 18, 45, 45, 46, 47, 48, 18, 31, 31,
        49, 50, 51,
    )

    private fun night(c: Context) =
        (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /** The background drawn now: "Like the phone" is Kraft paper by day and Walnut at night. */
    fun background(c: Context): Int = Prefs(c).look.let { if (it == SYSTEM) (if (night(c)) WALNUT else KRAFT) else it }

    fun dark(c: Context): Boolean = background(c) in DARK

    fun style(background: Int): Int = STYLES[if (background in 1 until STYLES.size) background else KRAFT]

    fun accentStyle(accent: Int): Int = ACCENT_STYLES[if (accent in ACCENT_STYLES.indices) accent else TEAL]

    /** What an activity was made in: when it changes, the activity is made again. */
    fun key(c: Context): Int = background(c) * 100 + Prefs(c).accent

    /** Before an activity makes any view: its background, then its accent. */
    fun apply(a: Activity) {
        a.setTheme(style(background(a)))
        a.theme.applyStyle(accentStyle(Prefs(a).accent), true)
    }

    /** A context in the chosen look, for colours outside an activity (Photo Cleaner's palette). */
    private fun wrapped(c: Context): Context = ContextThemeWrapper(c.applicationContext, style(background(c))).apply {
        theme.applyStyle(accentStyle(Prefs(c).accent), true)
    }

    /** A background's own colours {background, card, text, accent} with [accent], for the picker. */
    fun swatch(c: Context, background: Int, accent: Int): IntArray {
        val t = c.resources.newTheme()
        t.applyStyle(style(background), true)
        t.applyStyle(accentStyle(accent), true)
        val v = TypedValue()
        return intArrayOf(R.attr.cBg, R.attr.cSurface, R.attr.cText, R.attr.cPrimary).map { if (t.resolveAttribute(it, v, true)) v.data else 0 }.toIntArray()
    }

    /** The app's colours for Photo Cleaner's screens. */
    fun hostColors(c: Context): Bridge.HostColors {
        val t = wrapped(c)
        fun col(res: Int) = t.getColor(res)
        return Bridge.HostColors(
            dark = dark(c), primary = col(R.color.primary), onPrimary = col(R.color.on_primary),
            primaryContainer = blend(col(R.color.primary_container), col(R.color.surface)), onPrimaryContainer = col(R.color.text),
            secondaryContainer = col(R.color.surface2), onSecondaryContainer = col(R.color.text),
            background = col(R.color.bg), surface = col(R.color.surface), surfaceHigh = col(R.color.surface2),
            onSurface = col(R.color.text), onSurfaceVariant = col(R.color.text2), outline = col(R.color.outline),
            danger = col(R.color.danger), keep = col(R.color.success),
        )
    }

    // ------------------------------------------------------------------ readable accent text

    private var inkFor = IntArray(3)
    private var inkColor = 0

    /** The accent for text on this screen's background and cards. */
    fun ink(c: Context): Int {
        val p = c.getColor(R.color.primary)
        val bg = c.getColor(R.color.bg)
        val s = c.getColor(R.color.surface)
        if (inkFor[0] != p || inkFor[1] != bg || inkFor[2] != s || inkColor == 0) {
            inkColor = readable(p, bg, s)
            inkFor = intArrayOf(p, bg, s)
        }
        return inkColor
    }

    /** [color] made darker (on light [backs]) or lighter (on dark ones), keeping its hue, until text in it reads on each. */
    fun readable(color: Int, vararg backs: Int, ratio: Double = 4.5): Int {
        fun ok(x: Int) = backs.all { contrast(x, it) >= ratio }
        if (ok(color)) return color
        val darken = backs.sumOf { luminance(it) } / backs.size > 0.18
        val hsl = FloatArray(3)
        toHsl(color, hsl)
        var x = color
        while (if (darken) hsl[2] > 0f else hsl[2] < 1f) {
            hsl[2] = if (darken) maxOf(0f, hsl[2] - 0.02f) else minOf(1f, hsl[2] + 0.02f)
            x = fromHsl(hsl)
            if (ok(x)) break
        }
        return x
    }

    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    fun luminance(c: Int): Double {
        fun ch(v: Int): Double {
            val s = v / 255.0
            return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * ch((c shr 16) and 0xFF) + 0.7152 * ch((c shr 8) and 0xFF) + 0.0722 * ch(c and 0xFF)
    }

    private fun toHsl(rgb: Int, out: FloatArray) {
        val r = ((rgb shr 16) and 0xFF) / 255f
        val g = ((rgb shr 8) and 0xFF) / 255f
        val b = (rgb and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val l = (max + min) / 2f
        var h = 0f
        var s = 0f
        if (max != min) {
            val d = max - min
            s = if (l > 0.5f) d / (2f - max - min) else d / (max + min)
            h = when (max) {
                r -> (g - b) / d + (if (g < b) 6f else 0f)
                g -> (b - r) / d + 2f
                else -> (r - g) / d + 4f
            } / 6f
        }
        out[0] = h
        out[1] = s
        out[2] = l
    }

    private fun fromHsl(hsl: FloatArray): Int {
        val (h, s, l) = Triple(hsl[0], hsl[1], hsl[2])
        if (s == 0f) {
            val v = (l * 255f).roundToInt()
            return (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        val q = if (l < 0.5f) l * (1f + s) else l + s - l * s
        val p = 2f * l - q
        fun hue(t0: Float): Int {
            var t = t0
            if (t < 0f) t += 1f
            if (t > 1f) t -= 1f
            val v = when {
                t < 1f / 6f -> p + (q - p) * 6f * t
                t < 1f / 2f -> q
                t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
                else -> p
            }
            return (v * 255f).roundToInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (hue(h + 1f / 3f) shl 16) or (hue(h) shl 8) or hue(h - 1f / 3f)
    }

    /** A translucent colour laid on an opaque one. */
    fun blend(top: Int, under: Int): Int {
        val a = (top ushr 24) / 255f
        fun ch(s: Int) = (((top shr s) and 0xFF) * a + ((under shr s) and 0xFF) * (1 - a)).roundToInt()
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}
