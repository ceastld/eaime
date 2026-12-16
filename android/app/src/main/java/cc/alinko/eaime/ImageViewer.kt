package cc.alinko.eaime

import android.app.AlertDialog
import android.app.Dialog
import android.content.ContentValues
import android.content.Context
import android.graphics.*
import android.provider.MediaStore
import android.view.*
import android.widget.*
import androidx.core.view.WindowCompat
import kotlin.math.max
import kotlin.math.min

/** Fit at 1x. Double-tap a tall screenshot to fit its width, then pan vertically. */
private class ZoomImage(context: Context) : View(context) {
    private var bitmap: Bitmap? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val destination = RectF()
    private var scale = 1f
    private var x = 0f
    private var y = 0f
    private val fit get() = bitmap?.let { min(width.toFloat()/it.width,height.toFloat()/it.height) } ?: 1f
    private val maxScale get() = bitmap?.let { max(5f, width / max(1f,fit*it.width)) } ?: 5f

    fun display(value: Bitmap) {
        bitmap = value
        scale = 1f
        x = 0f
        y = 0f
        invalidate()
    }
    private fun constrain() {
        val image = bitmap ?: return
        val dx = max(0f,(image.width * fit * scale-width)/2)
        val dy = max(0f,(image.height * fit * scale-height)/2)
        x = x.coerceIn(-dx,dx)
        y = y.coerceIn(-dy,dy)
        invalidate()
    }
    private fun zoom(atX: Float, atY: Float, next: Float) {
        val ratio = next/scale
        x = x*ratio + (atX-width/2f)*(1-ratio)
        y = y*ratio + (atY-height/2f)*(1-ratio)
        scale = next
        constrain()
    }
    private val pinch = ScaleGestureDetector(context,object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            zoom(d.focusX,d.focusY,(scale*d.scaleFactor).coerceIn(1f,maxScale))
            return true
        }
    }).apply { isQuickScaleEnabled = false }
    private val tap = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapConfirmed(e: MotionEvent) = performClick()
        override fun onDoubleTap(e: MotionEvent): Boolean {
            val image = bitmap ?: return false
            val fill = width/max(1f,image.width*fit)
            zoom(e.x,e.y,if (scale > 1.05f) 1f else max(2f,fill))
            return true
        }
        override fun onScroll(e1: MotionEvent?,e2: MotionEvent,dx: Float,dy: Float): Boolean {
            if (!pinch.isInProgress && e2.pointerCount == 1) {
                x-=dx; y-=dy; constrain()
            }
            return true
        }
    })
    override fun performClick(): Boolean {
        super.performClick()
        zoom(width/2f,height/2f,if (scale > 1f) 1f else 2f)
        return true
    }
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        pinch.onTouchEvent(ev)
        tap.onTouchEvent(ev)
        return true
    }
    override fun onDraw(canvas: Canvas) {
        val image = bitmap ?: return
        val w = fit*image.width*scale/2f
        val h = fit*image.height*scale/2f
        val cx = width/2f+x
        val cy = height/2f+y
        destination.set(cx-w,cy-h,cx+w,cy+h)
        canvas.drawBitmap(image,null,destination,paint)
    }
}

private fun Context.saveOriginal(bytes: ByteArray, extension: String) {
    val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    val mime = when (extension) { "png" -> "image/png"; "jpg" -> "image/jpeg"; "webp" -> "image/webp"; else -> error("format") }
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME,"Ea-" + System.currentTimeMillis() + "." + extension)
        put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/Ea")
        put(MediaStore.Images.Media.MIME_TYPE,mime)
        put(MediaStore.Images.Media.IS_PENDING,1)
    }
    val uri = checkNotNull(contentResolver.insert(collection,values))
    try {
        checkNotNull(contentResolver.openOutputStream(uri)).use { it.write(bytes) }
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING,0)
        check(contentResolver.update(uri,values,null,null) == 1)
    } catch (e: Exception) {
        contentResolver.delete(uri,null,null)
        throw e
    }
}

internal fun BrowseFavorites.showImage(row: FavoriteEntry) {
    val photo = row.photo ?: return
    val dialog = Dialog(this,android.R.style.Theme_Material_NoActionBar)
    val image = ZoomImage(this).apply { contentDescription = "图片预览，双击放大，双指缩放" }
    val info = txt("正在读取图片…",14,Color.LTGRAY).apply { gravity = Gravity.CENTER }
    val actions = horizontal().apply { gravity = Gravity.CENTER; setPadding(dp(14),0,dp(14),0) }
    val panel = line(true).apply {
        setBackgroundColor(0xff101316.toInt())
        place(horizontal().apply {
            place(Symbol(context,Mark.BACK,Color.WHITE,22).apply { press("返回收藏") { dialog.dismiss() } },52,54)
            place(txt(row.heading(),16,Color.WHITE,true),0,54,1f)
            if (cloud.state.view?.waiting?.contains(row.id) == true) {
                place(txt("取消待传",14,0xffffd193.toInt()).apply {
                    gravity = Gravity.CENTER
                    press {
                        if (cloud.state.busy) toast("正在同步，请稍后重试")
                        else AlertDialog.Builder(context).setMessage("移除本机待传副本？相册原图和已上传的收藏会保留。")
                            .setNegativeButton("返回",null)
                            .setPositiveButton("移除") { _,_ -> cloud.discardPendingPhoto(row.id); dialog.dismiss() }.show()
                    }
                },90,48)
            }
        },h=56)
        place(image,h=0,weight=1f)
        place(info,h=37)
        place(actions,h=68)
        setOnApplyWindowInsetsListener { v, inset ->
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val pad = inset.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(pad.left,pad.top,pad.right,pad.bottom)
            }
            inset
        }
    }
    dialog.setContentView(panel)
    if (android.os.Build.VERSION.SDK_INT >= 30) WindowCompat.setDecorFitsSystemWindows(checkNotNull(dialog.window),false)
    popup = dialog
    dialog.show()
    cloud.photo(row.id,photo) { bytes ->
        if (isDestroyed || !dialog.isShowing) return@photo
        worker.execute {
            val result = runCatching { preview(checkNotNull(bytes),3072) }.getOrNull()
            runOnUiThread {
                if (!dialog.isShowing || isDestroyed) return@runOnUiThread
                if (bytes == null || result == null) {
                    info.text = "暂时无法预览图片"
                    actions.place(control(Mark.SYNC,"重试",0xff263238.toInt(),Color.WHITE) {
                        dialog.dismiss(); showImage(row)
                    },160,48)
                } else {
                    image.display(result.bitmap)
                    info.text = result.caption
                    lateinit var save: LinearLayout
                    save = control(Mark.SAVE,"保存原图",0xff29363c.toInt(),Color.WHITE) {
                        save.isEnabled = false
                        worker.execute {
                            val ok = runCatching { saveOriginal(bytes,result.format) }.isSuccess
                            runOnUiThread {
                                if (!isDestroyed) {
                                    save.isEnabled = !ok
                                    toast(if (ok) "已保存到相册" else "无法保存，请检查剩余空间")
                                }
                            }
                        }
                    }
                    actions.place(save,160,48)
                }
            }
        }
    }
}
