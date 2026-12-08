package io.github.tanay7.cleaner.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Outline
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.ThumbnailUtils
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import io.github.tanay7.cleaner.R
import io.github.tanay7.cleaner.sys.Storage
import java.io.File
import java.lang.ref.WeakReference
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** One tab of the main screen. Its view is made once and kept; [refresh] brings it up to date. */
abstract class Page(val a: MainActivity) {
    private var root: View? = null

    abstract fun title(): String
    protected abstract fun make(): View
    abstract fun refresh()

    /** Made on first use, and given the window's insets at once (they may have come before it existed). */
    fun view(): View = root ?: make().also { root = it; insets() }

    /** Whether [view] was made: the window's insets only go to pages that exist. */
    val made: Boolean get() = root != null

    open fun actions(bar: LinearLayout) {}
    open fun shown() {}
    open fun insets() {}
    open fun canGoBack(): Boolean = false
    open fun goBack() {}
    open fun scrollToTop() {}
    open fun save(out: Bundle) {}
    open fun restore(b: Bundle) {}

    protected val c: Context get() = a
    protected fun dp(v: Int) = Kit.dp(a, v)
    protected fun col(res: Int) = a.getColor(res)

    /** A list of card rows, with room at the bottom for the navigation bar and a page's action bar. */
    protected fun list(): ListView = ListView(a).apply {
        divider = null
        dividerHeight = 0
        selector = ColorDrawable(0)
        clipToPadding = false
        isVerticalScrollBarEnabled = true
        scrollBarStyle = View.SCROLLBARS_OUTSIDE_OVERLAY
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        setPadding(dp(16), dp(4), dp(16), dp(24))
        itemsCanFocus = true
    }

    /** The card asking for all files access, when the page can't work without it. */
    protected fun accessCard(why: String): View = Kit.card(a).apply {
        addView(Kit.empty(a, "🔒", "Allow access to your files", why, "Allow access") { a.askAllFiles() })
        addView(Kit.text(a, "Lean Cleaner has no internet access: nothing you have leaves your phone.", 13f, R.color.text3).apply {
            gravity = Gravity.CENTER
            setPadding(dp(8), 0, dp(8), dp(8))
        })
    }

    protected fun hasFiles() = Storage.hasAllFiles()
}

/** Puts a view in a list with space above and below it (lists can't hold margins). */
fun block(v: View, topDp: Int, bottomDp: Int): View = FrameLayout(v.context).apply {
    setPadding(0, Kit.dp(v.context, topDp), 0, Kit.dp(v.context, bottomDp))
    (v.parent as? ViewGroup)?.removeView(v)
    addView(v, FrameLayout.LayoutParams(MATCH, WRAP))
}

/** A row of a list, in a card made of rows. */
class Entry(
    val title: CharSequence,
    val subtitle: CharSequence? = null,
    val value: CharSequence? = null,
    /** A drawable for the round icon on the left (0: none). */
    val icon: Int = 0,
    /** The icon's colour (a colour, not a resource). */
    val tint: Int = 0,
    /** A picture, video or app to show in place of the icon: a file path, or "app:" and a package. */
    val thumb: String? = null,
    /** null: no tick box; [TICK_ON], [TICK_OFF] or [TICK_SOME]. */
    val tick: Int? = null,
    val place: Int = SINGLE,
    val strong: Boolean = false,
    /** A small note in place of a row (what a kind of junk is). */
    val note: Boolean = false,
    /** A share of something (0..1) as a thin bar under the text, or -1. */
    val share: Float = -1f,
    val pill: CharSequence? = null,
    val pillColor: Int = 0,
    /** null: no arrow; else whether the rows under it are shown. */
    val expanded: Boolean? = null,
    val onClick: (() -> Unit)? = null,
    val onTick: (() -> Unit)? = null,
    val onMore: ((View) -> Unit)? = null,
    val onLong: ((View) -> Unit)? = null,
) {
    companion object {
        const val TOP = 0
        const val MID = 1
        const val BOTTOM = 2
        const val SINGLE = 3
        const val TICK_OFF = 0
        const val TICK_ON = 1
        const val TICK_SOME = 2

        fun place(i: Int, n: Int): Int = when {
            n == 1 -> SINGLE
            i == 0 -> TOP
            i == n - 1 -> BOTTOM
            else -> MID
        }
    }
}

/** A list's rows: [Entry] rows (recycled) and views of their own (cards, notes). */
class Rows : BaseAdapter() {
    private var rows: List<Any> = emptyList()

    fun set(rows: List<Any>) {
        this.rows = rows
        notifyDataSetChanged()
    }

    override fun getCount() = rows.size
    override fun getItem(position: Int): Any = rows[position]
    override fun getItemId(position: Int) = position.toLong()
    override fun getViewTypeCount() = 1
    override fun getItemViewType(position: Int) = if (rows[position] is Entry) 0 else AbsListView.ITEM_VIEW_TYPE_IGNORE
    override fun areAllItemsEnabled() = false
    override fun isEnabled(position: Int) = false

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val r = rows[position]
        if (r is View) {
            (r.parent as? ViewGroup)?.takeIf { it !== parent }?.removeView(r)
            return r
        }
        val v = convertView as? EntryView ?: EntryView(parent.context)
        v.bind(r as Entry)
        return v
    }
}

/** How an [Entry] looks. */
class EntryView(c: Context) : LinearLayout(c) {
    private val line = View(c)
    private val body = Kit.row(c)
    private val tick = ImageView(c)
    private val iconBox = FrameLayout(c)
    private val icon = ImageView(c)
    private val texts = Kit.column(c)
    private val title = Kit.lines(Kit.text(c, "", 16f), 2)
    private val subtitle = Kit.lines(Kit.text(c, "", 13f, R.color.text3), 3)
    private val pill = Kit.pill(c, "", 0)
    private val bar = Kit.bar(c, 4)
    private val value = Kit.single(Kit.bold(c, "", 14f, R.color.text2))
    private val more = Kit.iconButton(c, R.drawable.ic_more, "More") {}
    private val chevron = Kit.vector(c, R.drawable.ic_chevron_right, c.getColor(R.color.text3), 20)
    private val text1 = c.getColor(R.color.text)
    private val text3 = c.getColor(R.color.text3)
    private var entry: Entry? = null

    init {
        orientation = VERTICAL
        line.setBackgroundColor(c.getColor(R.color.outline))
        addView(line, LayoutParams(MATCH, Kit.dp(c, 0.7f).coerceAtLeast(1)).apply { marginStart = Kit.dp(c, 16); marginEnd = Kit.dp(c, 16) })
        body.setPadding(Kit.dp(c, 14), Kit.dp(c, 9), Kit.dp(c, 4), Kit.dp(c, 9))
        body.minimumHeight = Kit.dp(c, 60)
        addView(body, LayoutParams(MATCH, WRAP))

        tick.scaleType = ImageView.ScaleType.CENTER
        tick.setPadding(Kit.dp(c, 2), Kit.dp(c, 2), Kit.dp(c, 2), Kit.dp(c, 2))
        body.addView(tick, LayoutParams(Kit.dp(c, 40), Kit.dp(c, 40)).apply { marginEnd = Kit.dp(c, 6) })

        icon.scaleType = ImageView.ScaleType.CENTER_CROP
        iconBox.addView(icon, FrameLayout.LayoutParams(MATCH, MATCH))
        iconBox.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, Kit.dp(c, 10).toFloat())
        }
        iconBox.clipToOutline = true
        body.addView(iconBox, LayoutParams(Kit.dp(c, 40), Kit.dp(c, 40)).apply { marginEnd = Kit.dp(c, 12) })

        texts.addView(title)
        texts.addView(subtitle)
        texts.addView(pill, LayoutParams(WRAP, WRAP).apply { topMargin = Kit.dp(c, 4) })
        texts.addView(bar, LayoutParams(MATCH, Kit.dp(c, 4)).apply { topMargin = Kit.dp(c, 6) })
        body.addView(texts, LayoutParams(0, WRAP, 1f))
        value.setPadding(Kit.dp(c, 8), 0, Kit.dp(c, 10), 0)
        body.addView(value)
        body.addView(chevron, LayoutParams(Kit.dp(c, 20), Kit.dp(c, 20)).apply { marginEnd = Kit.dp(c, 8) })
        body.addView(more, LayoutParams(Kit.dp(c, 40), Kit.dp(c, 48)))
        isFocusable = false
    }

    fun bind(e: Entry) {
        entry = e
        val c = context
        setBackgroundResource(when (e.place) {
            Entry.TOP -> R.drawable.bg_row_top
            Entry.MID -> R.drawable.bg_row_mid
            Entry.BOTTOM -> R.drawable.bg_row_bottom
            else -> R.drawable.bg_row_single
        })
        line.visibility = if (e.place == Entry.MID || e.place == Entry.BOTTOM) VISIBLE else GONE

        if (e.tick == null) tick.visibility = GONE else {
            tick.visibility = VISIBLE
            tick.setImageDrawable(TickBox.of(c, e.tick))
            tick.contentDescription = if (e.tick == Entry.TICK_OFF) "Not ticked: ${e.title}" else "Ticked: ${e.title}"
            tick.setBackgroundResource(R.drawable.bg_drawer_item)
            tick.setOnClickListener { e.onTick?.invoke() }
        }

        if (e.thumb != null) {
            iconBox.visibility = VISIBLE
            icon.scaleType = ImageView.ScaleType.CENTER
            icon.imageTintList = android.content.res.ColorStateList.valueOf(e.tint)
            icon.setImageResource(if (e.icon != 0) e.icon else R.drawable.ic_file)
            icon.background = circle(e.tint)
            Thumbs.load(icon, e.thumb, Kit.dp(c, 40))
        } else if (e.icon != 0) {
            Thumbs.forget(icon)
            iconBox.visibility = VISIBLE
            icon.scaleType = ImageView.ScaleType.CENTER
            icon.imageTintList = android.content.res.ColorStateList.valueOf(e.tint)
            icon.setImageResource(e.icon)
            icon.background = circle(e.tint)
        } else {
            Thumbs.forget(icon)
            iconBox.visibility = GONE
        }

        title.text = e.title
        title.typeface = if (e.strong) Kit.medium else android.graphics.Typeface.DEFAULT
        title.textSize = if (e.note) 13f else 16f
        title.setTextColor(if (e.note) text3 else text1)
        title.maxLines = if (e.note) 8 else 2
        subtitle.text = e.subtitle
        subtitle.visibility = if (e.subtitle.isNullOrEmpty()) GONE else VISIBLE
        if (e.pill.isNullOrEmpty()) pill.visibility = GONE else {
            pill.visibility = VISIBLE
            pill.text = e.pill
            pill.setTextColor(e.pillColor)
            (pill.background as? GradientDrawable)?.setColor((e.pillColor and 0x00FFFFFF) or 0x2A000000)
        }
        if (e.share < 0) bar.visibility = GONE else {
            bar.visibility = VISIBLE
            bar.progress = (e.share.coerceIn(0f, 1f) * 1000).toInt().coerceAtLeast(if (e.share > 0) 8 else 0)
        }
        value.text = e.value
        value.visibility = if (e.value.isNullOrEmpty()) GONE else VISIBLE
        if (e.expanded == null) chevron.visibility = GONE else {
            chevron.visibility = VISIBLE
            chevron.rotation = if (e.expanded) 270f else 90f
        }
        if (e.onMore == null) more.visibility = GONE else {
            more.visibility = VISIBLE
            more.contentDescription = "More for ${e.title}"
            more.setOnClickListener { e.onMore.invoke(it) }
        }
        body.setPadding(Kit.dp(c, if (e.tick != null) 6 else 14), Kit.dp(c, if (e.note) 2 else 9), Kit.dp(c, if (e.onMore != null) 4 else 6), Kit.dp(c, 9))
        body.minimumHeight = Kit.dp(c, if (e.note) 0 else 60)

        val click = e.onClick ?: e.onTick
        if (click != null) {
            isClickable = true
            setOnClickListener { click() }
        } else {
            setOnClickListener(null)
            isClickable = false
        }
        if (e.onLong != null) setOnLongClickListener { e.onLong.invoke(it); true } else {
            setOnLongClickListener(null)
            isLongClickable = false
        }
    }

    private fun circle(tint: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor((tint and 0x00FFFFFF) or 0x26000000)
    }
}

/** Material style tick boxes, drawn in the app's colours. */
object TickBox {
    fun of(c: Context, state: Int): android.graphics.drawable.Drawable {
        val size = Kit.dp(c, 20)
        val primary = c.getColor(R.color.primary)
        val box = GradientDrawable().apply {
            cornerRadius = Kit.dp(c, 5).toFloat()
            setSize(size, size)
            if (state == Entry.TICK_OFF) setStroke(Kit.dp(c, 2), c.getColor(R.color.text2)) else setColor(primary)
        }
        if (state == Entry.TICK_OFF) return box
        val mark = if (state == Entry.TICK_ON) c.getDrawable(R.drawable.ic_check)!!.mutate() else GradientDrawable().apply {
            setColor(0xFFFFFFFF.toInt())
            cornerRadius = Kit.dp(c, 1).toFloat()
            setSize(Kit.dp(c, 10), Kit.dp(c, 2))
        }
        mark.setTint(c.getColor(R.color.on_primary))
        val layers = android.graphics.drawable.LayerDrawable(arrayOf(box, mark))
        val inset = if (state == Entry.TICK_ON) Kit.dp(c, 2) else 0
        layers.setLayerSize(1, if (state == Entry.TICK_ON) size - 2 * inset else Kit.dp(c, 10), if (state == Entry.TICK_ON) size - 2 * inset else Kit.dp(c, 2))
        layers.setLayerGravity(1, Gravity.CENTER)
        return layers
    }
}

/** Small pictures of photos, videos and apps for list rows: made on two threads, newest first, kept in a small cache. */
object Thumbs {
    private val main = Handler(Looper.getMainLooper())
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 32).toInt().coerceIn(4 shl 20, 24 shl 20)) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val failed = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

    /** Last in, first out: what's on screen now is made before what scrolled past. */
    private val pool = ThreadPoolExecutor(2, 2, 20, TimeUnit.SECONDS, object : LinkedBlockingDeque<Runnable>() {
        override fun offer(e: Runnable) = offerFirst(e)
    }) { r -> Thread(r, "thumbs").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }.apply { allowCoreThreadTimeOut(true) }

    private val IMAGE = setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "bmp", "avif", "dng")
    private val VIDEO = setOf("mp4", "mkv", "webm", "3gp", "mov", "avi", "m4v", "ts")

    fun isImage(name: String) = name.substringAfterLast('.', "").lowercase() in IMAGE
    fun isVideo(name: String) = name.substringAfterLast('.', "").lowercase() in VIDEO
    fun has(name: String) = isImage(name) || isVideo(name) || name.endsWith(".apk", ignoreCase = true)

    fun forget(v: ImageView) {
        v.setTag(R.id.thumb, null)
    }

    /** For the screen tests, whose pretend files hold no pictures: nothing is decoded. */
    @Volatile var off = false

    fun load(v: ImageView, key: String, px: Int) {
        v.setTag(R.id.thumb, key)
        if (off) return
        cache.get(key)?.let { show(v, it); return }
        if (key in failed) return
        val ref = WeakReference(v)
        val ctx = v.context.applicationContext
        pool.execute {
            if (ref.get()?.getTag(R.id.thumb) != key) return@execute
            val bmp = runCatching { make(ctx, key, px) }.getOrNull()
            if (bmp == null) {
                failed += key
                return@execute
            }
            cache.put(key, bmp)
            main.post { ref.get()?.takeIf { it.getTag(R.id.thumb) == key }?.let { show(it, bmp) } }
        }
    }

    private fun show(v: ImageView, b: Bitmap) {
        v.imageTintList = null
        v.background = null
        v.scaleType = ImageView.ScaleType.CENTER_CROP
        v.setImageBitmap(b)
    }

    private fun make(ctx: Context, key: String, px: Int): Bitmap? {
        val size = Size(px.coerceAtLeast(64), px.coerceAtLeast(64))
        if (key.startsWith("app:")) {
            val d = ctx.packageManager.getApplicationIcon(key.substring(4))
            return drawableToBitmap(d, px)
        }
        val f = File(key)
        val name = f.name
        return when {
            name.endsWith(".apk", ignoreCase = true) -> {
                val pm = ctx.packageManager
                val info = pm.getPackageArchiveInfo(key, 0)?.applicationInfo ?: return null
                info.sourceDir = key
                info.publicSourceDir = key
                drawableToBitmap(info.loadIcon(pm), px)
            }
            isImage(name) -> ThumbnailUtils.createImageThumbnail(f, size, CancellationSignal())
            isVideo(name) -> ThumbnailUtils.createVideoThumbnail(f, size, CancellationSignal())
            else -> null
        }
    }

    private fun drawableToBitmap(d: android.graphics.drawable.Drawable, px: Int): Bitmap {
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(b)
        d.setBounds(0, 0, px, px)
        d.draw(canvas)
        return b
    }
}

/** Small jobs for the screens, one at a time, off the main thread (reading a folder, say); [done] runs on the main thread. */
object Bg {
    private val main = Handler(Looper.getMainLooper())
    private val pool = ThreadPoolExecutor(1, 1, 20, TimeUnit.SECONDS, java.util.concurrent.LinkedBlockingQueue()) { r ->
        Thread(r, "screens").apply { isDaemon = true }
    }.apply { allowCoreThreadTimeOut(true) }

    fun <T> run(work: () -> T, done: (T?) -> Unit) {
        pool.execute {
            val r = runCatching(work).getOrNull()
            main.post { done(r) }
        }
    }
}

/** A thin progress line with words over it, for a job that runs. */
class Working(c: Context) : LinearLayout(c) {
    val head: TextView = Kit.single(Kit.bold(c, "", 15f))
    val detail: TextView = Kit.single(Kit.text(c, "", 13f, R.color.text3))
    val bar: ProgressBar = Kit.bar(c, 6)
    val stop: TextView = Kit.button(c, "Stop", 2) {}

    init {
        orientation = VERTICAL
        setBackgroundResource(R.drawable.bg_card)
        setPadding(Kit.dp(c, 16), Kit.dp(c, 12), Kit.dp(c, 8), Kit.dp(c, 14))
        val top = Kit.row(c)
        val words = Kit.column(c)
        words.addView(head)
        words.addView(detail)
        top.addView(Kit.spinner(c, 22), LayoutParams(Kit.dp(c, 22), Kit.dp(c, 22)).apply { marginEnd = Kit.dp(c, 12) })
        top.addView(words, LayoutParams(0, WRAP, 1f))
        top.addView(stop)
        addView(top)
        addView(bar, LayoutParams(MATCH, Kit.dp(c, 6)).apply { topMargin = Kit.dp(c, 10); marginEnd = Kit.dp(c, 8) })
    }

    /** [fraction] < 0: no measure of how far along it is. */
    fun set(head: String, detail: String, fraction: Float, onStop: (() -> Unit)?) {
        this.head.text = head
        this.detail.text = detail
        bar.isIndeterminate = fraction < 0
        if (fraction >= 0) bar.progress = (fraction * 1000).toInt()
        if (bar.isIndeterminate) bar.indeterminateTintList = android.content.res.ColorStateList.valueOf(context.getColor(R.color.primary))
        stop.visibility = if (onStop == null) View.GONE else View.VISIBLE
        stop.setOnClickListener { onStop?.invoke() }
    }
}
