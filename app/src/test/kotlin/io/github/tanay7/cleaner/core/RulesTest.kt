package io.github.tanay7.cleaner.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
        assertTrue(c.maxDepth in 1..10)
        val wa = c.lookup("whatsapp")
        assertNotNull(wa)
        assertTrue(wa!!.keeper)
        assertTrue(wa.ownedBy(setOf("com.whatsapp")))
        assertTrue("Android's own: never a leftover", c.lookup("dcim")!!.custodian)
    }

    @Test
    fun appJunkDatabase() {
        val j = asset("appjunk.tsv").bufferedReader().useLines { AppJunk.parse(it) }
        assertTrue(j.size > 100)
        val rel = "MidasOversea/cache.dat"
        assertNotNull(j.match(rel, rel.lowercase()))
        val mine = "Documents/report.pdf"
        assertNull(j.match(mine, mine.lowercase()))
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
