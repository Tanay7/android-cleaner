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

    /**
     * The copies among [ticked] that may go: all of them if a copy that stays is still there, unchanged since it was
     * compared; otherwise none, so deleting never leaves you without the file.
     */
    fun deletable(ticked: Set<String>): List<Item> {
        val (go, stay) = files.partition { it.path in ticked }
        return if (go.isNotEmpty() && stay.any { it.isStill(Stat.of(it.path)) }) go else emptyList()
    }
}

/** What a search found, among [filesSeen] files, comparing those of [minSize] bytes or more. */
class DupeResult(val groups: List<DupeGroup>, val filesSeen: Int, val tookMs: Long, val at: Long = System.currentTimeMillis(), val minSize: Long = 1) {
    val wasted: Long = groups.sumOf { it.wasted }
    val copies: Int = groups.sumOf { it.files.size - 1 }

    /** What's left when [items] aren't there any more. A group with one copy left isn't a group. */
    fun without(items: List<Item>): DupeResult {
        if (items.isEmpty()) return this
        val gone = Gone(items)
        val left = groups.map { g -> DupeGroup(g.size, g.files.filterNot { it.path in gone }) }.filter { it.files.size > 1 }
        return DupeResult(left, filesSeen, tookMs, at, minSize)
    }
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
        val smallest = minSize.coerceAtLeast(1)
        val bySize = ConcurrentHashMap<Long, MutableList<Item>>()
        walker.walk(volumes.map { it.path }, object : Walker.Sink {
            override fun enter(root: String, path: String, rel: String): Boolean {
                val name = rel.substringAfterLast('/')
                return !name.startsWith(".") && !guard.isExcluded(path)
            }

            override fun files(root: String, path: String, rel: String): Walker.Files {
                val hasProtected = guard.holdsExcluded(path)
                return Walker.Files { file, name, size, mtime ->
                    if (size >= smallest && !name.startsWith(".") && !(hasProtected && guard.isExcluded(file))) {
                        bySize.computeIfAbsent(size) { java.util.Collections.synchronizedList(ArrayList(2)) }.add(Item(file, size, mtime))
                    }
                }
            }
        })
        // The biggest first, so the threads finish together: not one of them alone with a long video at the end.
        val candidates = bySize.entries.filter { it.value.size > 1 }.sortedByDescending { it.key }
        toHash.set(candidates.sumOf { (size, same) -> size * same.size })
        val pool = Executors.newFixedThreadPool(3)
        val groups = ArrayList<DupeGroup>()
        try {
            // Step 1: a sample of each file. Step 2: the whole file, for those whose samples agree.
            val alike = candidates.map { (size, same) -> pool.submit(Callable { sampled(size, same) }) }.flatMap { it.get() }
            val hashes = alike.map { g -> g.files.map { f -> if (g.whole) null else pool.submit(Callable { fullHash(f.path, g.size) }) } }
            for ((g, futures) in alike.zip(hashes)) {
                val copies = if (g.whole) listOf(g.files)
                else g.files.zip(futures.map { it?.get() }).filter { it.second != null }.groupBy({ it.second }, { it.first }).values
                // One changed or deleted while the others were read is a copy no more.
                for (c in copies) c.filter { it.isStill(Stat.of(it.path)) }.let { if (it.size > 1) groups += DupeGroup(g.size, orderForKeeping(it)) }
            }
        } finally {
            pool.shutdownNow()
        }
        groups.sortByDescending { it.wasted }
        return DupeResult(groups, walker.progress.files.get(), System.currentTimeMillis() - started, minSize = smallest)
    }

    /** Files of one size whose samples agree; [whole]: the sample is the whole file, so they're copies already. */
    private class Alike(val size: Long, val files: List<Item>, val whole: Boolean)

    /** What a thread reads with: made once for each, not once for each file. */
    private class Reader {
        val sha: MessageDigest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(1 shl 18)
    }

    private val reader = ThreadLocal.withInitial { Reader() }

    private fun sampled(size: Long, same: List<Item>): List<Alike> {
        if (cancel.get()) return emptyList()
        val whole = size <= SAMPLE * 3
        val alike = same.groupBy { runCatching { sample(it.path, size) }.getOrNull() }.filter { (hash, files) -> hash != null && files.size > 1 }
            .values.map { Alike(size, it, whole) }
        // What's settled already (unlike any other, not readable, or read whole) counts as read, so the progress
        // reaches its end.
        hashed.addAndGet(size * (same.size - if (whole) 0 else alike.sumOf { it.files.size }))
        return alike
    }

    private fun sample(path: String, size: Long): String {
        val r = reader.get()!!
        r.sha.reset()
        RandomAccessFile(path, "r").use { f ->
            val whole = size <= SAMPLE * 3
            for (pos in if (whole) longArrayOf(0) else longArrayOf(0, size / 2 - SAMPLE / 2, size - SAMPLE)) {
                f.seek(pos)
                var want = if (whole) size.toInt() else SAMPLE
                while (want > 0) {
                    val n = f.read(r.buf, 0, want)
                    if (n < 0) break
                    r.sha.update(r.buf, 0, n)
                    want -= n
                }
            }
        }
        return r.sha.digest().toHex()
    }

    /** The SHA-256 of a whole file, or null if it couldn't be read; what it didn't read counts as read, for the progress. */
    private fun fullHash(path: String, size: Long): String? {
        var read = 0L
        try {
            val r = reader.get()!!
            r.sha.reset()
            RandomAccessFile(path, "r").use { f ->
                while (true) {
                    if (cancel.get()) return null
                    val n = f.read(r.buf)
                    if (n < 0) break
                    r.sha.update(r.buf, 0, n)
                    read += n
                    hashed.addAndGet(n.toLong())
                }
            }
            return r.sha.digest().toHex()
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
        fun orderForKeeping(copies: List<Item>): List<Item> = copies.map { it to rank(it.path) }.sortedWith(
            compareBy<Pair<Item, Int>> { it.second }.thenBy { if (it.first.mtime > 0) it.first.mtime else Long.MAX_VALUE }
                .thenBy { it.first.path.length }.thenBy { it.first.path }
        ).map { it.first }

        /** "photo (1).jpg", "photo - Copy.jpg", "photo_copy 2.jpg": names given to copies. */
        private val COPY_NAME = Regex("""(?i)(\(\d{1,3}\)|[ _-]copy( \d{1,3})?)\.[a-z0-9]+$""")

        /** Lower is more likely the original: by where it lies, then by whether it's named as a copy. */
        fun rank(path: String): Int {
            val parts = path.lowercase().split('/')
            // The outermost folder with a meaning decides: "Download/Music" is a download, not your music.
            var place = 2
            for (i in 0 until parts.size - 1) {
                val next = if (i + 1 < parts.size - 1) parts[i + 1] else ""
                place = when (parts[i]) {
                    "dcim" -> if (next == "camera") 0 else 1
                    "pictures", "movies", "music", "documents", "recordings" -> 1
                    "download", "downloads", "whatsapp", "telegram" -> 3
                    "android" -> if (next == "media") 3 else continue
                    else -> continue
                }
                break
            }
            return place * 2 + if (COPY_NAME.containsMatchIn(parts.last())) 1 else 0
        }
    }
}
