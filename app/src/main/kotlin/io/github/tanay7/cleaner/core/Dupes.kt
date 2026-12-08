package io.github.tanay7.cleaner.core

import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Copies of one file, byte for byte. The first is the one suggested to keep. */
class DupeGroup(val size: Long, val files: List<Item>) {
    /** Space the extra copies take. */
    val wasted: Long get() = size * (files.size - 1)
}

/** What a search found, among [filesSeen] files, comparing those of [minSize] bytes or more. */
class DupeResult(val groups: List<DupeGroup>, val filesSeen: Int, val tookMs: Long, val at: Long = System.currentTimeMillis(), val minSize: Long = 1) {
    val wasted: Long = groups.sumOf { it.wasted }
    val copies: Int = groups.sumOf { it.files.size - 1 }
}

/**
 * Finds identical files of any kind: files of one size are compared by samples of their start, middle and end, and
 * those that still agree by a SHA-256 of their whole content, read on several threads. Hidden files and folders (so
 * thumbnail caches, Android's trash and the bin), files of no bytes and protected folders are left out.
 */
class DupeFinder(
    private val volumes: List<Volume>,
    private val guard: Guard,
    private val minSize: Long,
    private val cancel: AtomicBoolean = AtomicBoolean(false),
    private val walker: Walker = Walker(cancel = cancel),
) {
    /** Bytes read for hashing so far, and how many in all. */
    val hashed = AtomicLong()
    val toHash = AtomicLong()

    /** Files and bytes seen while looking for files of one size. */
    val progress: Progress get() = walker.progress

    fun run(): DupeResult {
        val started = System.currentTimeMillis()
        val bySize = ConcurrentHashMap<Long, MutableList<Item>>()
        walker.walk(volumes.map { it.path }, object : Walker.Sink {
            override fun enter(root: String, path: String, rel: String): Boolean {
                val name = rel.substringAfterLast('/')
                return !name.startsWith(".") && !guard.isExcluded(path)
            }

            override fun file(root: String, dir: String, rel: String, name: String, size: Long, mtime: Long) {
                if (size < minSize.coerceAtLeast(1) || name.startsWith(".")) return
                bySize.computeIfAbsent(size) { java.util.Collections.synchronizedList(ArrayList(2)) }.add(Item("$dir/$name", size, mtime))
            }
        })
        val candidates = bySize.values.filter { it.size > 1 }.map { it.toList() }
        toHash.set(candidates.sumOf { g -> g.sumOf { it.size } })
        val pool = Executors.newFixedThreadPool(3)
        val groups = ArrayList<DupeGroup>()
        try {
            // Step 1: a sample of each file; step 2: the whole file, for those whose samples agree.
            val futures = candidates.map { same -> pool.submit(Callable { split(same) }) }
            for (f in futures) {
                if (cancel.get()) break
                groups += f.get()
            }
        } finally {
            pool.shutdownNow()
        }
        groups.sortByDescending { it.wasted }
        return DupeResult(groups, walker.progress.files.get(), System.currentTimeMillis() - started, minSize = minSize.coerceAtLeast(1))
    }

    private fun split(same: List<Item>): List<DupeGroup> {
        if (cancel.get()) return emptyList()
        val size = same[0].size
        val bySample = same.groupBy { runCatching { sample(it.path, size) }.getOrNull() }.filterKeys { it != null }
        // Files that couldn't be read count as read, so the progress reaches its end.
        hashed.addAndGet(size * (same.size - bySample.values.sumOf { it.size }))
        val out = ArrayList<DupeGroup>()
        for ((_, files) in bySample) {
            if (files.size < 2) {
                hashed.addAndGet(size * files.size)
                continue
            }
            // A sample that covers the whole file already is the full comparison.
            val byHash = if (size <= SAMPLE * 3) {
                hashed.addAndGet(size * files.size)
                mapOf("all" to files)
            } else {
                files.groupBy { fullHash(it.path, size) }.filterKeys { it != null }
            }
            for ((_, copies) in byHash) if (copies.size > 1) out += DupeGroup(size, orderForKeeping(copies))
        }
        return out
    }

    private fun sample(path: String, size: Long): String {
        val md = MessageDigest.getInstance("SHA-256")
        RandomAccessFile(path, "r").use { f ->
            val buf = ByteArray(SAMPLE)
            for (pos in if (size <= SAMPLE * 3) listOf(0L) else listOf(0L, size / 2 - SAMPLE / 2, size - SAMPLE)) {
                f.seek(pos)
                var want = if (size <= SAMPLE * 3) size.toInt() else SAMPLE
                while (want > 0) {
                    val n = f.read(buf, 0, minOf(want, buf.size))
                    if (n < 0) break
                    md.update(buf, 0, n)
                    want -= n
                }
            }
        }
        return md.digest().toHex()
    }

    /** The SHA-256 of a whole file, or null if it couldn't be read; what it didn't read counts as read, for the progress. */
    private fun fullHash(path: String, size: Long): String? {
        var read = 0L
        try {
            val md = MessageDigest.getInstance("SHA-256")
            RandomAccessFile(path, "r").use { f ->
                val buf = ByteArray(1 shl 18)
                while (true) {
                    if (cancel.get()) return null
                    val n = f.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                    read += n
                    hashed.addAndGet(n.toLong())
                }
            }
            return md.digest().toHex()
        } catch (_: Exception) {
            return null
        } finally {
            if (read < size) hashed.addAndGet(size - read)
        }
    }

    companion object {
        const val SAMPLE = 16 * 1024

        private fun ByteArray.toHex(): String = java.util.HexFormat.of().formatHex(this)

        /**
         * The copy to keep first: one in the camera or your own folders over one in Download, a chat app's media or a
         * folder of copies; then the oldest (the original, most likely); then the shortest path.
         */
        fun orderForKeeping(copies: List<Item>): List<Item> = copies.sortedWith(
            compareBy<Item> { rank(it.path) }.thenBy { if (it.mtime > 0) it.mtime else Long.MAX_VALUE }.thenBy { it.path.length }.thenBy { it.path }
        )

        /** "photo (1).jpg", "photo - Copy.jpg", "photo_copy 2.jpg": names given to copies. */
        private val COPY_NAME = Regex("""(?i)(\(\d{1,3}\)|[ _-]copy( \d{1,3})?)\.[a-z0-9]+$""")

        fun rank(path: String): Int {
            val p = path.lowercase()
            return when {
                "/dcim/camera/" in p -> 0
                "/dcim/" in p || "/pictures/" in p || "/movies/" in p || "/music/" in p || "/documents/" in p || "/recordings/" in p -> 1
                "/download/" in p || "/android/media/" in p || "/whatsapp/" in p || "/telegram/" in p -> 3
                else -> 2
            } * 2 + if (COPY_NAME.containsMatchIn(path.substringAfterLast('/'))) 1 else 0
        }
    }
}
