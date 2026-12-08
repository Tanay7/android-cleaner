package io.github.tanay7.cleaner.core

import java.util.PriorityQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

/** A storage volume: the phone's own storage or a memory card / USB drive. */
class Volume(val name: String, val path: String, val removable: Boolean = false)

/** A folder in the index: its own files, its subfolders, and (after the scan) everything below it. */
class Dir(val path: String, val own: Long, val ownFiles: Int, val subdirs: List<String>, val others: Int, val listed: Boolean) {
    var total: Long = own
    var totalFiles: Int = ownFiles
}

/** What an installer (APK) is: its package, and whether that app is installed with this version or a newer one. */
class ApkInfo(val pkg: String, val label: String?, val installedSameOrNewer: Boolean, val installed: Boolean)

/** One scan: the size of every folder, the junk found, and the largest files. */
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
}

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

    private class Hit(val path: String, val isDir: Boolean, val size: Long, val alive: Boolean, val note: String)

    private val buckets = ConcurrentHashMap<Cat, ConcurrentLinkedQueue<Item>>()
    private val dirs = ConcurrentHashMap<String, Dir>()
    private val hits = ConcurrentLinkedQueue<Hit>()
    private val adDirs = ConcurrentLinkedQueue<String>()
    private val apks = ConcurrentLinkedQueue<Item>()
    private val large = PriorityQueue<Item>(compareBy { it.size })
    private val now = options.now

    fun run(): Snapshot {
        val started = System.currentTimeMillis()
        walker.walk(volumes.map { it.path }, sink)
        totals()
        val treeRoots = HashSet<String>()
        // A path inside (not at) a folder that's listed whole.
        fun insideTree(p: String): Boolean {
            val lower = p.lowercase()
            var i = lower.lastIndexOf('/')
            while (i > 0) {
                if (lower.substring(0, i) in treeRoots) return true
                i = lower.lastIndexOf('/', i - 1)
            }
            return false
        }
        for (item in leftovers()) treeRoots += item.path.lowercase()
        for (path in adDirs) {
            if (guard.isExcluded(path) || guard.holdsExcluded(path) || path.lowercase() in treeRoots || insideTree(path)) continue
            val d = dirs[path] ?: continue
            add(Cat.APP_JUNK, Item(path, d.total, 0, Item.TREE, "Ad network cache"))
            treeRoots += path.lowercase()
        }
        // One place per file: what's inside a leftover or an ad folder goes with it.
        for ((cat, q) in buckets) if (cat != Cat.LEFTOVERS) q.removeIf { it.kind == Item.FILE && insideTree(it.path) }
        apks.removeIf { insideTree(it.path) }
        emptyFolders(::insideTree)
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

    private val sink = object : Walker.Sink {
        override fun file(root: String, dir: String, rel: String, name: String, size: Long, mtime: Long) {
            // The bin counts in the sizes; what's in it is listed from its notes, below.
            if (Bin.isBinRel(rel)) return
            val path = "$dir/$name"
            if (size >= options.largeMin && options.largeCount > 0) synchronized(large) {
                val smallest = large.peek()
                if (large.size < options.largeCount) large.add(Item(path, size, mtime))
                else if (smallest != null && size > smallest.size) {
                    large.poll()
                    large.add(Item(path, size, mtime))
                }
            }
            if (guard.isExcluded(path)) return
            val relLower = rel.lowercase()
            if (clutter != null && installed.isNotEmpty() && depth(rel) <= clutter.maxDepth) {
                clutter.lookup(relLower)?.let { marker(path, relLower, false, size, it) }
            }
            classify(path, rel, relLower, name.lowercase(), size, mtime)
        }

        override fun folder(root: String, path: String, rel: String, bytes: Long, files: Int, subdirs: List<String>, others: Int, listed: Boolean) {
            dirs[path] = Dir(path, bytes, files, subdirs, others, listed)
            if (rel.isEmpty() || guard.isExcluded(path) || Bin.isBinRel(rel)) return
            val relLower = rel.lowercase()
            val name = rel.substringAfterLast('/')
            if ('/' !in rel && relLower in AD_DIRS) adDirs += path
            if (installed.isEmpty()) return
            if (clutter != null && depth(rel) <= clutter.maxDepth) clutter.lookup(relLower)?.let { marker(path, relLower, true, 0, it) }
            // A folder named after an app, in Android/media (where every folder is one) or at the top (only a name that
            // can't be anything else, such as com.example.app): the app's, if it's installed.
            val mediaPkg = relLower.startsWith("android/media/") && depth(rel) == 3
            val topPkg = '/' !in rel && PACKAGE.matches(name) && name.substringBefore('.').lowercase() in PACKAGE_STARTS
            if ((mediaPkg && PACKAGE.matches(name)) || topPkg) {
                val alive = name in installed
                if (alive || mediaPkg || clutter?.lookup(relLower) == null) {
                    hits += Hit(path, true, 0, alive, "$name isn't installed")
                }
            }
        }
    }

    private fun depth(rel: String): Int = rel.count { it == '/' } + 1

    private fun parent(path: String): String = path.substringBeforeLast('/', "")

    private fun marker(path: String, relLower: String, isDir: Boolean, size: Long, m: Clutter.Marker) {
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
        hits += Hit(path, isDir, size, alive, note)
    }

    private fun classify(path: String, rel: String, relLower: String, nameLower: String, size: Long, mtime: Long) {
        val age = if (mtime > 0) now - mtime else 0L
        val ext = nameLower.substringAfterLast('.', "")
        fun item(note: String = "") = Item(path, size, mtime, Item.FILE, note)
        val temp = isTemp(nameLower, ext, relLower)
        // A temporary file changed in the last day may still be being written (a download in progress): nothing takes it,
        // whatever an app junk rule says (SD Maid SE's database lists every Download/*.crdownload, of any age).
        if (temp && age <= DAY) return
        // Android/media holds apps' media (WhatsApp's, Telegram's): only thumbnails are taken from there (as SD Maid SE).
        val appMedia = relLower.startsWith("android/")
        // An old partial download is a temporary file, not an app's cache.
        if (!temp || appMedia) appJunk?.match(rel, relLower)?.let { add(Cat.APP_JUNK, item(it.label)); return }
        if (relLower in ANALYTICS_FILES) { add(Cat.APP_JUNK, item("Tracking ID file")); return }
        val chat = if (nameLower != ".nomedia") chat(relLower) else null
        when {
            "/.thumbnails/" in "/$relLower" || nameLower.startsWith(".thumbdata") -> add(Cat.THUMBS, item())
            chat != null -> add(Cat.CHAT_MEDIA, item(chat))
            appMedia -> {}
            nameLower.startsWith(".trashed-") -> {
                val until = nameLower.removePrefix(".trashed-").substringBefore('-').toLongOrNull()?.times(1000)
                val note = if (until != null && until > now) "Android deletes it on " + java.text.DateFormat.getDateInstance().format(java.util.Date(until)) else ""
                add(Cat.TRASH, item(note))
            }
            relLower.startsWith("lost.dir/") -> add(Cat.LOST, item())
            nameLower in OS_JUNK_NAMES || (nameLower.startsWith("._") && size <= 4096) ||
                OS_JUNK_DIRS.any { "/$it/" in "/$relLower" } || TRASH_DIR.containsMatchIn("/$relLower") -> add(Cat.COMPUTER, item())
            temp -> add(Cat.TEMP, item())
            LOG_NAME.matches(nameLower) && USER_FOLDERS.none { relLower.startsWith(it) } && LOG_KEEP.none { it in "/$relLower" } -> add(Cat.LOGS, item())
            // Installers kept in a backup or recovery folder were put there on purpose (SD Maid SE).
            ext in APK_EXT -> if (APK_KEEP.none { "/$it/" in "/$relLower" }) apks += item()
            size == 0L && !nameLower.startsWith(".") && age > DAY -> add(Cat.EMPTY_FILES, item())
            (relLower.startsWith("download/") || relLower.startsWith("downloads/")) && age > options.oldDownloadDays * DAY ->
                add(Cat.OLD_DOWNLOADS, item("Last changed " + Fmt.age(mtime, now)))
        }
    }

    /** "WhatsApp · Videos" for a file a messenger saved (File Explorer's rules), or null. */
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

    private fun isTemp(nameLower: String, ext: String, relLower: String): Boolean {
        val temp = ext in TEMP_EXT || nameLower == ".mmsyscache" || nameLower.startsWith("~$") || nameLower.startsWith(".pending-") ||
            nameLower.startsWith("sdm_write_test-")
        // SD Maid SE: never temporary files of a backup or a recovery in progress.
        return temp && "/backup/pending/" !in "/$relLower" && "/cache/recovery/" !in "/$relLower"
    }

    /** Every folder's size and number of files, with everything below it. */
    private fun totals() {
        // Deepest first, so each folder's subfolders are done before it.
        val order = dirs.values.sortedByDescending { d -> d.path.count { it == '/' } }
        for (d in order) {
            var total = d.own
            var files = d.ownFiles
            for (s in d.subdirs) {
                val sub = dirs["${d.path}/$s"] ?: continue
                total += sub.total
                files += sub.totalFiles
            }
            d.total = total
            d.totalFiles = files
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
            else Item(h.path, h.size, 0, Item.TREE, h.note)
        }
        for (i in items) add(Cat.LEFTOVERS, i)
        return items
    }

    /** Folders with no file anywhere below: the outermost of each, never Android's tree or a standard folder. */
    private fun emptyFolders(insideTree: (String) -> Boolean) {
        val memo = HashMap<String, Boolean>()
        fun filled(path: String): Boolean {
            memo[path]?.let { return it }
            val d = dirs[path]
            // A folder the walk didn't record (unreadable, or not entered) counts as holding something, and so does
            // Syncthing's marker: an empty .stfolder is what keeps a synced folder syncing (SD Maid SE leaves it too).
            val r = d == null || !d.listed || d.ownFiles > 0 || d.others > 0 ||
                d.subdirs.any { it.equals(".stfolder", ignoreCase = true) || filled("$path/$it") }
            memo[path] = r
            return r
        }
        for (v in volumes) {
            val stack = ArrayDeque<String>()
            stack.addLast(v.path)
            while (stack.isNotEmpty()) {
                val path = stack.removeLast()
                val d = dirs[path] ?: continue
                for (s in d.subdirs) {
                    if (s.equals(".stfolder", ignoreCase = true)) continue
                    val child = "$path/$s"
                    val rel = guard.relOf(child) ?: continue
                    if (rel.lowercase().let { it == "android" || it.startsWith("android/") } || Bin.isBinRel(rel)) continue
                    if (guard.isExcluded(child) || insideTree(child)) continue
                    if (!filled(child)) {
                        if (!Guard.isProtectedRel(rel) && !guard.holdsExcluded(child)) add(Cat.EMPTY, Item(child, 0, 0, Item.EMPTY))
                    } else {
                        stack.addLast(child)
                    }
                }
            }
        }
    }

    private fun judgeApks() {
        for (apk in apks) {
            // Bundles (.apks, .xapk, .apkm) hold several packages: Android can't read them as one.
            if (!apk.path.endsWith(".apk", ignoreCase = true)) {
                add(Cat.OTHER_APKS, Item(apk.path, apk.size, apk.mtime, Item.FILE, "App bundle"))
                continue
            }
            val info = runCatching { apkInfo(apk.path) }.getOrNull()
            when {
                info == null -> add(Cat.OTHER_APKS, Item(apk.path, apk.size, apk.mtime, Item.FILE, "Damaged or not an Android package"))
                info.installedSameOrNewer -> add(Cat.APKS, Item(apk.path, apk.size, apk.mtime, Item.FILE, (info.label ?: info.pkg) + " is installed"))
                info.installed -> add(Cat.OTHER_APKS, Item(apk.path, apk.size, apk.mtime, Item.FILE, "Newer than the installed " + (info.label ?: info.pkg)))
                else -> add(Cat.OTHER_APKS, Item(apk.path, apk.size, apk.mtime, Item.FILE, (info.label ?: info.pkg) + " isn't installed"))
            }
        }
    }

    companion object {
        const val DAY = 86_400_000L

        private val TEMP_EXT = setOf("tmp", "temp", "crdownload", "part", "partial", "download", "opdownload", "!ut", "bc!", "dlpart", "aria2", "~tmp")
        private val LOG_NAME = Regex("""(?i).+\.(log|log\.\d+|dmp|mdmp|stacktrace|tombstone)$""")
        private val APK_EXT = setOf("apk", "apks", "xapk", "apkm")
        private val APK_KEEP = listOf("backup", "backups", "recover", "recovery", "twrp")
        private val OS_JUNK_NAMES = setOf("thumbs.db", "ehthumbs.db", "ehthumbs_vista.db", "desktop.ini", ".ds_store", ".localized")
        private val OS_JUNK_DIRS = setOf("__macosx", ".spotlight-v100", ".spotlight", ".trashes", ".fseventsd", ".temporaryitems", ".documentrevisions-v100")
        /** Linux desktops' trash folders (SD Maid SE). */
        private val TRASH_DIR = Regex("""/\.trash(-\d+)?/""")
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
        val USER_FOLDERS = listOf("documents/", "download/", "downloads/", "dcim/", "pictures/", "movies/", "music/", "recordings/", "audiobooks/", "podcasts/")

        /** Logs that are part of an app's working data (SD Maid SE's exclusions): databases and browser engines. */
        private val LOG_KEEP = listOf(".indexeddb.leveldb", "/app_chrome/", "/app_webview/", "/leveldb/", "/shared_proto_db/", "/t/paths/")

        /** Ad networks' cache folders at the top of a volume (SD Maid SE). */
        val AD_DIRS = setOf(
            "ppy_cross", ".mologiq", ".adcenix", "applifiervideocache", "applifierimagecache", "burstlyvideocache",
            "burstlyimagecache", "unityadsimagecache", "unityadsvideocache", ".chartboost", "__chartboost", ".goadsdk",
            ".goproduct", ".mobvista", "adhub", ".bugsense",
        )

        /** Device-tracking files analytics kits leave (SD Maid SE). */
        val ANALYTICS_FILES = setOf(
            ".tlocalcookieid", ".installation", ".wps_preloaded_2.txt", ".utsystemconfig/global/alvin2.xml",
            ".datastorage/contextdata.xml", "com.snssdk.api.embed/cache/clientudid.dat", "tencent/ams/cache/meta.dat",
            "com.tencent.ams/cache/meta.dat", "backups/.systemconfig/.cuid", "backups/.systemconfig/.cuid2", "backups/.adiu",
            "mob/comm/dbs/.duid", ".mn_1006862472", ".imei.txt", ".dc4278477faeb9.txt", "android/obj/.um/sysid.dat",
            ".um/sysid.dat", ".oukdtft", "libs/com.igexin.sdk.deviceid.db", "data/.push_deviceid", "msc/.2f6e2c5b63f0f83b",
            ".lm_device/.lm_device_id", "lmdevice/lm_device_id",
        )
    }
}
