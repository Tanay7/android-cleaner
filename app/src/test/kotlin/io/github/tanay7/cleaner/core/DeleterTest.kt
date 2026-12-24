package io.github.tanay7.cleaner.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DeleterTest {
    private fun item(t: TestTree, rel: String, kind: Int = Item.FILE): Item {
        val st = Stat.of(t.path(rel))!!
        return Item(t.path(rel), st.size, st.mtime, kind)
    }

    @Test
    fun deletesOnlyTheFileTheScanSaw() = TestTree().use { t ->
        t.file("a/same.bin", 100)
        t.file("a/grown.bin", 100)
        t.file("a/touched.bin", 100)
        val same = item(t, "a/same.bin")
        val grown = item(t, "a/grown.bin")
        val touched = item(t, "a/touched.bin")
        t.file("a/grown.bin", 200)
        File(t.path("a/touched.bin")).setLastModified(touched.mtime - 60_000)
        val r = Deleter(Guard(listOf(t.root))).delete(listOf(same, grown, touched))
        assertEquals(100L, r.freed)
        assertEquals(1, r.deleted)
        assertEquals(2, r.skipped)
        assertFalse(File(t.path("a/same.bin")).exists())
        assertTrue(File(t.path("a/grown.bin")).exists())
        assertTrue(File(t.path("a/touched.bin")).exists())
    }

    @Test
    fun treeGoesButProtectedPartsAndLinkTargetsStay() = TestTree().use { t ->
        val outside = Files.createTempDirectory("outside").toFile()
        try {
            File(outside, "precious.txt").writeText("keep me")
            t.file("old.app/cache/a.bin", 50)
            t.file("old.app/keep/b.bin", 60)
            t.file("old.app/deep/er/c.bin", 70)
            Files.createSymbolicLink(File(t.dir, "old.app/link").toPath(), outside.toPath())
            val guard = Guard(listOf(t.root), listOf(t.path("old.app/keep")))
            // Protected inside: the guard refuses the whole folder…
            val r1 = Deleter(guard).delete(listOf(Item(t.path("old.app"), 180, 0, Item.TREE)))
            assertEquals(1, r1.skipped)
            assertTrue(File(t.path("old.app/cache/a.bin")).exists())
            // …and without protection it all goes, but never what a link points to.
            val r2 = Deleter(Guard(listOf(t.root))).delete(listOf(Item(t.path("old.app"), 180, 0, Item.TREE)))
            assertEquals(180L, r2.freed)
            assertFalse(File(t.path("old.app")).exists())
            assertTrue(File(outside, "precious.txt").exists())
        } finally {
            outside.deleteRecursively()
        }
    }

    @Test
    fun whatTookAFoldersPlaceStays() = TestTree().use { t ->
        t.file("old.app", 40)
        val r = Deleter(Guard(listOf(t.root))).delete(listOf(Item(t.path("old.app"), 180, 0, Item.TREE)))
        assertEquals(1, r.skipped)
        assertTrue(File(t.path("old.app")).exists())
    }

    @Test
    fun aFileNextToAProtectedOneGoesAlone() = TestTree().use { t ->
        t.file("x/a.bin", 10)
        t.file("x/sub/b.bin", 10)
        val g = Guard(listOf(t.root), listOf(t.path("x/sub/b.bin")))
        val r = Deleter(g).delete(listOf(Item(t.path("x/a.bin"), 10, Stat.of(t.path("x/a.bin"))!!.mtime)))
        assertEquals(1, r.deleted)
        assertTrue(File(t.path("x/sub/b.bin")).exists())
    }

    @Test
    fun emptyFoldersOnlyWhileStillEmpty() = TestTree().use { t ->
        t.folder("e1/e2/e3")
        t.folder("f1/f2")
        val e = Item(t.path("e1"), 0, 0, Item.EMPTY)
        val f = Item(t.path("f1"), 0, 0, Item.EMPTY)
        t.file("f1/f2/new.txt", 5)
        val r = Deleter(Guard(listOf(t.root))).delete(listOf(e, f))
        assertFalse(File(t.path("e1")).exists())
        assertTrue(File(t.path("f1/f2/new.txt")).exists())
        assertEquals(1, r.deleted)
        assertEquals(1, r.skipped)
    }

    @Test
    fun refusesOutsideAndStandardFolders() = TestTree().use { t ->
        t.folder("DCIM")
        t.file("Android/data/com.x/a", 5)
        val r = Deleter(Guard(listOf(t.root))).delete(listOf(
            Item(t.path("DCIM"), 0, 0, Item.TREE),
            Item(t.path("Android/data/com.x"), 0, 0, Item.TREE),
            Item("/etc/hosts", 1, 0, Item.FILE),
            Item(t.root, 0, 0, Item.TREE),
        ))
        assertEquals(4, r.skipped)
        assertTrue(File(t.path("DCIM")).exists())
        assertTrue(File(t.path("Android/data/com.x/a")).exists())
    }
}
