package io.github.tanay7.cleaner.sys

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Handler
import android.os.Looper
import io.github.tanay7.cleaner.core.AppJunk
import io.github.tanay7.cleaner.core.Cat
import io.github.tanay7.cleaner.core.Clutter
import io.github.tanay7.cleaner.core.Deleter
import io.github.tanay7.cleaner.core.Found
import io.github.tanay7.cleaner.core.DupeFinder
import io.github.tanay7.cleaner.core.DupeGroup
import io.github.tanay7.cleaner.core.DupeResult
import io.github.tanay7.cleaner.core.Guard
import io.github.tanay7.cleaner.core.Item
import io.github.tanay7.cleaner.core.Progress
import io.github.tanay7.cleaner.core.Report
import io.github.tanay7.cleaner.core.Scanner
import io.github.tanay7.cleaner.core.Snapshot
import io.github.tanay7.cleaner.core.Stat
import io.github.tanay7.cleaner.core.Walker
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The app's work and what it found, kept for as long as the app runs (screens come and go with rotations, the jobs
 * don't). Every job runs on a thread of its own; screens hear of changes on the main thread, a few times a second
 * while a job runs. Nothing a job throws ends the app: it's reported as an error instead.
 */
object Jobs {
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun listen(l: () -> Unit) { listeners.addIfAbsent(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }

    fun changed() {
        if (Looper.myLooper() == Looper.getMainLooper()) for (l in listeners) l() else main.post { for (l in listeners) l() }
    }

    private fun background(name: String, work: () -> Unit) {
        Thread({
            try {
                work()
            } catch (t: Throwable) {
                android.util.Log.w("LeanCleaner", "$name failed", t)
            }
        }, name).apply { isDaemon = true }.start()
    }

    /** Ticks the screens while a job runs, so its numbers move. */
    private fun ticking(running: () -> Boolean) {
        main.postDelayed(object : Runnable {
            override fun run() {
                changed()
                if (running()) main.postDelayed(this, 250)
            }
        }, 250)
    }

    // ------------------------------------------------------------------ rules (from SD Maid SE, loaded once)

    @Volatile private var clutter: Clutter? = null
    @Volatile private var appJunk: AppJunk? = null

    private fun rules(ctx: Context) {
        if (clutter == null) clutter = runCatching { ctx.assets.open("clutter.tsv").bufferedReader().useLines { Clutter.parse(it) } }.getOrNull()
        if (appJunk == null) appJunk = runCatching { ctx.assets.open("appjunk.tsv").bufferedReader().useLines { AppJunk.parse(it) } }.getOrNull()
    }

    fun guard(ctx: Context): Guard = Guard(Storage.volumes(ctx).map { it.path }, Prefs(ctx).exclusions)

    // ------------------------------------------------------------------ the scan: junk, folder sizes, largest files

    @Volatile var snapshot: Snapshot? = null
    @Volatile var scanProgress: Progress? = null
    @Volatile var scanError: String? = null
    private var scanCancel = AtomicBoolean()

    val scanning: Boolean get() = scanProgress != null

    /** Set when what the scan found is out of date (at start, and after a setting that changes it): the app scans again. */
    @Volatile var wantScan = true

    /** Junk paths you unticked one by one; they stay unticked when the list is scanned again. */
    val unticked: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun scan(ctx: Context) {
        if (scanning || cleaning) return
        val app = ctx.applicationContext
        wantScan = false
        val cancel = AtomicBoolean()
        scanCancel = cancel
        val walker = Walker(cancel = cancel)
        scanProgress = walker.progress
        scanError = null
        changed()
        ticking { scanning }
        background("scan") {
            try {
                rules(app)
                val prefs = Prefs(app)
                val volumes = Storage.volumes(app)
                val scanner = Scanner(
                    volumes, Guard(volumes.map { it.path }, prefs.exclusions), clutter, appJunk, Apps.installed(app),
                    { path -> Apps.apkInfo(app, path) },
                    Scanner.Options(riskyLeftovers = prefs.riskyLeftovers, oldDownloadDays = prefs.oldDownloadDays),
                    walker,
                )
                val result = scanner.run()
                if (!cancel.get()) snapshot = result
            } catch (t: Throwable) {
                scanError = t.message ?: t.javaClass.simpleName
                throw t
            } finally {
                scanProgress = null
                main.post { if (wantScan && !cleaning && !scanning) scan(app) }
                changed()
            }
        }
    }

    fun stopScan() {
        scanCancel.set(true)
    }

    /** The junk that's ticked: the ticked kinds, less what you unticked one by one. */
    fun selected(ctx: Context, snap: Snapshot? = snapshot): List<Item> {
        val s = snap ?: return emptyList()
        val prefs = Prefs(ctx)
        return s.found.filter { prefs.ticked(it.cat) }.flatMap { f -> f.items.filter { it.path !in unticked } }
    }

    fun selectedBytes(ctx: Context): Long = selected(ctx).sumOf { it.size }

    /** The safe kinds only, all of them (Home's one-tap clean). */
    fun safeJunk(snap: Snapshot? = snapshot): List<Item> =
        snap?.found?.filter { it.cat.safe }?.flatMap { f -> f.items.filter { it.path !in unticked } }.orEmpty()

    // ------------------------------------------------------------------ cleaning

    @Volatile var cleaning = false
    @Volatile var cleanDone = 0
    @Volatile var cleanTotal = 0
    @Volatile var lastReport: Report? = null

    /**
     * Deletes [items] (each checked once more as it goes), then takes what's gone out of what the scan found, so every
     * screen is right at once without scanning again; [done] gets what was freed.
     */
    fun clean(ctx: Context, items: List<Item>, done: (Report) -> Unit = {}) {
        if (cleaning || items.isEmpty()) return
        val app = ctx.applicationContext
        if (scanning) {
            // What a scan finds while files go wouldn't be right: it starts again once they're gone.
            stopScan()
            wantScan = true
        }
        cleaning = true
        cleanDone = 0
        cleanTotal = items.size
        changed()
        ticking { cleaning }
        background("clean") {
            var report = Report.NONE
            var gone: List<Item> = emptyList()
            try {
                report = Deleter(guard(app)).delete(items) { d, _ -> cleanDone = d }
                gone = items.filter { Stat.of(it.path) == null }
                tellMediaIndex(app, gone.map { it.path })
                Prefs(app).freedTotal = Prefs(app).freedTotal + report.freed
                lastReport = report
            } finally {
                main.post {
                    forget(gone)
                    cleaning = false
                    done(report)
                    if (wantScan && !scanning) scan(app)
                    changed()
                }
            }
        }
    }

    /**
     * Tells Android's media index what went, as File Explorer and Photo Cleaner do after deleting, so galleries and
     * players don't show what isn't there any more. Android mostly knows already; this makes sure.
     */
    private fun tellMediaIndex(ctx: Context, paths: List<String>) {
        if (paths.isEmpty()) return
        runCatching { MediaScannerConnection.scanFile(ctx, paths.take(2000).toTypedArray(), null, null) }
    }

    /** Takes deleted files and folders out of the scan: out of the lists, and their sizes out of every folder above. */
    private fun forget(gone: List<Item>) {
        val s = snapshot ?: return
        if (gone.isEmpty()) return
        val trees = HashSet<String>()
        val files = HashSet<String>()
        var bytes = 0L
        var count = 0
        for (it in gone) if (it.kind == Item.FILE) files += it.path else trees += it.path
        for (it in gone) {
            // What lies in another deleted folder was counted with it.
            if (ancestorIn(it.path, trees, self = false)) continue
            val d = if (it.kind == Item.FILE) null else s.dirs[it.path]
            val size = d?.total ?: it.size
            val n = d?.totalFiles ?: if (it.kind == Item.FILE) 1 else 0
            bytes += size
            count += n
            var p = it.path.substringBeforeLast('/', "")
            while (p.isNotEmpty()) {
                val up = s.dirs[p] ?: break
                up.total = (up.total - size).coerceAtLeast(0)
                up.totalFiles = (up.totalFiles - n).coerceAtLeast(0)
                p = p.substringBeforeLast('/', "")
            }
        }
        fun goneItem(path: String) = path in files || ancestorIn(path, trees, self = true)
        val dirs = if (trees.isEmpty()) s.dirs else s.dirs.filterKeys { !ancestorIn(it, trees, self = true) }
        val found = s.found.mapNotNull { f -> f.items.filterNot { goneItem(it.path) }.takeIf { it.isNotEmpty() }?.let { Found(f.cat, it) } }
        snapshot = Snapshot(s.volumes, dirs, found, s.large.filterNot { goneItem(it.path) }, (s.files - count).coerceAtLeast(0),
            (s.bytes - bytes).coerceAtLeast(0), s.tookMs, s.at)
        unticked.removeAll { goneItem(it) }
    }

    /** Whether [path] (or, with [self], the path itself) lies in one of [trees]. */
    private fun ancestorIn(path: String, trees: Set<String>, self: Boolean): Boolean {
        if (trees.isEmpty()) return false
        var p = if (self) path else path.substringBeforeLast('/', "")
        while (p.isNotEmpty()) {
            if (p in trees) return true
            p = p.substringBeforeLast('/', "")
        }
        return false
    }

    // ------------------------------------------------------------------ identical files

    @Volatile var dupes: DupeResult? = null
    @Volatile var dupeFinder: DupeFinder? = null
    @Volatile var dupeError: String? = null
    private var dupeCancel = AtomicBoolean()

    /** Copies ticked for deleting. */
    val dupeTicked: MutableSet<String> = ConcurrentHashMap.newKeySet()

    val findingDupes: Boolean get() = dupeFinder != null

    fun findDupes(ctx: Context) {
        if (findingDupes) return
        val app = ctx.applicationContext
        val cancel = AtomicBoolean()
        dupeCancel = cancel
        val finder = DupeFinder(Storage.volumes(app), guard(app), Prefs.DUPE_SIZES[Prefs(app).dupeMin], cancel)
        dupeFinder = finder
        dupeError = null
        changed()
        ticking { findingDupes }
        background("dupes") {
            try {
                val r = finder.run()
                if (!cancel.get()) {
                    dupeTicked.clear()
                    // Every copy but the one to keep is ticked.
                    for (g in r.groups) for (f in g.files.drop(1)) dupeTicked += f.path
                    dupes = r
                }
            } catch (t: Throwable) {
                if (!cancel.get()) dupeError = t.message ?: t.javaClass.simpleName
            } finally {
                dupeFinder = null
                changed()
            }
        }
    }

    fun stopDupes() {
        dupeCancel.set(true)
    }

    /**
     * The ticked copies, only from groups where at least one copy stays unticked and still exists unchanged: deleting
     * never leaves you without the file.
     */
    fun dupesToDelete(): List<Item> {
        val r = dupes ?: return emptyList()
        val out = ArrayList<Item>()
        for (g in r.groups) {
            val ticked = g.files.filter { it.path in dupeTicked }
            val kept = g.files.filter { it.path !in dupeTicked }
            if (ticked.isEmpty() || kept.isEmpty()) continue
            val keeperThere = kept.any { k -> Stat.of(k.path)?.let { it.type == Stat.FILE && it.size == k.size } == true }
            if (keeperThere) out += ticked
        }
        return out
    }

    fun cleanDupes(ctx: Context, done: (Report) -> Unit) {
        val items = dupesToDelete()
        clean(ctx, items) { report ->
            val r = dupes
            if (r != null) {
                // Drop what's gone; a group with one copy left isn't a group any more.
                val groups = r.groups.mapNotNull { g ->
                    val left = g.files.filter { Stat.of(it.path) != null }
                    if (left.size > 1) DupeGroup(g.size, left) else null
                }
                dupes = DupeResult(groups, r.filesSeen, r.tookMs, r.at)
                dupeTicked.retainAll(groups.flatMap { g -> g.files.map { it.path } }.toSet())
            }
            done(report)
        }
    }

    // ------------------------------------------------------------------ apps

    @Volatile var apps: List<AppRow>? = null
    @Volatile var appsLoading = false
    /** When [apps] was read (elapsed time). */
    @Volatile var appsAt = 0L

    fun loadApps(ctx: Context) {
        if (appsLoading) return
        val app = ctx.applicationContext
        appsLoading = true
        changed()
        background("apps") {
            try {
                val prefs = Prefs(app)
                apps = Apps.list(app, prefs.systemApps, Storage.hasUsage(app))
                appsAt = android.os.SystemClock.elapsedRealtime()
            } finally {
                appsLoading = false
                changed()
            }
        }
    }

    /** Bytes of junk in a kind, less what was unticked. */
    fun bytesOf(cat: Cat): Long = snapshot?.of(cat)?.items?.filter { it.path !in unticked }?.sumOf { it.size } ?: 0
}
