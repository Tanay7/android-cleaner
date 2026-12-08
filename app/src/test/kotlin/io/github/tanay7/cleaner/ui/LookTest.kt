package io.github.tanay7.cleaner.ui

import io.github.tanay7.cleaner.sys.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Budget Tracker's backgrounds and accents, as the style files hold them: every pairing reads. */
class LookTest {
    /** Each style's colours, in the order the file lists them. */
    private fun styles(file: String): LinkedHashMap<String, Map<String, Int>> {
        val out = LinkedHashMap<String, Map<String, Int>>()
        val text = File("src/main/res/values/$file").readText()
        for (m in Regex("""<style name="([^"]+)"(?:\s+parent="[^"]*")?\s*>(.*?)</style>""", RegexOption.DOT_MATCHES_ALL).findAll(text)) {
            out[m.groupValues[1]] = Regex("""<item name="(c\w+)">#([0-9A-Fa-f]{8})</item>""").findAll(m.groupValues[2])
                .associate { it.groupValues[1] to it.groupValues[2].toLong(16).toInt() }
        }
        return out
    }

    private val backgrounds = styles("themes.xml").filterKeys { it.startsWith("Theme.Cleaner.") && it != "Theme.Cleaner.Photo" }
    private val accents = styles("accents.xml").filterKeys { it.startsWith("Accent.") }

    @Test
    fun kraftPaperAndTealByDefault() {
        assertEquals("Kraft paper", Look.NAMES[Prefs.LOOK_KRAFT])
        assertEquals("Walnut", Look.NAMES[Prefs.LOOK_WALNUT])
        assertEquals("Teal", Look.ACCENT_NAMES[Prefs.ACCENT_TEAL])
        assertEquals(0xFF0D9488.toInt(), Look.ACCENTS[Prefs.ACCENT_TEAL])
        // A window before any accent is laid over it (the first frame) is in Teal too.
        val base = styles("themes.xml")
        assertEquals(0xFF0D9488.toInt(), base["Base.Light"]!!["cPrimary"])
        assertEquals(0xFF0D9488.toInt(), base["Base.Dark"]!!["cPrimary"])
        assertEquals(Look.KRAFT, Prefs.LOOK_KRAFT)
    }

    @Test
    fun theTablesMatchTheStyles() {
        assertEquals(58, backgrounds.size)
        assertEquals(Look.NAMES.size - 1, backgrounds.size)
        assertEquals(Look.ACCENTS.size, accents.size)
        assertEquals(Look.ACCENTS.toList(), accents.values.map { it["cPrimary"] })
        assertEquals(Look.ACCENT_NAMES.map { it.replace(" ", "").lowercase() }, accents.keys.map { it.removePrefix("Accent.").lowercase() })
        assertEquals(Look.NAMES.size, Look.MATCHING.size)
        assertTrue(Look.MATCHING.all { it in -1 until Look.ACCENTS.size })
        assertEquals((0 until Look.NAMES.size).toList(), Look.GROUPS.flatMap { it.toList() }.sorted())
        // Kraft paper's colours are Budget Tracker's background 47.
        val kraft = backgrounds["Theme.Cleaner.KraftPaper"]!!
        assertEquals(0xFFCEBD96.toInt(), kraft["cBg"])
        assertEquals(0xFFDDD0B4.toInt(), kraft["cSurface"])
    }

    @Test
    fun accentTextReadsOnEveryBackground() {
        for ((bgName, bg) in backgrounds) {
            val back = bg["cBg"]!!
            val card = bg["cSurface"]!!
            for ((accentName, accent) in accents) {
                val ink = Look.readable(accent["cPrimary"]!!, back, card)
                val worst = minOf(Look.contrast(ink, back), Look.contrast(ink, card))
                assertTrue("$accentName on $bgName: $worst", worst >= 4.5)
                // The hero card's white button.
                val onWhite = Look.readable(accent["cPrimary"]!!, 0xFFFFFFFF.toInt())
                assertTrue("$accentName on white", Look.contrast(onWhite, 0xFFFFFFFF.toInt()) >= 4.5)
            }
        }
    }

    @Test
    fun aReadableAccentStaysAsItIs() {
        // Navy ink on Kraft paper already reads: nothing changes.
        val navy = Look.ACCENTS[Look.ACCENT_NAMES.indexOf("Navy ink")]
        assertEquals(navy, Look.readable(navy, 0xFFCEBD96.toInt(), 0xFFDDD0B4.toInt()))
        // Kraft paper's own Coffee is 3.8:1 on the page: a shade darker for text.
        val coffee = Look.ACCENTS[Look.ACCENT_NAMES.indexOf("Coffee")]
        assertTrue(Look.contrast(coffee, 0xFFCEBD96.toInt()) < 4.5)
        assertTrue(Look.contrast(Look.readable(coffee, 0xFFCEBD96.toInt(), 0xFFDDD0B4.toInt()), 0xFFCEBD96.toInt()) >= 4.5)
        // Teal on Kraft paper doesn't: it gets darker, and keeps its hue (still more green and blue than red).
        val teal = Look.readable(Look.ACCENTS[Look.TEAL], 0xFFCEBD96.toInt(), 0xFFDDD0B4.toInt())
        assertTrue(teal != Look.ACCENTS[Look.TEAL])
        assertTrue(((teal shr 8) and 0xFF) > ((teal shr 16) and 0xFF) && (teal and 0xFF) > ((teal shr 16) and 0xFF))
    }
}
