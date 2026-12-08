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
}
