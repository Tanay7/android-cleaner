package io.github.tanay7.cleaner.ui

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import io.github.tanay7.cleaner.R
import io.github.tanay7.cleaner.core.DupeGroup
import io.github.tanay7.cleaner.core.Fmt
import io.github.tanay7.cleaner.core.Item
import io.github.tanay7.cleaner.sys.Jobs
import io.github.tanay7.cleaner.sys.Prefs

/**
 * Identical files, found byte for byte. In each group every copy but one is ticked: the one kept is the original
 * (in the camera folder or your own folders, the oldest, not named "copy"). A group is never emptied.
 */
class DupesPage(a: MainActivity) : Page(a) {
    private lateinit var listView: ListView
    private val rows = Rows()
    private lateinit var bottom: LinearLayout
    private lateinit var bottomText: TextView
    private lateinit var bottomSub: TextView
    private lateinit var deleteButton: TextView
    private val working by lazy { Working(a) }
    private var groupsShown = 100
    private var version = 0
    private var looking = false
    private var built: Any? = null
    private val prefs = Prefs(a)

    override fun title() = "Duplicates"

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
        deleteButton = Kit.button(a, "Delete", 0) { deleteTicked() }
        bottom.addView(deleteButton)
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
        if (Jobs.findingDupes) a.addAction(R.drawable.ic_close, "Stop looking") { Jobs.stopDupes() }
        else if (Jobs.dupes != null && !Jobs.cleaning) {
            a.addAction(R.drawable.ic_history, "Look again") { Jobs.findDupes(a) }
            a.addAction(R.drawable.ic_select_all, "Tick") { v -> tickMenu(v) }
        }
    }

    override fun scrollToTop() = listView.smoothScrollToPosition(0)

    override fun refresh() {
        view()
        val key = listOf(hasFiles(), Jobs.dupes, Jobs.findingDupes, Jobs.cleaning, Jobs.dupeError, version)
        if (key != built) {
            built = key
            build()
            updateBottom()
        }
        val f = Jobs.dupeFinder
        if (f != null) {
            val p = f.progress
            val total = f.toHash.get()
            if (total > 0) working.set("Comparing files…", "${Fmt.size(f.hashed.get())} of ${Fmt.size(total)} read", f.hashed.get().toFloat() / total) { Jobs.stopDupes() }
            else working.set("Looking for files of the same size…", "${Fmt.count(p.files.get(), "file")} · ${Fmt.size(p.bytes.get())}", -1f) { Jobs.stopDupes() }
        } else if (Jobs.cleaning) {
            working.set("Deleting copies…", "${Fmt.number(Jobs.cleanDone.toLong())} of ${Fmt.count(Jobs.cleanTotal, "copy", "copies")}",
                if (Jobs.cleanTotal > 0) Jobs.cleanDone.toFloat() / Jobs.cleanTotal else -1f, null)
        }
    }

    private fun build() {
        val out = ArrayList<Any>()
        if (!hasFiles()) {
            out += block(accessCard("Lean Cleaner compares your files byte for byte to find copies of photos, videos, music, documents and downloads."), 8, 8)
            rows.set(out)
            return
        }
        if (Jobs.findingDupes || Jobs.cleaning) out += block(working, 4, 12)
        val r = Jobs.dupes
        if (r == null) {
            if (!Jobs.findingDupes) out += block(intro(), 4, 8)
            rows.set(out)
            return
        }
        if (r.groups.isEmpty()) {
            val card = Kit.card(a)
            card.addView(Kit.empty(a, "✨", "No identical files", "Looked at ${Fmt.count(r.filesSeen, "file")}${if (r.minSize > 1) " of ${smallest(r.minSize)} or more" else ""}.", "Look again") { Jobs.findDupes(a) })
            out += block(card, 4, 8)
            out += block(intro(), 4, 8)
            rows.set(out)
            return
        }
        out += block(summary(r.groups.size, r.copies, r.wasted, r.filesSeen), 4, 12)
        for (g in r.groups.take(groupsShown)) {
            addGroup(out, g)
            out += block(View(a), 6, 6)
        }
        if (r.groups.size > groupsShown) {
            out += Entry(title = "Show more groups", subtitle = "${Fmt.count(r.groups.size - groupsShown, "group")} not shown", icon = R.drawable.ic_list,
                tint = col(R.color.text2), onClick = {
                    groupsShown += 200
                    changed()
                })
        }
        rows.set(out)
    }

    /** "100 KB", as Settings name the sizes. */
    private fun smallest(bytes: Long): String =
        Prefs.DUPE_SIZES.indexOf(bytes).takeIf { it >= 0 }?.let { Prefs.DUPE_SIZE_NAMES[it].removeSuffix("+") } ?: Fmt.size(bytes)

    private fun intro(): View = Kit.card(a).apply {
        addView(Kit.glyph(a, R.drawable.ic_copy, Look.ink(a), 44))
        addView(Kit.bold(a, "Find identical files", 18f).apply { setPadding(0, dp(12), 0, dp(4)) })
        addView(Kit.text(a, "Files of the same size are compared by samples, then by a SHA-256 of all their bytes, so only true copies are shown. " +
            "Hidden files and folders (thumbnail caches among them) and protected folders are left out. In each group the original stays: the camera's or your own folders' oldest copy.", 14f, R.color.text2))
        addView(Kit.bold(a, "Smallest file to compare", 14f, R.color.text2).apply { setPadding(0, dp(16), 0, dp(8)) })
        addView(Kit.segmented(a, Prefs.DUPE_SIZE_NAMES, prefs.dupeMin) { prefs.dupeMin = it }, Kit.lp(MATCH, WRAP))
        addView(Kit.button(a, "Find duplicates", 0) { Jobs.findDupes(a) }, Kit.margins(a, MATCH, WRAP, 0, 16, 0, 2))
    }

    private fun summary(groups: Int, copies: Int, wasted: Long, seen: Int): View = Kit.card(a).apply {
        val row = Kit.row(a)
        row.addView(Kit.stat(a, "in copies", Fmt.size(wasted), Look.ink(a)), Kit.weight(1f))
        row.addView(Kit.stat(a, "copies", Fmt.number(copies.toLong()), col(R.color.text)), Kit.weight(1f))
        row.addView(Kit.stat(a, "groups", Fmt.number(groups.toLong()), col(R.color.text)), Kit.weight(1f))
        addView(row)
        addView(Kit.text(a, "From ${Fmt.count(seen, "file")}. Every copy but one is ticked; the one left is kept. Tap a file to tick or untick it.", 13f, R.color.text3).apply {
            setPadding(0, dp(10), 0, 0)
        })
    }

    private fun addGroup(out: ArrayList<Any>, g: DupeGroup) {
        val first = g.files.first()
        val ticked = g.files.count { it.path in Jobs.dupeTicked }
        val allTicked = ticked == g.files.size
        out += Entry(
            title = "${g.files.size} × ${first.name}",
            subtitle = if (allTicked) "Every copy is ticked: untick the one to keep" else "${Fmt.size(g.size)} each",
            value = Fmt.size(g.wasted),
            icon = R.drawable.ic_copy, tint = if (allTicked) col(R.color.danger) else Look.ink(a),
            thumb = if (Thumbs.has(first.name)) first.path else null,
            place = Entry.TOP, strong = true,
        )
        for ((i, f) in g.files.withIndex()) {
            val on = f.path in Jobs.dupeTicked
            out += Entry(
                title = a.where(f.path.substringBeforeLast('/')),
                subtitle = "${f.name} · ${Fmt.age(f.mtime)}",
                icon = R.drawable.ic_folder, tint = col(R.color.text2),
                tick = if (on) Entry.TICK_ON else Entry.TICK_OFF,
                pill = if (!on) "Kept" else null, pillColor = col(R.color.success),
                place = if (i == g.files.size - 1) Entry.BOTTOM else Entry.MID,
                onTick = { toggle(f) }, onClick = { toggle(f) },
                onMore = { v -> a.fileMenu(v, f.path, dir = false) },
            )
        }
    }

    private fun toggle(f: Item) {
        if (!Jobs.dupeTicked.remove(f.path)) Jobs.dupeTicked += f.path
        changed()
    }

    private fun tickMenu(anchor: View) {
        val r = Jobs.dupes ?: return
        a.itemMenu(anchor, listOf(
            "Tick every copy but the original" to {
                Jobs.dupeTicked.clear()
                for (g in r.groups) for (f in g.files.drop(1)) Jobs.dupeTicked += f.path
                changed()
            },
            "Untick everything" to {
                Jobs.dupeTicked.clear()
                changed()
            },
        ))
    }

    private fun changed() {
        version++
        refresh()
    }

    private fun updateBottom() {
        val r = Jobs.dupes
        if (r == null || r.groups.isEmpty() || !hasFiles()) {
            bottom.visibility = View.GONE
            return
        }
        bottom.visibility = View.VISIBLE
        // As DupeGroup.deletable counts them, less its look at the disk (that's done when you delete).
        var n = 0
        var bytes = 0L
        var blocked = 0
        for (g in r.groups) {
            val t = g.files.count { it.path in Jobs.dupeTicked }
            if (t == g.files.size) blocked++ else {
                n += t
                bytes += t * g.size
            }
        }
        bottomText.text = if (n == 0) "Nothing to delete" else "${Fmt.size(bytes)} in ${Fmt.count(n, "copy", "copies")}"
        bottomSub.text = when {
            blocked > 0 -> "${Fmt.count(blocked, "group")} with nothing kept: left alone"
            n == 0 -> "Tick the copies to delete"
            else -> "One copy of each file stays"
        }
        val can = n > 0 && !Jobs.cleaning && !Jobs.findingDupes
        deleteButton.isEnabled = can
        deleteButton.alpha = if (can) 1f else 0.5f
    }

    /** Looks at every copy that stays first (off the main thread), so what it asks about is what goes. */
    private fun deleteTicked() {
        if (looking) return
        looking = true
        Bg.run({ Jobs.dupesToDelete() }) { del ->
            looking = false
            if (!a.isFinishing && !a.isDestroyed) ask(del.orEmpty())
        }
    }

    private fun ask(del: List<Item>) {
        if (del.isEmpty()) {
            a.snack("The copies that would stay are gone or changed: look again")
            return
        }
        val bytes = del.sumOf { it.size }
        a.confirm("Delete ${Fmt.count(del.size, "copy", "copies")}?",
            "${Fmt.size(bytes)}. One copy of every file stays where it is. " + a.binNote(Jobs.binCount(a, del) { true }, del.size), "Delete") {
            if (!Jobs.cleanDupes(a) { a.reportCleaned(it) }) a.snack(MainActivity.BUSY)
        }
    }
}
