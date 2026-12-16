package cc.alinko.eaime

import android.content.res.Configuration
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import kotlin.math.abs

class Keyboard : InputMethodService() {
    private enum class Page { KEYS, PHRASES, CLIPS }
    private enum class Layout { LETTERS, NINE, NUMBER, SYMBOL }
    private data class Word(val text: String, val consume: Int)
    private var page = Page.KEYS
    private var panel: LinearLayout? = null
    private lateinit var header: LinearLayout
    private lateinit var body: LinearLayout
    private lateinit var colors: KeyColors
    private val prefs by lazy { getSharedPreferences("keyboard", MODE_PRIVATE) }
    private var layout = Layout.LETTERS
    private var zh = true
    private var shift = false
    private var caps = false
    private var lastShift = 0L
    private var expanded = false
    private var letters = ""
    private var choices = emptyList<Word>()
    private var cursor = -1
    private var expectedCursor = -1
    private val pins by lazy { getSharedPreferences("pinned_candidates", MODE_PRIVATE) }
    private var group = ""
    private val restricted get() = capture.privateEditor || capture.locked
    private val phoneLandscape get() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
        resources.configuration.screenHeightDp < 520
    private val rowHeight get() = if (phoneLandscape) 42 else 58
    private val bodyHeight get() = rowHeight * 4
    private val barHeight get() = if (phoneLandscape) 46 else 60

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
        colors = KeyColors(this@Keyboard)
        setBackgroundColor(colors.board)
        setPadding(dp(3), 0, dp(3), dp(5))
        header = line()
        body = line(true)
        put(header, barHeight, margin=0)
        put(body, bodyHeight, margin=0)
        panel = this
        render()
    }

    private fun typingLayout() =
        if (zh && prefs.getBoolean("nine", false)) Layout.NINE else Layout.LETTERS

    override fun onStartInput(info: EditorInfo, restarting: Boolean) {
        super.onStartInput(info, restarting)
        cursor = minOf(info.initialSelStart, info.initialSelEnd)
        expectedCursor = -1
        val type = info.inputType and InputType.TYPE_MASK_CLASS
        val variant = info.inputType and InputType.TYPE_MASK_VARIATION
        capture.privateEditor = (type == InputType.TYPE_CLASS_TEXT && variant in setOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) ||
            (type == InputType.TYPE_CLASS_NUMBER && variant == InputType.TYPE_NUMBER_VARIATION_PASSWORD) ||
            (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
        zh = !restricted && prefs.getBoolean("chinese", true) && !(type == InputType.TYPE_CLASS_TEXT &&
            variant in setOf(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_URI))
        layout = if (type in setOf(InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_DATETIME))
            Layout.NUMBER else typingLayout()
        page = Page.KEYS
        shift = false
        caps = false
        lastShift = 0
        clearInput()
        group = ""
    }

    private fun clearInput() {
        letters = ""
        choices = emptyList()
        expanded = false
    }

    override fun onWindowHidden() {
        generation++
        panel?.removeCallbacks(refreshVisible)
        page = Page.KEYS
        clearInput()
        if (panel != null) {
            header.removeAllViews()
            body.removeAllViews()
        }
        super.onWindowHidden()
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        render()
    }
    override fun onFinishInput() {
        generation++
        clearInput()
        capture.privateEditor = false
        super.onFinishInput()
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
                                   candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        cursor = minOf(newSelStart, newSelEnd)
        if (oldSelStart == newSelStart && oldSelEnd == newSelEnd) return
        // A partial choice commits only the selected prefix. Its asynchronous
        // cursor notification must not cancel the syllables still being edited.
        val ownEdit = expectedCursor >= 0 && newSelStart == expectedCursor && newSelEnd == expectedCursor
        expectedCursor = -1
        if (!ownEdit && letters.isNotEmpty()) setCode("")
    }

    private fun commit(text: String, remaining: String = "") {
        if (page != Page.KEYS && restricted) return
        if (currentInputConnection?.commitText(text, 1) != true) return
        if (cursor >= 0) expectedCursor = cursor + text.length
        val reset = page != Page.KEYS || shift && !caps || expanded
        page = Page.KEYS
        if (!caps) shift = false
        panel?.removeCallbacks(refreshVisible)
        if (letters.isNotEmpty()) setCode(remaining)
        if (reset) render()
    }

    private fun choose(word: Word) = commit(word.text, letters.drop(word.consume))
    private fun accept(): String {
        val first = choices.firstOrNull()
        return if (first == null) letters else first.text + letters.drop(first.consume)
    }

    private fun typeCode(c: Char) {
        if (letters.length == 30) {
            Toast.makeText(this, "请先选词，再继续输入", Toast.LENGTH_SHORT).show()
            return
        }
        setCode(letters + c)
    }

    private fun setCode(value: String) {
        val rebuild = expanded
        expanded = false
        letters = value
        choices = if (value.isEmpty()) emptyList() else {
            val data = JSONArray(Native.lookup(value) ?: "[]")
            val pinned = if (restricted) null else pins.getString(value, null)
            val words = List(data.length()) {
                val item = data.getJSONObject(it)
                Word(item.getString("text"), item.getInt("consume"))
            }
            if (pinned == null) words else words.sortedByDescending { it.text == pinned && it.consume == value.length }
        }
        if (rebuild) render() else drawHeader()
    }

    private fun TextView.allowPin(word: Word) {
        if (word.consume != letters.length || capture.privateEditor) return
        setOnLongClickListener {
            if (restricted || word !in choices || word.consume != letters.length) return@setOnLongClickListener false
            val remove = pins.getString(letters, null) == word.text
            pins.edit().apply {
                if (remove) remove(letters) else putString(letters, word.text)
            }.apply()
            Toast.makeText(this@Keyboard, if (remove) "已取消置顶" else "已在本机置顶", Toast.LENGTH_SHORT).show()
            setCode(letters)
            true
        }
    }

    private fun open(target: Page) {
        panel?.removeCallbacks(refreshVisible)
        page = target
        group = ""
        render()
        if (page == Page.PHRASES && !restricted) refreshVisible.run()
    }

    private fun tool(value: String, weight: Float, active: Boolean = false, icon: Glyph? = null, action: () -> Unit) {
        val cap = KeyCap(this, colors, value, if (active) colors.special else colors.board,
            15, glyph = icon, flat = !active, action = action)
        if (active) cap.setTextColor(colors.brand)
        header.put(cap, barHeight - 8, weight, 0)
    }

    private fun drawHeader() {
        if (panel == null) return
        header.removeAllViews()
        header.gravity = Gravity.CENTER_VERTICAL
        if (letters.isNotEmpty()) {
            val band = line(true)
            val prefix = label(letters, 13, colors.hint).apply {
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.START
                setOnClickListener { commit(letters) }
                contentDescription = "输入原文 $letters"
            }
            val codeHeight = if (phoneLandscape) 15 else 19
            band.put(prefix, codeHeight, margin=0)
            val strip = line()
            for ((index, word) in choices.take(12).withIndex()) {
                val chip = key(word.text, colors.board, 20) { choose(word) }.apply {
                    setTextColor(if (index == 0) colors.brand else colors.text)
                    setPadding(dp(12),0,dp(12),0)
                    minWidth = dp(48)
                    allowPin(word)
                }
                strip.addView(chip, -2, dp(barHeight - codeHeight))
            }
            if (choices.isEmpty()) strip.addView(key(letters, colors.board, 17) { commit(letters) }.apply {
                setTextColor(colors.brand)
                setPadding(dp(10),0,dp(10),0)
            }, -2, dp(barHeight-codeHeight))
            band.put(HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(strip)
            }, barHeight-codeHeight, margin=0)
            header.put(band, barHeight, 6f, 0)
            if (choices.isNotEmpty()) tool("", 1f, icon = if (expanded) Glyph.LESS else Glyph.MORE) {
                expanded = !expanded
                render()
            }
            tool("", 1f, icon = Glyph.CLOSE) { setCode("") }
            return
        }
        if (page == Page.KEYS && !restricted) {
            tool(if (layout == Layout.NINE) "全键" else "九键", 1.05f) {
                val nine = layout != Layout.NINE
                zh = true
                prefs.edit().putBoolean("nine", nine).putBoolean("chinese", true).apply()
                changeLayout(typingLayout())
            }
        } else if (!restricted) tool("键盘", 1.05f) { open(Page.KEYS) }
        if (!restricted) {
            tool("常用语", 1.45f, page == Page.PHRASES) { open(if (page == Page.PHRASES) Page.KEYS else Page.PHRASES) }
            tool("剪贴板", 1.45f, page == Page.CLIPS) { open(if (page == Page.CLIPS) Page.KEYS else Page.CLIPS) }
        } else header.put(label("隐私输入", 14, colors.hint), barHeight, 3f, 0)
        tool("切换", 1f) { getSystemService(InputMethodManager::class.java).showInputMethodPicker() }
        tool("", .8f, icon=Glyph.DOWN) { requestHideSelf(0) }
    }

    private fun render() {
        val root = panel ?: return
        val ticket = ++generation
        body.removeAllViews()
        if (restricted) page = Page.KEYS
        drawHeader()
        when (page) {
            Page.KEYS -> when {
                expanded -> drawChoices()
                layout == Layout.NUMBER -> drawNumberPad()
                layout == Layout.SYMBOL -> drawSymbols()
                else -> drawLetters()
            }
            Page.CLIPS -> drawClips(body)
            Page.PHRASES -> {
                val target = group
                val state = cloud.state
                val slot = body
                if (state.loading) {
                    slot.put(label("正在打开收藏…", 15, colors.hint), 48)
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

    private fun drawChoices() {
        val list = GridLayout(this).apply { columnCount = 1 }
        val width = (panel?.width ?: 0).coerceAtLeast(dp(200)) - dp(6)
        var row = line()
        var used = 0
        for ((i, word) in choices.withIndex()) {
            val option = key(word.text, colors.key, 19) { choose(word) }.apply {
                allowPin(word)
                setTextColor(if (i == 0) colors.brand else colors.text)
                ellipsize = TextUtils.TruncateAt.END
            }
            val w = (option.paint.measureText(word.text).toInt() + dp(29)).coerceIn(dp(58),width)
            if (used > 0 && used+w > width) { list.addView(row); row = line(); used = 0 }
            row.addView(option, LinearLayout.LayoutParams(w-dp(4),dp(48)).apply { setMargins(dp(2),dp(2),dp(2),dp(2)) })
            used += w
        }
        list.addView(row)
        body.put(ScrollView(this).apply { addView(list) }, bodyHeight, margin=0)
    }

    private fun row(build: LinearLayout.() -> Unit) {
        body.put(line().apply(build), rowHeight, margin=0)
    }

    private fun LinearLayout.cap(
        value: String, weight: Float = 1f, fill: Int = colors.key, size: Int = 21, hint: String = "",
        icon: Glyph? = null, hold: (() -> Unit)? = null, repeat: Boolean = false,
        slide: ((Int) -> Unit)? = null, action: () -> Unit
    ) {
        put(KeyCap(this@Keyboard, colors, value, fill, size, hint, icon, hold=hold,
            repeat=repeat, slide=slide, action=action), rowHeight, weight, 0)
    }

    private fun changeLayout(target: Layout) {
        if (letters.isNotEmpty()) commit(accept())
        layout = target
        shift = false
        caps = false
        render()
    }

    private fun erase() {
        if (letters.isNotEmpty()) setCode(letters.dropLast(1))
        else sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
    }

    private fun LinearLayout.backspace(weight: Float = 1f) {
        cap("", weight, colors.special, icon=Glyph.BACK, hold=::erase, repeat=true, action=::erase)
    }

    private fun LinearLayout.space(weight: Float) {
        val name = when {
            layout == Layout.NINE -> "九键拼音"
            layout == Layout.LETTERS && zh -> "拼音"
            else -> "空格"
        }
        cap(name, weight, size=15, slide={ delta ->
            if (letters.isEmpty()) repeat(abs(delta)) {
                sendDownUpKeyEvents(if (delta < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
            }
        }) {
            val first = choices.firstOrNull()
            if (first != null) choose(first) else commit(letters.ifEmpty { " " })
        }
    }

    private fun LinearLayout.enter(weight: Float) {
        val info = currentInputEditorInfo
        val options = info?.imeOptions ?: EditorInfo.IME_ACTION_NONE
        val disabled = options and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
        val name = if (disabled) "换行" else info?.actionLabel?.toString()?.takeIf { it.length in 1..3 }
            ?: when (options and EditorInfo.IME_MASK_ACTION) {
                EditorInfo.IME_ACTION_SEARCH -> "搜索"
                EditorInfo.IME_ACTION_GO -> "前往"
                EditorInfo.IME_ACTION_SEND -> "发送"
                EditorInfo.IME_ACTION_NEXT -> "下一项"
                EditorInfo.IME_ACTION_PREVIOUS -> "上一项"
                EditorInfo.IME_ACTION_DONE -> "完成"
                else -> "换行"
            }
        cap(name, weight, colors.primary, if (name.length > 2) 14 else 16) {
            when {
                letters.isNotEmpty() -> commit(letters)
                !disabled && info?.actionLabel != null -> currentInputConnection?.performEditorAction(info.actionId)
                !sendDefaultEditorAction(true) -> sendKeyChar('\n')
            }
        }
    }

    private fun bottom() = row {
        cap("符",1.25f,colors.special,16) { changeLayout(Layout.SYMBOL) }
        cap("123",1.35f,colors.special,16) { changeLayout(Layout.NUMBER) }
        val comma = if (zh) "，" else ","
        val period = if (zh) "。" else "."
        cap(comma,1f) { commit(accept() + comma) }
        space(2.9f)
        cap(period,1f) { commit(accept() + period) }
        cap(if (zh) "中" else "英",1.15f,colors.special,16) {
            if (letters.isNotEmpty()) commit(letters)
            zh = !zh
            if (!restricted) prefs.edit().putBoolean("chinese",zh).apply()
            changeLayout(typingLayout())
        }
        enter(1.65f)
    }

    private fun drawLetters() {
        if (layout == Layout.NINE) {
            val labels = listOf("@", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ")
            for (i in 0..2) row {
                val mark = listOf("，","。","？")[i]
                cap(mark, 1f, colors.special) { commit(accept()+mark) }
                for (j in 0..2) {
                    val index = i*3+j
                    val n = (index+1).toString()
                    cap(labels[index],1.85f,size=18,hint=if (phoneLandscape) "" else n,
                        hold={commit(accept()+n)}) {
                        if (index == 0) commit(accept()+"@") else typeCode(n[0])
                    }
                }
                when (i) {
                    0 -> backspace()
                    1 -> cap("清空",1f,colors.special,14) { setCode("") }
                    else -> cap("！",1f,colors.special) { commit(accept()+"！") }
                }
            }
        } else {
            val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
            val symbols = listOf("1234567890", "@#%&*-+()", if (zh) "、/：；！？…" else "_/:;!?~")
            for ((i, chars) in rows.withIndex()) row {
                if (i == 1) put(View(context), rowHeight, .5f, 0)
                if (i == 2) cap(if (caps) "ABC" else "",1.5f,if (shift) colors.primary else colors.special, size=14,
                    icon=if (caps) null else Glyph.SHIFT,hold={
                        if (letters.isNotEmpty()) commit(letters)
                        caps = !caps; shift = caps; render()
                    }) {
                    if (letters.isNotEmpty()) commit(letters)
                    val now = SystemClock.uptimeMillis()
                    caps = shift && !caps && now-lastShift < 350
                    shift = caps || !shift
                    lastShift = now
                    render()
                }
                for ((j,c) in chars.withIndex()) {
                    val letter = if (shift) c.uppercase() else c.toString()
                    val alt = symbols[i][j].toString()
                    cap(letter, hint=if (phoneLandscape) "" else alt, hold={ commit(accept()+alt) }) {
                        if (zh && !shift) typeCode(c) else commit(letter)
                    }
                }
                if (i == 1) put(View(context), rowHeight, .5f, 0)
                if (i == 2) backspace(1.5f)
            }
        }
        bottom()
    }

    private fun drawNumberPad() {
        for (i in 0..2) row {
            val symbol = listOf("+","-","/")[i]
            cap(symbol,fill=colors.special) { commit(symbol) }
            for (j in 1..3) {
                val n = (3*i+j).toString()
                cap(n,1.6f,size=23) { commit(n) }
            }
            when (i) {
                0 -> backspace()
                1 -> cap("#",fill=colors.special) { commit("#") }
                else -> cap("*",fill=colors.special) { commit("*") }
            }
        }
        row {
            cap("符",1f,colors.special,16) { changeLayout(Layout.SYMBOL) }
            cap(if (zh) "返回" else "ABC",1.6f,colors.special,16) { changeLayout(typingLayout()) }
            cap("0",1.6f,size=23) { commit("0") }
            cap(".",1f) { commit(".") }
            enter(1.6f)
        }
    }

    private fun drawSymbols() {
        val primary = if (zh) listOf("，。？！、：；…", "（）《》“”【】") else listOf(",.?!/:;~", "()<>\"'[]")
        for (marks in primary + "@#%&_-+=") row {
            for (symbol in marks) cap(symbol.toString(),size=19) { commit(symbol.toString()) }
        }
        row {
            cap("返回",1.4f,colors.special,15) { changeLayout(typingLayout()) }
            cap("123",1.3f,colors.special,15) { changeLayout(Layout.NUMBER) }
            space(2.4f)
            backspace(1.4f)
            enter(1.5f)
        }
    }

    private fun drawClips(root: LinearLayout) {
        val body = line(true)
        val items = capture.rows
        if (items.isEmpty()) {
            val hint = if (capture.enabled) "复制文字后，会暂存在这里" else "请在 Ea 输入法中开启「记录新复制的文字」"
            body.put(label(hint, 14, colors.hint), 56)
        } else {
            val top = line()
            val dest = if (cloud.state.signedIn) "收藏到 Alinko" else "收藏到本机"
            top.put(label("最近复制 · ${items.size}    $dest", 13, colors.hint), 36, 3f)
            top.put(key("清空", colors.special, 14) { capture.clear() }.apply { setTextColor(colors.text) }, 36, 1f)
            body.put(top, 40)
            for (text in items) {
                val row = line()
                row.put(item(text) { commit(text) }, 58, 3.6f)
                val save = key("收藏", colors.special, 14) {}.apply { setTextColor(colors.brand) }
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
        root.put(ScrollView(this).apply { addView(body) },bodyHeight,margin=0)
    }

    private fun item(text: String, select: () -> Unit) = key(text, fill = colors.key, size = 15, action = select).apply {
        setTextColor(colors.text)
        isSingleLine = false
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        gravity = android.view.Gravity.CENTER_VERTICAL
        setPadding(dp(12),0,dp(12),0)
    }

    private fun drawPhrases(slot: LinearLayout, data: JSONObject?) {
        if (data == null) { slot.put(label("收藏读取失败",15,colors.hint), 44); return }
        val tabs = data.getJSONArray("tabs")
        if (group.isNotEmpty() && (0 until tabs.length()).none { tabs.getJSONObject(it).getString("id") == group }) {
            group = ""
            render()
            return
        }
        val strip = line()
        fun addTab(id: String, title: String) {
            strip.addView(key(title, if (group == id) colors.special else colors.board, 14) {
                group = id; render()
            }.apply { setTextColor(colors.text); setPadding(dp(15),0,dp(15),0) }, -2, dp(36))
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
                        if (value == null) setTextColor(colors.hint)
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
        if (rows.length() == 0) slot.put(label(empty,14,colors.hint),64)
        else slot.put(list,bodyHeight-38,margin=0)
    }
}
