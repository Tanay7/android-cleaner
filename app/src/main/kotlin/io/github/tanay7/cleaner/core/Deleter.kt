package io.github.tanay7.cleaner.core

import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** What a cleanup did. */
class Report(val freed: Long, val deleted: Int, val skipped: Int, val failed: List<String>) {
    operator fun plus(o: Report) = Report(freed + o.freed, deleted + o.deleted, skipped + o.skipped, failed + o.failed)

    companion object {
        val NONE = Report(0, 0, 0, emptyList())
    }
}

/**
 * Deletes, carefully. Every path is checked with [Guard] first. A file is deleted only if it is still the file the
 * scan saw (same size and time): one that changed since is left alone. A folder (TREE) is emptied from the bottom up
 * without ever following a link (a link is removed as the link itself), and anything protected inside it is kept,
 * with the folders that lead to it. EMPTY removes only folders that are still empty. Errors never stop a cleanup:
 * they're counted and listed.
 */
class Deleter(private val guard: Guard, private val cancel: AtomicBoolean = AtomicBoolean(false)) {

    fun delete(items: List<Item>, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): Report {
        var freed = 0L
        var deleted = 0
        var skipped = 0
        val failed = ArrayList<String>()
        for ((i, item) in items.withIndex()) {
            if (cancel.get()) break
            val r = try {
                one(item)
            } catch (t: Throwable) {
                Report(0, 0, 0, listOf(item.path))
            }
            freed += r.freed
            deleted += r.deleted
            skipped += r.skipped
            failed += r.failed
            onProgress(i + 1, items.size)
        }
        return Report(freed, deleted, skipped, failed)
    }

    private fun one(item: Item): Report {
        if (guard.check(item.path) != null) return Report(0, 0, 1, emptyList())
        val st = Stat.of(item.path) ?: return Report.NONE // already gone
        return when (item.kind) {
            Item.FILE -> {
                // Only the very file the scan found: not one put in its place, and not one that was written to since.
                if (st.type != Stat.FILE || st.size != item.size || (item.mtime > 0 && st.mtime != item.mtime)) Report(0, 0, 1, emptyList())
                else if (File(item.path).delete()) Report(st.size, 1, 0, emptyList())
                else Report(0, 0, 0, listOf(item.path))
            }
            Item.EMPTY -> if (st.type == Stat.DIR) emptyTree(item.path) else Report(0, 0, 1, emptyList())
            else -> when (st.type) {
                Stat.DIR -> tree(item.path)
                Stat.FILE, Stat.LINK -> if (File(item.path).delete()) Report(st.size, 1, 0, emptyList()) else Report(0, 0, 0, listOf(item.path))
                else -> Report(0, 0, 1, emptyList())
            }
        }
    }

    /** Deletes [dir] and everything in it, bottom up; returns what was freed. Keeps protected paths. */
    private fun tree(dir: String): Report {
        var freed = 0L
        var deleted = 0
        var skipped = 0
        val failed = ArrayList<String>()
        // Folders in the order they were reached; deleted in reverse, so the deepest go first.
        val folders = ArrayList<String>()
        val stack = ArrayDeque<String>()
        stack.addLast(dir)
        while (stack.isNotEmpty()) {
            if (cancel.get()) return Report(freed, deleted, skipped, failed)
            val d = stack.removeLast()
            folders += d
            val names = File(d).list() ?: continue
            for (name in names) {
                val p = "$d/$name"
                if (guard.isExcluded(p)) {
                    skipped++
                    continue
                }
                val st = Stat.of(p) ?: continue
                when (st.type) {
                    Stat.DIR -> stack.addLast(p)
                    else -> if (File(p).delete()) { // a link goes as a link: File.delete never follows one
                        freed += st.size
                        deleted++
                    } else failed += p
                }
            }
        }
        for (d in folders.asReversed()) {
            // A folder that still holds something (kept, or new) stays; rmdir never removes contents.
            if (!guard.holdsExcluded(d)) File(d).delete()
        }
        return Report(freed, deleted, skipped, failed)
    }

    /** Removes [dir] and its subfolders only while they hold nothing at all (rmdir refuses a folder with anything in it). */
    private fun emptyTree(dir: String): Report {
        val folders = ArrayList<String>()
        val stack = ArrayDeque<String>()
        stack.addLast(dir)
        while (stack.isNotEmpty()) {
            val d = stack.removeLast()
            folders += d
            val names = File(d).list() ?: continue
            for (name in names) {
                val p = "$d/$name"
                val st = Stat.of(p) ?: return Report(0, 0, 1, emptyList())
                // A file appeared since the scan: this folder isn't empty any more, leave all of it.
                if (st.type != Stat.DIR || guard.isExcluded(p)) return Report(0, 0, 1, emptyList())
                stack.addLast(p)
            }
        }
        var removed = 0
        for (d in folders.asReversed()) if (File(d).delete()) removed++
        return Report(0, if (removed > 0) 1 else 0, 0, if (File(dir).exists()) listOf(dir) else emptyList())
    }
}
