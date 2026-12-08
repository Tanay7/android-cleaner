package io.github.tanay7.cleaner.core

/**
 * What apps leave in shared storage, from SD Maid SE's clutter database (assets/clutter.tsv): for 3,000+ apps, the
 * folders and files each one makes. A folder whose every owner is uninstalled is a leftover. Matching ignores letter
 * case, as shared storage does.
 *
 * Flags: k (keeper) the folder holds what you made with the app (recordings, projects, downloads); c (common) apps
 * share the name, so another, unknown app may use it; u (custodian) Android's own. Keeper and common folders are
 * offered only when you ask for them (Settings); Android's are never offered.
 */
class Clutter private constructor(private val byPath: HashMap<String, Marker>) {

    class Marker(val path: String, val owners: List<String>, val ownerPatterns: List<Regex>, val keeper: Boolean, val common: Boolean, val custodian: Boolean) {
        fun ownedBy(installed: Set<String>): Boolean =
            owners.any { it in installed } || (ownerPatterns.isNotEmpty() && installed.any { p -> ownerPatterns.any { it.matches(p) } })
    }

    /** The deepest marker (in folders), so a walk only looks up paths that deep. */
    val maxDepth: Int = byPath.keys.maxOfOrNull { k -> k.count { it == '/' } + 1 } ?: 0

    val size: Int get() = byPath.size

    /** The marker for a path below a volume, in lower case ("telegram/telegram video"). */
    fun lookup(relLower: String): Marker? = byPath[relLower]

    companion object {
        fun parse(lines: Sequence<String>): Clutter {
            val map = HashMap<String, Marker>()
            for (line in lines) {
                val cols = line.split('\t')
                if (cols.size < 3 || cols[0].isEmpty()) continue
                val path = cols[0]
                val flags = cols[1]
                val names = ArrayList<String>()
                val patterns = ArrayList<Regex>()
                for (o in cols[2].split(',')) {
                    if (o.isEmpty()) continue
                    if (o.startsWith("~")) runCatching { patterns += Regex(o.substring(1)) } else names += o
                }
                val key = path.lowercase()
                val old = map[key]
                // Several lines for one path (different flags): owners add up, and so do the flags (the safer reading).
                map[key] = if (old == null) {
                    Marker(path, names, patterns, 'k' in flags, 'c' in flags, 'u' in flags)
                } else {
                    Marker(old.path, (old.owners + names).distinct(), old.ownerPatterns + patterns,
                        old.keeper || 'k' in flags, old.common || 'c' in flags, old.custodian || 'u' in flags)
                }
            }
            return Clutter(map)
        }
    }
}

/**
 * Junk apps write to shared storage, from SD Maid SE's app cleaner databases (assets/appjunk.tsv): crash and debug
 * logs, ad and analytics caches, hidden caches and thumbnails, as path rules below a volume.
 */
class AppJunk private constructor(private val bySegment: HashMap<String, MutableList<Rule>>, private val loose: List<Rule>) {

    class Rule(val kind: String, val starts: List<String>, val contains: List<String>, val notContains: List<String>, val patterns: List<Regex>) {
        val label: String get() = when (kind) {
            "ads" -> "Ad or tracking data"
            "logs" -> "Crash or debug log"
            "thumbs" -> "Thumbnails"
            else -> "App cache"
        }

        fun matches(rel: String, relLower: String): Boolean {
            if (notContains.any { it in relLower }) return false
            if (starts.isNotEmpty() && starts.none { relLower.startsWith(it) }) return false
            if (contains.isNotEmpty() && contains.none { it in relLower }) return false
            return patterns.isEmpty() || patterns.any { it.matches(rel) }
        }
    }

    val size: Int get() = loose.size + bySegment.values.sumOf { it.size }

    fun match(rel: String, relLower: String): Rule? {
        val seg = relLower.substringBefore('/')
        bySegment[seg]?.let { rules -> for (r in rules) if (r.matches(rel, relLower)) return r }
        for (r in loose) if (r.matches(rel, relLower)) return r
        return null
    }

    companion object {
        fun parse(lines: Sequence<String>): AppJunk {
            val bySegment = HashMap<String, MutableList<Rule>>()
            val loose = ArrayList<Rule>()
            for (line in lines) {
                val c = line.split('\t')
                if (c.size < 5) continue
                fun list(s: String) = s.split('|').filter { it.isNotEmpty() }.map { it.lowercase() }
                val patterns = c[4].split('\u001f').filter { it.isNotEmpty() }.mapNotNull { runCatching { Regex(it, RegexOption.IGNORE_CASE) }.getOrNull() }
                val rule = Rule(c[0], list(c[1]), list(c[2]), list(c[3]), patterns)
                // Rules that start in a named top folder are only tried for paths in it.
                val segments = rule.starts.map { if ('/' in it) it.substringBefore('/') else "" }
                if (rule.starts.isNotEmpty() && segments.none { it.isEmpty() }) {
                    for (s in segments.distinct()) bySegment.getOrPut(s) { ArrayList() } += rule
                } else {
                    loose += rule
                }
            }
            return AppJunk(bySegment, loose)
        }
    }
}

/**
 * The kinds of junk, in the order they're listed. Safe ones are ticked for you; the others wait for you to look.
 * [yours]: they may hold what you made or saved, so with the bin on they go there first instead of for good.
 */
enum class Cat(val title: String, val about: String, val safe: Boolean, val yours: Boolean = false) {
    APP_JUNK("App junk", "Crash logs, ad and tracking files, and hidden caches that apps leave in your storage (SD Maid SE's database of 3,000+ apps). Apps make new ones when they need them.", true),
    THUMBS("Thumbnail caches", "Small copies of pictures and videos that galleries keep so they open quickly. They're made again when needed.", true),
    TEMP("Temporary files", "Unfinished downloads, lock files and other temporary files more than a day old.", true),
    LOGS("Logs", "Log files apps wrote to your storage. Logs in your own folders (Documents, Download, Pictures and the like) are left alone.", true),
    COMPUTER("Junk from computers", "Thumbs.db, desktop.ini, .DS_Store, __MACOSX and the like that Windows, macOS and Linux leave behind. Android doesn't use them.", true),
    APKS("Installers of installed apps", "App packages (APK) of apps installed with the same or a newer version. Download them again if you ever need them.", true),
    LEFTOVERS("Leftovers of removed apps", "Folders apps made and left behind when they were uninstalled. They may hold things you made with those apps, so look first.", false, yours = true),
    EMPTY("Empty folders", "Folders with no file anywhere inside. Some apps make theirs again when they start.", false),
    TRASH("Android trash", "Files you deleted in Photos, Files and similar apps. Android empties each one 30 days after you delete it.", false),
    LOST("Recovered fragments", "Pieces of files that Android rescued into LOST.DIR after a memory card was removed while in use.", false, yours = true),
    OTHER_APKS("Other app installers", "Packages of apps that aren't installed, newer versions and bundles. Keep the ones you still want to install.", false, yours = true),
    EMPTY_FILES("Empty files", "Files of zero bytes. A few apps use empty files as markers, so look at the list first.", false),
    OLD_DOWNLOADS("Old downloads", "Files in Download that haven't changed for a long time. Make sure you don't need them.", false, yours = true),
    CHAT_MEDIA("Chat media", "Photos, videos, voice notes, documents and statuses that WhatsApp, Telegram and other messengers saved. Deleting them removes the copies on this phone only, not from your chats.", false, yours = true),
    BIN("Bin", "Your own files you deleted here: duplicates, large files, downloads and the like. Each goes for good after the days set in Settings; put back the ones you want from their menu. Cleaning this deletes them for good.", false),
}

/**
 * Something to delete. FILE: one file, only if unchanged since the scan; TREE: a folder and all in it (or a lone file,
 * as it is now); EMPTY: empty folders only.
 */
class Item(val path: String, val size: Long, val mtime: Long, val kind: Int = FILE, val note: String = "") {
    val name: String get() = path.substringAfterLast('/')

    companion object {
        const val FILE = 0
        const val TREE = 1
        const val EMPTY = 2
    }
}

/** A kind of junk and what the scan found of it, largest first. */
class Found(val cat: Cat, val items: List<Item>) {
    val bytes: Long = items.sumOf { it.size }
    val count: Int get() = items.size
}
