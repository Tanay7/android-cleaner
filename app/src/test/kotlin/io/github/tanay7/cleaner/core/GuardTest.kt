package io.github.tanay7.cleaner.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class GuardTest {
    @Test
    fun onlyInsideAVolume() = TestTree().use { t ->
        t.file("Download/a.txt")
        val g = Guard(listOf(t.root))
        assertNull(g.check(t.path("Download/a.txt")))
        assertNotNull("the volume itself", g.check(t.root))
        assertNotNull("outside", g.check("/etc/passwd"))
        assertNotNull("not absolute", g.check("Download/a.txt"))
        assertNotNull("dot dot", g.check(t.path("Download/../Download/a.txt")))
        assertEquals("Download/a.txt", g.relOf(t.path("Download/a.txt")))
    }

    @Test
    fun androidsFoldersAndStandardFoldersStay() = TestTree().use { t ->
        val g = Guard(listOf(t.root))
        for (rel in listOf("DCIM", "Camera", "Photos", "Video", "Download", "Pictures", "Android", "android/data", "Android/obb", "Android/media", "Android/data/com.app/cache/x")) {
            t.folder(rel)
            assertNotNull(rel, g.check(t.path(rel)))
        }
        t.file("DCIM/.thumbnails/1.jpg")
        assertNull(g.check(t.path("DCIM/.thumbnails")))
        assertNull(g.check(t.path("DCIM/.thumbnails/1.jpg")))
        t.folder("Android/media/com.gone.app")
        assertNull(g.check(t.path("Android/media/com.gone.app")))
    }

    @Test
    fun protectedFoldersAndWhatHoldsThem() = TestTree().use { t ->
        t.file("Stuff/Keep/a.txt")
        t.file("Stuff/Other/b.txt")
        val g = Guard(listOf(t.root), listOf(t.path("stuff/keep")))
        assertNotNull(g.check(t.path("Stuff/Keep/a.txt")))
        assertNotNull("holds a protected folder", g.check(t.path("Stuff")))
        assertNull(g.check(t.path("Stuff/Other/b.txt")))
        // A name that only starts the same is another folder.
        assertFalse(g.isExcluded(t.path("Stuff/Keepsakes/c.txt")))
        assertFalse(g.holdsExcluded(t.path("Stuff/Ke")))
        assertFalse(g.holdsExcluded(t.path("Stu")))
        assertTrue(g.isExcluded(t.path("Stuff/Keep")) && g.holdsExcluded(t.path("Stuff/Keep")))
        assertNull("beside the volume, not in it", g.rootOf(t.root + "2/a.txt"))
        assertNull("the volume itself", g.rootOf(t.root))
    }

    @Test
    fun aLinkOnTheWayIsRefused() = TestTree().use { t ->
        val outside = Files.createTempDirectory("outside").toFile()
        try {
            File(outside, "secret.txt").writeText("x")
            Files.createSymbolicLink(File(t.dir, "Link").toPath(), outside.toPath())
            val g = Guard(listOf(t.root))
            assertNotNull(g.check(t.path("Link/secret.txt")))
        } finally {
            outside.deleteRecursively()
        }
    }

    @Test
    fun clean() {
        assertEquals("/a/b", Guard.clean("/a//b/"))
        assertNull(Guard.clean("/a/./b"))
        assertNull(Guard.clean("a/b"))
    }
}
