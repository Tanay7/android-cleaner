package io.github.tanay7.cleaner.core

import java.util.PriorityQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

/** What an installer (APK) is: its package, and whether that app is installed with this version or a newer one. */
class ApkInfo(val pkg: String, val label: String?, val installedSameOrNewer: Boolean, val installed: Boolean)

/**
 * Finds junk the way SD Maid SE and File Explorer's Disk Cleanup do, in one walk of every volume: SD Maid SE's
 * system cleaner filters, its app junk database and its leftovers (clutter) database, with File Explorer's rules for
 * temporary files, logs, installers and empty folders. Everything is read only; nothing is deleted here.
 */
class Scanner(
    private val volumes: List<Volume>,
    private val guard: Guard,
    private val clutter: Clutter?,
    private val appJunk: AppJunk?,
    /** Installed packages. Empty if they couldn't be read: then nothing is called a leftover. */
    private val installed: Set<String>,
    private val apkInfo: (String) -> ApkInfo?,
    private val options: Options = Options(),
    private val walker: Walker = Walker(),
    /** What's in the bin, listed as a kind of its own (look first): cleaning it deletes for good. */
    private val bin: Bin? = null,
) {
    class Options(
        /** Also offer leftovers that may hold your files or that other apps may share (SD Maid SE's keeper and common). */
        val riskyLeftovers: Boolean = false,
        val oldDownloadDays: Int = 90,
        val largeMin: Long = 10_000_000L,
        val largeCount: Int = 300,
        val now: Long = System.currentTimeMillis(),
    )

    private class Hit(val path: String, val isDir: Boolean, val size: Long, val mtime: Long, val alive: Boolean, val note: String)

    private val buckets = ConcurrentHashMap<Cat, ConcurrentLinkedQueue<Item>>()
    private val dirs = ConcurrentHashMap<String, Dir>()
    private val hits = ConcurrentLinkedQueue<Hit>()
    private val adDirs = ConcurrentLinkedQueue<String>()
    private val apks = ConcurrentLinkedQueue<Item>()
    private val large = PriorityQueue<Item>(compareBy { it.size })
    private val now = options.now

    /** Shared storage ignores letter case, so a folder named after an app is looked up in lower case. */
    private val installedLower = installed.mapTo(HashSet()) { it.lowercase() }

    fun run(): Snapshot {
        val started = System.currentTimeMillis()
        walker.walk(volumes.map { it.path }, sink)
        totals()
        // What's listed whole (leftovers and ad folders), in lower case: what's in or at one isn't listed again.
        val trees = HashSet<String>()
        for (item in leftovers()) trees += item.path.lowercase()
        for (path in adDirs) {
            if (path.lowercase() in trees || guard.isExcluded(path) || guard.holdsExcluded(path)) continue
            val d = dirs[path] ?: continue
            add(Cat.APP_JUNK, Item(path, d.total, 0, Item.TREE, "Ad network cache"))
            trees += path.lowercase()
        }
        if (trees.isNotEmpty()) {
            // Thousands of files share a few folders: whether a folder is in a tree is worked out once.
            val known = HashMap<String, Boolean>()
            fun folderIn(dir: String): Boolean = known.getOrPut(dir) {
                var up = dir.lowercase()
                while (up.isNotEmpty() && up !in trees) up = parent(up)
                up.isNotEmpty()
            }
            fun listed(i: Item) = i.kind == Item.FILE && (folderIn(parent(i.path)) || i.path.lowercase() in trees)
            for ((cat, q) in buckets) if (cat != Cat.LEFTOVERS) q.removeIf(::listed)
            apks.removeIf(::listed)
        }
        emptyFolders(trees)
        judgeApks()
        bin?.let { for (item in it.items(volumes, now)) add(Cat.BIN, item) }
        val found = Cat.entries.mapNotNull { cat ->
            val items = buckets[cat]?.sortedByDescending { it.size } ?: return@mapNotNull null
            if (items.isEmpty()) null else Found(cat, items)
        }
        val big = synchronized(large) { large.sortedByDescending { it.size } }
        val p = walker.progress
        return Snapshot(volumes, HashMap(dirs), found, big, p.files.get(), p.bytes.get(), System.currentTimeMillis() - started, now)
    }

    private fun add(cat: Cat, item: Item) {
        buckets.getOrPut(cat) { ConcurrentLinkedQueue() }.add(item)
    }

    /** One of the largest files, if it's large enough. */
    private fun offerLarge(path: String, size: Long, mtime: Long) = synchronized(large) {
        if (large.size >= options.largeCount) {
            if (size <= (large.peek()?.size ?: return)) return
            large.poll()
        }
        large.add(Item(path, size, mtime))
        Unit
    }

    private val sink = object : Walker.Sink {
        // The bin counts in the sizes; what's in it is listed from its notes.
        override fun files(root: String, path: String, rel: String): Walker.Files? =
            if (Bin.isBinRel(rel) || guard.isExcluded(path)) null else Judge(path, rel)

        override fun folder(root: String, path: String, rel: String, bytes: Long, files: Int, subdirs: List<String>, others: Int, listed: Boolean) {
            dirs[path] = Dir(path, bytes, files, subdirs, others, listed)
            if (rel.isEmpty() || guard.isExcluded(path) || Bin.isBinRel(rel)) return
            val relLower = rel.lowercase()
            val top = '/' !in rel
            if (top && relLower in AD_DIRS) adDirs += path
            if (installed.isEmpty()) return
            val marker = clutter?.lookup(relLower)
            if (marker != null) marker(path, relLower, true, 0, 0, marker)
            // A folder named after an app, in Android/media (where every folder is one) or at the top (only a name that
            // can't be anything else, such as com.example.app): the app's, if it's installed (whatever the letter case).
            val name = rel.substringAfterLast('/')
            val mediaPkg = !top && rel.length - name.length == MEDIA.length && relLower.startsWith(MEDIA)
            if (!mediaPkg && !(top && relLower.substringBefore('.') in PACKAGE_STARTS) || !PACKAGE.matches(name)) return
            val alive = name.lowercase() in installedLower
            if (alive || mediaPkg || marker == null) hits += Hit(path, true, 0, 0, alive, "$name isn't installed")
        }
    }

    private fun parent(path: String): String = path.substringBeforeLast('/', "")

    private fun marker(path: String, relLower: String, isDir: Boolean, size: Long, mtime: Long, m: Clutter.Marker) {
        val owned = m.custodian || m.ownedBy(installed)
        // Your media folders (DCIM, Pictures, Documents…) hold what you made: what an app put there counts as yours.
        val inYourFolder = USER_FOLDERS.any { relLower.startsWith(it) }
        val risky = m.keeper || m.common || inYourFolder
        val alive = owned || (risky && !options.riskyLeftovers)
        val owner = m.owners.firstOrNull() ?: m.ownerPatterns.firstOrNull()?.pattern?.trim('^', '$') ?: "an app"
        val note = buildString {
            append("Left by ").append(owner)
            if (m.owners.size > 1) append(" and others")
            if (risky) append(" · may hold your files")
        }
        hits += Hit(path, isDir, size, mtime, alive, note)
    }

    /**
     * Says what the files right in one folder are ([rel]: below its volume, "" for the volume itself). What depends on
     * the folder alone is worked out here, once: in most folders a file then needs a look at its name and size only.
     */
    private inner class Judge(dir: String, rel: String) : Walker.Files {
        private val under = if (rel.isEmpty()) "" else "$rel/"
        private val underLower = under.lowercase()
        private val inside = "/$underLower"
        private val hasProtected = guard.holdsExcluded(dir)
        private val hasMarkers = installed.isNotEmpty() && clutter?.holdsMarkers(rel.lowercase()) == true
        private val rules = appJunk?.rulesIn(underLower).orEmpty()
        private val trackers = TRACKERS[underLower].orEmpty()
        private val thumbs = "/.thumbnails/" in inside
        private val chat = chat(underLower)
        // Android/media holds apps' media (WhatsApp's, Telegram's): only thumbnails are taken from there (as SD Maid SE).
        private val appMedia = underLower.startsWith("android/")
        private val lost = underLower.startsWith("lost.dir/")
        private val computerTrash = COMPUTER_TRASH.matches(underLower.substringBefore('/'))
        private val computerDir = "/__macosx/" in inside || underLower.substringBefore('/') in MAC_DIRS
        // SD Maid SE: never temporary files of a backup or a recovery in progress.
        private val noTemp = "/backup/pending/" in inside || "/cache/recovery/" in inside
        private val noLogs = USER_FOLDERS.any { underLower.startsWith(it) } || LOG_KEEP.any { it in inside }
        private val noApks = APK_KEEP.any { it in inside }
        private val downloads = underLower.startsWith("download/") || underLower.startsWith("downloads/")

        override fun file(path: String, name: String, size: Long, mtime: Long) {
            if (hasProtected && guard.isExcluded(path)) return
            if (size >= options.largeMin && options.largeCount > 0) offerLarge(path, size, mtime)
            val lower = name.lowercase()
            if (hasMarkers) (underLower + lower).let { r -> clutter?.lookup(r)?.let { marker(path, r, false, size, mtime, it) } }
            val age = if (mtime > 0) now - mtime else 0L
            val ext = lower.substringAfterLast('.', "")
            fun item(note: String = "") = Item(path, size, mtime, Item.FILE, note)
            val temp = !noTemp && (ext in TEMP_EXT || lower == ".mmsyscache" || lower.startsWith("~$") || lower.startsWith(".pending-") ||
                lower.startsWith("sdm_write_test-"))
            // A temporary file changed in the last day may still be being written (a download in progress): nothing takes
            // it, whatever an app junk rule says (SD Maid SE's database lists every Download/*.crdownload, of any age).
            if (temp && age <= DAY) return
            // An old partial download is a temporary file, not an app's cache.
            if (rules.isNotEmpty() && (!temp || appMedia)) {
                val rule = rules.firstOrNull { it.matches(under + name, underLower + lower) }
                if (rule != null) { add(if (rule.isBin) Cat.TRASH else Cat.APP_JUNK, item(rule.label)); return }
            }
            if (lower in trackers) { add(Cat.APP_JUNK, item("Tracking ID file")); return }
            when {
                thumbs || lower.startsWith(".thumbdata") -> add(Cat.THUMBS, item())
                chat != null && lower != ".nomedia" -> add(Cat.CHAT_MEDIA, item(chat))
                appMedia -> {}
                lower.startsWith(".trashed-") -> {
                    val until = lower.removePrefix(".trashed-").substringBefore('-').toLongOrNull()?.times(1000)
                    val note = if (until != null && until > now) "Android deletes it on " + java.text.DateFormat.getDateInstance().format(java.util.Date(until)) else ""
                    add(Cat.TRASH, item(note))
                }
                lost -> add(Cat.LOST, item())
                computerTrash -> add(Cat.TRASH, item("A computer's trash"))
                computerDir || lower in OS_JUNK_NAMES || (lower.startsWith("._") && size <= 4096) -> add(Cat.COMPUTER, item())
                temp -> add(Cat.TEMP, item())
                !noLogs && isLog(lower, ext) -> add(Cat.LOGS, item())
                // Installers kept in a backup or recovery folder were put there on purpose (SD Maid SE).
                ext in APK_EXT -> if (!noApks) apks += item()
                size == 0L && !lower.startsWith(".") && age > DAY -> add(Cat.EMPTY_FILES, item())
                downloads && age > options.oldDownloadDays * DAY -> add(Cat.OLD_DOWNLOADS, item("Last changed " + Fmt.age(mtime, now)))
            }
        }
    }

    /** "x.log", "x.dmp" and the like, and older logs kept under a number ("x.log.3"). */
    private fun isLog(lower: String, ext: String): Boolean {
        val stem = lower.length - ext.length - 1 // where the last dot is
        val log = if (ext in LOG_EXT) stem > 0
        else stem > 4 && ext.isNotEmpty() && ext.all { it in '0'..'9' } && lower.startsWith(".log", stem - 4)
        return log && ".indexeddb.leveldb" !in lower
    }

    /** "WhatsApp · Videos" for what a messenger saved in a folder (File Explorer's rules), or null. */
    private fun chat(relLower: String): String? {
        val (dir, app) = MESSENGERS.firstOrNull { relLower.startsWith(it.first) } ?: return null
        val folder = relLower.substring(dir.length).substringBefore('/', "")
        val kind = when {
            folder.isEmpty() -> "Other"
            folder == ".statuses" -> "Statuses"
            "voice" in folder -> "Voice notes"
            "image" in folder || "photo" in folder -> "Images"
            "video" in folder -> "Videos"
            "gif" in folder -> "GIFs"
            "sticker" in folder -> "Stickers"
            "document" in folder || "file" in folder -> "Documents"
            "audio" in folder || "music" in folder -> "Audio"
            else -> "Other"
        }
        return "$app · $kind"
    }

    /** Every folder's size and number of files with everything below it, and whether anything below holds it. */
    private fun totals() {
        // Deepest first, so each folder's subfolders are done before it.
        val order = dirs.values.map { d -> d.path.count { it == '/' } to d }.sortedByDescending { it.first }
        for ((_, d) in order) {
            var total = d.own
            var files = d.ownFiles
            var filled = !d.listed || d.ownFiles > 0 || d.others > 0
            for (s in d.subdirs) {
                val sub = dirs["${d.path}/$s"]
                total += sub?.total ?: 0
                files += sub?.totalFiles ?: 0
                // A folder the walk didn't record (not entered) counts as holding something, and so does Syncthing's
                // marker: an empty .stfolder is what keeps a synced folder syncing (SD Maid SE leaves it too).
                if (sub == null || sub.filled || s.equals(SYNC_MARKER, ignoreCase = true)) filled = true
            }
            d.total = total
            d.totalFiles = files
            d.filled = filled
        }
    }

    /** SD Maid SE's leftover rules: no owner installed, nothing alive inside, only the outermost one listed. */
    private fun leftovers(): List<Item> {
        if (installed.isEmpty()) return emptyList()
        val all = hits.toList()
        // The folders installed apps have, and every folder above one (each is added with all above it, so a folder
        // already there ends the climb).
        val alive = HashSet<String>()
        val aboveAlive = HashSet<String>()
        for (h in all) if (h.alive) {
            val p = h.path.lowercase()
            alive += p
            var up = parent(p)
            while (up.isNotEmpty() && aboveAlive.add(up)) up = parent(up)
        }
        val dead = all.filter { !it.alive }.distinctBy { it.path.lowercase() }.filter { h ->
            val p = h.path.lowercase()
            // Not a folder an installed app has (one marker can say an app is gone while another says the folder is an
            // installed app's own), nor one holding such a folder: that would go too.
            p !in alive && p !in aboveAlive && !guard.holdsExcluded(h.path) &&
                guard.relOf(h.path)?.let { !Guard.isProtectedRel(it) } == true
        }
        val deadPaths = dead.mapTo(HashSet()) { it.path.lowercase() }
        val outer = dead.filter { h ->
            var up = parent(h.path.lowercase())
            while (up.isNotEmpty() && up !in deadPaths) up = parent(up)
            up.isEmpty()
        }
        val items = outer.map { h ->
            if (h.isDir) Item(h.path, dirs[h.path]?.total ?: 0, 0, Item.TREE, h.note)
            else Item(h.path, h.size, h.mtime, Item.FILE, h.note)
        }
        for (i in items) add(Cat.LEFTOVERS, i)
        return items
    }

    /** Folders with no file anywhere below: the outermost of each, never Android's tree, a standard folder or one of [trees]. */
    private fun emptyFolders(trees: Set<String>) {
        for (v in volumes) {
            val stack = ArrayDeque<String>()
            stack.addLast(v.path)
            while (stack.isNotEmpty()) {
                val path = stack.removeLast()
                val d = dirs[path] ?: continue
                for (s in d.subdirs) {
                    val child = "$path/$s"
                    val sub = dirs[child] ?: continue
                    if (s.equals(SYNC_MARKER, ignoreCase = true)) continue
                    val rel = child.substring(v.path.length + 1)
                    if (rel.equals("Android", ignoreCase = true) || Bin.isBinRel(rel)) continue
                    if (child.lowercase() in trees || guard.isExcluded(child)) continue
                    if (sub.filled) stack.addLast(child)
                    else if (!Guard.isProtectedRel(rel) && !guard.holdsExcluded(child)) add(Cat.EMPTY, Item(child, 0, 0, Item.EMPTY))
                }
            }
        }
    }

    /** Says what each installer is. Android opens and reads the whole package for that, so several are read at once. */
    private fun judgeApks() = walker.each(apks) { apk ->
        fun add(cat: Cat, note: String) = add(cat, Item(apk.path, apk.size, apk.mtime, Item.FILE, note))
        // Bundles (.apks, .xapk, .apkm) hold several packages: Android can't read them as one.
        if (!apk.path.endsWith(".apk", ignoreCase = true)) add(Cat.OTHER_APKS, "App bundle")
        else {
            val info = runCatching { apkInfo(apk.path) }.getOrNull()
            val name = info?.label ?: info?.pkg
            when {
                info == null -> add(Cat.OTHER_APKS, "Damaged or not an Android package")
                info.installedSameOrNewer -> add(Cat.APKS, "$name is installed")
                info.installed -> add(Cat.OTHER_APKS, "Newer than the installed $name")
                else -> add(Cat.OTHER_APKS, "$name isn't installed")
            }
        }
    }

    companion object {
        const val DAY = 86_400_000L

        private const val MEDIA = "android/media/"
        private const val SYNC_MARKER = ".stfolder"
        private val TEMP_EXT = setOf("tmp", "temp", "crdownload", "part", "partial", "download", "opdownload", "!ut", "bc!", "dlpart", "aria2", "~tmp")
        private val LOG_EXT = setOf("log", "dmp", "mdmp", "stacktrace", "tombstone")
        private val APK_EXT = setOf("apk", "apks", "xapk", "apkm")
        private val APK_KEEP = listOf("/backup/", "/backups/", "/recover/", "/recovery/", "/twrp/")
        private val OS_JUNK_NAMES = setOf("thumbs.db", "ehthumbs.db", "ehthumbs_vista.db", "desktop.ini", ".ds_store", ".localized")
        /** What macOS keeps at the top of a volume it has used. */
        private val MAC_DIRS = setOf(".spotlight-v100", ".spotlight", ".fseventsd", ".temporaryitems", ".documentrevisions-v100")
        /** Where Linux and macOS keep what you deleted from a volume: at its top (deeper, such a folder is an app's own). */
        private val COMPUTER_TRASH = Regex("""\.trash(-\d+)?|\.trashes""")
        /** Where messengers keep the media they saved (in Android/media since Android 11, at the top before). */
        private val MESSENGERS = listOf(
            "android/media/com.whatsapp/whatsapp/media/" to "WhatsApp",
            "android/media/com.whatsapp.w4b/whatsapp business/media/" to "WhatsApp Business",
            "whatsapp/media/" to "WhatsApp",
            "whatsapp business/media/" to "WhatsApp Business",
            "android/media/org.telegram.messenger/telegram/" to "Telegram",
            "android/media/org.telegram.messenger.web/telegram/" to "Telegram",
            "android/media/org.thunderdog.challegram/" to "Telegram X",
            "telegram/" to "Telegram",
            "android/media/com.viber.voip/" to "Viber",
            "viber/media/" to "Viber",
        )
        private val PACKAGE = Regex("""^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z0-9_]+)+$""")
        /** How app names start, for top-level folders (a folder "Holiday.2024" is yours, not an app's). */
        private val PACKAGE_STARTS = setOf("com", "org", "net", "io", "app", "de", "eu", "me", "co", "cn", "ru", "jp", "tv", "uk", "fr", "in", "info", "dev", "air")

        /** Your own folders: logs and app folders kept there may be yours. */
        private val USER_FOLDERS = listOf("documents/", "download/", "downloads/", "dcim/", "pictures/", "movies/", "music/", "recordings/", "audiobooks/", "podcasts/")

        /** Logs that are part of an app's working data (SD Maid SE's exclusions): databases and browser engines. */
        private val LOG_KEEP = listOf(".indexeddb.leveldb", "/app_chrome/", "/app_webview/", "/leveldb/", "/shared_proto_db/", "/t/paths/")

        /** Ad networks' cache folders at the top of a volume (SD Maid SE). */
        private val AD_DIRS = setOf(
            "ppy_cross", ".mologiq", ".adcenix", "applifiervideocache", "applifierimagecache", "burstlyvideocache",
            "burstlyimagecache", "unityadsimagecache", "unityadsvideocache", ".chartboost", "__chartboost", ".goadsdk",
            ".goproduct", ".mobvista", "adhub", ".bugsense",
        )

        /** Device-tracking files analytics kits leave (SD Maid SE). */
        private val ANALYTICS_FILES = setOf(
            ".tlocalcookieid", ".installation", ".wps_preloaded_2.txt", ".utsystemconfig/global/alvin2.xml",
            ".datastorage/contextdata.xml", "com.snssdk.api.embed/cache/clientudid.dat", "tencent/ams/cache/meta.dat",
            "com.tencent.ams/cache/meta.dat", "backups/.systemconfig/.cuid", "backups/.systemconfig/.cuid2", "backups/.adiu",
            "mob/comm/dbs/.duid", ".mn_1006862472", ".imei.txt", ".dc4278477faeb9.txt", "android/obj/.um/sysid.dat",
            ".um/sysid.dat", ".oukdtft", "libs/com.igexin.sdk.deviceid.db", "data/.push_deviceid", "msc/.2f6e2c5b63f0f83b",
            ".lm_device/.lm_device_id", "lmdevice/lm_device_id",
        )

        /** Those files by the folder they lie in ("" or "msc/"). */
        private val TRACKERS: Map<String, Set<String>> = ANALYTICS_FILES
            .groupBy({ it.substring(0, it.lastIndexOf('/') + 1) }, { it.substringAfterLast('/') }).mapValues { it.value.toSet() }
    }
}
