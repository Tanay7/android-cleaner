package io.github.tanay7.cleaner.ui

import android.view.View
import android.widget.LinearLayout
import android.widget.ListView
import io.github.tanay7.cleaner.R
import io.github.tanay7.cleaner.core.Fmt
import io.github.tanay7.cleaner.sys.AppRow
import io.github.tanay7.cleaner.sys.Apps
import io.github.tanay7.cleaner.sys.Jobs
import io.github.tanay7.cleaner.sys.Prefs
import io.github.tanay7.cleaner.sys.Storage

/** Your apps by size, cache or how long ago you used them: open their page in Settings, or uninstall them. */
class AppsPage(a: MainActivity) : Page(a) {
    private lateinit var listView: ListView
    private val rows = Rows()
    private var built: Any? = null
    private var version = 0
    private val prefs = Prefs(a)

    override fun title() = "Apps"

    override fun make(): View {
        listView = list()
        listView.adapter = rows
        return listView
    }

    override fun insets() {
        listView.setPadding(dp(16), dp(4), dp(16), dp(24) + a.pageBottomInset)
    }

    override fun actions(bar: LinearLayout) {
        // Without usage access there's nothing to sort by but the name, which is how the list is then.
        if (Storage.hasUsage(a)) a.addAction(bar, R.drawable.ic_sort, "Sort") { v ->
            a.itemMenu(v, SORTS.mapIndexed { i, s -> s to { prefs.appSort = i; changed() } })
        }
    }

    override fun shown() {
        // Sizes change as apps run, and apps come and go: read again when the tab opens (not more than every 20 s).
        if (Jobs.apps == null || android.os.SystemClock.elapsedRealtime() - Jobs.appsAt > 20_000) Jobs.loadApps(a)
    }

    override fun scrollToTop() = listView.smoothScrollToPosition(0)

    override fun refresh() {
        view()
        val key = listOf(Jobs.apps, Jobs.appsLoading && Jobs.apps == null, Storage.hasUsage(a), prefs.appSort, prefs.systemApps, version)
        if (key == built) return
        built = key
        val out = ArrayList<Any>()
        val usage = Storage.hasUsage(a)
        if (!usage) out += block(Kit.card(a).apply {
            addView(Kit.header(a, "See what each app takes"))
            addView(Kit.text(a, "Allow usage access to see each app's size and cache, and when you last used it. Lean Cleaner only reads these numbers.", 14f, R.color.text2))
            addView(Kit.button(a, "Allow usage access", 1) { a.askUsage() }, Kit.margins(a, WRAP, WRAP, 0, 12, 0, 2))
        }, 4, 8)

        val list = Jobs.apps
        if (list == null) {
            out += block(Kit.card(a).apply { addView(Kit.empty(a, "⏳", "Reading your apps…", null)) }, 4, 8)
            rows.set(out)
            return
        }
        val totals = Kit.card(a)
        val stats = Kit.row(a)
        val size = list.sumOf { it.total.coerceAtLeast(0) }
        val cache = list.sumOf { it.cacheBytes.coerceAtLeast(0) }
        stats.addView(Kit.stat(a, "apps", Fmt.number(list.size.toLong()), col(R.color.text)), Kit.weight(1f))
        if (usage) {
            stats.addView(Kit.stat(a, "in all", Fmt.size(size), col(R.color.text)), Kit.weight(1f))
            stats.addView(Kit.stat(a, "in caches", Fmt.size(cache), Look.ink(a)), Kit.weight(1f))
        }
        totals.addView(stats)
        val buttons = Kit.row(a)
        buttons.setPadding(0, dp(12), 0, 0)
        buttons.addView(Kit.button(a, "Clear all caches", 1) { a.clearAppCaches() })
        buttons.addView(Kit.hspace(a, 8))
        buttons.addView(Kit.chip(a, "System apps", prefs.systemApps) {
            prefs.systemApps = !prefs.systemApps
            Jobs.apps = null
            Jobs.loadApps(a)
            changed()
        })
        totals.addView(buttons)
        out += block(totals, 4, 12)

        val now = System.currentTimeMillis()
        // Without usage access there are no sizes or dates to sort by.
        val sorted = when (if (usage) prefs.appSort else SORT_NAME) {
            SORT_CACHE -> list.sortedByDescending { it.cacheBytes }
            SORT_UNUSED -> list.sortedWith(compareBy<AppRow> { if (it.lastUsed > 0) it.lastUsed else 0 }.thenByDescending { it.total })
            SORT_NAME -> list.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
            else -> list.sortedByDescending { it.total }
        }
        val biggest = sorted.maxOfOrNull { it.total }?.coerceAtLeast(1) ?: 1
        for ((i, r) in sorted.withIndex()) {
            val parts = ArrayList<String>()
            if (r.version.isNotEmpty()) parts += "v" + r.version.take(18)
            if (r.cacheBytes > 0) parts += "cache ${Fmt.size(r.cacheBytes)}"
            if (usage) parts += if (r.lastUsed > 0) "used ${Fmt.age(r.lastUsed, now)}" else "not used lately"
            out += Entry(
                title = r.label, subtitle = parts.joinToString(" · "),
                value = if (r.total >= 0) Fmt.size(r.total) else null,
                icon = R.drawable.ic_apps, tint = col(R.color.text2), thumb = "app:" + r.pkg,
                share = if (r.total >= 0 && prefs.appSort == SORT_SIZE) r.total.toFloat() / biggest else -1f,
                pill = if (r.system) "System" else null, pillColor = col(R.color.info),
                place = Entry.place(i, sorted.size),
                onClick = { a.startSafely(Apps.detailsIntent(r.pkg)) },
                onMore = { v -> menu(v, r) },
            )
        }
        rows.set(out)
    }

    private fun menu(anchor: View, r: AppRow) {
        val e = ArrayList<Pair<String, () -> Unit>>()
        a.packageManager.getLaunchIntentForPackage(r.pkg)?.let { launch -> e += "Open" to { a.startSafely(launch) } }
        e += "App info (clear cache or storage)" to { a.startSafely(Apps.detailsIntent(r.pkg)) }
        if (!r.system) e += "Uninstall" to { a.startSafely(Apps.uninstallIntent(r.pkg)) }
        a.itemMenu(anchor, e)
    }

    private fun changed() {
        version++
        refresh()
    }

    companion object {
        const val SORT_SIZE = 0
        const val SORT_CACHE = 1
        const val SORT_UNUSED = 2
        const val SORT_NAME = 3
        val SORTS = listOf("Biggest first", "Biggest cache first", "Least used first", "By name")
    }
}
