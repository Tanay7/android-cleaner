package io.github.tanay7.cleaner.core

import java.io.File

/**
 * Where your own files go when you delete them, as in File Explorer's recycle bin: moved (renamed on the same volume,
 * never copied, so it takes no time whatever the size) into a hidden folder at the top of that volume, with a note of
 * where each came from, and deleted for good some days later or when you empty the bin. Junk that apps make again
 * (caches, thumbnails, temporary files) never comes here: freeing that space is the point of deleting it.
 *
 * Each item lies alone in a holder, `<volume>/.LeanCleaner/bin/<id>/<its name>`, beside its note `<id>.from`: when it
 * came, its size, and where it was. The note is written before the item moves, so nothing is ever in the bin without
 * one; a note whose move failed, and a holder emptied by deleting its item for good, are tidied away.
 */
class Bin(private val guard: Guard) {

    class Entry(val holder: String, val itemName: String, val origin: String, val size: Long, val at: Long, val dir: Boolean) {
        /** Where it lies now. */
        val path: String get() = "$holder/$itemName"
    }

    /** Moves [path] into its volume's bin; returns where it lies now, or null if it couldn't move (it stays where it was). */
    fun put(path: String, size: Long, now: Long = System.currentTimeMillis()): String? {
        val root = guard.rootOf(path) ?: return null
        if (isBinRel(path.substring(root.length + 1))) return null
        val bin = File(root, DIR)
        if (!bin.isDirectory && !bin.mkdirs()) return null
        // Galleries and players leave the bin alone.
        runCatching { File(root, "$HOME/.nomedia").let { if (!it.exists()) it.createNewFile() } }
        val name = path.substringAfterLast('/')
        for (n in 0 until 100) {
            val id = "$now-$n"
            val note = File(bin, id + NOTE)
            val holder = File(bin, id)
            // createNewFile is atomic: two cleanups never share a holder.
            if (holder.exists() || !runCatching { note.createNewFile() }.getOrDefault(false)) continue
            val moved = runCatching {
                note.writeText("$now\n$size\n$path")
                holder.mkdir() && File(path).renameTo(File(holder, name))
            }.getOrDefault(false)
            if (moved) return "${holder.path}/$name"
            holder.delete()
            note.delete()
            return null
        }
        return null
    }

    /** What's in the bin on every volume, newest first. */
    fun list(): List<Entry> {
        val out = ArrayList<Entry>()
        for (root in guard.roots) {
            val bin = File(root, DIR)
            for (id in bin.list() ?: continue) {
                if (id.endsWith(NOTE)) continue
                val holder = File(bin, id)
                val inside = holder.list() ?: continue
                if (inside.isEmpty()) continue
                out += entry(root, holder, inside) ?: continue
            }
        }
        out.sortByDescending { it.at }
        return out
    }

    /** The item at [path] in the bin, or null if that's not one. */
    fun at(path: String): Entry? {
        val holder = File(path).parentFile ?: return null
        val root = guard.rootOf(path) ?: return null
        if (!holder.parent.equals("$root/$DIR", ignoreCase = true)) return null
        return entry(root, holder, arrayOf(path.substringAfterLast('/')))
    }

    /** What's in the bin as items to show and delete for good, each saying where it came from and when. */
    fun items(volumes: List<Volume>, now: Long = System.currentTimeMillis()): List<Item> {
        val vols = volumes.sortedByDescending { it.path.length }
        return list().map { e ->
            val from = e.origin.substringBeforeLast('/')
            val v = vols.firstOrNull { from == it.path || from.startsWith(it.path + "/") }
            val rel = if (v == null || from == v.path) "" else from.substring(v.path.length + 1)
            val where = when {
                v == null -> from
                rel.isEmpty() -> v.name
                v.removable -> "${v.name}/$rel"
                else -> rel
            }
            e.item("From $where · deleted ${Fmt.age(e.at, now)}")
        }
    }

    private fun entry(root: String, holder: File, inside: Array<String>): Entry? {
        val lines = runCatching { File(holder.path + NOTE).readText() }.getOrNull()?.split('\n', limit = 3)
        val at = lines?.getOrNull(0)?.toLongOrNull()
        val size = lines?.getOrNull(1)?.toLongOrNull()
        val origin = lines?.getOrNull(2)
        val wanted = origin?.substringAfterLast('/')
        val itemName = if (wanted != null && wanted in inside) wanted else inside[0]
        val st = Stat.of("${holder.path}/$itemName") ?: return null
        // A note that's lost or can't be trusted (it leads off this volume, or into the bin): it goes back to Download.
        val back = origin?.takeIf { Guard.clean(it) == it && guard.rootOf(it) == root && !isBinRel(it.substring(root.length + 1)) }
            ?: "$root/Download/$itemName"
        return Entry(holder.path, itemName, back, size ?: st.size, at ?: holder.lastModified(), st.type == Stat.DIR)
    }

    /**
     * Puts an item back where it was, under a new name if something has taken its place (as File Explorer does), and
     * makes the folders on the way if they went too; if they can't be made (a file has taken a folder's name), into
     * Download. Returns where it is now, or null if it couldn't.
     */
    fun restore(e: Entry): String? {
        if (Stat.of(e.path) == null) return null
        val root = guard.rootOf(e.path) ?: return null
        for (to in listOf(e.origin, "$root/Download/${e.itemName}")) {
            val target = free(to, e.dir)
            val parent = File(target).parentFile ?: continue
            if (!parent.isDirectory && !parent.mkdirs()) continue
            if (!File(e.path).renameTo(File(target))) continue
            File(e.holder).delete()
            File(e.holder + NOTE).delete()
            return target
        }
        return null
    }

    /** [path], or "name (2).ext" ("name (2)" for a [dir]) and so on beside it if that's taken. */
    private fun free(path: String, dir: Boolean): String {
        if (Stat.of(path) == null) return path
        val parent = path.substringBeforeLast('/')
        val name = path.substringAfterLast('/')
        val dot = name.lastIndexOf('.').takeIf { it > 0 && !dir } ?: name.length
        val base = name.substring(0, dot)
        val ext = name.substring(dot)
        var n = 2
        while (true) {
            val p = "$parent/$base ($n)$ext"
            if (Stat.of(p) == null) return p
            n++
        }
    }

    /** Deletes for good what has been in the bin [days] days or more, then tidies; returns what was freed. */
    fun expire(days: Int, now: Long = System.currentTimeMillis()): Report {
        val old = list().filter { now - it.at >= days * DAY }
        val r = if (old.isEmpty()) Report.NONE else Deleter(guard).delete(old.map { it.item() })
        tidy(now)
        return r
    }

    /** Takes away holders left empty (their item went for good or back) and notes whose move never happened. */
    fun tidy(now: Long = System.currentTimeMillis()) {
        for (root in guard.roots) {
            val bin = File(root, DIR)
            val names = bin.list() ?: continue
            for (n in names) {
                val f = File(bin, n)
                if (n.endsWith(NOTE)) {
                    // Not one being written this minute.
                    if (!File(bin, n.removeSuffix(NOTE)).exists() && now - f.lastModified() > 60_000) f.delete()
                } else if (f.isDirectory && f.list()?.isEmpty() == true) {
                    if (f.delete()) File(bin, n + NOTE).delete()
                }
            }
        }
    }

    companion object {
        const val HOME = ".LeanCleaner"
        const val DIR = "$HOME/bin"
        private const val NOTE = ".from"
        private const val DAY = 86_400_000L

        /** Whether a path below its volume is the bin's or in it. */
        fun isBinRel(rel: String): Boolean = rel.equals(HOME, ignoreCase = true) || rel.startsWith("$HOME/", ignoreCase = true)

        /** An item in the bin, to delete for good. */
        fun Entry.item(note: String = "") = Item(path, size, 0, if (dir) Item.TREE else Item.FILE, note)
    }
}
