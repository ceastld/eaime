package cc.alinko.eaime

import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.text.TextUtils
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import org.json.JSONObject
import java.util.concurrent.Executors

class Keyboard : InputMethodService() {
    private enum class Page { KEYS, PHRASES, CLIPS }
    private var page = Page.KEYS
    private var panel: LinearLayout? = null
    private val capture by lazy { Capture(this) { if (page == Page.CLIPS) render() } }
    private val library by lazy { Library(this) }
    private val cloud by lazy { Alinko.from(this) }
    private var previous = CloudState(loading = true)
    private val observeCloud: () -> Unit = {
        val next = cloud.state
        val switched = next.signedIn != previous.signedIn || next.loading != previous.loading
        val contentChanged = next.view !== previous.view
        val statusChanged = next.message != previous.message || next.expired != previous.expired
        previous = next
        if (switched) group = ""
        if (page != Page.KEYS && (switched || page == Page.PHRASES && (contentChanged || statusChanged))) render()
    }
    private val refreshVisible = object : Runnable {
        override fun run() {
            if (page != Page.PHRASES || restricted || !isInputViewShown) return
            cloud.refresh()
            panel?.postDelayed(this, 15000)
        }
    }
    private val worker = Executors.newSingleThreadExecutor()
    private var generation = 0
    private var letters = ""
    private var zh = true
    private var shift = false
    private var numbers = false
    private var group = ""
    private val restricted get() = capture.privateEditor || capture.locked

    override fun onCreate() {
        super.onCreate()
        capture.start()
        cloud.observe(observeCloud)
    }
    override fun onDestroy() {
        generation++
        cloud.remove(observeCloud)
        panel?.removeCallbacks(refreshVisible)
        capture.stop()
        worker.shutdownNow()
        panel = null
        super.onDestroy()
    }
    override fun onEvaluateFullscreenMode() = false
    override fun onCreateInputView(): View = line(true).apply {
        setBackgroundColor(base)
        setPadding(dp(4), dp(5), dp(4), dp(7))
        panel = this
        render()
    }

    override fun onStartInput(info: EditorInfo, restarting: Boolean) {
        super.onStartInput(info, restarting)
        val type = info.inputType and InputType.TYPE_MASK_CLASS
        val variant = info.inputType and InputType.TYPE_MASK_VARIATION
        capture.privateEditor = (type == InputType.TYPE_CLASS_TEXT && variant in setOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) ||
            (type == InputType.TYPE_CLASS_NUMBER && variant == InputType.TYPE_NUMBER_VARIATION_PASSWORD) ||
            (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
        numbers = type == InputType.TYPE_CLASS_NUMBER || type == InputType.TYPE_CLASS_PHONE
        zh = !restricted && !numbers && variant != InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS &&
            variant != InputType.TYPE_TEXT_VARIATION_URI
        page = Page.KEYS
        shift = false
        letters = ""
        group = ""
        render()
    }
    override fun onWindowHidden() {
        generation++
        panel?.removeCallbacks(refreshVisible)
        page = Page.KEYS
        letters = ""
        panel?.removeAllViews()
        super.onWindowHidden()
    }
    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        render()
    }
    override fun onFinishInput() {
        generation++
        letters = ""
        capture.privateEditor = false
        super.onFinishInput()
    }

    private fun commit(text: String) {
        if (page != Page.KEYS && restricted) return
        if (currentInputConnection?.commitText(text, 1) == true) {
            letters = ""
            shift = false
            page = Page.KEYS
            render()
        }
    }
    private fun open(target: Page) {
        panel?.removeCallbacks(refreshVisible)
        page = target
        group = ""
        render()
        if (page == Page.PHRASES && !restricted) refreshVisible.run()
    }
    private fun render() {
        val root = panel ?: return
        val ticket = ++generation
        root.removeAllViews()
        if (restricted) page = Page.KEYS
        if (letters.isNotEmpty()) {
            val strip = line()
            strip.addView(label(letters, 15, muted).apply { maxWidth = dp(108); isSingleLine = true })
            val candidates = Native.lookup(letters).orEmpty().split('\n').filter { it.isNotEmpty() }
            for ((i, word) in candidates.withIndex()) {
                strip.addView(key(word, if (i == 0) accent else base, 18) { commit(word) }.apply {
                    setPadding(dp(12),0,dp(12),0)
                }, -2, dp(42))
            }
            root.put(HorizontalScrollView(this).apply { addView(strip) }, 43)
            drawKeys(root, candidates.firstOrNull() ?: letters)
            return
        }
        val bar = line()
        if (!restricted) {
            for ((mode, name) in listOf(Page.KEYS to "键盘", Page.PHRASES to "常用语", Page.CLIPS to "剪贴板")) {
                bar.put(key(name, if (page == mode) accent else base, 14) { open(mode) }, 39, 1f)
            }
        } else bar.put(label("隐私输入", 14, muted), 39, 2f)
        bar.put(key("切换", base, 14) {
            getSystemService(InputMethodManager::class.java).showInputMethodPicker()
        }, 39, 0.75f)
        root.put(bar, 43)
        when (page) {
            Page.KEYS -> drawKeys(root, "")
            Page.CLIPS -> drawClips(root)
            Page.PHRASES -> {
                val target = group
                val state = cloud.state
                val slot = line(true)
                root.put(slot, 204)
                if (state.loading) {
                    slot.put(label("正在打开收藏…"), 48)
                    return
                }
                worker.execute {
                    val data = runCatching {
                        if (!state.signedIn) library.project(target)
                        else JSONObject(checkNotNull(Native.project(checkNotNull(state.view).source, target)))
                    }.getOrNull()
                    root.post {
                        if (ticket == generation && !restricted && cloud.state.view === state.view) drawPhrases(slot, data)
                    }
                }
            }
        }
    }

    private fun drawKeys(root: LinearLayout, first: String) {
        val rows = if (numbers) listOf("1234567890", "@#%&*-+()", "!?/:;_=")
            else listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        for ((i, chars) in rows.withIndex()) {
            val row = line()
            if (i == 1) row.setPadding(dp(14),0,dp(14),0)
            if (i == 2) row.put(key(if (numbers) "ABC" else if (letters.isEmpty()) "⇧" else "取消", if (shift) accent else soft, 16) {
                if (letters.isNotEmpty()) letters = "" else if (numbers) numbers = false else shift = !shift
                render()
            },48,1.45f)
            for (c in chars) {
                val letter = if (shift) c.uppercase() else c.toString()
                row.put(key(letter, size = 19) {
                    if (!zh || numbers || shift || restricted) commit(letters + letter)
                    else if (letters.length < 30) { letters += letter; render() }
                }, 48, 1f)
            }
            if (i == 2) row.put(key("⌫", soft, 20) {
                if (letters.isNotEmpty()) { letters = letters.dropLast(1); render() }
                else sendDownUpKeyEvents(android.view.KeyEvent.KEYCODE_DEL)
            },48,1.45f)
            root.put(row,52,margin=0)
        }
        val bottom = line()
        bottom.put(key(if (numbers) "ABC" else "123", soft) {
            if (letters.isNotEmpty()) commit(first)
            numbers = !numbers; shift = false; render()
        },48,1.45f)
        bottom.put(key(if (zh) "中" else "英", soft) {
            if (letters.isNotEmpty()) commit(letters)
            zh = !zh && !restricted; numbers = false; render()
        },48,1.2f)
        val comma = if (zh && !numbers) "，" else ","
        val period = if (zh && !numbers) "。" else "."
        bottom.put(key(comma) { commit(first + comma) },48,1f)
        bottom.put(key(if (letters.isEmpty()) "空格" else "选词") {
            commit(first.ifEmpty { " " })
        },48,3.4f)
        bottom.put(key(period) { commit(first + period) },48,1f)
        bottom.put(key("回车", accent) {
            if (letters.isNotEmpty()) commit(letters)
            else if (!sendDefaultEditorAction(true)) sendKeyChar('\n')
        },48,1.6f)
        root.put(bottom,52,margin=0)
    }

    private fun drawClips(root: LinearLayout) {
        val body = line(true)
        val items = capture.rows
        if (items.isEmpty()) {
            val hint = if (capture.enabled) "复制文字后，会暂存在这里" else "请在 Ea 输入法中开启「记录新复制的文字」"
            body.put(label(hint, 14, muted), 56)
        } else {
            val top = line()
            val dest = if (cloud.state.signedIn) "收藏到 Alinko" else "收藏到本机"
            top.put(label("最近复制 · ${items.size}    $dest", 13, muted), 36, 3f)
            top.put(key("清空", soft, 14) { capture.clear() }, 36, 1f)
            body.put(top, 40)
            for (text in items) {
                val row = line()
                row.put(item(text) { commit(text) }, 58, 3.6f)
                val save = key("收藏", soft, 14) {}
                save.setOnClickListener {
                    if (restricted || cloud.state.loading || cloud.state.signingIn) return@setOnClickListener
                    save.isEnabled = false
                    if (cloud.state.signedIn) {
                        cloud.save({ listOf(Addition(text)) }) { ok ->
                            save.text = if (ok) "已收藏" else "重试"
                            save.isEnabled = !ok
                        }
                        return@setOnClickListener
                    }
                    worker.execute {
                        val ok = runCatching { library.save(text) }.getOrDefault(false)
                        save.post { save.text = if (ok) "已收藏" else "重试"; save.isEnabled = !ok }
                    }
                }
                row.put(save,58,1f)
                body.put(row,62)
            }
        }
        root.put(ScrollView(this).apply { addView(body) },204)
    }

    private fun item(text: String, select: () -> Unit) = key(text, size = 15, action = select).apply {
        isSingleLine = false
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        gravity = android.view.Gravity.CENTER_VERTICAL
        setPadding(dp(12),0,dp(12),0)
    }

    private fun drawPhrases(slot: LinearLayout, data: JSONObject?) {
        if (data == null) { slot.put(label("收藏读取失败"), 44); return }
        val tabs = data.getJSONArray("tabs")
        if (group.isNotEmpty() && (0 until tabs.length()).none { tabs.getJSONObject(it).getString("id") == group }) {
            group = ""
            render()
            return
        }
        val strip = line()
        fun addTab(id: String, title: String) {
            strip.addView(key(title, if (group == id) soft else base, 14) {
                group = id; render()
            }.apply { setPadding(dp(15),0,dp(15),0) }, -2, dp(36))
        }
        val state = cloud.state
        val hint = when {
            !state.signedIn -> ""
            state.expired -> "需登录"
            state.pending > 0 -> "待同步 ${state.pending}"
            state.message.isNotBlank() -> "离线"
            else -> ""
        }
        addTab("", if (hint.isEmpty()) "全部" else "全部 · $hint")
        for (i in 0 until tabs.length()) tabs.getJSONObject(i).let {
            addTab(it.getString("id"), it.getString("title"))
        }
        slot.put(HorizontalScrollView(this).apply { addView(strip) }, 38, margin=0)
        val rows = data.getJSONArray("rows")
        val list = ListView(this).apply {
            dividerHeight = dp(4)
            adapter = object : BaseAdapter() {
                override fun getCount() = rows.length()
                override fun getItem(position: Int) = rows.getJSONObject(position)
                override fun getItemId(position: Int) = position.toLong()
                override fun getView(position: Int, old: View?, parent: android.view.ViewGroup): View {
                    val row = getItem(position)
                    val title = row.optString("title")
                    val value = if (row.isNull("text")) null else row.getString("text")
                    val preview = if (value == null) "此类型暂不支持上屏" else value.take(200)
                    val display = if (title.isBlank() || preview.startsWith(title)) preview else "$title\n$preview"
                    return item(display) { if (value != null) commit(value) }.apply {
                        minHeight = dp(58)
                        if (value == null) setTextColor(muted)
                    }
                }
            }
        }
        val empty = when {
            state.message.isNotEmpty() -> state.message
            state.signedIn && state.syncedAt == 0L -> "正在读取 Alinko 收藏…"
            state.signedIn -> "暂无常用语。在电脑或手机上收藏文字后会在这里显示。"
            else -> "从剪贴板收藏文字，或在应用中登录 Alinko"
        }
        if (rows.length() == 0) slot.put(label(empty,14,muted),64)
        else slot.put(list,164,margin=0)
    }
}
