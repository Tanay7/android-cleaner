package io.github.tanay7.cleaner.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import io.github.tanay7.cleaner.R
import io.github.tanay7.cleaner.core.Fmt
import io.github.tanay7.cleaner.sys.AutoClean
import io.github.tanay7.cleaner.sys.Jobs
import io.github.tanay7.cleaner.sys.Prefs
import io.github.tanay7.cleaner.sys.Storage
import io.github.tanay7.photocleaner.Bridge

/** The look, what a scan offers, protected folders, the app's access, and where its parts come from. */
class SettingsActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var list: LinearLayout
    private var lookApplied = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = Prefs(this)
        lookApplied = Look.key(this)
        Look.apply(this)
        super.onCreate(savedInstanceState)
        window.setDecorFitsSystemWindows(false)

        val root = Kit.column(this)
        val bar = Kit.row(this)
        bar.minimumHeight = Kit.dp(this, 60)
        bar.setPadding(Kit.dp(this, 4), 0, Kit.dp(this, 8), 0)
        bar.addView(Kit.iconButton(this, R.drawable.ic_back, "Back") { finish() })
        bar.addView(Kit.single(Kit.bold(this, "Settings", 22f)), Kit.weight(1f).apply { marginStart = Kit.dp(this@SettingsActivity, 6) })
        root.addView(bar, Kit.lp(MATCH, WRAP))
        val scroll = ScrollView(this)
        scroll.clipToPadding = false
        list = Kit.column(this)
        list.setPadding(Kit.dp(this, 16), 0, Kit.dp(this, 16), Kit.dp(this, 24))
        scroll.addView(list, FrameLayout.LayoutParams(MATCH, WRAP))
        root.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        setContentView(root)
        root.setOnApplyWindowInsetsListener { v, insets ->
            val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(b.left, b.top, b.right, 0)
            scroll.setPadding(0, 0, 0, b.bottom)
            insets
        }
    }

    override fun onResume() {
        super.onResume()
        // Back from Theme and colours: made again in the new look.
        if (Look.key(this) != lookApplied) {
            recreate()
            return
        }
        build()
    }

    private fun build() {
        val c = this
        list.removeAllViews()

        val look = Kit.section(c, list, "Look")
        Kit.settingRow(c, look, R.drawable.ic_palette, "Theme and colours", Look.NAMES[prefs.look] + " · " + Look.ACCENT_NAMES[prefs.accent], null) {
            startActivity(Intent(c, AppearanceActivity::class.java))
        }

        val clean = Kit.section(c, list, "What scans offer")
        Kit.settingSwitch(c, clean, "Leftovers that may hold your files",
            "Also offer folders of removed apps that other apps share or that may hold things you made. Off is safer.", prefs.riskyLeftovers) {
            prefs.riskyLeftovers = it
            Jobs.wantScan = true
        }
        val days = intArrayOf(30, 90, 180, 365)
        val names = arrayOf("1 month", "3 months", "6 months", "1 year")
        Kit.settingRow(c, clean, R.drawable.ic_download, "Old downloads", "Files in Download untouched for longer than this",
            names[days.indexOf(prefs.oldDownloadDays).coerceAtLeast(0)]) {
            AlertDialog.Builder(c).setTitle("Old downloads").setSingleChoiceItems(names, days.indexOf(prefs.oldDownloadDays)) { d, i ->
                prefs.oldDownloadDays = days[i]
                Jobs.wantScan = true
                d.dismiss()
                build()
            }.setNegativeButton(android.R.string.cancel, null).show()
        }
        Kit.settingRow(c, clean, R.drawable.ic_copy, "Duplicates: smallest file", "Smaller files are left out of the comparison",
            Prefs.DUPE_SIZE_NAMES[prefs.dupeMin]) {
            AlertDialog.Builder(c).setTitle("Smallest file to compare").setSingleChoiceItems(Prefs.DUPE_SIZE_NAMES, prefs.dupeMin) { d, i ->
                prefs.dupeMin = i
                d.dismiss()
                build()
            }.setNegativeButton(android.R.string.cancel, null).show()
        }

        val deleting = Kit.section(c, list, "Deleting")
        Kit.settingRow(c, deleting, R.drawable.ic_undo, "Bin",
            "Duplicates, large files, downloads and other files of yours wait here before they go for good. Junk is always deleted at once.",
            Prefs.BIN_DAY_NAMES[Prefs.BIN_DAYS.indexOf(prefs.binDays).coerceAtLeast(0)]) {
            AlertDialog.Builder(c).setTitle("Keep deleted files in the bin").setSingleChoiceItems(Prefs.BIN_DAY_NAMES, Prefs.BIN_DAYS.indexOf(prefs.binDays)) { d, i ->
                prefs.binDays = Prefs.BIN_DAYS[i]
                d.dismiss()
                build()
            }.setNegativeButton(android.R.string.cancel, null).show()
        }

        val autoAt = prefs.autoLast
        Kit.settingRow(c, deleting, R.drawable.ic_history, "Clean automatically",
            "The safe kinds you have ticked, and what has waited its days in the bin, while the battery isn't low" +
                if (autoAt > 0) ". Last: ${Fmt.age(autoAt)}, freed ${Fmt.size(prefs.autoFreed)}" else "",
            Prefs.AUTO_DAY_NAMES[Prefs.AUTO_DAYS.indexOf(prefs.autoDays).coerceAtLeast(0)]) {
            AlertDialog.Builder(c).setTitle("Clean automatically").setSingleChoiceItems(Prefs.AUTO_DAY_NAMES, Prefs.AUTO_DAYS.indexOf(prefs.autoDays)) { d, i ->
                prefs.autoDays = Prefs.AUTO_DAYS[i]
                AutoClean.schedule(c)
                d.dismiss()
                build()
            }.setNegativeButton(android.R.string.cancel, null).show()
        }

        val prot = Kit.section(c, list, "Protected")
        val ex = prefs.exclusions.sorted()
        if (ex.isEmpty()) {
            prot.addView(Kit.listRow(c, Kit.glyph(c, R.drawable.ic_lock, Look.ink(c), 36), "Nothing protected yet",
                "Protect a folder or file from its menu (⋮) in Files or Junk: it's never offered or deleted, nor is anything in it.", null))
        } else for (p in ex) {
            val row = Kit.settingRow(c, prot, R.drawable.ic_lock, p.substringAfterLast('/'), p, null, null)
            row.addView(Kit.iconButton(c, R.drawable.ic_close, "Stop protecting ${p.substringAfterLast('/')}") {
                prefs.exclusions = prefs.exclusions - p
                Jobs.wantScan = true
                build()
            })
        }
        prot.addView(Kit.text(c, "Always protected: Android's own folders (Android/data, Android/obb, Android/media and the standard folders such as DCIM, Download and Pictures themselves).", 13f, R.color.text3).apply {
            setPadding(0, Kit.dp(c, 4), 0, Kit.dp(c, 10))
        })

        val access = Kit.section(c, list, "Access")
        Kit.settingRow(c, access, R.drawable.ic_storage, "All files", "To find and delete junk anywhere in your storage",
            if (Storage.hasAllFiles()) "Allowed" else "Not allowed") {
            open(Storage.allFilesIntent(c), Storage.allFilesFallback())
        }
        Kit.settingRow(c, access, R.drawable.ic_apps, "Usage access", "Optional: app sizes, caches and when you last used them",
            if (Storage.hasUsage(c)) "Allowed" else "Not allowed") {
            open(Storage.usageIntent(c), Storage.usageFallback())
        }
        access.addView(Kit.divider(c))
        access.addView(Kit.listRow(c, Kit.glyph(c, R.drawable.ic_lock, getColor(R.color.success), 36), "No internet access",
            "Lean Cleaner can't go online: nothing on your phone leaves it, and there are no ads or tracking.", null))

        val about = Kit.section(c, list, "About")
        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty()
        Kit.settingRow(c, about, R.drawable.ic_sparkle, "Lean Cleaner $version", "Freed so far: ${Fmt.size(prefs.freedTotal)}", null, null)
        Kit.settingRow(c, about, R.drawable.ic_broom, "Junk rules from SD Maid SE",
            "Its databases of app folders (corpse finder) and app junk, and its system cleaner filters. © darken, GPL-3.0.", null) {
            web("https://github.com/d4rken-org/sdmaid-se")
        }
        Kit.settingRow(c, about, R.drawable.ic_image, "Photo Cleaner ${Bridge.VERSION}", "Copies of photos and videos, look-alike photos, bursts, and blurry or dark photos.", null) {
            startActivity(Bridge.open(c))
        }
        Kit.settingRow(c, about, R.drawable.ic_info, "License: GPL-3.0", "Free software: use, study, share and change it under the GNU GPL v3.", null) {
            web("https://www.gnu.org/licenses/gpl-3.0.html")
        }
    }

    private fun open(primary: Intent, fallback: Intent) {
        try {
            startActivity(primary)
        } catch (_: ActivityNotFoundException) {
            runCatching { startActivity(fallback) }
        }
    }

    private fun web(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Snack.show(window.decorView as? FrameLayout, url)
        }
    }
}
