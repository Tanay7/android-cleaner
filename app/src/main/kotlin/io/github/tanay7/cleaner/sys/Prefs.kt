package io.github.tanay7.cleaner.sys

import android.content.Context
import android.content.SharedPreferences
import io.github.tanay7.cleaner.core.Cat

/** The settings, in one small file of the app's own. */
class Prefs(context: Context) {
    private val p: SharedPreferences = context.applicationContext.getSharedPreferences("cleaner", Context.MODE_PRIVATE)

    /**
     * The background, by Budget Tracker's numbers (Look.NAMES): Kraft paper unless you pick another. 0 is "Like the
     * phone". An older choice of three (Kraft, Walnut, like the phone) carries over.
     */
    var look: Int
        get() = p.getInt("look", -1).takeIf { it in 0 until LOOK_COUNT }
            ?: when (p.getInt("theme", 0)) { 1 -> LOOK_WALNUT; 2 -> LOOK_SYSTEM; else -> LOOK_KRAFT }
        set(v) = p.edit().putInt("look", v).remove("theme").apply()

    /** The accent colour, by Budget Tracker's numbers (Look.ACCENT_NAMES): Teal unless you pick another. */
    var accent: Int
        get() = p.getInt("accent", ACCENT_TEAL).let { if (it in 0 until ACCENT_COUNT) it else ACCENT_TEAL }
        set(v) = p.edit().putInt("accent", v).apply()

    var tab: Int
        get() = p.getInt("tab", 0)
        set(v) = p.edit().putInt("tab", v).apply()

    /** Also offer leftovers that may hold your files or that other apps may share. */
    var riskyLeftovers: Boolean
        get() = p.getBoolean("riskyLeftovers", false)
        set(v) = p.edit().putBoolean("riskyLeftovers", v).apply()

    var oldDownloadDays: Int
        get() = p.getInt("oldDownloadDays", 90)
        set(v) = p.edit().putInt("oldDownloadDays", v).apply()

    /** Smallest file the duplicate finder compares (an index into [DUPE_SIZES]). */
    var dupeMin: Int
        get() = p.getInt("dupeMin", 1).coerceIn(0, DUPE_SIZES.size - 1)
        set(v) = p.edit().putInt("dupeMin", v).apply()

    var appSort: Int
        get() = p.getInt("appSort", 0)
        set(v) = p.edit().putInt("appSort", v).apply()

    var systemApps: Boolean
        get() = p.getBoolean("systemApps", false)
        set(v) = p.edit().putBoolean("systemApps", v).apply()

    /** Days your own files wait in the bin before they go for good; 0: they're deleted for good at once. */
    var binDays: Int
        get() = p.getInt("binDays", 7)
        set(v) = p.edit().putInt("binDays", v).apply()

    /** Days between automatic cleanups ([AutoClean]); 0: off, the default. */
    var autoDays: Int
        get() = p.getInt("autoDays", 0)
        set(v) = p.edit().putInt("autoDays", v).apply()

    /** When the last automatic cleanup ran, and what it freed. */
    var autoLast: Long
        get() = p.getLong("autoLast", 0)
        set(v) = p.edit().putLong("autoLast", v).apply()

    var autoFreed: Long
        get() = p.getLong("autoFreed", 0)
        set(v) = p.edit().putLong("autoFreed", v).apply()

    /** How full the phone was when the app last asked, {total, free} bytes: shown until Android says it anew. */
    var space: LongArray?
        get() = p.getLong("spaceTotal", 0).takeIf { it > 0 }?.let { longArrayOf(it, p.getLong("spaceFree", 0)) }
        set(v) = p.edit().putLong("spaceTotal", v?.get(0) ?: 0).putLong("spaceFree", v?.get(1) ?: 0).apply()

    /** Space freed by this app, in all. */
    var freedTotal: Long
        get() = p.getLong("freedTotal", 0)
        set(v) = p.edit().putLong("freedTotal", v).apply()

    /** Protected folders and files: never offered, never deleted. */
    var exclusions: Set<String>
        get() = p.getStringSet("exclusions", emptySet())!!.toSet()
        set(v) = p.edit().putStringSet("exclusions", HashSet(v)).apply()

    /** Whether a kind of junk is ticked: the safe ones are unless you untick them, the others only once you tick them. */
    fun ticked(cat: Cat): Boolean = p.getBoolean("tick." + cat.name, cat.safe)

    fun tick(cat: Cat, on: Boolean) = p.edit().putBoolean("tick." + cat.name, on).apply()

    companion object {
        const val LOOK_SYSTEM = 0
        const val LOOK_WALNUT = 11
        const val LOOK_KRAFT = 47
        const val LOOK_COUNT = 59
        const val ACCENT_TEAL = 13
        const val ACCENT_COUNT = 52
        val AUTO_DAYS = intArrayOf(0, 1, 7)
        val AUTO_DAY_NAMES = arrayOf("Off", "Every day", "Every week")
        val BIN_DAYS = intArrayOf(0, 7, 30)
        val BIN_DAY_NAMES = arrayOf("Off: delete for good at once", "1 week", "1 month")
        val DUPE_SIZES = longArrayOf(1, 100_000, 1_000_000, 10_000_000)
        val DUPE_SIZE_NAMES = arrayOf("All", "100 KB+", "1 MB+", "10 MB+")
    }
}
