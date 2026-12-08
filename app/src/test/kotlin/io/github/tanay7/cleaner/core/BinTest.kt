package io.github.tanay7.cleaner.core

import io.github.tanay7.cleaner.core.Bin.Companion.item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BinTest {
    private fun item(t: TestTree, rel: String, kind: Int = Item.FILE): Item {
        val st = Stat.of(t.path(rel))!!
        return Item(t.path(rel), st.size, st.mtime, kind)
    }

    @Test
    fun goesInAndComesBack() = TestTree().use { t ->
        t.file("Download/report.pdf", 300)
        val bin = Bin(Guard(listOf(t.root)))
        val at = bin.put(t.path("Download/report.pdf"), 300)!!
        assertFalse(File(t.path("Download/report.pdf")).exists())
        assertTrue(at.startsWith(t.path(".LeanCleaner/bin/")) && at.endsWith("/report.pdf"))
        assertTrue("galleries skip it", File(t.path(".LeanCleaner/.nomedia")).exists())
        val e = bin.list().single()
        assertEquals(t.path("Download/report.pdf"), e.origin)
        assertEquals(300L, e.size)
        assertEquals(at, e.path)

        assertEquals(e.origin, bin.at(at)!!.origin)
        assertNull("only what's in the bin", bin.at(t.path("Download/x.pdf")))
        assertEquals(t.path("Download/report.pdf"), bin.restore(e))
        assertEquals(300L, File(t.path("Download/report.pdf")).length())
        assertTrue("no holder or note is left", File(t.path(Bin.DIR)).list()!!.isEmpty())
        assertTrue(bin.list().isEmpty())
    }

    @Test
    fun backBesideWhatTookItsPlaceAndIntoFoldersThatWent() = TestTree().use { t ->
        t.file("Download/a.txt", 10)
        t.file("Old/Trip/b.jpg", 20)
        val bin = Bin(Guard(listOf(t.root)))
        bin.put(t.path("Download/a.txt"), 10)!!
        bin.put(t.path("Old/Trip"), 20)!!
        t.file("Download/a.txt", 99)
        File(t.path("Old")).deleteRecursively()
        val es = bin.list().associateBy { it.itemName }
        assertTrue(es.getValue("Trip").dir)
        assertEquals(t.path("Download/a (2).txt"), bin.restore(es.getValue("a.txt")))
        assertEquals(99L, File(t.path("Download/a.txt")).length())
        assertEquals(t.path("Old/Trip"), bin.restore(es.getValue("Trip")))
        assertTrue(File(t.path("Old/Trip/b.jpg")).exists())
    }

    @Test
    fun whenItsFolderCantBeMadeAgainItGoesToDownload() = TestTree().use { t ->
        t.file("Notes/2026/list.txt", 10)
        t.file("Albums/Trip.2025/a.jpg", 20)
        val bin = Bin(Guard(listOf(t.root)))
        bin.put(t.path("Notes/2026/list.txt"), 10)!!
        bin.put(t.path("Albums/Trip.2025"), 20)!!
        // A file now has the name of the folder it was in.
        File(t.path("Notes/2026")).deleteRecursively()
        t.file("Notes/2026", 5)
        // And a folder has the name of the one that went: the one put back is "Trip.2025 (2)", not "Trip (2).2025".
        t.folder("Albums/Trip.2025")
        val es = bin.list().associateBy { it.itemName }
        assertEquals(t.path("Download/list.txt"), bin.restore(es.getValue("list.txt")))
        assertEquals(10L, File(t.path("Download/list.txt")).length())
        assertEquals(t.path("Albums/Trip.2025 (2)"), bin.restore(es.getValue("Trip.2025")))
        assertTrue(File(t.path("Albums/Trip.2025 (2)/a.jpg")).exists())
        assertTrue(bin.list().isEmpty())
    }

    @Test
    fun aNoteLeadingElsewhereSendsItToDownload() = TestTree().use { t ->
        t.file("x.bin", 10)
        val bin = Bin(Guard(listOf(t.root)))
        val at = bin.put(t.path("x.bin"), 10)!!
        val note = File(File(at).parent!! + ".from")
        note.writeText(note.readText().substringBeforeLast('\n') + "\n/etc/x.bin")
        val e = bin.list().single()
        assertEquals(t.path("Download/x.bin"), e.origin)
        assertNull("nothing is put into the bin from the bin", bin.put(e.path, 10))
    }

    @Test
    fun oldOnesGoForGoodAndLeftoversAreTidied() = TestTree().use { t ->
        t.file("a.bin", 10)
        t.file("b.bin", 20)
        val bin = Bin(Guard(listOf(t.root)))
        val day = 86_400_000L
        bin.put(t.path("a.bin"), 10, now = t.now - 8 * day)!!
        bin.put(t.path("b.bin"), 20, now = t.now - 2 * day)!!
        // A note whose move never happened, an hour ago.
        File(t.path(Bin.DIR), "123-0.from").apply { writeText("123\n5\n${t.path("c.bin")}") }.setLastModified(t.now - 3_600_000)
        val r = bin.expire(7, t.now)
        assertEquals(10L, r.freed)
        assertEquals(listOf("b.bin"), bin.list().map { it.itemName })
        assertEquals("only b's holder and note are left", 2, File(t.path(Bin.DIR)).list()!!.size)
    }

    @Test
    fun theDeleterBinsYourFilesAndDeletesJunk() = TestTree().use { t ->
        t.file("Download/mine.pdf", 100)
        t.file("Download/changed.pdf", 100)
        t.file("cache/junk.tmp", 50)
        t.file("Leftover/deep/x.jpg", 70)
        val guard = Guard(listOf(t.root))
        val bin = Bin(guard)
        val mine = item(t, "Download/mine.pdf")
        val changed = item(t, "Download/changed.pdf")
        val junk = item(t, "cache/junk.tmp")
        val tree = Item(t.path("Leftover"), 70, 0, Item.TREE)
        t.file("Download/changed.pdf", 120)
        val yours = setOf(mine.path, changed.path, tree.path)
        val r = Deleter(guard, bin = bin) { it.path in yours }.delete(listOf(mine, changed, junk, tree))
        assertEquals("junk is freed", 50L, r.freed)
        assertEquals(1, r.deleted)
        assertEquals("a file changed since the scan is left alone", 1, r.skipped)
        assertEquals(170L, r.binned)
        assertEquals(2, r.inBin.size)
        assertTrue(File(t.path("Download/changed.pdf")).exists())
        assertEquals(setOf("mine.pdf", "Leftover"), bin.list().map { it.itemName }.toSet())
        assertTrue("the folder moved whole", bin.list().first { it.itemName == "Leftover" }.let { File(it.path, "deep/x.jpg").exists() })

        // Cleaning the bin deletes for good, even when it's "yours".
        val again = Deleter(guard, bin = bin) { true }.delete(bin.list().map { it.item() })
        assertEquals(170L, again.freed)
        assertTrue(again.inBin.isEmpty())
        bin.tidy()
        assertTrue(bin.list().isEmpty())
        assertTrue(File(t.path(Bin.DIR)).list()!!.isEmpty())
    }

    @Test
    fun theScanListsTheBinAndNothingInItElse() = TestTree().use { t ->
        t.file("Download/big.mkv", 5000)
        t.file("Download/sub/partial.tmp", 30, daysAgo = 3)
        val guard = Guard(listOf(t.root))
        val bin = Bin(guard)
        bin.put(t.path("Download/big.mkv"), 5000)!!
        bin.put(t.path("Download/sub"), 30)!!
        val s = Scanner(listOf(t.volume()), guard, null, null, setOf("x.y"), { null }, Scanner.Options(largeMin = 1000, now = t.now), bin = bin).run()
        val found = s.of(Cat.BIN)!!.items
        assertEquals(setOf("big.mkv", "sub"), found.map { it.name }.toSet())
        assertTrue(found.all { it.note == "From Download · deleted today" })
        assertEquals(mapOf("big.mkv" to Item.FILE, "sub" to Item.TREE), found.associate { it.name to it.kind })
        assertTrue("nothing in the bin is junk or a large file", s.found.all { it.cat == Cat.BIN } && s.large.isEmpty())
        val notes = File(t.path(Bin.DIR)).listFiles()!!.filter { it.isFile }.sumOf { it.length() }
        assertEquals("the bin counts in the sizes", 5030L + notes, s.dirs[t.root]!!.total)
        assertNotNull(guard.check(t.path(".LeanCleaner")))
        assertNotNull(guard.check(t.path(Bin.DIR)))
        assertNull(guard.check(found[0].path))
    }
}
