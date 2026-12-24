package io.github.tanay7.cleaner.core

/** A storage volume: the phone's own storage or a memory card / USB drive. */
class Volume(val name: String, val path: String, val removable: Boolean = false)

/** A folder in the index: its own files, its subfolders, and (after the scan) everything below it. */
class Dir(val path: String, val own: Long, val ownFiles: Int, val subdirs: List<String>, val others: Int, val listed: Boolean) {
    var total: Long = own
        internal set
    var totalFiles: Int = ownFiles
        internal set

    /** Whether it has to stay: it, or a folder below it, holds something or couldn't be read. */
    internal var filled = true

    /** The same folder with [bytes] and [files] more (or less) below it. */
    internal fun plus(bytes: Long, files: Int) = Dir(path, own, ownFiles, subdirs, others, listed).also {
        it.total = (total + bytes).coerceAtLeast(0)
        it.totalFiles = (totalFiles + files).coerceAtLeast(0)
        it.filled = filled
    }
}

/** What was deleted: single files, and folders with everything in them. */
internal class Gone(items: List<Item>) {
    private val single = HashSet<String>()
    private val trees = HashSet<String>()
    /** Thousands of files share a few folders: each folder is looked at once. */
    private val known = HashMap<String, Boolean>()

    init {
        for (i in items) if (i.kind == Item.FILE) single += i.path else trees += i.path
    }

    /** Whether the folder [dir] went, by itself or with one above it. */
    fun folder(dir: String): Boolean = trees.isNotEmpty() && known.getOrPut(dir) {
        var up = dir
        while (up.isNotEmpty() && up !in trees) up = up.substringBeforeLast('/', "")
        up.isNotEmpty()
    }

    operator fun contains(path: String): Boolean = path in single || path in trees || folder(path.substringBeforeLast('/', ""))
}

/** One scan: the size of every folder, the junk found, and the largest files. It never changes: a clean makes another. */
class Snapshot(
    val volumes: List<Volume>,
    val dirs: Map<String, Dir>,
    val found: List<Found>,
    val large: List<Item>,
    val files: Int,
    val bytes: Long,
    val tookMs: Long,
    val at: Long,
) {
    fun of(cat: Cat): Found? = found.firstOrNull { it.cat == cat }

    /**
     * What's left when [items] aren't there any more: out of the lists, and their sizes out of every folder above, without
     * scanning again. What of them was [moved] to the bin counts in the bin's folder ([binOf] a path) instead.
     */
    fun without(items: List<Item>, moved: Set<String> = emptySet(), binOf: (String) -> String? = { null }): Snapshot {
        if (items.isEmpty()) return this
        val gone = Gone(items)
        // What each folder loses (or the bin gains), added up before it's taken from all the folders above.
        class Change(var bytes: Long = 0, var files: Int = 0)
        val changes = HashMap<String, Change>()
        fun change(dir: String, bytes: Long, files: Int) = changes.getOrPut(dir) { Change() }.let { it.bytes += bytes; it.files += files }
        for (i in items.distinctBy { it.path }) {
            // What lies in another deleted folder was counted with it.
            if (gone.folder(parent(i.path))) continue
            val d = if (i.kind == Item.FILE) null else dirs[i.path]
            val size = d?.total ?: i.size
            val n = d?.totalFiles ?: if (i.kind == Item.FILE || i.size > 0) 1 else 0
            change(parent(i.path), -size, -n)
            if (i.path in moved) binOf(i.path)?.let { change(it, size, n) }
        }
        val dirs = HashMap(dirs)
        dirs.keys.removeIf { gone.folder(it) }
        for ((dir, c) in changes) {
            // A folder that came after the scan (a new holder in the bin) isn't known: the ones above it still are.
            var up = dir
            while (up.isNotEmpty()) {
                dirs[up]?.let { dirs[up] = it.plus(c.bytes, c.files) }
                up = parent(up)
            }
        }
        // A folder listed whole is smaller when something in it went on its own (from the largest files, say).
        fun now(i: Item): Item {
            val less = if (i.kind == Item.TREE) (this.dirs[i.path]?.total ?: 0) - (dirs[i.path]?.total ?: 0) else 0
            return if (less == 0L) i else Item(i.path, i.size - less, i.mtime, i.kind, i.note)
        }
        val found = found.mapNotNull { f -> f.items.filterNot { it.path in gone }.map(::now).takeIf { it.isNotEmpty() }?.let { l -> Found(f.cat, l.sortedByDescending { it.size }) } }
        return Snapshot(volumes, dirs, found, large.filterNot { it.path in gone }, (files + changes.values.sumOf { it.files }).coerceAtLeast(0),
            (bytes + changes.values.sumOf { it.bytes }).coerceAtLeast(0), tookMs, at)
    }

    /** The same with [items] as what the bin holds. */
    fun withBin(items: List<Item>): Snapshot {
        val bin = if (items.isEmpty()) emptyList() else listOf(Found(Cat.BIN, items.sortedByDescending { it.size }))
        return Snapshot(volumes, dirs, (found.filter { it.cat != Cat.BIN } + bin).sortedBy { it.cat.ordinal }, large, files, bytes, tookMs, at)
    }

    private fun parent(path: String): String = path.substringBeforeLast('/', "")
}
