package cc.alinko.eaime

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.widget.*
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun Activity.privateContent(view: View, fill: Int = base) {
    if (android.os.Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
    val container = FrameLayout(this).apply {
        setBackgroundColor(fill)
        addView(view)
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            setOnApplyWindowInsetsListener { target, insets ->
                val padding = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                    or WindowInsets.Type.ime())
                target.setPadding(padding.left, padding.top, padding.right, padding.bottom)
                insets
            }
        }
    }
    setContentView(container)
}

internal class Preview(val bitmap: Bitmap, val format: String, val caption: String)

internal fun preview(bytes: ByteArray, edge: Int = 1280): Preview {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val format = when (bounds.outMimeType) {
        "image/png" -> "png"
        "image/jpeg" -> "jpg"
        "image/webp" -> "webp"
        else -> error("Unsupported image")
    }
    require(bounds.outWidth > 0 && bounds.outHeight > 0)
    val options = BitmapFactory.Options().apply {
        inSampleSize = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / inSampleSize > edge) inSampleSize *= 2
    }
    val image = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
    val caption = String.format(Locale.ROOT, "%d × %d    %s    %.2f MB", bounds.outWidth, bounds.outHeight,
        format.uppercase(), bytes.size / 1048576.0)
    return Preview(image, format, caption)
}

private class TooLarge : Exception()

/** Receiving a share never authorizes a transfer. Show the exact selected image first. */
class SendImage : Activity() {
    private val cloud by lazy { Alinko.from(this) }
    private lateinit var picture: ImageView
    private lateinit var caption: TextView
    private lateinit var note: TextView
    private lateinit var actions: LinearLayout
    private var item: Addition? = null
    private var error = ""
    private var saving = false
    private var sent: String? = null
    private val changed: () -> Unit = { render() }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sent = savedInstanceState?.getString("sent")
        privateContent(ScrollView(this).apply {
            addView(line(true).apply {
                setPadding(dp(16), dp(18), dp(16), dp(20))
                put(label("发到电脑", 26), 46)
                picture = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    contentDescription = "待发送图片预览"
                    setBackgroundColor(Color.WHITE)
                }
                put(picture, (resources.configuration.screenHeightDp - 365).coerceIn(156, 386))
                caption = label("正在读取图片…", 14, muted)
                put(caption, 38)
                note = label("", 15)
                put(note, 74)
                actions = line(true)
                addView(actions)
                put(key("返回", soft) { finish() }, 46)
            })
        })
        if (sent != null) {
            picture.visibility = View.GONE
            caption.text = "已加入收藏"
            return
        }
        val uri = runCatching {
            require(intent.action == Intent.ACTION_SEND)
            val stream = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                ?: intent.clipData?.takeIf { it.itemCount == 1 }?.getItemAt(0)?.uri
            requireNotNull(stream).also {
                require(it.scheme == "content" && !it.authority.isNullOrEmpty() && it.authority != packageName + ".updates")
            }
        }.getOrNull()
        if (uri == null) { error = "请分享一张本机图片"; return }
        Thread {
            val loaded = runCatching {
                val bytes = checkNotNull(contentResolver.openInputStream(uri)).use { source ->
                    val target = ByteArrayOutputStream()
                    val buffer = ByteArray(65536)
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        if (target.size() + count > MAX_PHOTO) throw TooLarge()
                        target.write(buffer, 0, count)
                    }
                    target.toByteArray()
                }
                val info = preview(bytes)
                val title = "手机图片 " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm:ss"))
                Addition(title, image=Photo(bytes.digestHex(), bytes.size, info.format), content=bytes) to info
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                loaded.onSuccess { (addition, result) ->
                    item = addition
                    picture.setImageBitmap(result.bitmap)
                    caption.text = result.caption
                }.onFailure {
                    error = if (it is TooLarge) "图片超过 16 MiB，请裁剪后再发" else "无法打开图片，请选 PNG、JPEG 或 WebP"
                }
                render()
            }
        }.start()
    }

    override fun onSaveInstanceState(out: Bundle) {
        out.putString("sent", sent ?: item?.id?.takeIf { saving })
        super.onSaveInstanceState(out)
    }
    override fun onStart() { super.onStart(); cloud.observe(changed) }
    override fun onStop() { cloud.remove(changed); super.onStop() }

    private fun render() {
        val state = cloud.state
        val current = item
        val id = sent
        actions.removeAllViews()
        when {
            error.isNotBlank() -> { caption.text = "未发送"; note.text = error }
            state.loading -> note.text = "正在读取账号…"
            saving -> note.text = "正在加密保存…"
            state.signingIn -> {
                note.text = "完成浏览器授权后返回这里确认发送。"
                actions.put(key("取消登录", soft) { cloud.cancelLogin() }, 50)
            }
            !state.signedIn || state.expired -> {
                note.text = state.message.ifEmpty { "请登录电脑上的 Alinko 账号。无需启用输入法。" }
                actions.put(key("登录 Alinko", accent) {
                    cloud.login { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) }
                }, 52)
            }
            id != null -> {
                val view = state.view
                if (view != null && id in view.waiting) {
                    caption.text = "已加密保存在手机上"
                    note.text = if (state.busy) "正在上传原图，可以返回。" else
                        state.message.ifEmpty { "等待网络连接，稍后会自动重试。" }
                    if (!state.busy) actions.put(key("重新同步", accent) { cloud.refresh() }, 50)
                } else if (view?.source?.contains("\"favor/$id\"") == true) {
                    caption.text = "已同步到 Alinko 收藏"
                    note.text = "在电脑 BetterClip 打开「收藏」即可查看。请确保已开启云端收藏。"
                    actions.put(key("完成", accent) { finish() }, 52)
                } else note.text = "请在「我的收藏」确认图片的同步状态。"
            }
            current == null -> note.text = "正在生成预览…"
            else -> {
                note.text = state.name.orEmpty().take(24) + " · Alinko 收藏\n发送原图并保留在收藏里，电脑端需开启云端收藏。"
                actions.put(key("收藏并发到电脑", accent, 17) {
                    saving = true
                    render()
                    cloud.save({ listOf(current) }) { ok ->
                        saving = false
                        if (ok) sent = current.id else error = "保存失败，请检查账号和剩余空间。"
                        if (!isDestroyed) render()
                    }
                }, 54)
            }
        }
    }
}
