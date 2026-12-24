package io.github.tanay7.cleaner.core

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Paths
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.Executors
import java.util.concurrent.ForkJoinPool
import java.util.concurrent.ForkJoinTask
import java.util.concurrent.RecursiveAction
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** A file's type, size and time, read without following a link (lstat). */
class Stat(val type: Int, val size: Long, val mtime: Long) {
    companion object {
        const val FILE = 0
        const val DIR = 1
        const val LINK = 2
        const val OTHER = 3

        /** Null when the entry is gone or can't be read. */
        fun of(path: String): Stat? = try {
            val a = Files.readAttributes(Paths.get(path), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            val type = when {
                a.isSymbolicLink -> LINK
                a.isDirectory -> DIR
                a.isRegularFile -> FILE
                else -> OTHER
            }
            Stat(type, if (type == FILE) a.size() else 0L, a.lastModifiedTime().toMillis())
        } catch (_: Exception) {
            null
        }
    }
}

/** Live numbers of a walk, read by the screens a few times a second. */
class Progress {
    val files = AtomicInteger()
    val folders = AtomicInteger()
    val bytes = AtomicLong()
}

/**
 * Walks folder trees on several threads at once (work stealing: a big folder's subfolders are shared out). Links are
 * never followed, Android/data and Android/obb (other apps' private files) are never entered, and a folder that can't
 * be read is passed over without ending the walk. Nothing thrown by a callback escapes: that folder is skipped.
 */
class Walker(
    private val threads: Int = defaultThreads(),
    private val cancel: AtomicBoolean = AtomicBoolean(false),
    val progress: Progress = Progress(),
) {
    /** What a walk reports. Calls come from several threads at once. */
    interface Sink {
        /** Whether to go into a subfolder (rel: below its volume). */
        fun enter(root: String, path: String, rel: String): Boolean = true

        /**
         * What takes the files right in a folder, asked once, at its first file (rel: below its volume, "" for the
         * volume itself). What holds for all of them is worked out here, once, not for each file. Null: not interested
         * (they still count in the folder's size).
         */
        fun files(root: String, path: String, rel: String): Files?

        /**
         * A folder's own contents, once they're listed: the bytes and number of its files, its subfolders (names), and
         * how many other entries it holds (links, special files, entries that couldn't be read). listed=false: the
         * folder itself couldn't be read.
         */
        fun folder(root: String, path: String, rel: String, bytes: Long, files: Int, subdirs: List<String>, others: Int, listed: Boolean) {}
    }

    /** Takes the files of one folder, one after the other on one thread. */
    fun interface Files {
        fun file(path: String, name: String, size: Long, mtime: Long)
    }

    fun walk(roots: List<String>, sink: Sink) {
        val tasks = roots.filter { File(it).isDirectory }.map { Visit(it, it, "", sink) }
        if (tasks.isEmpty()) return
        val pool = ForkJoinPool(threads.coerceIn(1, 8))
        try {
            // The phone and a memory card at the same time: neither waits for the other.
            tasks.map { pool.submit(it) }.forEach { it.join() }
        } finally {
            pool.shutdownNow()
        }
    }

    /** Does [work] for each of [items] on the walk's threads, and ends when they're done or the walk is cancelled. */
    fun <T> each(items: Collection<T>, work: (T) -> Unit) {
        if (items.isEmpty()) return
        val pool = Executors.newFixedThreadPool(threads.coerceIn(1, 8))
        try {
            for (f in items.map { pool.submit { if (!cancel.get()) work(it) } }) runCatching { f.get() }
        } finally {
            pool.shutdownNow()
        }
    }

    private inner class Visit(val root: String, val path: String, val rel: String, val sink: Sink) : RecursiveAction() {
        override fun compute() {
            if (cancel.get()) return
            val sub = ArrayList<Visit>()
            try {
                progress.folders.incrementAndGet()
                val names = File(path).list()
                if (names == null) {
                    sink.folder(root, path, rel, 0, 0, emptyList(), 0, listed = false)
                    return
                }
                var bytes = 0L
                var files = 0
                var others = 0
                var told = 0 // files and bytes the progress knows of already
                var toldBytes = 0L
                var taker: Files? = null
                val dirs = ArrayList<String>()
                for (name in names) {
                    if (cancel.get()) return
                    val child = "$path/$name"
                    val st = Stat.of(child)
                    if (st == null) {
                        others++
                        continue
                    }
                    when (st.type) {
                        Stat.FILE -> {
                            if (files == 0) taker = sink.files(root, path, rel)
                            files++
                            bytes += st.size
                            // In lots: every thread adds to these, and each addition makes the others wait.
                            if (files - told == 64) {
                                progress.files.addAndGet(files - told)
                                progress.bytes.addAndGet(bytes - toldBytes)
                                told = files
                                toldBytes = bytes
                            }
                            taker?.file(child, name, st.size, st.mtime)
                        }
                        Stat.DIR -> {
                            dirs += name
                            val childRel = if (rel.isEmpty()) name else "$rel/$name"
                            if (!isPrivate(childRel) && sink.enter(root, child, childRel)) sub += Visit(root, child, childRel, sink)
                        }
                        else -> others++
                    }
                }
                progress.files.addAndGet(files - told)
                progress.bytes.addAndGet(bytes - toldBytes)
                sink.folder(root, path, rel, bytes, files, dirs, others, listed = true)
            } catch (_: Throwable) {
                // An unreadable or vanished folder: the rest of the walk goes on.
            }
            // Nor does a subfolder's failure end it (folders nested a thousand deep can run a thread out of stack).
            if (sub.isNotEmpty()) try {
                ForkJoinTask.invokeAll(sub)
            } catch (_: Throwable) {
            }
        }
    }

    companion object {
        /** A scan someone is waiting for: every core but one (the screen's), at least two (storage waits a lot). */
        fun defaultThreads(): Int = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(2, 6)

        /** Other apps' private folders, which Android doesn't let any app read. */
        fun isPrivate(rel: String): Boolean =
            rel.equals("Android/data", ignoreCase = true) || rel.equals("Android/obb", ignoreCase = true)
    }
}
