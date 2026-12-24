package io.github.tanay7.cleaner.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The rules shipped in the app (converted from SD Maid SE) load and match as they should. */
class RulesTest {
    private fun asset(name: String) = File("src/main/assets/$name").also { assertTrue("$name missing", it.isFile) }

    @Test
    fun clutterDatabase() {
        val c = asset("clutter.tsv").bufferedReader().useLines { Clutter.parse(it) }
        assertTrue(c.size > 3000)
        val wa = c.lookup("whatsapp")
        assertNotNull(wa)
        assertTrue(wa!!.keeper)
        assertTrue(wa.ownedBy(setOf("com.whatsapp")))
        assertTrue("Android's own: never a leftover", c.lookup("dcim")!!.custodian)
        // A folder says whether anything right in it can have a marker, so the scan needn't look each file up.
        for (line in asset("clutter.tsv").readLines()) {
            val path = line.substringBefore('\t').lowercase()
            assertNotNull(path, c.lookup(path))
            assertTrue(path, c.holdsMarkers(path.substringBeforeLast('/', "")))
        }
        assertFalse(c.holdsMarkers("dcim/camera/2024"))
    }

    private val appJunk by lazy { asset("appjunk.tsv").bufferedReader().useLines { AppJunk.parse(it) } }

    /** What the scan does with a path: the rules its folder allows, then the path itself. */
    private fun matching(rel: String): List<AppJunk.Rule> =
        appJunk.rulesIn(rel.lowercase().substring(0, rel.lastIndexOf('/') + 1)).filter { it.matches(rel, rel.lowercase()) }

    @Test
    fun appJunkDatabase() {
        val lines = asset("appjunk.tsv").readLines()
        assertEquals("every line is a rule", lines.size, appJunk.rules.size)
        for ((line, rule) in lines.zip(appJunk.rules)) {
            val patterns = line.split('\t')[4].split('\u001f').count { it.isNotEmpty() }
            assertEquals("every pattern is valid: $line", patterns, rule.patterns.size)
            assertTrue("a rule needs something to go by: $line", rule.starts.isNotEmpty() || rule.patterns.isNotEmpty())
        }
        assertEquals("Ad or tracking data", matching("MidasOversea/cache.dat").first().label)
        assertTrue(matching("Documents/report.pdf").isEmpty())
        assertTrue("another app's bin waits for a look", matching(".FilesByGoogleTrash/old.jpg").first().isBin)
    }

    /** Asking a folder for its rules first is only a shortcut: every path matches just what trying all the rules finds. */
    @Test
    fun aFoldersRulesAreAllThatCanMatchInIt() {
        val names = listOf("a.jpg", "x.tmp", "crash.log", "cache.dat", "0123456789abcdef0123456789abcdef", ".nomedia", "1.0")
        val paths = HashSet<String>(listOf("Documents/report.pdf", "a.jpg", "DCIM/Camera/IMG_1.jpg"))
        for (r in appJunk.rules) for (s in r.starts.ifEmpty { listOf("", "Some/Folder/") }) for (c in r.contains.ifEmpty { listOf("") } + r.notContains) {
            val inner = c.trimStart('/')
            for (n in names) for (p in listOf(s + n, s + inner + n, "$s$inner/$n", "$s/Deep/er/$inner$n", "Top/$s$inner$n", s.trimEnd('/'))) {
                val clean = p.replace(Regex("/+"), "/").trim('/')
                if (clean.isNotEmpty()) { paths += clean; paths += clean.uppercase() }
            }
        }
        var hits = 0
        for (p in paths) {
            val all = appJunk.rules.filter { it.matches(p, p.lowercase()) }
            assertEquals(p, all.toSet(), matching(p).toSet())
            if (all.isNotEmpty()) hits++
        }
        assertTrue("the paths try the rules: $hits of ${paths.size} match", hits > 1000)
    }

    @Test
    fun everySafeKindComesFirst() {
        val firstRisky = Cat.entries.indexOfFirst { !it.safe }
        assertTrue(Cat.entries.drop(firstRisky).none { it.safe })
    }

    @Test
    fun sizesAsAndroidWritesThem() {
        assertEquals("999 B", Fmt.size(999))
        assertEquals("1.00 KB", Fmt.size(1000))
        assertEquals("1.50 MB", Fmt.size(1_500_000))
        assertEquals("12.3 GB", Fmt.size(12_340_000_000))
        assertEquals("1 file", Fmt.count(1, "file"))
        assertEquals("2,000 copies", Fmt.count(2000, "copy", "copies"))
    }
}
