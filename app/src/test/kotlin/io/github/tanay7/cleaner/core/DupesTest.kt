package io.github.tanay7.cleaner.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class DupesTest {
    private fun find(t: TestTree, min: Long = 1, exclusions: List<String> = emptyList()) =
        DupeFinder(listOf(t.volume()), Guard(listOf(t.root), exclusions), min).run()

    @Test
    fun groupsTrueCopiesAndKeepsTheOriginal() = TestTree().use { t ->
        val photo = Random(1).nextBytes(5000)
        t.bytes("Download/IMG_1.jpg", photo, daysAgo = 1)
        t.bytes("DCIM/Camera/IMG_1.jpg", photo, daysAgo = 10)
        t.bytes("Pictures/IMG_1 (1).jpg", photo, daysAgo = 20)
        t.bytes("Pictures/other.jpg", Random(2).nextBytes(5000))
        t.bytes(".hidden/IMG_1.jpg", photo)
        val r = find(t)
        assertEquals(1, r.groups.size)
        val g = r.groups[0]
        assertEquals(3, g.files.size)
        assertEquals(t.path("DCIM/Camera/IMG_1.jpg"), g.files[0].path)
        assertEquals(10000L, g.wasted)
    }

    @Test
    fun copiesOnThePhoneAndAMemoryCardAreFound() = TestTree().use { phone ->
        TestTree().use { card ->
            val data = Random(10).nextBytes(60_000)
            phone.bytes("DCIM/Camera/a.jpg", data, daysAgo = 5)
            card.bytes("Backup/a.jpg", data, daysAgo = 1)
            val r = DupeFinder(listOf(phone.volume(), card.volume()), Guard(listOf(phone.root, card.root)), 1).run()
            assertEquals(listOf(phone.path("DCIM/Camera/a.jpg"), card.path("Backup/a.jpg")), r.groups.single().files.map { it.path })
        }
    }

    @Test
    fun aDifferenceOutsideTheSamplesIsStillFound() = TestTree().use { t ->
        val a = Random(3).nextBytes(200_000)
        val b = a.copyOf().also { it[60_000] = (it[60_000] + 1).toByte() }
        t.bytes("x/a.bin", a)
        t.bytes("y/a.bin", a)
        t.bytes("z/b.bin", b)
        val r = find(t)
        assertEquals(1, r.groups.size)
        assertEquals(setOf(t.path("x/a.bin"), t.path("y/a.bin")), r.groups[0].files.map { it.path }.toSet())
    }

    @Test
    fun smallerThanTheMinimumAndProtectedAreLeftOut() = TestTree().use { t ->
        t.bytes("a/1.txt", ByteArray(50) { 1 })
        t.bytes("b/1.txt", ByteArray(50) { 1 })
        t.bytes("c/2.bin", ByteArray(5000) { 2 })
        t.bytes("d/2.bin", ByteArray(5000) { 2 })
        assertTrue(find(t, min = 100).groups.all { it.size == 5000L })
        assertTrue(find(t, min = 100, exclusions = listOf(t.path("d"))).groups.isEmpty())
        // One protected file, as well as a protected folder.
        assertTrue(find(t, min = 100, exclusions = listOf(t.path("D/2.BIN"))).groups.isEmpty())
    }

    @Test
    fun copiesGoOnlyWhileOneThatStaysIsUnchanged() = TestTree().use { t ->
        val data = Random(6).nextBytes(60_000)
        val kept = t.bytes("Pictures/a.jpg", data, daysAgo = 5)
        t.bytes("Download/a.jpg", data, daysAgo = 1)
        t.bytes("Other/a.jpg", data, daysAgo = 1)
        val g = find(t).groups.single()
        assertEquals(kept.path, g.files[0].path)
        val copies = g.files.drop(1).map { it.path }.toSet()
        assertEquals(copies, g.deletable(copies).map { it.path }.toSet())
        assertTrue("nothing is ticked", g.deletable(emptySet()).isEmpty())
        assertTrue("nothing would stay", g.deletable(copies + kept.path).isEmpty())
        // The one to keep was written to since, at the same size: the copies may be all there is of the old picture.
        kept.writeBytes(Random(7).nextBytes(60_000))
        assertTrue("the one that stays changed", g.deletable(copies).isEmpty())
        assertEquals("another that stays will do", 1, g.deletable(setOf(t.path("Download/a.jpg"))).size)
        kept.delete()
        assertTrue("the one that stays is gone", g.deletable(copies).isEmpty())
    }

    @Test
    fun aCopyDeletedWhileTheOthersAreReadIsntListed() = TestTree().use { t ->
        // Two big files (no blocks on the disk) that take a while to read, and two small ones, read whole as the sample.
        for (rel in listOf("a/big.bin", "b/big.bin")) java.io.RandomAccessFile(t.file(rel, 1), "rw").use { it.setLength(400_000_000) }
        val data = Random(9).nextBytes(40_000)
        t.bytes("a/small.bin", data)
        val going = t.bytes("b/small.bin", data)
        val finder = DupeFinder(listOf(t.volume()), Guard(listOf(t.root)), 1)
        val deletes = kotlin.concurrent.thread {
            // The first bytes counted are the small ones': found alike by now, with the big ones still to be read.
            while (finder.hashed.get() == 0L) Thread.sleep(1)
            going.delete()
        }
        val r = finder.run()
        deletes.join()
        assertEquals(listOf(400_000_000L), r.groups.map { it.size })
    }

    @Test
    fun whatWasDeletedElsewhereLeavesTheGroups() = TestTree().use { t ->
        val data = Random(8).nextBytes(1000)
        for (rel in listOf("A/1.bin", "B/1.bin", "B/C/1.bin")) t.bytes(rel, data)
        for (rel in listOf("A/2.bin", "B/C/2.bin")) t.bytes(rel, Random(9).nextBytes(2000))
        val r = find(t)
        assertEquals(2, r.groups.size)
        assertEquals(3, r.copies)
        fun left(vararg gone: Item) = r.without(gone.toList()).groups.map { g -> g.files.map { it.path.substring(t.root.length + 1) }.toSet() }.toSet()
        // A folder takes its copies with it, one file only itself; a group with one copy left isn't one.
        assertEquals(setOf(setOf("A/1.bin", "B/1.bin")), left(Item(t.path("B/C"), 0, 0, Item.TREE)))
        assertEquals(emptySet<Set<String>>(), left(Item(t.path("B"), 0, 0, Item.TREE)))
        assertEquals(setOf(setOf("A/1.bin", "B/1.bin", "B/C/1.bin")), left(Item(t.path("A/2.bin"), 0, 0)))
        assertEquals(2, left().size)
    }

    @Test
    fun theProgressEndsAtItsEnd() = TestTree().use { t ->
        // Every way a file is settled counts it once: a sample of its own, a small file read whole, a full hash that
        // agrees and one that doesn't.
        val big = Random(4).nextBytes(100_000)
        t.bytes("a/big.bin", big)
        t.bytes("b/big.bin", big)
        t.bytes("c/big.bin", big.copyOf().also { it[30_000] = (it[30_000] + 1).toByte() })
        t.bytes("d/other.bin", Random(5).nextBytes(100_000))
        t.bytes("e/small.txt", ByteArray(700) { 7 })
        t.bytes("f/small.txt", ByteArray(700) { 7 })
        // And one that can't be read (where reading can fail at all: not for root).
        val locked = t.bytes("g/big.bin", big).apply { setReadable(false, false) }
        val lockedSize = if (locked.canRead()) 0L else 100_000L
        if (lockedSize == 0L) locked.delete()
        val f = DupeFinder(listOf(t.volume()), Guard(listOf(t.root)), 1)
        val r = f.run()
        assertEquals(2, r.groups.size)
        assertEquals(setOf(t.path("a/big.bin"), t.path("b/big.bin")), r.groups.first { it.size == 100_000L }.files.map { it.path }.toSet())
        assertEquals(4 * 100_000L + 2 * 700L + lockedSize, f.toHash.get())
        assertEquals(f.toHash.get(), f.hashed.get())
    }

    @Test
    fun copyNamesRankLower() {
        val camera = DupeFinder.rank("/s/DCIM/Camera/IMG_20240101_101010.jpg")
        val copy = DupeFinder.rank("/s/DCIM/Camera/IMG_20240101_101010 (1).jpg")
        val download = DupeFinder.rank("/s/Download/IMG_20240101_101010.jpg")
        assertTrue(camera < copy)
        assertTrue(copy < download)
    }
    @Test
    fun theOutermostFolderSaysWhoseACopyIs() {
        fun place(rel: String) = DupeFinder.rank("/storage/emulated/0/$rel") / 2
        assertEquals(0, place("DCIM/Camera/x.jpg"))
        for (own in listOf("DCIM/x.jpg", "Pictures/Telegram/x.jpg", "Music/x.mp3", "Documents/Download/x.pdf", "Recordings/x.m4a", "Movies/x.mp4"))
            assertEquals(own, 1, place(own))
        for (other in listOf("x.jpg", "Backup/x.jpg", "Android/x.jpg", "Camera/x.jpg", "Stuff/dcim")) assertEquals(other, 2, place(other))
        for (saved in listOf("Download/Music/x.mp3", "Download/DCIM/Camera/x.jpg", "Downloads/x.jpg", "WhatsApp/Media/x.jpg", "Telegram/x.jpg",
            "Android/media/com.whatsapp/WhatsApp/Media/x.jpg", "Android/media/org.app/Pictures/x.jpg")) assertEquals(saved, 3, place(saved))
    }
}
