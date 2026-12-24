package io.github.tanay7.cleaner.sys

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Handler
import android.os.Looper
import io.github.tanay7.cleaner.core.AppJunk
import io.github.tanay7.cleaner.core.Bin
import io.github.tanay7.cleaner.core.Cat
import io.github.tanay7.cleaner.core.Clutter
import io.github.tanay7.cleaner.core.Deleter
import io.github.tanay7.cleaner.core.Found
import io.github.tanay7.cleaner.core.DupeFinder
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

    private fun guard(ctx: Context): Guard = Guard(Storage.volumes(ctx).map { it.path }, Prefs(ctx).exclusions)

    /**
     * Held while the bin changes: the scan's emptying of what waited its days never meets a cleanup moving files in
     * (tidying a holder made a moment before its file moves) or a put back.
     */
    private val binLock = Any()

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
        val app = ctx.applicationContext
        val cancel = AtomicBoolean()
        val walker = Walker(cancel = cancel)
        synchronized(this) {
            if (scanning || cleaning) return
            scanProgress = walker.progress
        }
        wantScan = false
        scanCancel = cancel
        scanError = null
        changed()
        ticking { scanning }
        background("scan") {
            try {
                rules(app)
                val prefs = Prefs(app)
                val volumes = Storage.volumes(app)
                val guard = Guard(volumes.map { it.path }, prefs.exclusions)
                // What has waited its days in the bin goes for good first (a week, if the bin was turned off since).
                val bin = Bin(guard)
                synchronized(binLock) { runCatching { bin.expire(prefs.binDays.takeIf { it > 0 } ?: 7) }.getOrNull() }?.let { r ->
                    if (r.freed > 0) prefs.freedTotal = prefs.freedTotal + r.freed
                }
                val scanner = Scanner(
                    volumes, guard, clutter, appJunk, Apps.installed(app),
                    { path -> Apps.apkInfo(app, path) },
                    Scanner.Options(riskyLeftovers = prefs.riskyLeftovers, oldDownloadDays = prefs.oldDownloadDays),
                    walker, bin,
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

    /**
     * The safe kinds you haven't unticked, less what you unticked one by one, kind by kind: what Home's one-tap clean
     * and the automatic cleanup delete.
     */
    fun safeJunk(ctx: Context, snap: Snapshot? = snapshot): List<Found> {
        val prefs = Prefs(ctx)
        return snap?.found.orEmpty().filter { it.cat.safe && prefs.ticked(it.cat) }
            .mapNotNull { f -> f.items.filter { it.path !in unticked }.takeIf { it.isNotEmpty() }?.let { Found(f.cat, it) } }
    }

    // ------------------------------------------------------------------ cleaning

    @Volatile var cleaning = false
    @Volatile var cleanDone = 0
    @Volatile var cleanTotal = 0
    @Volatile var lastReport: Report? = null

    /**
     * Deletes [items] (each checked once more as it goes), then takes what's gone out of what the scan found, so every
     * screen is right at once without scanning again; [done] gets what was freed. With the bin on, what [mine] picks
     * (by default, junk of the kinds that may hold your files) goes to the bin instead. [check], if given, picks what of
     * [items] still may go, just before (off the main thread: it looks at the disk). False (and [done] isn't called) if
     * there's nothing to delete or another cleanup is running.
     */
    fun clean(
        ctx: Context, items: List<Item>, mine: ((Item) -> Boolean)? = null, check: (() -> List<Item>)? = null,
        done: (Report) -> Unit = {},
    ): Boolean {
        if (items.isEmpty() || !claim()) return false
        val app = ctx.applicationContext
        if (scanning) {
            // What a scan finds while files go wouldn't be right: it starts again once they're gone.
            stopScan()
            wantScan = true
        }
        val toBin = mine ?: yours(snapshot)
        cleanDone = 0
        cleanTotal = items.size
        changed()
        ticking { cleaning }
        background("clean") {
            var report = Report.NONE
            try {
                val g = guard(app)
                val prefs = Prefs(app)
                val bin = Bin(g)
                val binOn = prefs.binDays > 0
                val going = check?.invoke() ?: items
                cleanTotal = going.size
                synchronized(binLock) {
                    report = Deleter(g, bin = bin.takeIf { binOn }, toBin = toBin).delete(going) { d, _ -> cleanDone = d }
                    runCatching { bin.tidy() }
                }
                val gone = going.filter { Stat.of(it.path) == null }
                prefs.freedTotal = prefs.freedTotal + report.freed
                lastReport = report
                // What was left alone isn't what the scan saw any more, a folder may have gone in part, and what's newer
                // than the scan was never counted: look again.
                val at = snapshot?.at ?: 0
                if (report.skipped > 0 || report.failed.isNotEmpty() || going.any { it.mtime > at }) wantScan = true
                forget(gone, report.moved.toHashSet()) { p -> g.rootOf(p)?.let { "$it/${Bin.DIR}" } }
                if (report.inBin.isNotEmpty() || going.any { inBin(it.path) }) snapshot = snapshot?.withBin(bin.items(Storage.volumes(app)))
                tellMediaIndex(app, gone.map { it.path } + report.inBin)
            } finally {
                main.post {
                    cleaning = false
                    done(report)
                    if (wantScan && !scanning) scan(app)
                    changed()
                }
            }
        }
        return true
    }

    /** Takes the right to delete: one cleanup at a time, by hand or on a schedule. */
    @Synchronized
    private fun claim(): Boolean {
        if (cleaning) return false
        cleaning = true
        return true
    }

    /**
     * Cleaning on a schedule, as File Explorer's Storage Sense does (run by [AutoClean] on a thread of its own): a scan
     * on two threads, so the phone stays responsive, then the safe kinds you have ticked go, with the same checks as
     * cleaning by hand, and so does what has waited its days in the bin. Never a kind you have to look at first:
     * nobody looks during an automatic run. False if the app was busy or it was stopped: it's tried again later.
     */
    fun autoClean(ctx: Context, cancel: AtomicBoolean = AtomicBoolean()): Boolean {
        val app = ctx.applicationContext
        if (!Storage.hasAllFiles()) return true
        synchronized(this) {
            if (scanning || cleaning) return false
            cleaning = true
        }
        cleanDone = 0
        cleanTotal = 0
        changed()
        try {
            rules(app)
            val prefs = Prefs(app)
            val volumes = Storage.volumes(app)
            val guard = Guard(volumes.map { it.path }, prefs.exclusions)
            val bin = Bin(guard)
            val expired = synchronized(binLock) { runCatching { bin.expire(prefs.binDays.takeIf { it > 0 } ?: 7) }.getOrDefault(Report.NONE) }
            prefs.freedTotal = prefs.freedTotal + expired.freed
            if (expired.deleted > 0) snapshot = snapshot?.withBin(bin.items(volumes))
            val found = Scanner(
                volumes, guard, clutter, appJunk, Apps.installed(app), { path -> Apps.apkInfo(app, path) },
                Scanner.Options(oldDownloadDays = prefs.oldDownloadDays, largeCount = 0), Walker(threads = 2, cancel = cancel),
            ).run()
            if (cancel.get()) return false
            val items = safeJunk(app, found).flatMap { it.items }
            cleanTotal = items.size
            val report = Deleter(guard, cancel).delete(items) { d, _ -> cleanDone = d }
            val gone = items.filter { Stat.of(it.path) == null }
            // Out of what the app found before, only what it had found: what's new since was never counted there.
            val known = snapshot?.found?.flatMapTo(HashSet()) { f -> f.items.map { it.path } }.orEmpty()
            forget(gone.filter { it.path in known })
            tellMediaIndex(app, gone.map { it.path })
            prefs.freedTotal = prefs.freedTotal + report.freed
            prefs.autoLast = System.currentTimeMillis()
            prefs.autoFreed = report.freed + expired.freed
            return !cancel.get()
        } finally {
            main.post {
                cleaning = false
                if (wantScan && !scanning) scan(app)
                changed()
            }
        }
    }

    /** Whether [path] lies in the bin (what's there goes for good). */
    fun inBin(path: String): Boolean = path.contains("/${Bin.DIR}/", ignoreCase = true)

    /** Your own files among the junk: what's found of the kinds that may hold what you made. */
    private fun yours(snap: Snapshot?): (Item) -> Boolean {
        val paths = HashSet<String>()
        snap?.found?.forEach { f -> if (f.cat.yours) for (it in f.items) paths += it.path }
        return { it.path in paths }
    }

    /** How many of [items] go to the bin rather than for good (0 with the bin off). */
    fun binCount(ctx: Context, items: List<Item>, mine: ((Item) -> Boolean)?): Int {
        if (Prefs(ctx).binDays <= 0) return 0
        val toBin = mine ?: yours(snapshot)
        return items.count { toBin(it) && !inBin(it.path) }
    }

    /** Puts items back from the bin, then scans again so they're counted where they are. False if another cleanup runs. */
    fun putBack(ctx: Context, paths: List<String>, done: (back: Int, failed: Int) -> Unit): Boolean {
        if (paths.isEmpty() || !claim()) return false
        val app = ctx.applicationContext
        cleanDone = 0
        cleanTotal = paths.size
        changed()
        background("put back") {
            val back = ArrayList<String>()
            try {
                val bin = Bin(guard(app))
                synchronized(binLock) {
                    for (p in paths) {
                        runCatching { bin.at(p)?.let { bin.restore(it) } }.getOrNull()?.let { back += it }
                        cleanDone++
                    }
                    runCatching { bin.tidy() }
                }
                // Galleries and players show them again.
                tellMediaIndex(app, back)
            } finally {
                main.post {
                    cleaning = false
                    if (back.isNotEmpty()) {
                        wantScan = true
                        if (!scanning) scan(app)
                    }
                    done(back.size, paths.size - back.size)
                    changed()
                }
            }
        }
        return true
    }

    /**
     * Tells Android's media index what went, as File Explorer's Disk Cleanup does after deleting, so galleries and
     * players don't show what isn't there any more. Android mostly knows already; this makes sure.
     */
    private fun tellMediaIndex(ctx: Context, paths: List<String>) {
        if (paths.isEmpty()) return
        runCatching { MediaScannerConnection.scanFile(ctx, paths.take(2000).toTypedArray(), null, null) }
    }

    /** Takes what was deleted out of what the scan and the duplicates search found ([Snapshot.without]). */
    private fun forget(gone: List<Item>, moved: Set<String> = emptySet(), binOf: (String) -> String? = { null }) {
        snapshot = snapshot?.without(gone, moved, binOf)
        for (i in gone) unticked -= i.path
        dupes?.without(gone)?.let { left ->
            dupes = left
            dupeTicked.retainAll(left.groups.flatMapTo(HashSet()) { g -> g.files.map { it.path } })
        }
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

    /** The ticked copies, less those of a group that would be left without the file (looks at the disk). */
    fun dupesToDelete(): List<Item> = dupes?.groups.orEmpty().flatMap { it.deletable(dupeTicked) }

    /** Deletes [dupesToDelete] (your own files: to the bin, when it's on). False if nothing is ticked or another cleanup runs. */
    fun cleanDupes(ctx: Context, done: (Report) -> Unit): Boolean {
        val ticked = dupes?.groups.orEmpty().flatMap { g -> g.files.filter { it.path in dupeTicked } }
        return clean(ctx, ticked, { true }, check = { dupesToDelete() }, done = done)
    }

    // ------------------------------------------------------------------ apps

    @Volatile var apps: List<AppRow>? = null
    private var appsLoading = false
    /** When [apps] was read (elapsed time). */
    @Volatile var appsAt = 0L

    private var appsAgain = false

    /** Reads the list of apps; once more right after, if it's asked for while it's being read (the first may miss a change). */
    fun loadApps(ctx: Context) {
        if (appsLoading) {
            appsAgain = true
            return
        }
        val app = ctx.applicationContext
        appsLoading = true
        background("apps") {
            try {
                val prefs = Prefs(app)
                apps = Apps.list(app, prefs.systemApps, Storage.hasUsage(app))
                appsAt = android.os.SystemClock.elapsedRealtime()
            } finally {
                main.post {
                    appsLoading = false
                    if (appsAgain) {
                        appsAgain = false
                        loadApps(app)
                    }
                    changed()
                }
            }
        }
    }
}
