package io.github.tanay7.cleaner.ui

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import io.github.tanay7.cleaner.R
import io.github.tanay7.cleaner.core.Fmt
import io.github.tanay7.cleaner.core.Guard
import io.github.tanay7.cleaner.core.Item
import io.github.tanay7.cleaner.core.Stat
import io.github.tanay7.cleaner.sys.FileShare
import io.github.tanay7.cleaner.sys.Jobs
import io.github.tanay7.cleaner.sys.Storage
import java.io.File

/**
 * Your storage by size, folder by folder (sizes from the last scan, so nothing is measured twice), and the largest
 * files anywhere. Open, share, protect or delete what you find.
 */
class FilesPage(a: MainActivity) : Page(a) {
    private class Child(val name: String, val path: String, val dir: Boolean, val size: Long, val mtime: Long, val files: Int)

    private lateinit var listView: ListView
    private val rows = Rows()
    private lateinit var bottom: LinearLayout
    private lateinit var bottomText: TextView
    private lateinit var deleteButton: TextView

    private var large = false
    private var path: String? = null
    private var sort = SORT_SIZE
    private var children: List<Child>? = null
    private var closed = false
    private var insetFor: Boolean? = null
    private var loadedFor: String? = null
    private var loadedSnap: Any? = null
    private var loading = 0
    private var built: Any? = null
    private var version = 0
    private val largeTicked = HashSet<String>()
    private val scrollAt = HashMap<String, Int>()
    private var largeShown = 100

    override fun title() = "Files"

    override fun make(): View {
        val frame = FrameLayout(a)
        listView = list()
        listView.adapter = rows
        frame.addView(listView, FrameLayout.LayoutParams(MATCH, MATCH))
        bottom = Kit.row(a)
        bottom.setBackgroundResource(R.drawable.bg_card)
        bottom.elevation = dp(4).toFloat()
        bottom.setPadding(dp(16), dp(10), dp(10), dp(10))
        bottomText = Kit.single(Kit.bold(a, "", 16f))
        bottom.addView(bottomText, Kit.weight(1f))
        deleteButton = Kit.button(a, "Delete", 0) { deleteLarge() }
        bottom.addView(deleteButton)
        frame.addView(bottom, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(dp(12), 0, dp(12), dp(12)) })
        return frame
    }

    override fun insets() {
        (bottom.layoutParams as FrameLayout.LayoutParams).bottomMargin = dp(12) + a.pageBottomInset
        bottom.requestLayout()
        listView.setPadding(dp(16), dp(4), dp(16), dp(if (large) 96 else 24) + a.pageBottomInset)
    }

    override fun actions() {
        if (!hasFiles()) return
        if (!large) a.addAction(R.drawable.ic_sort, "Sort") { v ->
            a.itemMenu(v, listOf(
                "Biggest first" to { setSort(SORT_SIZE) },
                "By name" to { setSort(SORT_NAME) },
                "Newest first" to { setSort(SORT_DATE) },
            ))
        }
        if (!Jobs.scanning && !Jobs.cleaning) a.addAction(R.drawable.ic_history, "Measure again") { Jobs.scan(a) }
    }

    private fun setSort(s: Int) {
        sort = s
        changed()
    }

    fun openAt(p: String) {
        large = false
        path = p
        children = null
        loadedFor = null
        changed()
    }

    fun openLarge() {
        large = true
        changed()
    }

    override fun canGoBack(): Boolean = large || (path != null && path != home())

    override fun goBack() {
        if (large) {
            large = false
        } else {
            val p = path ?: return
            val vols = a.volumes()
            val vol = vols.firstOrNull { p == it.path || p.startsWith(it.path + "/") }
            path = when {
                // On a card that was taken out: back where the tab starts.
                vol == null -> home()
                p == vol.path -> if (vols.size > 1) null else p
                else -> p.substringBeforeLast('/')
            }
        }
        changed()
    }

    override fun scrollToTop() = listView.smoothScrollToPosition(0)

    override fun save(out: Bundle) {
        out.putString("files.path", path)
        out.putBoolean("files.large", large)
        out.putInt("files.sort", sort)
        out.putStringArrayList("files.ticked", ArrayList(largeTicked))
    }

    override fun restore(b: Bundle) {
        path = b.getString("files.path")
        large = b.getBoolean("files.large")
        sort = b.getInt("files.sort", SORT_SIZE)
        largeTicked += b.getStringArrayList("files.ticked").orEmpty()
    }

    /** Where the Files tab starts: the list of volumes, or the phone's storage when there's only that. */
    private fun home(): String? = a.volumes().let { if (it.size == 1) it[0].path else null }

    override fun refresh() {
        view()
        if (path == null) path = home()
        val snap = Jobs.snapshot
        val p = path
        // A folder is read again when it's opened, and after anything was deleted or scanned.
        if (!large && p != null && hasFiles() && (loadedFor != p || loadedSnap !== snap)) load(p)
        val key = listOf(hasFiles(), snap, large, p, children, Jobs.cleaning, sort, version)
        if (key != built) {
            built = key
            build()
            updateBottom()
        }
        if (insetFor != large) {
            insetFor = large
            insets()
        }
    }

    private fun load(p: String) {
        val ticket = ++loading
        val snap = Jobs.snapshot
        // Another folder: its rows only once they're read (the same one, read again, stays as it is meanwhile).
        if (loadedFor != p) children = null
        loadedFor = p
        loadedSnap = snap
        Bg.run({
            val names = File(p).list()
            if (names == null) null else names.mapNotNull { n ->
                val cp = "$p/$n"
                val st = Stat.of(cp) ?: return@mapNotNull null
                val dir = st.type == Stat.DIR
                val d = if (dir) snap?.dirs?.get(cp) else null
                Child(n, cp, dir, if (dir) d?.total ?: -1 else st.size, st.mtime, d?.totalFiles ?: -1)
            }
        }) { list ->
            if (ticket != loading) return@run
            closed = list == null
            children = list.orEmpty()
            refresh()
            // Back in a folder: where you were in it.
            scrollAt.remove(p)?.let { pos -> listView.setSelection(pos) }
        }
    }

    private fun build() {
        val out = ArrayList<Any>()
        if (!hasFiles()) {
            out += block(accessCard("Lean Cleaner shows which folders and files take the most space, so you can decide what to keep."), 8, 8)
            rows.set(out)
            return
        }
        out += block(Kit.segmented(a, arrayOf("Folders", "Largest files"), if (large) 1 else 0) { i ->
            large = i == 1
            changed()
        }, 4, 12)
        if (large) buildLarge(out) else if (path == null) buildVolumes(out) else buildFolder(out, path!!)
        rows.set(out)
    }

    private fun buildVolumes(out: ArrayList<Any>) {
        val vols = a.volumes()
        for ((i, v) in vols.withIndex()) {
            val sp = if (v.removable) Storage.space(v.path) else Storage.space(a)
            val used = sp[0] - sp[1]
            out += Entry(
                title = v.name, subtitle = "${Fmt.size(sp[1])} free of ${Fmt.size(sp[0])}", value = Fmt.size(used),
                icon = R.drawable.ic_storage, tint = Look.ink(a), share = if (sp[0] > 0) used.toFloat() / sp[0] else 0f,
                place = Entry.place(i, vols.size), onClick = { openAt(v.path) },
            )
        }
    }

    private fun buildFolder(out: ArrayList<Any>, p: String) {
        val snap = Jobs.snapshot
        val d = snap?.dirs?.get(p)
        out += block(crumbs(p), 0, 8)
        val head = Kit.card(a)
        val vol = a.volumes().firstOrNull { it.path == p }
        val name = vol?.name ?: p.substringAfterLast('/')
        head.addView(Kit.single(Kit.bold(a, name, 20f)))
        val sub = when {
            d != null -> "${Fmt.size(d.total)} · ${Fmt.count(d.totalFiles, "file")}" + (snap?.let { " · measured ${Fmt.age(it.at)}" } ?: "")
            snap == null && Jobs.scanning -> "Measuring your storage…"
            snap == null -> "Scan to see the size of every folder"
            else -> "Not measured: new since the scan"
        }
        head.addView(Kit.single(Kit.text(a, sub, 13f, R.color.text3)))
        if (snap == null && !Jobs.scanning) head.addView(Kit.button(a, "Measure", 1) { Jobs.scan(a) }, Kit.margins(a, WRAP, WRAP, 0, 10, 0, 0))
        out += block(head, 0, 12)

        val list = children
        when {
            list == null -> out += block(FrameLayout(a).apply {
                addView(Kit.spinner(a, 32), FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER))
                minimumHeight = dp(80)
            }, 8, 8)
            closed -> out += block(Kit.card(a).apply {
                val rel = Guard(a.volumes().map { it.path }).relOf(p)?.lowercase().orEmpty()
                val apps = listOf("android/data", "android/obb").any { rel == it || rel.startsWith("$it/") }
                addView(Kit.empty(a, "🔒", if (apps) "Kept private by Android" else "Can't be read",
                    if (apps) "Android keeps this folder to the apps it belongs to: no other app can look inside." else "Android doesn't let apps read this folder."))
            }, 0, 8)
            list.isEmpty() -> out += block(Kit.card(a).apply { addView(Kit.empty(a, "📂", "Empty folder", null)) }, 0, 8)
            else -> {
                val sorted = when (sort) {
                    SORT_NAME -> list.sortedWith(compareBy<Child> { !it.dir }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
                    SORT_DATE -> list.sortedByDescending { it.mtime }
                    else -> list.sortedWith(compareByDescending<Child> { it.size }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
                }
                val whole = d?.total?.takeIf { it > 0 } ?: sorted.sumOf { it.size.coerceAtLeast(0) }.coerceAtLeast(1)
                for ((i, c) in sorted.withIndex()) out += child(c, whole, Entry.place(i, sorted.size))
            }
        }
    }

    private fun child(c: Child, whole: Long, place: Int): Entry {
        val known = c.size >= 0
        return if (c.dir) Entry(
            title = c.name,
            subtitle = if (c.files >= 0) "${Fmt.count(c.files, "file")}${if (known) " · " + Fmt.percent(c.size, whole) else ""}" else Fmt.age(c.mtime),
            value = if (known) Fmt.size(c.size) else null,
            icon = R.drawable.ic_folder, tint = Look.ink(a),
            share = if (known && sort == SORT_SIZE) c.size.toFloat() / whole else -1f,
            place = place,
            onClick = { remember(); openAt(c.path) },
            onMore = { v -> a.fileMenu(v, c.path, dir = true, delete = true) { reload() } },
        ) else Entry(
            title = c.name,
            subtitle = Fmt.age(c.mtime),
            value = Fmt.size(c.size),
            icon = R.drawable.ic_file, tint = col(R.color.text2),
            thumb = if (Thumbs.has(c.name)) c.path else null,
            share = if (sort == SORT_SIZE) c.size.toFloat() / whole else -1f,
            place = place,
            onClick = { if (!FileShare.open(a, c.path)) a.snack("No app here opens this kind of file") },
            onMore = { v -> a.fileMenu(v, c.path, dir = false, delete = true) { reload() } },
        )
    }

    private fun remember() {
        path?.let { scrollAt[it] = listView.firstVisiblePosition }
    }

    private fun reload() {
        loadedFor = null
        refresh()
    }

    /** "Phone › Android › media": each step opens that folder. */
    private fun crumbs(p: String): View {
        val scroll = HorizontalScrollView(a)
        scroll.isHorizontalScrollBarEnabled = false
        val row = Kit.row(a)
        val vols = a.volumes()
        val vol = vols.firstOrNull { p == it.path || p.startsWith(it.path + "/") }
        val steps = ArrayList<Pair<String, String?>>()
        if (vols.size > 1) steps += "Storage" to null
        if (vol != null) {
            steps += vol.name to vol.path
            var at = vol.path
            if (p != vol.path) for (s in p.substring(vol.path.length + 1).split('/')) {
                at = "$at/$s"
                steps += s to at
            }
        } else steps += p to p
        for ((i, s) in steps.withIndex()) {
            if (i > 0) row.addView(Kit.vector(a, R.drawable.ic_chevron_right, col(R.color.text3), 16))
            val last = i == steps.size - 1
            val t = Kit.bold(a, s.first, 14f, if (last) R.color.text else R.color.text2)
            t.setPadding(dp(8), dp(6), dp(8), dp(6))
            if (!last) Kit.clickable(t) {
                path = s.second
                changed()
            }
            row.addView(t)
        }
        scroll.addView(row)
        scroll.post { scroll.fullScroll(View.FOCUS_RIGHT) }
        return scroll
    }

    private fun buildLarge(out: ArrayList<Any>) {
        val snap = Jobs.snapshot
        if (snap == null) {
            out += block(Kit.card(a).apply {
                addView(Kit.empty(a, "📦", if (Jobs.scanning) "Measuring your storage…" else "Nothing measured yet",
                    "The scan lists your biggest files, 10 MB and up.", if (Jobs.scanning) null else "Scan") { Jobs.scan(a) })
            }, 0, 8)
            return
        }
        val list = snap.large
        if (list.isEmpty()) {
            out += block(Kit.card(a).apply { addView(Kit.empty(a, "✨", "No file of 10 MB or more", null)) }, 0, 8)
            return
        }
        out += block(Kit.text(a, "${Fmt.count(list.size, "file")} of 10 MB or more, biggest first. Tick the ones you don't need.", 13f, R.color.text3).apply {
            setPadding(dp(4), 0, dp(4), 0)
        }, 0, 10)
        val shown = list.take(largeShown)
        val biggest = list.first().size.coerceAtLeast(1)
        for ((i, it) in shown.withIndex()) {
            val on = it.path in largeTicked
            out += Entry(
                title = it.name,
                subtitle = "${a.where(it.path.substringBeforeLast('/'))} · ${Fmt.age(it.mtime)}",
                value = Fmt.size(it.size),
                icon = R.drawable.ic_file, tint = col(R.color.text2),
                thumb = if (Thumbs.has(it.name)) it.path else null,
                tick = if (on) Entry.TICK_ON else Entry.TICK_OFF,
                share = it.size.toFloat() / biggest,
                place = if (i == shown.size - 1 && list.size <= largeShown) Entry.place(i, shown.size) else if (i == 0) Entry.TOP else Entry.MID,
                onTick = { tickLarge(it.path) }, onClick = { tickLarge(it.path) },
                onMore = { v -> a.fileMenu(v, it.path, dir = false, delete = true) },
            )
        }
        if (list.size > largeShown) out += Entry(title = "Show more", subtitle = "${Fmt.count(list.size - largeShown, "file")} not shown",
            icon = R.drawable.ic_list, tint = col(R.color.text2), place = Entry.BOTTOM, onClick = {
                largeShown += 200
                changed()
            })
    }

    private fun tickLarge(p: String) {
        if (!largeTicked.remove(p)) largeTicked += p
        changed()
    }

    private fun updateBottom() {
        val snap = Jobs.snapshot
        val ticked = if (large && snap != null) snap.large.filter { it.path in largeTicked } else emptyList()
        largeTicked.retainAll(snap?.large?.map { it.path }?.toSet().orEmpty())
        if (!large || snap == null || snap.large.isEmpty() || !hasFiles()) {
            bottom.visibility = View.GONE
            return
        }
        bottom.visibility = View.VISIBLE
        bottomText.text = if (ticked.isEmpty()) "Nothing ticked" else "${Fmt.size(ticked.sumOf { it.size })} in ${Fmt.count(ticked.size, "file")}"
        val can = ticked.isNotEmpty() && !Jobs.cleaning
        deleteButton.isEnabled = can
        deleteButton.alpha = if (can) 1f else 0.5f
    }

    private fun deleteLarge() {
        val snap = Jobs.snapshot ?: return
        val items: List<Item> = snap.large.filter { it.path in largeTicked }
        a.deleteWithConfirm(items, if (items.size == 1) items[0].name else "${items.size} large files", { true }) { largeTicked.clear() }
    }

    /** The bar's actions and Back depend on where you are: the whole screen is brought up to date. */
    private fun changed() {
        version++
        if (::listView.isInitialized) a.refresh()
    }

    companion object {
        const val SORT_SIZE = 0
        const val SORT_NAME = 1
        const val SORT_DATE = 2
    }
}
