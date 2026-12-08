package io.github.tanay7.photocleaner

import android.content.Context
import android.content.Intent
import java.io.File

/**
 * The host app's way into Photo Cleaner (not part of the standalone app): its window, its look, and where it keeps its
 * settings and scan journal (names of its own beside the host's; its fingerprints are photo_cleaner_features.db).
 */
object Bridge {
    /** The Photo Cleaner release built in. */
    const val VERSION = "1.1"

    /** Its settings: the folders to search, the options, the photos you chose to keep. */
    const val PREFS = "photo_cleaner"

    /** A folder of its own in the host app's private storage. */
    @JvmStatic
    fun dataDir(ctx: Context): File = File(ctx.filesDir, "photo_cleaner").apply { mkdirs() }

    /** The host app's colours for Photo Cleaner's screens: Palette uses them in place of the wallpaper's. */
    class HostColors(
        val dark: Boolean, val primary: Int, val onPrimary: Int, val primaryContainer: Int, val onPrimaryContainer: Int,
        val secondaryContainer: Int, val onSecondaryContainer: Int, val background: Int, val surface: Int,
        val surfaceHigh: Int, val onSurface: Int, val onSurfaceVariant: Int, val outline: Int, val danger: Int, val keep: Int,
    )

    /** Set by the host app when it starts (so it holds after Android restarts the process): its colours, or null. */
    @JvmStatic
    var colors: ((Context) -> HostColors?)? = null

    /** Set by the host app: lays its look (background and accent) over Photo Cleaner's window, or null for its own. */
    @JvmStatic
    var look: ((android.app.Activity) -> Unit)? = null

    /** Its window. */
    @JvmStatic
    fun open(ctx: Context): Intent = Intent(ctx, MainActivity::class.java)

    /** The host app's name, as Android's Settings list it ("Lean Cleaner"): Photo Cleaner has no entry of its own there. */
    @JvmStatic
    fun hostName(ctx: Context): String = runCatching { ctx.applicationInfo.loadLabel(ctx.packageManager).toString() }.getOrDefault("this app")
}
