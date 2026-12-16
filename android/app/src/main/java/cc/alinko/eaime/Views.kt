package cc.alinko.eaime

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

internal val accent = Color.rgb(0, 106, 96)
internal val ink = Color.rgb(29, 47, 51)
internal val muted = Color.rgb(80, 101, 105)
internal val base = Color.rgb(233, 240, 241)
internal val soft = Color.rgb(208, 224, 225)
internal fun Context.dp(n: Int) = (resources.displayMetrics.density * n + 0.5f).toInt()
internal fun Context.line(vertical: Boolean = false) = LinearLayout(this).apply {
    orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
}
internal fun Context.label(value: String, size: Int = 15, color: Int = ink) = TextView(this).apply {
    text = value
    textSize = size.toFloat()
    setTextColor(color)
    gravity = Gravity.CENTER_VERTICAL
    setPadding(dp(9), 0, dp(9), 0)
}
internal fun Context.key(value: String, fill: Int = Color.WHITE, size: Int = 15, action: () -> Unit) =
    label(value, size, if (fill == accent) Color.WHITE else ink).apply {
        gravity = Gravity.CENTER
        setPadding(0, 0, 0, 0)
        isSingleLine = true
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        background = GradientDrawable().apply { cornerRadius = dp(9).toFloat(); setColor(fill) }
        foreground = getDrawable(android.R.drawable.list_selector_background)
        setOnClickListener { action() }
    }
internal fun LinearLayout.put(v: View, h: Int, weight: Float = 0f, margin: Int = 2) {
    val width = if (weight > 0f) 0 else LinearLayout.LayoutParams.MATCH_PARENT
    val m = context.dp(margin)
    addView(v, LinearLayout.LayoutParams(width, context.dp(h), weight).apply { setMargins(m,m,m,m) })
}
