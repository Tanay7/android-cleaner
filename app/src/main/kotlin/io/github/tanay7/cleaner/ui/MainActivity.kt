package io.github.tanay7.cleaner.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.Gravity
import android.view.Menu
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import io.github.tanay7.cleaner.R
import io.github.tanay7.cleaner.core.Fmt
import io.github.tanay7.cleaner.core.Item
import io.github.tanay7.cleaner.core.Report
import io.github.tanay7.cleaner.core.Stat
import io.github.tanay7.cleaner.core.Volume
import io.github.tanay7.cleaner.sys.FileShare
import io.github.tanay7.cleaner.sys.Jobs
import io.github.tanay7.cleaner.sys.Prefs
import io.github.tanay7.cleaner.sys.Storage

/**
 * The main screen: Home, Junk, Duplicates, Files and Apps. Phones get a bottom navigation bar; wider windows
 * (tablets, unfolded foldables, landscape) get a navigation rail. Everything is built in code, on Android's own views.
 */
class MainActivity : Activity() {
    private val names = arrayOf("Home", "Junk", "Duplicates", "Files", "Apps")
    private val icons = intArrayOf(R.drawable.ic_home, R.drawable.ic_broom, R.drawable.ic_copy, R.drawable.ic_storage, R.drawable.ic_apps)

    lateinit var prefs: Prefs
    lateinit var frame: FrameLayout
    private lateinit var pageFrame: FrameLayout
    private lateinit var title: TextView
    private lateinit var actions: LinearLayout
    private val navItems = ArrayList<View>()
    private lateinit var pages: Array<Page>
    private var tab = 0
    private var lookApplied = 0
    private var wide = false
    /** Bottom inset pages keep clear (navigation bar, on wide screens; the bottom bar pads itself otherwise). */
    var pageBottomInset = 0
        private set

    /** Whether the app may read your files, and apps' usage: asked when the screen comes up, not on every refresh. */
    var files = false
        private set
    var usage = false
        private set

    private val onChange: () -> Unit = { if (!isFinishing && !isDestroyed) refresh() }

    /**
     * An app came or went (uninstalled from the Apps tab, say): the list of apps is read again. What a removed app left
     * behind shows with the next scan, when the screen comes up again.
     */
    private val onPackages = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val removed = i.action == Intent.ACTION_PACKAGE_REMOVED
            if (removed && i.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return // an update: it's added next
            if (removed) Jobs.wantScan = true
            if (Jobs.apps != null) Jobs.loadApps(this@MainActivity)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = Prefs(this)
        lookApplied = Look.key(this)
        Look.apply(this)
        super.onCreate(savedInstanceState)
        readAccess()
        registerReceiver(onPackages, IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply {
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }, RECEIVER_NOT_EXPORTED)
        pages = arrayOf(HomePage(this), JunkPage(this), DupesPage(this), FilesPage(this), AppsPage(this))
        savedInstanceState?.let { b -> pages.forEach { it.restore(b) } }
        wide = resources.configuration.screenWidthDp >= 600
        build()
        // A tab asked for opens once: made again (rotated, a new look), the screen stays on the tab you were on.
        show(intent?.getIntExtra(EXTRA_TAB, -1)?.takeIf { it >= 0 && savedInstanceState == null } ?: prefs.tab.coerceIn(0, pages.size - 1))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getIntExtra(EXTRA_TAB, -1).takeIf { it >= 0 }?.let { show(it) }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        pages.forEach { it.save(out) }
    }

    private fun build() {
        frame = FrameLayout(this)
        val main = Kit.column(this)
        frame.addView(main, FrameLayout.LayoutParams(MATCH, MATCH))

        val bar = Kit.row(this)
        bar.setPadding(Kit.dp(this, 8), 0, Kit.dp(this, 4), 0)
        bar.minimumHeight = Kit.dp(this, 60)
        title = Kit.single(Kit.bold(this, "", 24f))
        bar.addView(title, Kit.weight(1f).apply { marginStart = Kit.dp(this@MainActivity, 10) })
        actions = Kit.row(this)
        bar.addView(actions)
        main.addView(bar, Kit.lp(MATCH, WRAP))

        val body = if (wide) Kit.row(this) else Kit.column(this)
        pageFrame = FrameLayout(this)
        val nav = if (wide) rail() else bottomNav()
        if (wide) {
            body.addView(nav, LinearLayout.LayoutParams(WRAP, MATCH))
            body.addView(pageFrame, LinearLayout.LayoutParams(0, MATCH, 1f))
        } else {
            body.addView(pageFrame, LinearLayout.LayoutParams(MATCH, 0, 1f))
            body.addView(nav, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        main.addView(body, LinearLayout.LayoutParams(MATCH, 0, 1f))
        setContentView(frame)

        val navTop = nav.paddingTop
        val navBottom = nav.paddingBottom
        val barTop = bar.paddingTop
        frame.setOnApplyWindowInsetsListener { v, insets ->
            val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(if (wide) 0 else b.left, 0, b.right, 0)
            bar.setPadding(bar.paddingLeft, barTop + b.top, bar.paddingRight, bar.paddingBottom)
            if (wide) {
                nav.setPadding(b.left, navTop + b.top, 0, b.bottom)
                pageBottomInset = b.bottom
            } else {
                nav.setPadding(0, navTop, 0, navBottom + b.bottom)
                pageBottomInset = 0
            }
            Snack.bottomInset = pageBottomInset
            pages.forEach { if (it.made) it.insets() }
            insets
        }
        frame.requestApplyInsets()
    }

    private fun bottomNav(): View = Kit.row(this).apply {
        setBackgroundColor(getColor(R.color.nav_bar))
        setPadding(0, Kit.dp(this@MainActivity, 6), 0, Kit.dp(this@MainActivity, 6))
        elevation = Kit.dp(this@MainActivity, 3).toFloat()
        for (i in names.indices) addView(navItem(i), LinearLayout.LayoutParams(0, WRAP, 1f))
    }

    private fun rail(): View = Kit.column(this).apply {
        setBackgroundColor(getColor(R.color.nav_bar))
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(0, Kit.dp(this@MainActivity, 12), 0, 0)
        minimumWidth = Kit.dp(this@MainActivity, 88)
        for (i in names.indices) addView(navItem(i), LinearLayout.LayoutParams(Kit.dp(this@MainActivity, 80), WRAP).apply { bottomMargin = Kit.dp(this@MainActivity, 10) })
    }

    private fun navItem(i: Int): View {
        val item = Kit.column(this)
        item.gravity = Gravity.CENTER_HORIZONTAL
        item.setPadding(0, Kit.dp(this, 4), 0, Kit.dp(this, 4))
        val pillBox = FrameLayout(this)
        val pill = View(this)
        pill.setBackgroundResource(R.drawable.bg_nav_indicator)
        pillBox.addView(pill, FrameLayout.LayoutParams(Kit.dp(this, 60), Kit.dp(this, 32), Gravity.CENTER))
        val icon = Kit.vector(this, icons[i], getColor(R.color.text2), 24)
        pillBox.addView(icon, FrameLayout.LayoutParams(Kit.dp(this, 24), Kit.dp(this, 24), Gravity.CENTER))
        item.addView(pillBox, Kit.lp(Kit.dp(this, 64), Kit.dp(this, 32)))
        val label = Kit.single(Kit.bold(this, names[i], 12f, R.color.text2))
        label.gravity = Gravity.CENTER
        label.setPadding(0, Kit.dp(this, 4), 0, 0)
        Kit.fit(label, 9f)
        item.addView(label, Kit.lp(MATCH, WRAP))
        item.minimumHeight = Kit.dp(this, 56)
        item.setBackgroundResource(R.drawable.bg_drawer_item)
        item.contentDescription = names[i]
        item.setOnClickListener { if (tab == i) pages[i].scrollToTop() else show(i) }
        navItems += item
        return item
    }

    fun show(i: Int) {
        tab = i.coerceIn(0, pages.size - 1)
        prefs.tab = tab
        pageFrame.removeAllViews()
        val v = pages[tab].view()
        (v.parent as? android.view.ViewGroup)?.removeView(v)
        pageFrame.addView(v, FrameLayout.LayoutParams(MATCH, MATCH))
        for ((k, item) in navItems.withIndex()) {
            val on = k == tab
            val box = (item as LinearLayout).getChildAt(0) as FrameLayout
            box.getChildAt(0).isSelected = on
            (box.getChildAt(1) as ImageView).imageTintList = ColorStateList.valueOf(getColor(if (on) R.color.text else R.color.text2))
            (item.getChildAt(1) as TextView).setTextColor(getColor(if (on) R.color.text else R.color.text2))
            item.isSelected = on
        }
        pages[tab].shown()
        refresh()
    }

    /** Fills the bar and the page from what the jobs know now. */
    fun refresh() {
        Kit.show(title, pages[tab].title())
        wanted.clear()
        pages[tab].actions()
        addAction(R.drawable.ic_settings, "Settings") { startActivity(Intent(this, SettingsActivity::class.java)) }
        showActions()
        pages[tab].refresh()
        updateBack()
    }

    private class Action(val icon: Int, val description: String, val onClick: (View) -> Unit)

    private val wanted = ArrayList<Action>()
    private var shownActions: List<Any> = emptyList()

    /** A button in the bar at the top, asked for by the page on each refresh. */
    fun addAction(icon: Int, description: String, onClick: (View) -> Unit) {
        wanted += Action(icon, description, onClick)
    }

    /**
     * The bar's buttons are made again only when others are wanted: a running job refreshes the screen four times a
     * second, and a button replaced under your finger never hears it lift.
     */
    private fun showActions() {
        val key = wanted.map { it.icon to it.description }
        if (key != shownActions) {
            shownActions = key
            actions.removeAllViews()
            for (w in wanted) actions.addView(Kit.iconButton(this, w.icon, w.description, w.onClick))
        } else for ((i, w) in wanted.withIndex()) actions.getChildAt(i).setOnClickListener(w.onClick)
    }

    /** Reads what the app may do; whether that changed. */
    private fun readAccess(): Boolean {
        val f = Storage.hasAllFiles()
        val u = Storage.hasUsage(this)
        val changed = f != files || u != usage
        files = f
        usage = u
        return changed
    }

    /** Up to date once more: scans at once when the app may (at start, and after a setting changed what it finds). */
    private fun catchUp() {
        pages[tab].shown()
        if (files && Jobs.wantScan && !Jobs.scanning && !Jobs.cleaning) Jobs.scan(this)
        refresh()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // In split screen access can be given right beside the app, which never leaves the screen.
        if (hasFocus && readAccess()) catchUp()
    }

    override fun onResume() {
        super.onResume()
        if (Look.key(this) != lookApplied) {
            recreate()
            return
        }
        Jobs.listen(onChange)
        mounted = null
        readAccess()
        catchUp()
    }

    override fun onPause() {
        super.onPause()
        Jobs.unlisten(onChange)
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(onPackages)
    }

    // ------------------------------------------------------------------ back

    private var backRegistered = false
    private val backCallback = OnBackInvokedCallback { goBack() }

    private fun canGoBack(): Boolean = pages[tab].canGoBack() || tab != 0

    private fun goBack() {
        if (pages[tab].canGoBack()) pages[tab].goBack() else if (tab != 0) show(0)
        updateBack()
    }

    fun updateBack() {
        val want = canGoBack()
        if (want == backRegistered) return
        if (want) onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback)
        else onBackInvokedDispatcher.unregisterOnBackInvokedCallback(backCallback)
        backRegistered = want
    }

    // ------------------------------------------------------------------ shared actions

    fun snack(text: CharSequence) = Snack.show(pageFrame, text)

    fun confirm(title: String, message: CharSequence, ok: String, onOk: () -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setPositiveButton(ok) { _, _ -> onOk() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun startSafely(primary: Intent, fallback: Intent? = null): Boolean {
        for (i in listOfNotNull(primary, fallback)) {
            try {
                startActivity(i)
                return true
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
        snack("This phone has no screen for that")
        return false
    }

    fun askAllFiles() = startSafely(Storage.allFilesIntent(this), Storage.allFilesFallback())

    fun askUsage() = startSafely(Storage.usageIntent(this), Storage.usageFallback())

    /**
     * Asks before deleting, then deletes, then says what was freed. [mine]: what goes to the bin first (by default,
     * junk of the kinds that may hold your files; everything, for your own files).
     */
    fun deleteWithConfirm(items: List<Item>, what: String, mine: ((Item) -> Boolean)? = null, after: () -> Unit = {}) {
        if (items.isEmpty()) {
            snack("Nothing is ticked")
            return
        }
        val bytes = items.sumOf { it.size }
        confirm("Delete $what?", "${Fmt.count(items.size, "item")}${if (bytes > 0) ", " + Fmt.size(bytes) else ""}. " +
            binNote(Jobs.binCount(this, items, mine), items.size) + " Anything that changed since the scan is left alone.", "Delete") {
            val started = Jobs.clean(this, items, mine) { r ->
                reportCleaned(r)
                after()
            }
            if (!started) snack(BUSY)
        }
    }

    /** What happens to [toBin] of [all] items: the bin, or gone for good. */
    fun binNote(toBin: Int, all: Int): String {
        val days = Prefs.BIN_DAY_NAMES[Prefs.BIN_DAYS.indexOf(prefs.binDays).coerceAtLeast(1)]
        return when (toBin) {
            0 -> if (all == 1) "It's deleted for good." else "They're deleted for good."
            all -> (if (all == 1) "It waits" else "They wait") + " in the bin for $days: put back what you want from Junk › Bin."
            else -> "${Fmt.count(toBin, "file")} of yours ${if (toBin == 1) "waits" else "wait"} in the bin for $days; the junk is deleted for good."
        }
    }

    fun reportCleaned(r: Report) {
        val parts = ArrayList<String>()
        if (r.freed > 0) parts += "Freed ${Fmt.size(r.freed)}"
        else if (r.deleted > 0) parts += "Cleaned up"
        if (r.inBin.isNotEmpty()) parts += "${Fmt.count(r.inBin.size, "item")} (${Fmt.size(r.binned)}) moved to the bin"
        if (parts.isEmpty()) parts += "Nothing deleted"
        if (r.skipped > 0) parts += "${Fmt.count(r.skipped, "item")} left alone (changed or protected)"
        if (r.failed.isNotEmpty()) parts += "${Fmt.count(r.failed.size, "item")} couldn't be deleted"
        val text = parts.joinToString(" · ")
        if (r.inBin.isEmpty()) snack(text)
        else Snack.show(pageFrame, text, "Undo") { putBack(r.inBin) }
    }

    /** Takes items out of the bin, back where they were. */
    fun putBack(paths: List<String>) {
        val started = Jobs.putBack(this, paths) { back, failed ->
            snack(buildString {
                append(if (back > 0) "${Fmt.count(back, "item")} put back" else "Nothing put back")
                if (failed > 0) append(" · ${Fmt.count(failed, "item")} couldn't be")
            })
        }
        if (!started) snack(BUSY)
    }

    /** A small menu of actions for one file or folder. */
    fun itemMenu(anchor: View, entries: List<Pair<String, () -> Unit>>) {
        val m = PopupMenu(this, anchor, Gravity.END)
        for ((k, e) in entries.withIndex()) m.menu.add(Menu.NONE, k, k, e.first)
        m.setOnMenuItemClickListener { mi -> entries.getOrNull(mi.itemId)?.second?.invoke(); true }
        m.show()
    }

    /** Keeps a folder or file away from every cleanup (Settings › Protected). */
    fun protect(path: String) {
        prefs.exclusions = prefs.exclusions + path
        snack("Protected: ${path.substringAfterLast('/')}. Scanning again…")
        Jobs.wantScan = true
        Jobs.scan(this)
    }

    fun pageOf(i: Int): Page = pages[i]

    private var mounted: List<Volume>? = null

    /** The volumes of the last scan, or (before the first one) those there were when the screen came up. */
    fun volumes(): List<Volume> = Jobs.snapshot?.volumes ?: mounted ?: Storage.volumes(this).also { mounted = it }

    /** Where a path is, for people: "Download/Old", or "SD card/DCIM" on a memory card. */
    fun where(path: String): String {
        for (v in volumes()) {
            if (path == v.path) return v.name
            if (path.startsWith(v.path + "/")) {
                val rel = path.substring(v.path.length + 1)
                return if (v.removable) "${v.name}/$rel" else rel
            }
        }
        return path
    }

    /** What can be done with one file or folder. */
    fun fileMenu(anchor: View, path: String, dir: Boolean, junk: Boolean = false, delete: Boolean = false, onDeleted: () -> Unit = {}) {
        val e = ArrayList<Pair<String, () -> Unit>>()
        if (dir) {
            e += "Open in Files" to { openFolder(path) }
        } else {
            e += "Open" to { if (!FileShare.open(this, path)) snack("No app here opens this kind of file") }
            e += "Share" to { if (!FileShare.share(this, path)) snack("No app here can share it") }
            e += "Show in Files" to { openFolder(path.substringBeforeLast('/')) }
        }
        e += (if (junk) "Never offer this again" else "Protect from cleaning") to { protect(path) }
        if (delete) e += "Delete" to { deleteOne(path, dir, onDeleted) }
        itemMenu(anchor, e)
    }

    private fun deleteOne(path: String, dir: Boolean, onDeleted: () -> Unit) {
        val st = Stat.of(path)
        if (st == null) {
            snack("It's gone already")
            onDeleted()
            return
        }
        val item = if (dir) Item(path, Jobs.snapshot?.dirs?.get(path)?.total ?: 0, st.mtime, Item.TREE)
        else Item(path, st.size, st.mtime, Item.FILE)
        val what = if (dir) "the folder ${item.name} and all in it" else item.name
        deleteWithConfirm(listOf(item), what, { true }, onDeleted)
    }

    /** Android's own dialog that empties every app's cache in shared storage (not the ones inside the apps). */
    fun clearAppCaches() {
        if (!Storage.hasAllFiles()) {
            askAllFiles()
            return
        }
        try {
            startActivityForResult(Storage.clearCachesIntent(), REQ_CLEAR_CACHES)
        } catch (_: ActivityNotFoundException) {
            snack("This phone has no screen for that")
        } catch (_: SecurityException) {
            snack("Android didn't allow it")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_CLEAR_CACHES) return
        if (resultCode == RESULT_OK) {
            snack("Apps' caches in shared storage cleared")
            Jobs.loadApps(this)
        } else if (resultCode != RESULT_CANCELED) snack("Android couldn't clear them all")
    }

    /** The Files tab, in a folder. */
    fun openFolder(path: String) {
        (pages[TAB_FILES] as FilesPage).openAt(path)
        show(TAB_FILES)
    }

    /** The Files tab's list of the largest files. */
    fun openLarge() {
        (pages[TAB_FILES] as FilesPage).openLarge()
        show(TAB_FILES)
    }

    companion object {
        /** When a cleanup (by hand or on its own) is running already. */
        const val BUSY = "Wait until cleaning is done"
        const val EXTRA_TAB = "tab"
        private const val REQ_CLEAR_CACHES = 7
        const val TAB_HOME = 0
        const val TAB_JUNK = 1
        const val TAB_DUPES = 2
        const val TAB_FILES = 3
        const val TAB_APPS = 4

        fun open(c: Context, tab: Int): Intent = Intent(c, MainActivity::class.java).putExtra(EXTRA_TAB, tab)
    }
}
