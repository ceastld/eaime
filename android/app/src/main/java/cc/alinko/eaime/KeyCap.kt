package cc.alinko.eaime

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.TextView
import kotlin.math.abs

internal class KeyColors(context: Context) {
    private val dark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES
    private fun shade(day: Long, night: Long) = (if (dark) night else day).toInt()
    val board = shade(0xffe7ebf1, 0xff191f27)
    val key = shade(0xffffffff, 0xff36404c)
    val special = shade(0xffcfd7e2, 0xff28313d)
    val text = shade(0xff17222f, 0xfff5f7fa)
    val hint = shade(0xff516275, 0xffbcc9d9)
    val brand = shade(0xff006c60, 0xff6fe1cc)
    val primary = shade(0xff00766a, 0xff087769)
    val pressed = shade(0xffafdcd5, 0xff476862)
    val shadow = shade(0xffbec8d2, 0xff10161c)
}

internal enum class Glyph(val description: String, val points: List<FloatArray>) {
    BACK("退格", listOf(floatArrayOf(2f,12f,8f,4.5f,22f,4.5f,22f,19.5f,8f,19.5f,2f,12f),
        floatArrayOf(11f,9f,17f,15f), floatArrayOf(17f,9f,11f,15f))),
    SHIFT("大写", listOf(floatArrayOf(2f,12f,12f,2f,22f,12f,17f,12f,17f,21f,7f,21f,7f,12f,2f,12f))),
    DOWN("收起键盘", listOf(floatArrayOf(5f,9f,12f,16f,19f,9f))),
    MORE("展开候选", listOf(floatArrayOf(5f,9f,12f,16f,19f,9f))),
    LESS("收起候选", listOf(floatArrayOf(5f,16f,12f,9f,19f,16f))),
    CLOSE("清空拼音", listOf(floatArrayOf(6f,6f,18f,18f), floatArrayOf(18f,6f,6f,18f)));

    fun path() = Path().apply {
        for (line in points) {
            moveTo(line[0], line[1])
            for (i in 2 until line.size step 2) lineTo(line[i], line[i+1])
        }
    }
}

// The gap is painted *inside* a key. A tap between two visible caps still
// belongs to one of them. Touch and accessibility invoke the same action.
@android.annotation.SuppressLint("ViewConstructor") // Programmatic only, never inflated from XML.
internal class KeyCap(
    context: Context, private val colors: KeyColors, value: String,
    private val fill: Int = colors.key, size: Int = 21, private val hintText: String = "",
    glyph: Glyph? = null, private val flat: Boolean = false,
    private val hold: (() -> Unit)? = null, private val repeat: Boolean = false,
    private val slide: ((Int) -> Unit)? = null, action: () -> Unit
) : TextView(context) {
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG)
    private val icon = glyph?.path()
    private val unit = resources.displayMetrics.density
    private var startX = 0f
    private var startY = 0f
    private var moved = false
    private var held = false
    private val sustained = object : Runnable {
        override fun run() {
            if (!isPressed || !isAttachedToWindow) return
            if (!held) performLongClick() else hold?.invoke()
            held = true
            if (repeat && isPressed && isAttachedToWindow) postDelayed(this, 65)
        }
    }

    init {
        text = value
        if (glyph != null) contentDescription = glyph.description
        textSize = size.toFloat()
        setTextColor(if (fill == colors.primary) android.graphics.Color.WHITE else colors.text)
        typeface = Typeface.create(if (size < 18) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        isSingleLine = true
        includeFontPadding = false
        gravity = Gravity.CENTER
        if (hintText.isNotEmpty()) setPadding(0, context.dp(9), 0, 0)
        setOnClickListener { action() }
        if (hold != null) setOnLongClickListener { hold.invoke(); true }
    }

    override fun onDraw(canvas: Canvas) {
        // Centered single-line TextViews can scroll their layout horizontally.
        // Keep the painted face, hints and icons in view coordinates.
        canvas.save()
        canvas.translate(scrollX.toFloat(), scrollY.toFloat())
        brush.style = Paint.Style.FILL
        if (!flat || isPressed) {
            val inset = unit * 2.3f
            val r = unit * 7
            val bottom = height - unit * 3.2f
            if (!flat) {
                brush.color = colors.shadow
                canvas.drawRoundRect(inset, unit*4, width-inset, bottom+unit, r, r, brush)
            }
            brush.color = if (isPressed && fill != colors.primary) colors.pressed else fill
            canvas.drawRoundRect(inset, unit*3, width-inset, bottom, r, r, brush)
        }
        if (hintText.isNotEmpty()) {
            brush.color = colors.hint
            brush.textAlign = Paint.Align.CENTER
            brush.textSize = 10.5f * unit
            canvas.drawText(hintText, width/2f, 15f*unit, brush)
        }
        if (icon != null) {
            brush.color = currentTextColor
            brush.strokeCap = Paint.Cap.ROUND
            brush.strokeJoin = Paint.Join.ROUND
            brush.strokeWidth = 1.85f
            brush.style = Paint.Style.STROKE
            canvas.save()
            canvas.translate(width/2f - 12*unit, height/2f - 12*unit)
            canvas.scale(unit,unit)
            canvas.drawPath(icon,brush)
            canvas.restore()
        }
        canvas.restore()
        if (icon == null) super.onDraw(canvas)
    }

    private fun release() {
        isPressed = false
        removeCallbacks(sustained)
    }

    override fun onDetachedFromWindow() {
        release()
        super.onDetachedFromWindow()
    }

    override fun performClick(): Boolean {
        if (!isEnabled) return false
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        return super.performClick()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.x
                startY = event.y
                moved = false
                held = false
                isPressed = true
                if (hold != null) postDelayed(sustained, if (repeat) 365L else ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (isPressed) {
                if (held) {
                    if (event.x !in -14*unit..width+14*unit || abs(event.y-startY)>height) release()
                    return true
                }
                if (slide != null) {
                    val step = 13f * unit
                    val count = ((event.x - startX) / step).toInt()
                    if (count != 0) {
                        moved = true
                        startX += count * step
                        slide.invoke(count)
                    }
                } else if (!repeat && hold != null && startY - event.y > 21 * unit) {
                    removeCallbacks(sustained)
                    held = true
                    performLongClick()
                } else if (event.x < -14*unit || event.x > width+14*unit || abs(event.y-startY) > height) {
                    release()
                }
            }
            MotionEvent.ACTION_UP -> {
                val click = isPressed && !moved && !held
                release()
                if (click) performClick()
            }
            MotionEvent.ACTION_CANCEL -> release()
        }
        return true
    }
}
