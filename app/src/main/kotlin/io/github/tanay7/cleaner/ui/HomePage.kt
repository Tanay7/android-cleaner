package io.github.tanay7.cleaner.ui

import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.tanay7.cleaner.R
import io.github.tanay7.cleaner.core.Cat
import io.github.tanay7.cleaner.core.Fmt
import io.github.tanay7.cleaner.core.Snapshot
import io.github.tanay7.cleaner.sys.Jobs
import io.github.tanay7.cleaner.sys.Prefs
import io.github.tanay7.cleaner.sys.Storage
import io.github.tanay7.photocleaner.Bridge

/** How full the phone is, the one-tap clean of safe junk, what fills the storage, and the way to every tool. */
class HomePage(a: MainActivity) : Page(a) {
    private lateinit var scroll: ScrollView
    private lateinit var list: LinearLayout
    private lateinit var ring: RingView
    private lateinit var used: TextView
    private lateinit var of: TextView
    private lateinit var state: TextView
    private lateinit var sub: TextView
    private lateinit var heroBar: android.widget.ProgressBar
    private lateinit var heroButton: TextView
    private lateinit var rest: LinearLayout
    private var built: Any? = null
    private val prefs = Prefs(a)
    private var stateFor: Any? = null
    private var space: LongArray? = prefs.space
    private var spaceAt = 0L
    private var cardsSpace = ""

    override fun title() = "Lean Cleaner"

    override fun make(): View {
        scroll = ScrollView(a)
        scroll.isFillViewport = true
        scroll.clipToPadding = false
        list = Kit.column(a)
        list.setPadding(dp(16), dp(4), dp(16), dp(24))
        scroll.addView(list, FrameLayout.LayoutParams(MATCH, WRAP))
        list.addView(hero(), Kit.lp(MATCH, WRAP))
        rest = Kit.column(a)
        list.addView(rest, Kit.lp(MATCH, WRAP))
        return scroll
    }

    private fun hero(): View {
        val h = Kit.hero(a)
        val top = Kit.row(a)
        ring = RingView(a, 0x40FFFFFF, 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0xD9FFFFFF.toInt())
        top.addView(ring, Kit.lp(dp(104), dp(104)))
        val words = Kit.column(a)
        words.setPadding(dp(18), 0, 0, 0)
        words.addView(Kit.single(Kit.white(a, "Phone storage", 13f, false, 0.85f)))
        used = Kit.single(Kit.white(a, "", 26f, true, 1f))
        Kit.fit(used, 16f)
        words.addView(used)
        of = Kit.lines(Kit.white(a, "", 14f, false, 0.85f), 2)
        words.addView(of)
        top.addView(words, Kit.weight(1f))
        h.addView(top)

        h.addView(View(a).apply { setBackgroundColor(0x33FFFFFF) }, Kit.margins(a, MATCH, 1, 0, 18, 0, 14))
        state = Kit.lines(Kit.white(a, "", 18f, true, 1f), 2)
        h.addView(state)
        sub = Kit.lines(Kit.white(a, "", 13f, false, 0.85f), 3)
        sub.setPadding(0, dp(3), 0, 0)
        h.addView(sub)
        heroBar = Kit.bar(a, 4).apply {
            isIndeterminate = true
            indeterminateTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt())
        }
        h.addView(heroBar, Kit.margins(a, MATCH, Kit.dp(a, 4), 0, 12, 0, 0))
        heroButton = Kit.heroButton(a, "") {}
        h.addView(heroButton, Kit.margins(a, MATCH, WRAP, 0, 16, 0, 0))
        return h
    }

    override fun actions() {
        if (hasFiles() && !Jobs.scanning && !Jobs.cleaning) a.addAction(R.drawable.ic_history, "Scan again") { Jobs.scan(a) }
    }

    override fun scrollToTop() = scroll.smoothScrollTo(0, 0)

    override fun insets() {
        list.setPadding(dp(16), dp(4), dp(16), dp(24) + a.pageBottomInset)
    }

    /** What's ticked may have changed in Junk meanwhile. */
    override fun shown() {
        stateFor = null
    }

    /**
     * {total, free}: as the app last knew it, until Android says it anew; null the very first time. Android takes a while
     * to say how full it is, so it's never asked on the main thread, and not more than once a second while a job
     * refreshes the screen.
     */
    private fun space(): LongArray? {
        val now = SystemClock.elapsedRealtime()
        if (spaceAt == 0L || now - spaceAt > 1000) {
            spaceAt = now
            val app = a.applicationContext
            Bg.run({ Storage.space(app) }) { s ->
                if (s == null || s[0] <= 0) return@run
                // Kept for the next start; once a job is done, not every second while it runs.
                if (!Jobs.scanning && !Jobs.cleaning) prefs.space = s
                if (!s.contentEquals(space)) {
                    space = s
                    refresh()
                }
            }
        }
        return space
    }

    override fun refresh() {
        view()
        heroState()
        val space = space()
        val total = space?.get(0) ?: 0L
        val free = space?.get(1) ?: 0L
        val usedBytes = (total - free).coerceAtLeast(0)
        if (total > 0) {
            ring.set(usedBytes.toFloat() / total, Fmt.percent(usedBytes, total), "used")
            Kit.show(used, "${Fmt.size(usedBytes)} used")
            Kit.show(of, "of ${Fmt.size(total)} · ${Fmt.size(free)} free")
        }

        // The cards below are made again only when there's something new to show (a card replaced under your finger
        // never hears it lift): how full the phone is counts as it's written, and not while a scan or a cleanup runs.
        val snap = Jobs.snapshot
        if (!Jobs.scanning && !Jobs.cleaning) cardsSpace = "${Fmt.size(total)} ${Fmt.size(usedBytes)}"
        val key = listOf(snap, Jobs.dupes, Jobs.apps?.size, prefs.freedTotal, prefs.autoLast, cardsSpace)
        if (key != built) {
            built = key
            rest.removeAllViews()
            if (snap != null) {
                junkCard(snap)
                spaceCard(snap, total, usedBytes)
            }
            tools(snap)
            footer(snap)
        }
    }

    private fun heroState() {
        val snap = Jobs.snapshot
        val key = listOf(hasFiles(), snap, Jobs.cleaning, Jobs.scanning, Jobs.scanError)
        if (key != stateFor) {
            stateFor = key
            buildHero(snap)
            // A job began or ended: how full the phone is has likely changed.
            spaceAt = 0L
        }
        // The one line that moves while a job runs.
        if (hasFiles() && Jobs.cleaning) Kit.show(sub, "${Fmt.number(Jobs.cleanDone.toLong())} of ${Fmt.count(Jobs.cleanTotal, "item")}")
        else if (hasFiles()) Jobs.scanProgress?.let { p -> Kit.show(sub, "${Fmt.count(p.files.get(), "file")} · ${Fmt.size(p.bytes.get())}") }
    }

    private fun buildHero(snap: Snapshot?) {
        heroBar.visibility = View.GONE
        heroButton.visibility = View.VISIBLE
        when {
            !hasFiles() -> {
                state.text = "Find what you don't need"
                sub.text = "Allow access to your files so Lean Cleaner can find junk, leftovers of removed apps, identical files and the biggest files. It has no internet access: nothing leaves your phone."
                heroButton.text = "Allow access"
                heroButton.setOnClickListener { a.askAllFiles() }
            }
            Jobs.cleaning -> {
                state.text = "Cleaning…"
                heroBar.visibility = View.VISIBLE
                heroButton.visibility = View.GONE
            }
            Jobs.scanning -> {
                state.text = "Looking through your storage…"
                heroBar.visibility = View.VISIBLE
                heroButton.text = "Stop"
                heroButton.setOnClickListener { Jobs.stopScan() }
            }
            snap == null -> {
                state.text = if (Jobs.scanError != null) "The scan stopped" else "Ready to look"
                sub.text = Jobs.scanError?.let { "Something went wrong: $it" } ?: "A scan takes a few seconds and only reads."
                heroButton.text = "Scan"
                heroButton.setOnClickListener { Jobs.scan(a) }
            }
            else -> {
                // The safe kinds, as ticked in Junk: what you unticked there stays.
                val safe = Jobs.safeJunk(a, snap)
                val items = safe.sumOf { it.count }
                val bytes = safe.sumOf { it.bytes }
                if (safe.isEmpty() && snap.found.any { it.cat.safe }) {
                    state.text = "Nothing ticked to clean"
                    sub.text = "You unticked the safe junk in Junk. Tick it there to clean it from here."
                    heroButton.text = "Open Junk"
                    heroButton.setOnClickListener { a.show(MainActivity.TAB_JUNK) }
                } else if (safe.isEmpty()) {
                    state.text = "No junk to clean"
                    sub.text = "Nothing safe to delete was found. Have a look at duplicates and large files to free more."
                    heroButton.text = "Find duplicates"
                    heroButton.setOnClickListener { a.show(MainActivity.TAB_DUPES) }
                } else {
                    state.text = "${Fmt.size(bytes)} of junk can go"
                    val kinds = safe.joinToString(", ") { it.cat.title.lowercase() }
                    sub.text = "${Fmt.count(items, "item")}: ${kinds.replaceFirstChar { it.uppercase() }}. Apps make what they need again; nothing you made."
                    heroButton.text = "Clean ${Fmt.size(bytes)}"
                    heroButton.setOnClickListener {
                        a.deleteWithConfirm(Jobs.safeJunk(a).flatMap { it.items }, "the safe junk")
                    }
                }
            }
        }
        heroButton.contentDescription = heroButton.text
    }

    private fun junkCard(snap: Snapshot) {
        val found = snap.found.filter { it.items.isNotEmpty() }.sortedByDescending { it.bytes }
        if (found.isEmpty()) return
        rest.addView(Kit.label(a, "Junk found"))
        val card = Kit.card(a)
        card.setPadding(dp(14), dp(4), dp(14), dp(4))
        for ((i, f) in found.take(5).withIndex()) {
            if (i > 0) card.addView(Kit.divider(a))
            val row = Kit.listRow(a, Kit.glyph(a, iconOf(f.cat), if (f.cat.safe) Look.ink(a) else col(R.color.warning), 36), f.cat.title,
                "${Fmt.count(f.count, "item")} · ${if (f.cat.safe) "safe to clean" else "look first"}", Fmt.size(f.bytes))
            Kit.clickable(row) { a.show(MainActivity.TAB_JUNK); (a.pageOf(MainActivity.TAB_JUNK) as? JunkPage)?.focus(f.cat) }
            card.addView(row)
        }
        if (found.size > 5) {
            card.addView(Kit.divider(a))
            card.addView(Kit.button(a, "See all ${found.size} kinds", 2) { a.show(MainActivity.TAB_JUNK) }, Kit.lp(MATCH, WRAP))
        }
        rest.addView(card, Kit.lp(MATCH, WRAP))
    }

    /** The phone's own storage split: its biggest folders, other files, apps and Android, and what's free. */
    private fun spaceCard(snap: Snapshot, total: Long, usedBytes: Long) {
        val vol = snap.volumes.firstOrNull { !it.removable } ?: return
        val root = snap.dirs[vol.path] ?: return
        if (total <= 0) return
        rest.addView(Kit.label(a, "What fills your storage"))
        val card = Kit.card(a)
        val colors = intArrayOf(col(R.color.primary), col(R.color.info), col(R.color.success), col(R.color.warning))
        val top = root.subdirs.mapNotNull { snap.dirs["${vol.path}/$it"] }.filter { it.total > 0 }.sortedByDescending { it.total }.take(4)
        val other = (root.total - top.sumOf { it.total }).coerceAtLeast(0)
        val system = (usedBytes - root.total).coerceAtLeast(0)
        val parts = ArrayList<Pair<Float, Int>>()
        top.forEachIndexed { i, d -> parts += d.total.toFloat() / total to colors[i] }
        parts += other.toFloat() / total to col(R.color.text3)
        parts += system.toFloat() / total to col(R.color.text2)
        val bar = StackBar(a, col(R.color.track))
        bar.set(parts)
        bar.contentDescription = "Storage: ${Fmt.size(usedBytes)} used of ${Fmt.size(total)}"
        card.addView(bar, Kit.margins(a, MATCH, Kit.dp(a, 14), 0, 4, 0, 10))
        fun legend(color: Int, name: String, size: Long, onClick: (() -> Unit)?) {
            val row = Kit.row(a)
            row.minimumHeight = dp(40)
            row.addView(View(a).apply {
                background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(color) }
            }, Kit.lp(dp(10), dp(10)))
            row.addView(Kit.single(Kit.text(a, name, 15f)), Kit.weight(1f).apply { marginStart = dp(12) })
            row.addView(Kit.text(a, Fmt.size(size), 14f, R.color.text2))
            if (onClick != null) {
                row.addView(Kit.vector(a, R.drawable.ic_chevron_right, col(R.color.text3), 18).apply { (layoutParams as LinearLayout.LayoutParams).marginStart = dp(6) })
                Kit.clickable(row) { onClick() }
            } else row.addView(Kit.hspace(a, 24))
            card.addView(row, Kit.lp(MATCH, WRAP))
        }
        top.forEachIndexed { i, d ->
            legend(colors[i], d.path.substringAfterLast('/'), d.total) { a.openFolder(d.path) }
        }
        legend(col(R.color.text3), "Other files", other) { a.openFolder(vol.path) }
        legend(col(R.color.text2), "Apps and Android", system, null)
        rest.addView(card, Kit.lp(MATCH, WRAP))
    }

    private fun tools(snap: Snapshot?) {
        rest.addView(Kit.label(a, "Tools"))
        val d = Jobs.dupes
        val large = snap?.large.orEmpty()
        val apps = Jobs.apps
        tileRow(
            Tile(R.drawable.ic_copy, "Duplicates", if (d != null) (if (d.copies > 0) "${Fmt.size(d.wasted)} in ${Fmt.count(d.copies, "copy", "copies")}" else "No identical files") else "Find identical files") { a.show(MainActivity.TAB_DUPES) },
            Tile(R.drawable.ic_image, "Photo Cleaner", "Swipe through look-alike and blurry photos") { a.startSafely(Bridge.open(a)) },
        )
        tileRow(
            Tile(R.drawable.ic_file, "Large files", if (large.isNotEmpty()) "Biggest: ${Fmt.size(large.first().size)}" else "The biggest files, biggest first") { a.openLarge() },
            Tile(R.drawable.ic_apps, "Apps", if (apps != null) Fmt.count(apps.size, "app") + ", by size" else "Sizes, caches, unused apps") { a.show(MainActivity.TAB_APPS) },
        )
    }

    private class Tile(val icon: Int, val title: String, val sub: String, val onClick: () -> Unit)

    private fun tileRow(vararg tiles: Tile) {
        val row = Kit.row(a)
        row.gravity = Gravity.TOP
        for ((i, t) in tiles.withIndex()) {
            val card = Kit.card(a)
            card.minimumHeight = dp(132)
            card.addView(Kit.glyph(a, t.icon, Look.ink(a), 40))
            card.addView(Kit.single(Kit.bold(a, t.title, 16f)).apply { setPadding(0, dp(12), 0, dp(2)) })
            card.addView(Kit.lines(Kit.text(a, t.sub, 13f, R.color.text3), 3))
            card.setBackgroundResource(R.drawable.bg_row_single)
            card.setOnClickListener { t.onClick() }
            card.contentDescription = "${t.title}. ${t.sub}"
            row.addView(card, LinearLayout.LayoutParams(0, MATCH, 1f).apply { if (i > 0) marginStart = dp(12) })
        }
        rest.addView(row, Kit.margins(a, MATCH, WRAP, 0, 0, 0, 12))
    }

    private fun footer(snap: Snapshot?) {
        val lines = ArrayList<String>()
        if (prefs.freedTotal > 0) lines += "Freed with Lean Cleaner so far: ${Fmt.size(prefs.freedTotal)}"
        if (prefs.autoLast > 0) lines += "Cleaned on its own ${Fmt.age(prefs.autoLast)}: freed ${Fmt.size(prefs.autoFreed)}"
        if (snap != null) lines += "Last scan: ${Fmt.count(snap.files, "file")} in ${String.format(java.util.Locale.US, "%.1f", snap.tookMs / 1000.0)} s"
        lines += "No internet access: what's on your phone stays there."
        rest.addView(Kit.text(a, lines.joinToString("\n"), 13f, R.color.text3).apply {
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.25f)
            setPadding(dp(8), dp(12), dp(8), dp(8))
        }, Kit.lp(MATCH, WRAP))
    }

    companion object {
        fun iconOf(cat: Cat): Int = when (cat) {
            Cat.APP_JUNK -> R.drawable.ic_broom
            Cat.THUMBS -> R.drawable.ic_image
            Cat.TEMP -> R.drawable.ic_history
            Cat.LOGS -> R.drawable.ic_list
            Cat.COMPUTER -> R.drawable.ic_info
            Cat.APKS, Cat.OTHER_APKS -> R.drawable.ic_download
            Cat.LEFTOVERS -> R.drawable.ic_folder
            Cat.EMPTY -> R.drawable.ic_folder
            Cat.TRASH -> R.drawable.ic_delete
            Cat.LOST -> R.drawable.ic_warning
            Cat.EMPTY_FILES -> R.drawable.ic_file
            Cat.OLD_DOWNLOADS -> R.drawable.ic_download
            Cat.CHAT_MEDIA -> R.drawable.ic_chat
            Cat.BIN -> R.drawable.ic_undo
        }
    }
}
