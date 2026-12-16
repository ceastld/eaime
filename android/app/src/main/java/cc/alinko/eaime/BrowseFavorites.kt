package cc.alinko.eaime

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

class BrowseFavorites : Activity() {
    private val cloud by lazy { Alinko.from(this) }
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var status: TextView
    private lateinit var list: ListView
    private lateinit var action: TextView
    private var previous: ShelfView? = null
    private var loaded = false
    private var generation = 0
    private var rows = JSONArray()
    private var dialog: AlertDialog? = null
    private val changed: () -> Unit = { render() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        privateContent(line(true).apply {
            setPadding(dp(12),dp(18),dp(12),dp(12))
            put(line().apply {
                put(label("我的收藏",24), 48, 2f)
                action = key("同步", soft) { if (cloud.state.signedIn && !cloud.state.expired) cloud.refresh() else finish() }
                put(action,48,1f)
            },52)
            status = label("",14,muted)
            put(status,54)
            list = ListView(context).apply {
                dividerHeight = dp(6)
                adapter = object : BaseAdapter() {
                    override fun getCount() = rows.length()
                    override fun getItem(position: Int) = rows.getJSONObject(position)
                    override fun getItemId(position: Int) = position.toLong()
                    override fun getView(position: Int, old: View?, parent: ViewGroup): View {
                        val entry = getItem(position)
                        val id = entry.getString("id")
                        val photo = entry.has("photo")
                        val value = if (entry.isNull("text")) null else entry.getString("text")
                        val pending = cloud.state.view?.waiting?.contains(id) == true
                        val kind = when {
                            photo -> "图片"
                            value != null -> "文字"
                            else -> "其他"
                        }
                        val title = entry.optString("title").ifBlank { value?.take(42) ?: kind }
                        val hint = when {
                            pending -> "待同步"
                            photo -> "查看图片"
                            value != null -> "查看和复制"
                            else -> "请在电脑上查看"
                        }
                        return key("$kind   ·   $hint\n$title",size=15) {
                            if (photo) showPhoto(id, json.fromJson(entry.getJSONObject("photo").toString(), Photo::class.java))
                            else if (value != null) showText(value)
                        }.apply {
                            isSingleLine = false
                            maxLines = 3
                            ellipsize = TextUtils.TruncateAt.END
                            gravity = android.view.Gravity.CENTER_VERTICAL
                            setPadding(dp(15),dp(12),dp(15),dp(12))
                            minHeight = dp(76)
                        }
                    }
                }
            }
            addView(list, android.widget.LinearLayout.LayoutParams(-1,0,1f))
            put(key("返回", soft) { finish() },48)
        })
    }

    private fun showText(text: String) {
        dialog = AlertDialog.Builder(this).setMessage(text).setNegativeButton("关闭",null)
            .setPositiveButton("复制") { _, _ ->
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("收藏",text))
            }.show()
    }

    private fun showPhoto(id: String, photo: Photo) {
        val box = ImageView(this).apply { adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER }
        val builder = AlertDialog.Builder(this).setTitle("正在读取原图…").setView(box)
            .setPositiveButton("关闭", null)
        if (!cloud.state.busy && cloud.state.view?.waiting?.contains(id) == true) {
            builder.setNeutralButton("取消待传") { _, _ ->
                dialog = AlertDialog.Builder(this).setMessage("移除本机待传副本？相册原图和已上传的收藏会保留。")
                    .setNegativeButton("返回",null)
                    .setPositiveButton("移除") { _, _ -> cloud.discardPendingPhoto(id) }.show()
            }
        }
        val popup = builder.show()
        dialog = popup
        cloud.photo(id,photo) { bytes ->
            if (popup.isShowing && !isDestroyed) worker.execute {
                val result = runCatching { preview(checkNotNull(bytes)) }.getOrNull()
                runOnUiThread {
                    if (popup.isShowing) {
                        popup.setTitle(result?.caption ?: "暂时无法打开图片，请重试")
                        box.setImageBitmap(result?.bitmap)
                    }
                }
            }
        }
    }

    private fun render() {
        val state = cloud.state
        action.text = if (state.signedIn && !state.expired) "刷新" else "返回登录"
        action.isEnabled = !state.loading && !state.busy
        status.text = when {
            state.loading -> "正在打开收藏…"
            state.busy -> "正在同步…"
            state.message.isNotEmpty() -> state.message
            !state.signedIn -> "本机收藏 · 登录后可查看电脑上的收藏"
            else -> state.name.orEmpty() + " · " + state.pendingLabel()
        }
        if (state.loading || (loaded && previous === state.view)) return
        if (previous != null && state.view == null) {
            dialog?.dismiss()
            rows = JSONArray()
            list.invalidateViews()
        }
        previous = state.view
        loaded = true
        val ticket = ++generation
        worker.execute {
            val result = runCatching {
                val data = if (!state.signedIn) Library(this).project("")
                    else JSONObject(checkNotNull(Native.project(checkNotNull(state.view).source,"")))
                data.getJSONArray("rows")
            }.getOrNull()
            runOnUiThread {
                if (ticket == generation && !isDestroyed && state.view === cloud.state.view) {
                    rows = result ?: JSONArray()
                    list.invalidateViews()
                    (list.adapter as BaseAdapter).notifyDataSetChanged()
                    if (result == null) status.text = "收藏读取失败，请刷新"
                    else if (rows.length() == 0 && !cloud.state.busy && state.message.isBlank())
                        status.text = if (state.signedIn) "还没有收藏，试试从截图分享一张图片。" else "暂无本机收藏，返回首页登录 Alinko。"
                }
            }
        }
    }

    override fun onStart() { super.onStart(); cloud.observe(changed); cloud.refresh() }
    override fun onStop() { cloud.remove(changed); super.onStop() }
    override fun onDestroy() { ++generation; dialog?.dismiss(); worker.shutdownNow(); super.onDestroy() }
}
