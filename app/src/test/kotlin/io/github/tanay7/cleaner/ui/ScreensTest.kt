package io.github.tanay7.cleaner.ui

import android.app.Activity
import android.app.AlertDialog
import android.app.job.JobScheduler
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Insets
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import io.github.tanay7.cleaner.core.AppJunk
import io.github.tanay7.cleaner.core.ApkInfo
import io.github.tanay7.cleaner.core.Cat
import io.github.tanay7.cleaner.core.Clutter
import io.github.tanay7.cleaner.core.DupeFinder
import io.github.tanay7.cleaner.core.DupeGroup
import io.github.tanay7.cleaner.core.DupeResult
import io.github.tanay7.cleaner.core.Fmt
import io.github.tanay7.cleaner.core.Guard
import io.github.tanay7.cleaner.core.Item
import io.github.tanay7.cleaner.core.Scanner
import io.github.tanay7.cleaner.core.Snapshot
import io.github.tanay7.cleaner.core.Stat
import io.github.tanay7.cleaner.core.TestTree
import io.github.tanay7.cleaner.sys.AppRow
import io.github.tanay7.cleaner.sys.Apps
import io.github.tanay7.cleaner.sys.AutoClean
import io.github.tanay7.cleaner.sys.Jobs
import io.github.tanay7.cleaner.sys.Prefs
import io.github.tanay7.cleaner.sys.Storage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File

/**
 * The app's screens on a phone whose storage is a temporary folder filled like a real one (sparse files: sizes without
 * the bytes), scanned by the real scanner. Every screen is drawn to docs/screenshots, and a clean is run for real.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w392dp-h852dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreensTest {
    private lateinit var t: TestTree
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        t = TestTree()
        fill(t)
        Storage.forceFiles = true
        Storage.forceUsage = true
        Storage.forceVolumes = listOf(t.volume())
        Storage.forceSpace = longArrayOf(256_000_000_000, 97_400_000_000)
        Apps.forceInstalled = INSTALLED
        Apps.forceApkInfo = APK
        // The pretend photos and videos hold no pictures, and decoding them on the thumbnail threads before anything
        // is drawn can bring Robolectric's native layer down.
        Thumbs.off = true
        Jobs.wantScan = false
        Jobs.lastReport = null
        Jobs.unticked.clear()
        Jobs.dupeTicked.clear()
        Jobs.snapshot = scan()
        Jobs.dupes = dupes()
        for (g in Jobs.dupes!!.groups) for (f in g.files.drop(1)) Jobs.dupeTicked += f.path
        Jobs.apps = apps()
        Jobs.appsAt = SystemClock.elapsedRealtime()
        ctx.getSharedPreferences("cleaner", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        t.close()
        Storage.forceFiles = null
        Storage.forceUsage = null
        Storage.forceVolumes = null
        Storage.forceSpace = null
        Apps.forceInstalled = null
        Apps.forceApkInfo = null
        Thumbs.off = false
        Jobs.snapshot = null
        Jobs.dupes = null
        Jobs.apps = null
    }

    // ------------------------------------------------------------------ a phone's storage

    private fun fill(t: TestTree) {
        val mb = 1_000_000L
        for (i in 1..48) t.file("DCIM/Camera/IMG_2026%02d%02d_1%05d.jpg".format(1 + i % 12, 1 + i % 28, i), (2.4 * mb + i * 61_000).toLong(), daysAgo = i * 6)
        for (i in 1..5) t.file("DCIM/Camera/VID_20260${i}14_18${i}210.mp4", 180 * mb + i * 37 * mb, daysAgo = i * 40)
        for (i in 1..22) t.file("Pictures/Screenshots/Screenshot_2026-0${1 + i % 9}-1${i % 9}.png", 900_000L + i * 13_000, daysAgo = i * 4)
        t.file("Movies/Holiday 2025.mp4", 2_310 * mb, daysAgo = 300)
        t.file("Movies/Concert.mkv", 1_480 * mb, daysAgo = 120)
        for (i in 1..36) t.file("Music/Album ${1 + i / 12}/Track ${i}.flac", 28 * mb + i * 410_000, daysAgo = 500)
        t.file("Documents/Tax return 2025.pdf", 2 * mb, daysAgo = 90)
        t.file("Documents/Lease.pdf", 900_000, daysAgo = 400)
        t.file("Documents/notes/app.log", 1_200, daysAgo = 3)
        t.file("Download/Boarding pass.pdf", 400_000, daysAgo = 4)
        t.file("Download/Map of Lisbon.pdf", 12 * mb, daysAgo = 260)
        t.file("Download/firefox-148.apk", 96 * mb, daysAgo = 30)
        t.file("Download/old-game.xapk", 410 * mb, daysAgo = 410)
        t.file("Download/movie.mp4.crdownload", 236 * mb, daysAgo = 3)
        t.file("Download/Old Stuff/report-final.docx", 3 * mb, daysAgo = 700)
        for (i in 1..30) t.file("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/IMG-2026-WA%04d.jpg".format(i), 210_000L + i * 4_000, daysAgo = i)
        for (i in 1..6) t.file("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video/VID-2026-WA%04d.mp4".format(i), 18 * mb + i * mb, daysAgo = i * 7)
        for (i in 1..12) t.file("Android/media/com.spotify.music/cache/chunk$i", 34 * mb)
        // Junk
        for (i in 1..60) t.file("DCIM/.thumbnails/$i.jpg", 38_000L + i * 300)
        t.file("DCIM/.thumbnails/.thumbdata4--1967290299", 21 * mb)
        t.file("Pictures/.thumbnails/1.jpg", 40_000)
        t.file(".DS_Store", 6_148)
        t.file("Music/Thumbs.db", 18_000)
        t.file("Music/__MACOSX/Album 1/._Track 1.flac", 4_096)
        t.file("LOST.DIR/8812", 3_600_000)
        t.file("Pictures/.trashed-4102444800-IMG_2025.jpg", 3 * mb)
        t.file("tencent/msflogs/com/tencent/mobileqq/MSF.log", 2 * mb)
        t.file("MidasOversea/cache.dat", 140_000)
        t.file(".tlocalcookieid", 40)
        t.file("Notes/empty.txt", 0, daysAgo = 30)
        // Leftovers of removed apps
        t.file("com.removed.game/saves/slot1.dat", 4 * mb)
        t.file("com.removed.game/cache/assets.pak", 148 * mb)
        t.file("Tachiyomi/downloads/One Piece/1105.cbz", 52 * mb)
        t.file("Android/media/com.zhiliaoapp.musically/cache/v.mp4", 220 * mb)
        t.folder("Pictures/Empty album")
        t.folder("Old phone backup/2019/contacts")
    }

    private fun scan(): Snapshot {
        val clutter = File("src/main/assets/clutter.tsv").bufferedReader().useLines { Clutter.parse(it) }
        val junk = File("src/main/assets/appjunk.tsv").bufferedReader().useLines { AppJunk.parse(it) }
        return Scanner(listOf(t.volume()), Guard(listOf(t.root)), clutter, junk, INSTALLED, APK, Scanner.Options(now = t.now)).run()
    }

    private fun dupes(): DupeResult {
        fun item(rel: String) = Stat.of(t.path(rel))!!.let { Item(t.path(rel), it.size, it.mtime) }
        fun copy(from: String, to: String, daysAgo: Int): String {
            t.file(to, File(t.path(from)).length(), daysAgo)
            return to
        }
        val groups = ArrayList<DupeGroup>()
        val photo = "DCIM/Camera/" + File(t.path("DCIM/Camera")).list()!!.sorted().first { it.endsWith(".jpg") }
        groups += DupeGroup(File(t.path(photo)).length(), DupeFinder.orderForKeeping(listOf(item(photo),
            item(copy(photo, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/Sent/IMG-20260311-WA0007.jpg", 2)),
            item(copy(photo, "Pictures/" + photo.substringAfterLast('/').replace(".jpg", " (1).jpg"), 1)))))
        val movie = "Movies/Concert.mkv"
        groups += DupeGroup(File(t.path(movie)).length(), DupeFinder.orderForKeeping(listOf(item(movie), item(copy(movie, "Download/Concert.mkv", 20)))))
        val pdf = "Documents/Tax return 2025.pdf"
        groups += DupeGroup(File(t.path(pdf)).length(), DupeFinder.orderForKeeping(listOf(item(pdf), item(copy(pdf, "Download/Tax return 2025.pdf", 60)))))
        groups.sortByDescending { it.wasted }
        return DupeResult(groups, 214, 1800)
    }

    private fun apps(): List<AppRow> {
        val day = 86_400_000L
        val now = System.currentTimeMillis()
        fun app(pkg: String, label: String, ver: String, app: Long, data: Long, cache: Long, used: Long, system: Boolean = false) =
            AppRow(pkg, label, system, ver).apply { appBytes = app; dataBytes = data; cacheBytes = cache; lastUsed = used }
        return listOf(
            app("com.whatsapp", "WhatsApp", "2.26.4.71", 180_000_000, 2_400_000_000, 310_000_000, now - 3_600_000),
            app("com.spotify.music", "Spotify", "9.1.10", 140_000_000, 1_900_000_000, 620_000_000, now - day),
            app("org.mozilla.firefox", "Firefox", "148.0", 290_000_000, 410_000_000, 160_000_000, now - 2 * day),
            app("com.example.game", "Puzzle Quest", "3.2", 1_100_000_000, 400_000_000, 12_000_000, now - 190 * day),
            app("com.example.bank", "My Bank", "5.0.1", 120_000_000, 40_000_000, 3_000_000, now - 9 * day),
            app("com.example.maps", "Offline Maps", "12.4", 60_000_000, 3_100_000_000, 45_000_000, now - 60 * day),
        )
    }

    // ------------------------------------------------------------------ drawing

    private fun settle() {
        // Folders are read on a thread of their own: wait for it, then let the screen catch up.
        repeat(40) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(15)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun shot(a: Activity, name: String) {
        settle()
        val v: View = a.window.decorView
        val dm = a.resources.displayMetrics
        v.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, dm.widthPixels, dm.heightPixels)
        settle()
        val b = Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        val dir = File(System.getProperty("screenshots.dir") ?: "build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun main(look: Int = Look.KRAFT, accent: Int = Look.TEAL): MainActivity {
        Prefs(ctx).look = look
        Prefs(ctx).accent = accent
        Prefs(ctx).tab = 0
        return Robolectric.buildActivity(MainActivity::class.java).setup().get()
    }

    // ------------------------------------------------------------------ the tests

    @Test
    fun everyScreenInKraftPaper() {
        val a = main()
        shot(a, "1-home")
        a.show(MainActivity.TAB_JUNK)
        (a.pageOf(MainActivity.TAB_JUNK) as JunkPage).focus(Cat.LEFTOVERS)
        shot(a, "2-junk")
        a.show(MainActivity.TAB_DUPES)
        shot(a, "3-duplicates")
        a.show(MainActivity.TAB_FILES)
        shot(a, "4-files")
        a.openLarge()
        shot(a, "5-largest-files")
        a.show(MainActivity.TAB_APPS)
        shot(a, "6-apps")
        val s = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        shot(s, "7-settings")
    }

    @Test
    fun themeAndColours() {
        // Kraft paper with the Teal accent, unless you pick others.
        assertEquals(Look.KRAFT, Prefs(ctx).look)
        assertEquals(Look.TEAL, Prefs(ctx).accent)
        val c = Robolectric.buildActivity(AppearanceActivity::class.java).setup()
        shot(c.get(), "10-appearance")
        val scroll = find(c.get().window.decorView) { it is android.widget.ScrollView } as android.widget.ScrollView
        scroll.scrollTo(0, scroll.getChildAt(0).height)
        shot(c.get(), "11-appearance-accents")
        // Every background and every accent is offered, each with a size of its own and a place of its own on screen
        // (a swatch measured without its height was 0 high: only the selected one, with its check mark, showed).
        val root = c.get().window.decorView
        for ((names, kind) in listOf(Look.NAMES to "background", Look.ACCENT_NAMES to "accent")) {
            val views = names.map { n -> find(root) { it.contentDescription == "$n $kind" && it.isClickable } }
            assertTrue("every $kind is offered", views.all { it != null })
            for ((i, v) in views.withIndex()) assertTrue("${names[i]} $kind: ${v!!.width}x${v.height}", v.width >= Kit.dp(c.get(), 36) && v.height >= Kit.dp(c.get(), 36))
            val places = views.map { v -> IntArray(2).also { v!!.getLocationInWindow(it) }.toList() }
            assertEquals("no $kind on top of another", names.size, places.toSet().size)
        }
        // Another background keeps your accent; its own is a tap away.
        find(root) { it.contentDescription == "Mint background" && it.isClickable }!!.performClick()
        settle()
        assertEquals(17, Prefs(ctx).look)
        assertEquals(Look.TEAL, Prefs(ctx).accent)
        // Any of the 52 accents.
        val again = Robolectric.buildActivity(AppearanceActivity::class.java).setup()
        shot(again.get(), "10-appearance-mint")
        find(again.get().window.decorView) { it.contentDescription == "Cerulean accent" && it.isClickable }!!.performClick()
        settle()
        assertEquals(Look.ACCENT_NAMES.indexOf("Cerulean"), Prefs(ctx).accent)
        assertEquals(17, Prefs(ctx).look)
        Prefs(ctx).accent = Look.TEAL
        val a = main(17)
        shot(a, "12-home-mint")
    }

    private fun find(v: View, test: (View) -> Boolean): View? {
        if (test(v)) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), test)?.let { return it }
        return null
    }

    @Test
    fun walnutTheDarkOne() {
        val a = main(Look.WALNUT)
        shot(a, "8-home-walnut")
        a.show(MainActivity.TAB_JUNK)
        shot(a, "9-junk-walnut")
    }

    @Test
    @Config(qualifiers = "+w900dp-h600dp-land")
    fun startingOnAnotherTab() {
        // Rotating or a new theme makes the screen again on the tab you were on: the other tabs aren't made when the
        // window's insets come, and one made later takes them then (here with the rail, where the page keeps room for
        // the gesture bar).
        Prefs(ctx).look = Look.KRAFT
        Prefs(ctx).tab = MainActivity.TAB_APPS
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle()
        val home = a.pageOf(MainActivity.TAB_HOME)
        assertFalse(home.made)
        val root = a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        root.dispatchApplyWindowInsets(WindowInsets.Builder().setInsets(WindowInsets.Type.systemBars(), Insets.of(0, 0, 0, 48)).build())
        assertEquals(48, a.pageBottomInset)
        a.show(MainActivity.TAB_HOME)
        settle()
        assertTrue(home.made)
        assertEquals(Kit.dp(a, 24) + 48, (home.view() as ViewGroup).getChildAt(0).paddingBottom)
    }

    @Test
    fun withoutAccessItAsks() {
        Storage.forceFiles = false
        val a = main()
        shot(a, "0-first-start")
        a.show(MainActivity.TAB_JUNK)
        settle()
        assertTrue(Jobs.snapshot != null)
    }

    @Test
    fun theScanFoundWhatItShould() {
        val s = Jobs.snapshot!!
        fun has(cat: Cat, rel: String) = s.of(cat)?.items?.any { it.path == t.path(rel) } == true
        assertTrue(has(Cat.THUMBS, "DCIM/.thumbnails/1.jpg"))
        assertTrue(has(Cat.TEMP, "Download/movie.mp4.crdownload"))
        assertTrue(has(Cat.APKS, "Download/firefox-148.apk"))
        assertTrue(has(Cat.OTHER_APKS, "Download/old-game.xapk"))
        assertTrue(has(Cat.LEFTOVERS, "com.removed.game"))
        assertTrue(has(Cat.LEFTOVERS, "MidasOversea"))
        // SD Maid SE marks Tachiyomi's folder as one that holds what you made: it waits until you ask for those.
        assertFalse(has(Cat.LEFTOVERS, "Tachiyomi"))
        assertTrue(has(Cat.LEFTOVERS, "Android/media/com.zhiliaoapp.musically"))
        assertTrue(has(Cat.COMPUTER, ".DS_Store"))
        assertTrue(has(Cat.TRASH, "Pictures/.trashed-4102444800-IMG_2025.jpg"))
        assertTrue(has(Cat.EMPTY, "Pictures/Empty album"))
        assertTrue(has(Cat.EMPTY, "Old phone backup"))
        assertTrue(has(Cat.APP_JUNK, ".tlocalcookieid"))
        // Installed apps' folders and your own files are never offered as junk; what a messenger saved waits for a look.
        val all = s.found.filter { it.cat != Cat.CHAT_MEDIA }.flatMap { f -> f.items.map { it.path } }
        assertFalse(all.any { it.contains("com.whatsapp") || it.contains("com.spotify.music") })
        val chat = s.of(Cat.CHAT_MEDIA)!!.items
        assertEquals(36, chat.size)
        assertEquals(setOf("WhatsApp · Images", "WhatsApp · Videos"), chat.map { it.note }.toSet())
        assertFalse(all.any { it.contains("/DCIM/Camera/") || it.contains("/Documents/") || it.contains("/Music/Album") })
    }

    @Test
    fun cleaningTheSafeJunkFromHome() {
        // A safe kind you unticked in Junk stays, whatever button you press.
        Prefs(ctx).tick(Cat.THUMBS, false)
        val a = main()
        settle()
        val safe = Jobs.safeJunk(ctx).flatMap { it.items }
        val bytes = safe.sumOf { it.size }
        assertTrue(safe.isNotEmpty())
        val kept = Jobs.snapshot!!.found.filter { !it.cat.safe || it.cat == Cat.THUMBS }.flatMap { it.items }
        assertTrue(kept.any { it.path == t.path("DCIM/.thumbnails/1.jpg") })
        // Home's big button asks first…
        val home = a.pageOf(MainActivity.TAB_HOME).view()
        val button = findText(home, "Clean ")
        assertNotNull(button)
        button!!.performClick()
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        assertTrue(dialog.isShowing)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        // …then deletes on a thread of its own and takes what's gone out of the lists.
        val until = System.currentTimeMillis() + 10_000
        while ((Jobs.cleaning || Jobs.lastReport == null) && System.currentTimeMillis() < until) {
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertFalse(Jobs.cleaning)
        assertEquals(bytes, Jobs.lastReport!!.freed)
        for (it in safe) assertNull(it.path, Stat.of(it.path))
        for (it in kept) assertNotNull(it.path, Stat.of(it.path))
        assertTrue(Jobs.safeJunk(ctx).isEmpty())
        assertEquals(bytes, Prefs(ctx).freedTotal)
        // Every safe kind unticked: Home says so, and leads to where they're ticked.
        settle()
        assertNotNull(findText(home, "Open Junk"))
        assertTrue(File(t.path("DCIM/Camera")).list()!!.isNotEmpty())
    }

    private fun waitJobs() {
        val until = System.currentTimeMillis() + 10_000
        do {
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idle()
        } while ((Jobs.cleaning || Jobs.scanning) && System.currentTimeMillis() < until)
        assertFalse(Jobs.cleaning)
    }

    @Test
    fun yourFilesWaitInTheBinUntilYouPutThemBack() {
        val a = main()
        settle()
        val copies = Jobs.dupesToDelete()
        assertTrue(copies.isNotEmpty())
        Jobs.cleanDupes(a) { a.reportCleaned(it) }
        waitJobs()
        // Moved, not freed: each copy is in the bin, listed with where it came from.
        val r = Jobs.lastReport!!
        assertEquals(0L, r.freed)
        assertEquals(copies.sumOf { it.size }, r.binned)
        assertEquals(copies.size, r.inBin.size)
        for (it in copies) assertNull(it.path, Stat.of(it.path))
        for (p in r.inBin) assertTrue(p, p.startsWith(t.path(".LeanCleaner/bin/")))
        val binned = Jobs.snapshot!!.of(Cat.BIN)!!.items
        assertEquals(r.inBin.toSet(), binned.map { it.path }.toSet())
        assertTrue(binned.any { it.note == "From Download · deleted today" })
        assertNotNull("the report offers Undo", find(a.window.decorView) { it is android.widget.TextView && it.text.toString() == "Undo" && it.isClickable })
        a.show(MainActivity.TAB_JUNK)
        (a.pageOf(MainActivity.TAB_JUNK) as JunkPage).focus(Cat.BIN)
        shot(a, "13-bin")
        // Put back: where they were.
        a.putBack(r.inBin)
        waitJobs()
        for (it in copies) assertNotNull(it.path, Stat.of(it.path))
        assertNull(Jobs.snapshot!!.of(Cat.BIN))
        assertTrue(File(t.path(".LeanCleaner/bin")).list()!!.isEmpty())
    }

    @Test
    fun junkIsDeletedForGoodWhateverTheBin() {
        // With the bin off, your own files go for good too.
        Prefs(ctx).binDays = 0
        val a = main()
        settle()
        val copies = Jobs.dupesToDelete()
        Jobs.cleanDupes(a) {}
        waitJobs()
        assertEquals(copies.sumOf { it.size }, Jobs.lastReport!!.freed)
        assertTrue(Jobs.lastReport!!.inBin.isEmpty())
        assertNull(Jobs.snapshot!!.of(Cat.BIN))
    }

    @Test
    fun cleaningOnItsOwn() {
        // Off unless you turn it on; then on a schedule that survives a restart, while the battery isn't low.
        val js = ctx.getSystemService(JobScheduler::class.java)
        AutoClean.schedule(ctx)
        assertNull(js.getPendingJob(AutoClean.JOB_ID))
        Prefs(ctx).autoDays = 7
        AutoClean.schedule(ctx)
        val job = js.getPendingJob(AutoClean.JOB_ID)!!
        assertEquals(7 * 86_400_000L, job.intervalMillis)
        assertTrue(job.isPersisted)
        assertTrue(job.isRequireBatteryNotLow)
        // A run: the safe kinds go, the others stay.
        val safe = Jobs.safeJunk(ctx).flatMap { it.items }
        val risky = Jobs.snapshot!!.found.filter { !it.cat.safe }.flatMap { it.items }
        assertTrue(safe.isNotEmpty())
        // Junk made since the last scan goes too, but the sizes the app showed never counted it: they lose only
        // what they had.
        val dcim = t.path("DCIM")
        val dcimBefore = Jobs.snapshot!!.dirs.getValue(dcim).total
        val knownInDcim = safe.filter { it.path.startsWith("$dcim/") }.sumOf { it.size }
        t.file("DCIM/.thumbnails/new.jpg", 5_000_000)
        assertTrue(Jobs.autoClean(ctx))
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(Jobs.cleaning)
        assertNull(Stat.of(t.path("DCIM/.thumbnails/new.jpg")))
        assertEquals(dcimBefore - knownInDcim, Jobs.snapshot!!.dirs.getValue(dcim).total)
        for (it in safe) assertNull(it.path, Stat.of(it.path))
        for (it in risky) assertNotNull(it.path, Stat.of(it.path))
        assertEquals(safe.sumOf { it.size } + 5_000_000, Prefs(ctx).autoFreed)
        assertTrue(Prefs(ctx).autoLast > 0)
        assertTrue(Jobs.safeJunk(ctx).isEmpty())
        val a = main()
        shot(a, "14-home-after-auto-clean")
        val st = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        shot(st, "15-settings")
        // Down to Deleting: the bin and the automatic cleanup, with when it last ran.
        val scroll = find(st.window.decorView) { it is android.widget.ScrollView } as android.widget.ScrollView
        var v = find(scroll) { it is android.widget.TextView && it.text.toString() == "Bin" }!!
        var y = 0
        while (v !== scroll) {
            y += v.top
            v = v.parent as View
        }
        scroll.scrollTo(0, y - Kit.dp(st, 96))
        assertNotNull(find(scroll) { it is android.widget.TextView && it.text.toString().contains("Last: today, freed ") })
        shot(st, "15-settings-deleting")
        Prefs(ctx).autoDays = 0
        AutoClean.schedule(ctx)
        assertNull(js.getPendingJob(AutoClean.JOB_ID))
    }

    @Test
    fun homeFollowsHowFullThePhoneIs() {
        fun words(a: MainActivity, s: String) = find(a.pageOf(MainActivity.TAB_HOME).view()) { it is android.widget.TextView && it.text.toString() == s }
        val files = Jobs.snapshot!!.dirs.getValue(t.volume().path).total
        val a = main()
        settle()
        assertNotNull(words(a, "${Fmt.size(158_600_000_000)} used"))
        assertNotNull(words(a, Fmt.size(158_600_000_000 - files)))
        // 60 GB freed elsewhere: back on Home, the top and the card below it both say so.
        Storage.forceSpace = longArrayOf(256_000_000_000, 157_400_000_000)
        a.show(MainActivity.TAB_HOME)
        settle()
        assertNotNull(words(a, "${Fmt.size(98_600_000_000)} used"))
        assertNotNull("the card too", words(a, Fmt.size(98_600_000_000 - files)))
        assertNull(words(a, Fmt.size(158_600_000_000 - files)))
        // A new start shows what was known last until Android answers…
        Storage.forceSpace = longArrayOf(0, 0)
        assertNotNull(words(main(), "${Fmt.size(98_600_000_000)} used"))
        // …and with nothing known yet, no made-up zero.
        ctx.getSharedPreferences("cleaner", Context.MODE_PRIVATE).edit().clear().commit()
        val first = main()
        settle()
        assertNull(words(first, "${Fmt.size(0)} used"))
    }

    @Test
    fun homeShowsWhatFillsTheStorage() {
        // The biggest folders at the top of the phone's storage, each opening in Files.
        val a = main()
        settle()
        val home = a.pageOf(MainActivity.TAB_HOME).view()
        for (name in listOf("Movies", "DCIM", "Music")) assertNotNull(name, find(home) { it is android.widget.TextView && it.text.toString() == name })
        (find(home) { it is android.widget.TextView && it.text.toString() == "Movies" }!!.parent as View).performClick()
        settle()
        assertEquals(MainActivity.TAB_FILES, Prefs(ctx).tab)
        assertTrue(a.pageOf(MainActivity.TAB_FILES).canGoBack())
    }

    @Test
    fun madeAgainOnTheTabYouWereOn() {
        // Opened on a tab (as Photo Cleaner opens the app), then moved on, then rotated: still where you moved to.
        val c = Robolectric.buildActivity(MainActivity::class.java, MainActivity.open(ctx, MainActivity.TAB_JUNK)).setup()
        assertEquals(MainActivity.TAB_JUNK, Prefs(ctx).tab)
        c.get().show(MainActivity.TAB_FILES)
        c.recreate()
        settle()
        assertEquals(MainActivity.TAB_FILES, Prefs(ctx).tab)
    }

    @Test
    fun largeFilesStayTickedWhenTheScreenIsMadeAgain() {
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        settle()
        c.get().openLarge()
        settle()
        val box = find(c.get().window.decorView) { it.contentDescription?.startsWith("Not ticked: ") == true }!!
        val name = box.contentDescription.toString().removePrefix("Not ticked: ")
        box.performClick()
        settle()
        assertNotNull(find(c.get().window.decorView) { it.contentDescription == "Ticked: $name" })
        c.recreate()
        settle()
        assertNotNull(find(c.get().window.decorView) { it.contentDescription == "Ticked: $name" })
    }

    @Test
    fun oneCleanupAtATime() {
        val a = main()
        settle()
        Jobs.cleaning = true
        try {
            assertFalse(Jobs.clean(ctx, Jobs.safeJunk(ctx).flatMap { it.items }))
            assertFalse(Jobs.cleanDupes(ctx) {})
            assertFalse(Jobs.putBack(ctx, listOf(t.path("x"))) { _, _ -> })
            // Asked by hand while another runs (one on its own, say): told so, nothing happens.
            a.deleteWithConfirm(listOf(Jobs.safeJunk(ctx).first().items.first()), "it")
            (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            settle()
            assertNotNull(find(a.window.decorView) { it is android.widget.TextView && it.text.toString() == MainActivity.BUSY })
        } finally {
            Jobs.cleaning = false
        }
        assertNotNull(Stat.of(Jobs.safeJunk(ctx).first().items.first().path))
    }

    @Test
    fun theBarsButtonsStayWhileAJobRuns() {
        // A job refreshes the screen four times a second: a button made again under your finger never hears it lift.
        val a = main()
        a.show(MainActivity.TAB_JUNK)
        settle()
        fun button(description: String) = find(a.window.decorView) { it is android.widget.ImageButton && it.contentDescription == description }
        val tick = button("Tick")
        val settings = button("Settings")
        assertNotNull(tick)
        repeat(3) { Jobs.changed() }
        assertSame(tick, button("Tick"))
        assertSame(settings, button("Settings"))
        // Another tab has others.
        a.show(MainActivity.TAB_FILES)
        assertNull(button("Tick"))
        assertNotNull(button("Sort"))
        assertNotNull(button("Settings"))
        // …and while cleaning there's no scan to ask for.
        Jobs.cleaning = true
        try {
            Jobs.changed()
            assertNull(button("Measure again"))
        } finally {
            Jobs.cleaning = false
        }
        Jobs.changed()
        assertNotNull(button("Measure again"))
    }

    @Test
    fun whatGoesToTheBinIsSaidInWords() {
        val a = main()
        assertEquals("It's deleted for good.", a.binNote(0, 1))
        assertEquals("They're deleted for good.", a.binNote(0, 5))
        assertTrue(a.binNote(1, 1).startsWith("It waits in the bin for 1 week"))
        assertTrue(a.binNote(3, 3).startsWith("They wait in the bin for 1 week"))
        assertTrue(a.binNote(1, 5).startsWith("1 file of yours waits in the bin for 1 week"))
        assertTrue(a.binNote(2, 5).startsWith("2 files of yours wait in the bin for 1 week"))
    }

    @Test
    fun usageAccessGivenBringsTheSizesAtOnce() {
        // Read without usage access the apps have no sizes: given it, the list is read again however new it is.
        Storage.forceUsage = false
        val a = main()
        Jobs.apps = listOf(AppRow("com.example.game", "Puzzle Quest", false, "3.2"))
        a.show(MainActivity.TAB_APPS)
        settle()
        assertEquals("com.example.game", Jobs.apps!!.single().pkg)
        Storage.forceUsage = true
        a.onWindowFocusChanged(true)
        settle()
        assertTrue(a.usage)
        assertTrue("read again", Jobs.apps!!.none { it.pkg == "com.example.game" })
    }

    @Test
    fun copiesDeletedElsewhereLeaveTheDuplicates() {
        val a = main()
        settle()
        val pair = Jobs.dupes!!.groups.first { it.files.size == 2 }
        val groups = Jobs.dupes!!.groups.size
        a.deleteWithConfirm(listOf(pair.files[1]), "it", { true })
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        waitJobs()
        assertNull(Stat.of(pair.files[1].path))
        assertEquals(groups - 1, Jobs.dupes!!.groups.size)
        assertFalse(pair.files[1].path in Jobs.dupeTicked)
    }

    @Test
    fun backFromAFolderOfACardTakenOut() {
        val a = main()
        val files = a.pageOf(MainActivity.TAB_FILES)
        a.openFolder("/storage/0A1B-2C3D/DCIM/Camera")
        settle()
        assertTrue(files.canGoBack())
        files.goBack()
        assertFalse("back where the tab starts", files.canGoBack())
    }

    private fun findText(v: View, start: String): View? {
        if (v is android.widget.TextView && v.text.toString().startsWith(start) && v.hasOnClickListeners()) return v
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) findText(v.getChildAt(i), start)?.let { return it }
        return null
    }

    companion object {
        private val INSTALLED = setOf("com.whatsapp", "org.mozilla.firefox", "com.spotify.music", "com.android.chrome")
        private val APK = { p: String -> if (p.endsWith("firefox-148.apk")) ApkInfo("org.mozilla.firefox", "Firefox", true, true) else null }
    }
}
