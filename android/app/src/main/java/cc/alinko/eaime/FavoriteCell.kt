package cc.alinko.eaime

import android.graphics.Bitmap
import android.text.TextUtils
import android.util.LruCache
import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal fun FavoriteEntry.heading() = title.trim().ifEmpty {
    when (category) {
        "image" -> "图片收藏"
        "link" -> "网页链接"
        "text" -> "文字收藏"
        else -> "其他收藏"
    }
}

internal fun FavoriteEntry.whenSaved(): String {
    val stamp = created ?: return ""
    val date = Instant.ofEpochSecond(stamp).atZone(ZoneId.systemDefault())
    val today = LocalDate.now()
    val pattern = when (date.toLocalDate()) {
        today -> "HH:mm"
        today.minusDays(1) -> "昨天 HH:mm"
        else -> if (date.year == today.year) "M月d日" else "yyyy/M/d"
    }
    return date.format(DateTimeFormatter.ofPattern(pattern))
}

/** One outstanding image read, no disk cache. Recycled cells never display a previous
 * item's bitmap and rows scrolled off screen are dropped before requesting data. */
internal class LibraryPhotos(private val host: BrowseFavorites) {
    private val cache = object : LruCache<String, Bitmap>(10 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val queue = linkedMapOf<ImageView, FavoriteEntry>()
    private var epoch = 0
    private var running = false
    fun reset() {
        ++epoch
        cache.evictAll()
        queue.clear()
        running = false
    }
    fun bind(target: ImageView, row: FavoriteEntry) {
        queue.remove(target)
        target.setImageDrawable(null)
        target.tag = row.photo?.sha256
        val photo = row.photo ?: return
        val cached = cache.get(photo.sha256)
        if (cached != null) {
            target.setImageBitmap(cached)
            return
        }
        if (!host.cloud.state.signedIn) return
        queue[target] = row
        target.postDelayed({ if (queue.containsKey(target)) next() },120)
    }

    private fun next() {
        if (host.isDestroyed || !host.hasWindowFocus() || running) return
        while (queue.isNotEmpty()) {
            val (target,row) = queue.entries.first()
            queue.remove(target)
            val photo = row.photo ?: continue
            if (target.tag != photo.sha256 || !target.isShown || !target.getLocalVisibleRect(android.graphics.Rect())) continue
            val cached = cache.get(photo.sha256)
            if (cached != null) {
                target.setImageBitmap(cached)
                continue
            }
            val version = epoch
            running = true
            host.cloud.photo(row.id,photo) { bytes ->
                if (version != epoch || host.isDestroyed) return@photo
                host.worker.execute {
                    val image = runCatching { preview(checkNotNull(bytes),512).bitmap }.getOrNull()
                    host.runOnUiThread {
                        if (version == epoch && !host.isDestroyed) {
                            if (image != null) {
                                cache.put(photo.sha256,image)
                                if (target.tag == photo.sha256) target.setImageBitmap(image)
                            }
                            running = false
                            next()
                        }
                    }
                }
            }
            break
        }
    }
    fun resume() = next()
}

private fun FavoriteEntry.sizeLabel(): String {
    val bytes = photo?.size ?: return ""
    return if (bytes < 1048576) (bytes/1024).coerceAtLeast(1).toString()+" KB"
        else "%.1f MB".format(bytes/1048576.0)
}

internal class CompactCell(private val host: BrowseFavorites) : LinearLayout(host) {
    private val c = host.colors
    private val symbol = Symbol(context,Mark.TEXT,c.primary,20)
    private val picture = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val title = host.txt("",16,c.ink,true)
    private val detail = host.txt("",13,c.quiet)
    private val date = host.txt("",12,c.quiet)
    private val quick = Symbol(context,Mark.COPY,c.quiet,18)
    private var entry: FavoriteEntry? = null
    init {
        orientation = VERTICAL
        val thumb = FrameLayout(context).apply {
            clipToOutline = true
            addView(symbol)
            addView(picture)
        }
        place(host.horizontal().apply {
            place(thumb,40,40,left=15)
            place(host.line(true).apply {
                place(host.horizontal().apply {
                    place(title,0,24,1f)
                    place(date,-2,23,left=5)
                })
                place(detail,h=21,top=3)
            },0,-2,1f,left=12)
            place(quick,48,52,left=2)
        },h=76)
        place(android.view.View(context).apply { setBackgroundColor(c.hairline) },h=1,left=66)
        press(radius=0) {
            val item = entry ?: return@press
            host.hideKeys()
            if (item.photo != null) host.showImage(item) else host.showDetail(item)
        }
        quick.press("复制原文") { entry?.text?.let(host::copyValue) }
    }
    fun bind(row: FavoriteEntry, waiting: Boolean) {
        entry = row
        val value = row.text.orEmpty().trim()
        val heading = row.heading()
        title.text = if (row.category == "link" && value == heading)
            android.net.Uri.parse(value).host ?: heading else heading
        val excerpt = when {
            row.photo != null -> row.photo.extension.uppercase() + "  ·  " + row.sizeLabel()
            value.startsWith(title.text.toString()) -> value.drop(title.text.length).trim()
            else -> value
        }
        val (mark,ink,fill) = when (row.category) {
            "text" -> Triple(Mark.TEXT,c.primary,c.mint)
            "image" -> Triple(Mark.PHOTO,c.purple,c.lilac)
            "link" -> Triple(Mark.LINK,c.blue,c.sky)
            else -> Triple(Mark.BOOK,c.amber,c.wheat)
        }
        (symbol.parent as FrameLayout).background = host.round(fill,12)
        symbol.tone = ink
        symbol.mark = mark
        symbol.invalidate()
        detail.text = listOfNotNull(row.folder,excerpt.take(180).replace('\n',' ').takeIf { it.isNotBlank() })
            .joinToString("  ·  ").ifEmpty { if (row.text != null) "文字收藏" else "其他收藏" }
        date.text = if (waiting) "待同步" else row.whenSaved()
        date.setTextColor(if (waiting) c.amber else c.quiet)
        quick.isClickable = row.text != null
        quick.isFocusable = row.text != null
        quick.contentDescription = if (row.text != null) "复制原文" else null
        quick.mark = if (row.text != null) Mark.COPY else Mark.MORE
        quick.invalidate()
        host.photos.bind(picture,row)
    }
}

internal class FavoriteCell(private val host: BrowseFavorites, private val gallery: Boolean) : LinearLayout(host) {
    private val c = host.colors
    private val type = Symbol(context,Mark.TEXT,c.primary,18)
    private val title = host.txt("",16,c.ink,true)
    private val snippet = host.txt("",15,c.body)
    private val footer = host.txt("",12,c.quiet)
    private val copy = Symbol(context,Mark.COPY,c.quiet,19)
    private val status = host.txt("待同步",12,c.amber,true)
    private val photo = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = host.round(android.graphics.Color.TRANSPARENT,10)
        clipToOutline = true
    }
    private val preview = FrameLayout(context).apply {
        background = host.round(c.field,10)
        clipToOutline = true
        addView(Symbol(context,Mark.PHOTO,c.quiet,28),LayoutParams(-1,-1))
        addView(photo,LayoutParams(-1,-1))
    }
    private val markFolder = Symbol(context, Mark.FOLDER,c.quiet,14)
    private val folder = host.txt("",12,c.quiet)
    private val metadata = host.horizontal().apply {
        place(markFolder,16,20)
        place(folder,0,22,1f,left=4)
        place(status,-2,22)
        place(footer,-2,22,left=9)
    }
    private val head by lazy { host.horizontal().apply {
        place(type,32,32)
        place(title,0,-2,1f,left=10)
        place(copy,46,48)
    } }
    private var bound: FavoriteEntry? = null

    init {
        val pad = host.dp(if (gallery) 8 else 14)
        orientation = VERTICAL
        setPadding(pad,host.dp(8),pad,host.dp(if (gallery) 8 else 11))
        background = host.round(c.surface,17,c.hairline)
        title.paint.isFakeBoldText = true
        snippet.maxLines = 3
        snippet.setLineSpacing(host.dp(3).toFloat(),1f)
        snippet.ellipsize = TextUtils.TruncateAt.END
        press(radius=17) {
            val row = bound ?: return@press
            host.hideKeys()
            if (row.photo != null) host.showImage(row) else host.showDetail(row)
        }
        if (gallery) {
            val screen = resources.configuration.screenWidthDp
            place(preview,h=(screen / (screen/165).coerceIn(2,5) - 36).coerceIn(104,220))
            title.textSize = 14f
            place(title,h=25,left=3,top=5)
            place(metadata,h=22,left=3)
        } else {
            head.minimumHeight = host.dp(48)
            place(head)
            (head.layoutParams as LayoutParams).rightMargin = -host.dp(9)
            place(snippet,top=3)
            place(preview,h=160,top=3)
            place(metadata,h=22,top=10)
            copy.press("复制原文") {
                bound?.text?.let { host.copyValue(it) }
                copy.mark = Mark.CHECK
                copy.tone = c.primary
                copy.invalidate()
                copy.removeCallbacks(restore)
                copy.postDelayed(restore,1300)
            }
        }
    }

    private val restore = Runnable {
        copy.mark = Mark.COPY
        copy.tone = c.quiet
        copy.invalidate()
    }

    private fun highlight(text: String): CharSequence {
        val needle = host.highlight
        if (needle.isEmpty()) return text
        val marked = SpannableString(text)
        var start = text.indexOf(needle, ignoreCase=true)
        while (start >= 0) {
            marked.setSpan(BackgroundColorSpan(c.mint),start,start+needle.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            start = text.indexOf(needle,start+needle.length,true)
        }
        return marked
    }

    fun bind(row: FavoriteEntry, waiting: Boolean) {
        bound = row
        val label = row.heading()
        val value = row.text.orEmpty().trim()
        val first = value.lineSequence().firstOrNull().orEmpty()
        val same = value.isNotEmpty() && (first.startsWith(label) || row.title.isBlank())
        val link = row.category == "link"
        val plain = same && !link
        val heading = when {
            link && same -> runCatching { android.net.Uri.parse(value).host }.getOrNull() ?: "网页链接"
            plain -> first.take(200)
            else -> label
        }
        title.maxLines = if (plain) 3 else 1
        title.paint.isFakeBoldText = !plain || first.length < 22
        title.text = highlight(heading)
        val (symbol,tone,fill) = when (row.category) {
            "image" -> Triple(Mark.PHOTO,c.purple,c.lilac)
            "link" -> Triple(Mark.LINK,c.blue,c.sky)
            "text" -> Triple(Mark.TEXT,c.primary,c.mint)
            else -> Triple(Mark.BOOK,c.amber,c.wheat)
        }
        type.mark = symbol
        type.tone = tone
        type.background = host.round(fill,10)
        type.invalidate()
        status.visibility = if (waiting) VISIBLE else GONE
        footer.text = row.whenSaved()
        val directory = row.folder.orEmpty()
        markFolder.visibility = if (directory.isNotEmpty() && !gallery) VISIBLE else GONE
        folder.text = if (gallery) row.sizeLabel() else directory.ifBlank {
            when (row.category) { "image" -> row.photo?.extension?.uppercase() ?: "图片"
                "text" -> "文字"; "link" -> "链接"; else -> "其他" }
        }
        val body = if (plain)
            value.drop(first.length).trimStart() else value
        val hit = if (host.highlight.isBlank()) -1 else body.indexOf(host.highlight, ignoreCase=true)
        val excerpt = if (hit > 38) "…" + body.drop(hit-14) else body
        snippet.text = highlight(excerpt.take(440))
        snippet.setTextColor(if (link) c.blue else c.body)
        snippet.visibility = if (!gallery && body.isNotEmpty()) VISIBLE else GONE
        copy.visibility = if (row.text != null) VISIBLE else GONE
        val inset = if (plain) host.dp(9) else 0
        title.setPadding(0,inset,if (row.text == null) host.dp(10) else 0,inset)
        copy.removeCallbacks(restore)
        restore.run()
        preview.visibility = if (row.category == "image") VISIBLE else GONE
        host.photos.bind(photo,row)
    }
}
