package io.github.tanay7.cleaner.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

/**
 * After a clean the app doesn't scan again: it takes what went out of what it knew. What's left has to be just what a
 * new scan of the same storage finds.
 */
class SnapshotTest {
    private fun fill(t: TestTree) {
        for (i in 1..30) t.file("DCIM/.thumbnails/$i.jpg", 1000L + i)
        for (i in 1..12) t.file("DCIM/Camera/IMG_$i.jpg", 11_000_000L + i, daysAgo = i)
        for (i in 1..6) t.file("Download/old$i.pdf", 12_000_000L + i, daysAgo = 200)
        for (i in 1..5) t.file("Download/x$i.tmp", 500L + i, daysAgo = 5)
        t.file("Android/media/com.gone.app/files/a/b.dat", 15_000_000)
        t.file("Android/media/com.gone.app/c.dat", 700)
        t.file("Notes/list.txt", 20)
        t.file("Notes/app.log", 900)
        t.file("Notes/empty.txt", 0, daysAgo = 3)
        t.folder("Notes/nothing/in/here")
        t.folder("Old/nothing")
        t.file("Music/Thumbs.db", 77)
    }

    private fun scan(t: TestTree, guard: Guard, bin: Bin? = null) =
        Scanner(listOf(t.volume()), guard, null, null, setOf("com.other"), { null }, Scanner.Options(now = t.now), Walker(threads = 2), bin).run()

    /** The two say the same of every folder, list the same junk and the same largest files. */
    private fun same(expected: Snapshot, actual: Snapshot, binned: Boolean = false) {
        assertEquals("files", expected.files, actual.files)
        assertEquals("bytes", expected.bytes, actual.bytes)
        for ((path, d) in actual.dirs) {
            val e = assertNotNull(path, expected.dirs[path]).let { expected.dirs.getValue(path) }
            assertEquals(path, e.total, d.total)
            assertEquals(path, e.totalFiles, d.totalFiles)
        }
        // The new scan knows the bin's new holders; the old one can't.
        if (!binned) assertEquals(expected.dirs.keys, actual.dirs.keys)
        fun list(s: Snapshot) = s.found.filter { it.cat != Cat.EMPTY && it.cat != Cat.BIN }.map { f -> f.cat to f.items.map { it.path to it.size }.toSet() }
        assertEquals(list(expected), list(actual))
        assertEquals(expected.large.map { it.path }.toSet(), actual.large.map { it.path }.toSet())
    }

    @Test
    fun afterAnyCleanItsWhatANewScanFinds() {
        for (seed in 1..25) TestTree().use { t ->
            fill(t)
            val guard = Guard(listOf(t.root))
            val before = scan(t, guard)
            // Any part of what was found, and now and then a whole folder or a large file from the Files tab.
            val r = Random(seed)
            val items = before.found.flatMap { it.items }.filter { r.nextInt(3) > 0 }.toMutableList()
            fun tree(rel: String) = Item(t.path(rel), before.dirs.getValue(t.path(rel)).total, 0, Item.TREE)
            if (r.nextBoolean()) items += tree("DCIM/Camera")
            if (r.nextBoolean()) items += before.large.filter { r.nextBoolean() && items.none { i -> it.path == i.path } }
            if (r.nextInt(3) == 0) items += tree("Notes")
            items.shuffle(r)
            Deleter(guard).delete(items)
            val gone = items.filter { Stat.of(it.path) == null }
            assertTrue(gone.isNotEmpty())
            same(scan(t, guard), before.without(gone))
        }
    }

    @Test
    fun whatMovedToTheBinCountsThere() = TestTree().use { t ->
        fill(t)
        val guard = Guard(listOf(t.root))
        val bin = Bin(guard)
        // One item in the bin already, so its folder is known.
        t.file("Download/first.pdf", 5000)
        assertNotNull(bin.put(t.path("Download/first.pdf"), 5000, t.now))
        val before = scan(t, guard, bin)
        val yours = before.of(Cat.OLD_DOWNLOADS)!!.items
        val app = Item(t.path("Android/media/com.gone.app"), before.dirs.getValue(t.path("Android/media/com.gone.app")).total, 0, Item.TREE)
        val junk = before.of(Cat.TEMP)!!.items
        val r = Deleter(guard, bin = bin, toBin = { it !in junk }).delete(yours + app + junk)
        assertEquals((yours + app).map { it.path }, r.moved)
        assertEquals(yours.size + 1, r.inBin.size)
        val after = before.without(yours + app + junk, r.moved.toSet()) { "${t.root}/${Bin.DIR}" }.withBin(bin.items(listOf(t.volume())))
        val fresh = scan(t, guard, bin)
        // The notes beside the items are files the first scan couldn't know (and nor could the app without a new scan).
        val home = t.path(Bin.HOME)
        val notes = fresh.dirs.getValue(t.path(Bin.DIR)).own - before.dirs.getValue(t.path(Bin.DIR)).own
        assertTrue(notes > 0)
        assertEquals(fresh.bytes - notes, after.bytes)
        assertEquals(fresh.dirs.getValue(home).total - notes, after.dirs.getValue(home).total)
        assertEquals(fresh.dirs.getValue(t.path("Download")).total, after.dirs.getValue(t.path("Download")).total)
        assertEquals(fresh.of(Cat.BIN)!!.items.map { it.path }.toSet(), after.of(Cat.BIN)!!.items.map { it.path }.toSet())
        assertNull(after.of(Cat.TEMP))
        assertNull(after.of(Cat.OLD_DOWNLOADS))
        // Emptied, the bin isn't listed.
        assertNull(after.withBin(emptyList()).of(Cat.BIN))
        assertTrue(File(home).isDirectory)
    }

    @Test
    fun theOldOneStaysAsItWas() = TestTree().use { t ->
        fill(t)
        val before = scan(t, Guard(listOf(t.root)))
        val total = before.dirs.getValue(t.root).total
        val thumbs = before.of(Cat.THUMBS)!!.items
        val after = before.without(thumbs)
        assertEquals(total, before.dirs.getValue(t.root).total)
        assertEquals(total - thumbs.sumOf { it.size }, after.dirs.getValue(t.root).total)
        assertSame(before, before.without(emptyList()))
        // Told twice of one file, it's counted once.
        assertEquals(after.bytes, before.without(thumbs + thumbs).bytes)
    }
}
