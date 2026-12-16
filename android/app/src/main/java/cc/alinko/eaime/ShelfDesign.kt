package cc.alinko.eaime

import android.content.Context
import android.content.res.Configuration
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.*
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.core.graphics.PathParser

internal class ShelfColors(ctx: Context) {
    val night = ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private fun tint(day: Long, dark: Long) = (if (night) dark else day).toInt()
    val surface = tint(0xffffffff, 0xff1e242a)
    val page = tint(0xfff4f6f8, 0xff101418)
    val field = tint(0xfff1f4f6, 0xff2a323a)
    val primary = tint(0xff007664, 0xff63e2c5)
    val cta = tint(0xff007664, 0xff006957)
    val mint = tint(0xffe4f6ef, 0xff163d36)
    val ink = tint(0xff16242e, 0xfff2f6fc)
    val body = tint(0xff43515d, 0xffcfdae1)
    val quiet = tint(0xff64727f, 0xffa4b5c0)
    val hairline = tint(0xffe4e9ee, 0xff303a44)
    val blue = tint(0xff3265c3,0xff93b7ff)
    val sky = tint(0xffe9f0fd,0xff253756)
    val purple = tint(0xff7a51c7,0xffc9b4ff)
    val lilac = tint(0xfff1ebff,0xff3e3059)
    val amber = tint(0xffa36513,0xffffcc7b)
    val wheat = tint(0xfffff2dd,0xff47311b)
    val danger = tint(0xffb3383d, 0xffff9ba0)
}

internal enum class Mark(val data: String) {
    LIST("M3 5H4M9 5H21M3 12H4M9 12H21M3 19H4M9 19H21"),
    CARDS("M4 3H20V10H4ZM4 14H20V21H4Z"),
    GRID("M4 4H10V10H4ZM14 4H20V10H14ZM4 14H10V20H4ZM14 14H20V20H14Z"),
    BOOK("M5 5Q5 3 7 3H17Q19 3 19 5V21L12 16.5L5 21Z"),
    CLOUD("M6 18H5A4 4 0 0 1 4 10.2A7.5 7.5 0 0 1 18.5 9A4.5 4.5 0 0 1 19 18H17M8.5 15.5L11 18L16 13"),
    SYNC("M4 10A8.2 8.2 0 0 1 18 6L21 9M21 4V9H16M20 14A8.2 8.2 0 0 1 6 18L3 15M3 20V15H8"),
    SETTINGS("M10 3L10.5 1.9H13.5L14 3L14.6 4.6L17 5.8L19.6 5.4L21.5 8.5L19.6 10.7V13.3L21.5 15.5L19.6 18.6L17 18.2L14.6 19.4L13.5 22H10.5L9.4 19.4L7 18.2L4.4 18.6L2.5 15.5L4.4 13.3V10.7L2.5 8.5L4.4 5.4L7 5.8L9.4 4.6Z M15.4 12A3.4 3.4 0 1 1 8.6 12A3.4 3.4 0 1 1 15.4 12"),
    SEARCH("M18 10.5A7.5 7.5 0 1 1 3 10.5A7.5 7.5 0 1 1 18 10.5M16 16L21 21"),
    FOLDER("M2.5 6Q2.5 4 4.5 4H9L11.5 6.5H19.5Q21.5 6.5 21.5 8.5V17.5Q21.5 20 19 20H5Q2.5 20 2.5 17.5ZM3 10H21"),
    DOWN("M6 9L12 15L18 9"),
    BACK("M15 5L8 12L15 19"),
    CLOSE("M6 6L18 18M6 18L18 6"),
    COPY("M10 8.5H18.5Q21 8.5 21 11V18.5Q21 21 18.5 21H10.5Q8 21 8 18.5V11Q8 8.5 10 8.5ZM5 15H4.8Q3 15 3 13V5Q3 3 5 3H13Q15 3 15 5V5.5"),
    EDIT("M11 4H5Q3 4 3 6V19Q3 21 5 21H18Q20 21 20 19V13M17.5 3.5Q19.2 1.8 21 3.5Q22.7 5.2 21 7L12 16L8 16.5L8.5 12.5ZM15.5 5.5L19 9"),
    TEXT("M4 6H20M4 11.8H20M4 17.6H14"),
    LINK("M10 14L14 10M13.5 15.5L10.5 18.5A4.95 4.95 0 0 1 3.5 11.5L7 8M10.5 8.5L13.5 5.5A4.95 4.95 0 0 1 20.5 12.5L17 16"),
    PHOTO("M5 3.5H19Q21 3.5 21 5.5V18.5Q21 20.5 19 20.5H5Q3 20.5 3 18.5V5.5Q3 3.5 5 3.5ZM3 17L8 12L12 16L16.5 10.5L21 15M10.5 8A1.5 1.5 0 1 1 7.5 8A1.5 1.5 0 1 1 10.5 8"),
    DESKTOP("M4 16H5Q2 16 2 13.5V6Q2 3.5 4.5 3.5H19.5Q22 3.5 22 6V13.5Q22 16 19 16H17M7 20H17M12 20V9M8.5 12.5L12 9L15.5 12.5"),
    CHECK("M4 12L9 17L20 6"),
    OPEN("M14 4H20V10M20 4L10 14M9 5H6Q4 5 4 7V18Q4 20 6 20H17Q19 20 19 18V15"),
    MORE("M9 5L16 12L9 19"),
    SAVE("M12 3V15M7 10L12 15L17 10M3 16V19Q3 21 5 21H19Q21 21 21 19V16");

    val path by lazy { checkNotNull(PathParser.createPathFromPathData(data)) }
}

internal fun Context.round(fill: Int, radius: Int, edge: Int? = null) = GradientDrawable().apply {
    cornerRadius = dp(radius).toFloat()
    setColor(fill)
    if (edge != null) setStroke(1, edge)
}

internal fun View.press(name: String? = null, radius: Int = 12, action: () -> Unit) {
    if (name != null) contentDescription = name
    foreground = RippleDrawable(ColorStateList.valueOf(0x24069081), null, context.round(Color.WHITE, radius))
    isFocusable = true
    setOnClickListener { action() }
}

internal class Symbol(ctx: Context, var mark: Mark, var tone: Int, private val size: Int) : View(ctx) {
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 1.9f
    }
    override fun onDraw(canvas: Canvas) {
        val length = context.dp(size).toFloat()
        brush.color = tone
        brush.style = if (mark == Mark.BOOK) Paint.Style.FILL else Paint.Style.STROKE
        canvas.save()
        canvas.translate((width-length)/2,(height-length)/2)
        canvas.scale(length/24f,length/24f)
        canvas.drawPath(mark.path,brush)
        canvas.restore()
    }
}

internal fun Context.txt(value: CharSequence, size: Int, tone: Int, strong: Boolean = false) =
    TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(tone)
        includeFontPadding = false
        gravity = Gravity.CENTER_VERTICAL
        if (strong) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

internal fun LinearLayout.place(view: View, w: Int = -1, h: Int = -2, weight: Float = 0f, left: Int = 0, top: Int = 0) {
    fun unit(n: Int) = if (n < 0) n else context.dp(n)
    addView(view,LinearLayout.LayoutParams(unit(w),unit(h),weight).apply {
        leftMargin = unit(left)
        topMargin = unit(top)
    })
}

internal fun Context.horizontal() = line().apply { gravity = Gravity.CENTER_VERTICAL }
internal fun Context.control(mark: Mark, text: String, fill: Int, tone: Int, action: () -> Unit) =
    horizontal().apply {
        background = round(fill,14)
        gravity = Gravity.CENTER
        place(Symbol(context,mark,tone,20),22,24)
        place(txt(text,15,tone,true), -2, -2, left=7)
        press(text,14,action)
    }
