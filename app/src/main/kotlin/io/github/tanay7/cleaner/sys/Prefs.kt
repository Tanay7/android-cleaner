package io.github.tanay7.cleaner.sys

import android.content.Context
import android.content.SharedPreferences
import io.github.tanay7.cleaner.core.Cat

/** The settings, in one small file of the app's own. */
class Prefs(context: Context) {
    private val p: SharedPreferences = context.applicationContext.getSharedPreferences("cleaner", Context.MODE_PRIVATE)

    /** 0 Kraft paper, 1 Walnut (dark), 2 as the phone is set (Kraft by day, Walnut at night). */
    var theme: Int
        get() = p.getInt("theme", THEME_KRAFT).coerceIn(0, 2)
        set(v) = p.edit().putInt("theme", v).apply()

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
        const val THEME_KRAFT = 0
        const val THEME_WALNUT = 1
        const val THEME_SYSTEM = 2
        val DUPE_SIZES = longArrayOf(1, 100_000, 1_000_000, 10_000_000)
        val DUPE_SIZE_NAMES = arrayOf("All", "100 KB+", "1 MB+", "10 MB+")
    }
}
