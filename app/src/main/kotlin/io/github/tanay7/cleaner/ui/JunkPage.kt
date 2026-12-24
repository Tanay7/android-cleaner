package io.github.tanay7.cleaner.ui

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import io.github.tanay7.cleaner.R
import io.github.tanay7.cleaner.core.Cat
import io.github.tanay7.cleaner.core.Fmt
import io.github.tanay7.cleaner.core.Found
import io.github.tanay7.cleaner.core.Item
import io.github.tanay7.cleaner.sys.FileShare
import io.github.tanay7.cleaner.sys.Jobs
import io.github.tanay7.cleaner.sys.Prefs

/** Every kind of junk the scan found, to tick and clean; the safe kinds are ticked, the others wait for a look. */
class JunkPage(a: MainActivity) : Page(a) {
    private lateinit var listView: ListView
    private val rows = Rows()
    private lateinit var bottom: LinearLayout
    private lateinit var bottomText: TextView
    private lateinit var bottomSub: TextView
    private lateinit var cleanButton: TextView
    private val working by lazy { Working(a) }
    private val expanded = HashSet<Cat>()
    private val shown = HashMap<Cat, Int>()
    private var version = 0
    private var built: Any? = null
    private var focus: Cat? = null
    private val prefs = Prefs(a)

    override fun title() = "Junk"

    override fun make(): View {
        val frame = FrameLayout(a)
        listView = list()
        listView.adapter = rows
        frame.addView(listView, FrameLayout.LayoutParams(MATCH, MATCH))

        bottom = Kit.row(a)
        bottom.setBackgroundResource(R.drawable.bg_card)
        bottom.elevation = dp(4).toFloat()
        bottom.setPadding(dp(16), dp(10), dp(10), dp(10))
        val words = Kit.column(a)
        bottomText = Kit.single(Kit.bold(a, "", 16f))
        bottomSub = Kit.single(Kit.text(a, "", 13f, R.color.text3))
        words.addView(bottomText)
        words.addView(bottomSub)
        bottom.addView(words, Kit.weight(1f))
        cleanButton = Kit.button(a, "Clean", 0) { cleanTicked() }
        bottom.addView(cleanButton)
        frame.addView(bottom, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(dp(12), 0, dp(12), dp(12)) })
        return frame
    }

    override fun insets() {
        (bottom.layoutParams as FrameLayout.LayoutParams).bottomMargin = dp(12) + a.pageBottomInset
        bottom.requestLayout()
        listView.setPadding(dp(16), dp(4), dp(16), dp(96) + a.pageBottomInset)
    }

    override fun actions() {
        if (!hasFiles()) return
        if (Jobs.scanning) a.addAction(R.drawable.ic_close, "Stop the scan") { Jobs.stopScan() }
        else if (!Jobs.cleaning) a.addAction(R.drawable.ic_history, "Scan again") { Jobs.scan(a) }
        if (Jobs.snapshot != null && !Jobs.cleaning) a.addAction(R.drawable.ic_select_all, "Tick") { v -> tickMenu(v) }
    }

    override fun scrollToTop() = listView.smoothScrollToPosition(0)

    /** Opens one kind (from Home). */
    fun focus(cat: Cat) {
        expanded += cat
        focus = cat
        version++
        if (::listView.isInitialized) refresh()
    }

    override fun save(out: Bundle) {
        out.putStringArrayList("junk.expanded", ArrayList(expanded.map { it.name }))
    }

    override fun restore(b: Bundle) {
        b.getStringArrayList("junk.expanded")?.forEach { n -> Cat.entries.firstOrNull { it.name == n }?.let { expanded += it } }
    }

    override fun refresh() {
        view()
        val snap = Jobs.snapshot
        val key = listOf(hasFiles(), snap, Jobs.scanning, Jobs.cleaning, Jobs.scanError, version)
        if (key != built) {
            built = key
            build()
            updateBottom()
        }
        if (Jobs.scanning) {
            val p = Jobs.scanProgress
            working.set("Looking through your storage…", if (p == null) "" else "${Fmt.count(p.files.get(), "file")} · ${Fmt.size(p.bytes.get())} · ${Fmt.count(p.folders.get(), "folder")}", -1f) { Jobs.stopScan() }
        } else if (Jobs.cleaning) {
            working.set("Cleaning…", "${Fmt.number(Jobs.cleanDone.toLong())} of ${Fmt.count(Jobs.cleanTotal, "item")}",
                if (Jobs.cleanTotal > 0) Jobs.cleanDone.toFloat() / Jobs.cleanTotal else -1f, null)
        }
    }

    private fun build() {
        val out = ArrayList<Any>()
        val snap = Jobs.snapshot
        if (!hasFiles()) {
            out += block(accessCard("Lean Cleaner looks through your storage for junk: app leftovers, caches, logs, temporary files and more."), 8, 8)
            rows.set(out)
            return
        }
        if (Jobs.scanning || Jobs.cleaning) out += block(working, 4, 12)
        if (snap == null) {
            if (!Jobs.scanning) {
                val card = Kit.card(a)
                card.addView(Kit.empty(a, "🧹", if (Jobs.scanError != null) "The scan stopped" else "Nothing scanned yet",
                    Jobs.scanError?.let { "Something went wrong: $it" } ?: "A scan takes a few seconds. It only reads until you choose what to delete.",
                    "Scan") { Jobs.scan(a) })
                out += block(card, 8, 8)
            }
            rows.set(out)
            return
        }
        val found = snap.found.filter { it.items.isNotEmpty() }
        if (found.isEmpty()) {
            val card = Kit.card(a)
            card.addView(Kit.empty(a, "✨", "No junk found", "Your storage is tidy. Duplicates and large files may still free some space.", "Find duplicates") { a.show(MainActivity.TAB_DUPES) })
            out += block(card, 8, 8)
        } else {
            out += block(tip("Kinds that are safe to clean are ticked for you. Look at the others before you tick them: they may hold things you want."), 4, 12)
            var focusAt = -1
            for (f in found) {
                if (f.cat == focus) focusAt = out.size
                addKind(out, f)
                out += block(View(a), 6, 6)
            }
            focusAt.takeIf { it >= 0 }?.let { at -> listView.post { listView.setSelectionFromTop(at, dp(8)) } }
            focus = null
        }
        out += block(cachesCard(), 4, 8)
        rows.set(out)
    }

    private fun tip(s: String): View = Kit.row(a).apply {
        setBackgroundResource(R.drawable.bg_tip)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        addView(Kit.vector(a, R.drawable.ic_info, col(R.color.text2), 20))
        addView(Kit.text(a, s, 13f, R.color.text2), Kit.weight(1f).apply { marginStart = dp(10) })
    }

    private fun cachesCard(): View = Kit.card(a).apply {
        addView(Kit.header(a, "Apps' own caches"))
        addView(Kit.text(a, "Apps also keep caches that only Android can reach. It can empty the ones in shared storage (Android/data) for every app at once. For the others, open an app from the Apps tab and clear its cache there.", 14f, R.color.text2))
        addView(Kit.button(a, "Clear shared caches", 1) { a.clearAppCaches() }, Kit.margins(a, WRAP, WRAP, 0, 12, 0, 2))
    }

    private fun tickOf(f: Found): Int {
        if (!prefs.ticked(f.cat)) return Entry.TICK_OFF
        val off = f.items.count { it.path in Jobs.unticked }
        return when (off) {
            0 -> Entry.TICK_ON
            f.items.size -> Entry.TICK_OFF
            else -> Entry.TICK_SOME
        }
    }

    private fun addKind(out: ArrayList<Any>, f: Found) {
        val open = f.cat in expanded
        val tick = tickOf(f)
        out += Entry(
            title = f.cat.title,
            subtitle = "${Fmt.count(f.count, "item")} · ${if (f.cat.safe) "safe to clean" else "look first"}",
            value = Fmt.size(f.bytes),
            icon = HomePage.iconOf(f.cat), tint = if (f.cat.safe) Look.ink(a) else col(R.color.warning),
            tick = tick, place = if (open) Entry.TOP else Entry.SINGLE, strong = true, expanded = open,
            onClick = {
                if (!expanded.remove(f.cat)) expanded += f.cat
                changed()
            },
            onTick = { tickKind(f, tick != Entry.TICK_ON) },
        )
        if (!open) return
        out += Entry(title = f.cat.about, place = Entry.MID, note = true)
        val limit = shown[f.cat] ?: 50
        val list = f.items.take(limit)
        val kindTicked = prefs.ticked(f.cat)
        for ((i, it) in list.withIndex()) {
            val last = i == list.size - 1 && f.items.size <= limit
            out += item(f, it, kindTicked && it.path !in Jobs.unticked, if (last) Entry.BOTTOM else Entry.MID)
        }
        if (f.items.size > limit) {
            val more = minOf(200, f.items.size - limit)
            out += Entry(title = "Show $more more", subtitle = "${Fmt.count(f.items.size - limit, "item")} not shown", place = Entry.BOTTOM,
                icon = R.drawable.ic_list, tint = col(R.color.text2), onClick = {
                    shown[f.cat] = limit + more
                    changed()
                })
        }
    }

    private fun item(f: Found, it: Item, ticked: Boolean, place: Int): Entry {
        val dir = it.kind != Item.FILE
        val binned = f.cat == Cat.BIN
        val sub = buildString {
            // What's in the bin says where it came from.
            if (!binned) append(a.where(it.path.substringBeforeLast('/')))
            if (it.note.isNotEmpty()) append(if (isEmpty()) "" else " · ").append(it.note)
            if (it.mtime > 0) append(" · ").append(Fmt.age(it.mtime))
        }
        return Entry(
            title = it.name + if (dir) "/" else "",
            subtitle = sub,
            value = if (it.size > 0 || !dir) Fmt.size(it.size) else null,
            icon = if (dir) R.drawable.ic_folder else R.drawable.ic_file,
            tint = col(R.color.text2),
            thumb = if (!dir && Thumbs.has(it.name)) it.path else null,
            tick = if (ticked) Entry.TICK_ON else Entry.TICK_OFF,
            place = place,
            onTick = { tickItem(f, it, !ticked) },
            onClick = { tickItem(f, it, !ticked) },
            onMore = { v -> if (binned) binMenu(v, it, dir) else a.fileMenu(v, it.path, dir, junk = true) },
        )
    }

    private fun binMenu(anchor: View, it: Item, dir: Boolean) {
        val e = ArrayList<Pair<String, () -> Unit>>()
        e += "Put back" to { a.putBack(listOf(it.path)) }
        if (!dir) e += "Open" to { if (!FileShare.open(a, it.path)) a.snack("No app here opens this kind of file") }
        e += "Delete for good" to { a.deleteWithConfirm(listOf(it), it.name) }
        a.itemMenu(anchor, e)
    }

    private fun tickKind(f: Found, on: Boolean) {
        prefs.tick(f.cat, on)
        Jobs.unticked.removeAll(f.items.map { it.path }.toSet())
        changed()
    }

    /** Ticking one item of a kind that isn't ticked ticks that one only. */
    private fun tickItem(f: Found, it: Item, on: Boolean) {
        if (on) {
            if (!prefs.ticked(f.cat)) {
                prefs.tick(f.cat, true)
                for (o in f.items) if (o !== it) Jobs.unticked += o.path
            }
            Jobs.unticked -= it.path
        } else {
            Jobs.unticked += it.path
            if (f.items.all { o -> o.path in Jobs.unticked }) {
                prefs.tick(f.cat, false)
                Jobs.unticked.removeAll(f.items.map { o -> o.path }.toSet())
            }
        }
        changed()
    }

    private fun tickMenu(anchor: View) {
        val snap = Jobs.snapshot ?: return
        a.itemMenu(anchor, listOf(
            "Tick the safe kinds only" to {
                for (f in snap.found) prefs.tick(f.cat, f.cat.safe)
                Jobs.unticked.clear()
                changed()
            },
            "Tick everything" to {
                for (f in snap.found) prefs.tick(f.cat, true)
                Jobs.unticked.clear()
                changed()
            },
            "Untick everything" to {
                for (f in snap.found) prefs.tick(f.cat, false)
                Jobs.unticked.clear()
                changed()
            },
        ))
    }

    private fun changed() {
        version++
        refresh()
    }

    private fun updateBottom() {
        val snap = Jobs.snapshot
        if (snap == null || !hasFiles() || snap.found.none { it.items.isNotEmpty() }) {
            bottom.visibility = View.GONE
            return
        }
        bottom.visibility = View.VISIBLE
        var n = 0
        var bytes = 0L
        var risky = 0
        for (f in snap.found) if (prefs.ticked(f.cat)) for (it in f.items) if (it.path !in Jobs.unticked) {
            n++
            bytes += it.size
            if (!f.cat.safe) risky++
        }
        bottomText.text = if (n == 0) "Nothing ticked" else "${Fmt.size(bytes)} ticked"
        bottomSub.text = if (n == 0) "Tick what you want to delete" else Fmt.count(n, "item") + if (risky > 0) " · $risky to look at first" else ""
        val can = n > 0 && !Jobs.cleaning
        cleanButton.isEnabled = can
        cleanButton.alpha = if (can) 1f else 0.5f
        cleanButton.text = if (Jobs.cleaning) "Cleaning…" else "Clean"
    }

    private fun cleanTicked() {
        val sel = Jobs.selected(a)
        a.deleteWithConfirm(sel, "the ticked junk")
    }
}
