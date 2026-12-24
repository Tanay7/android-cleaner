package io.github.tanay7.cleaner.core

import java.io.File

/**
 * What may be deleted, checked before every deletion: only paths strictly inside a storage volume, never a volume
 * itself, never Android's own folders (Android, Android/data, Android/obb, Android/media themselves), never the
 * standard top-level folders themselves (DCIM, Download, Pictures and the like: what's inside them may go), never a
 * protected folder or anything in it, and never a path that reaches its place through a link.
 *
 * Shared storage ignores letter case, so every comparison here does too.
 */
class Guard(roots: Collection<String>, exclusions: Collection<String> = emptyList()) {

    /** Volume roots, canonical, longest first (so a nested volume wins). */
    val roots: List<String> = roots.mapNotNull { r -> clean(r)?.let { runCatching { File(it).canonicalPath }.getOrNull() ?: it } }
        .distinct().sortedByDescending { it.length }

    /** Protected folders and files (cleaned paths). */
    val exclusions: List<String> = exclusions.mapNotNull { clean(it) }.distinct()

    fun rootOf(path: String): String? = roots.firstOrNull { path.length > it.length && path.isAtOrIn(it) }

    /** The path below its volume ("DCIM/Camera/x.jpg"), or null outside every volume or for a volume itself. */
    fun relOf(path: String): String? = rootOf(path)?.let { path.substring(it.length + 1) }

    /** Whether [path] is protected or lies in a protected folder. */
    fun isExcluded(path: String): Boolean = exclusions.any { path.isAtOrIn(it) }

    /** Whether [path] is protected or holds a protected folder (deleting it would delete one). */
    fun holdsExcluded(path: String): Boolean = exclusions.any { it.isAtOrIn(path) }

    /** Whether this path is [folder] or lies in it (asked for every file, so nothing is made here). */
    private fun String.isAtOrIn(folder: String): Boolean =
        startsWith(folder, ignoreCase = true) && (length == folder.length || this[folder.length] == '/')

    /** Null when [path] may be deleted, otherwise why not. Touches the disk once (to see links in the path). */
    fun check(path: String): String? {
        val p = clean(path) ?: return "not a plain absolute path"
        val rel = relOf(p) ?: return "outside the phone's shared storage"
        if (rel.isEmpty()) return "a volume"
        if (isProtectedRel(rel)) return "one of Android's own folders"
        // Protected, inside a protected folder, or holding one.
        if (isExcluded(p) || holdsExcluded(p)) return "protected"
        // A link anywhere on the way (a folder swapped for a link since the scan) would lead somewhere else.
        val canonical = runCatching { File(p).canonicalPath }.getOrNull() ?: return "unreadable path"
        if (canonical != p) return "reached through a link"
        return null
    }

    companion object {
        /**
         * Top-level folders Android and apps expect (with SD Maid SE's protected ones: Camera, Photos, Video): kept
         * themselves (and when empty), their contents may go.
         */
        val STANDARD_DIRS = setOf(
            "alarms", "android", "audiobooks", "camera", "dcim", "documents", "download", "downloads", "movies", "music",
            "notifications", "photos", "pictures", "podcasts", "recordings", "ringtones", "video",
        )

        /**
         * What's never deleted itself: the standard top-level folders (Android among them), Android/media, Android/data
         * and Android/obb with all in the last two (apps' private files), and the bin's own folders.
         */
        fun isProtectedRel(rel: String): Boolean {
            val r = rel.lowercase()
            if ('/' !in r && r in STANDARD_DIRS) return true
            if (r == "android/media" || r == "android/data" || r == "android/obb") return true
            if (r.startsWith("android/data/") || r.startsWith("android/obb/")) return true
            // The bin itself (what's in it may go).
            if (r == ".leancleaner" || r == ".leancleaner/bin") return true
            return false
        }

        /** An absolute path without empty, "." or ".." segments and without a trailing slash; null if it isn't one. */
        fun clean(path: String): String? {
            if (!path.startsWith("/") || '\u0000' in path) return null
            val parts = path.split('/').filter { it.isNotEmpty() }
            if (parts.any { it == "." || it == ".." }) return null
            return "/" + parts.joinToString("/")
        }
    }
}
