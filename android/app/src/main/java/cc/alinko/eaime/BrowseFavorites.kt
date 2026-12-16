package cc.alinko.eaime

import android.app.Activity
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.core.view.WindowCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import java.util.concurrent.Executors

internal class FavoriteEntry(val id: String, val title: String, val category: String, val kind: String,
    val text: String?, val folder: String?, val created: Long?, val photo: Photo?)
internal class Directory(val id: String, val title: String, val depth: Int)
internal class LibraryPage(val total: Int, val matched: Int, val folders: List<Directory>, val rows: List<FavoriteEntry>)

class BrowseFavorites : Activity() {
    internal val colors by lazy { ShelfColors(this) }
    internal val cloud by lazy { Alinko.from(this) }
    internal val library by lazy { Library(this) }
    internal val worker = Executors.newSingleThreadExecutor()
    internal val photos by lazy { LibraryPhotos(this) }
    private lateinit var search: EditText
    private lateinit var status: TextView
    private lateinit var cloudIcon: Symbol
    private lateinit var sync: LinearLayout
    private lateinit var organize: TextView
    private lateinit var tabs: LinearLayout
    private lateinit var folderButton: LinearLayout
    private lateinit var folderName: TextView
    private lateinit var count: TextView
    private lateinit var list: GridView
    private lateinit var placeholder: LinearLayout
    private lateinit var actionsBar: LinearLayout
    private val items = mutableListOf<FavoriteEntry>()
    private var folders: List<Directory> = emptyList()
    private var kind = ""
    private var group = ""
    private var query = ""
    internal var highlight = ""
        private set
    private var matched = 0
    private var nextIndex = 0
    private var showingGallery = false
    private var showingCompact = false
    private val displayPrefs by lazy { getSharedPreferences("collection_display", MODE_PRIVATE) }
    private val compactKey get() = if (kind == "image") "compact_pictures" else "compact"
    private val compact get() = displayPrefs.getBoolean(compactKey,false)
    private var requested = false
    private var needsSource = true
    private var previous: ShelfView? = null
    private var ticket = 0
    private var accountName: String? = null
    private val changed: () -> Unit = { update() }
    private val filter = Runnable { load(reset = true) }
    private val timer = object : Runnable {
        override fun run() {
            if (!cloud.state.busy && !cloud.state.expired && cloud.state.signedIn) cloud.refresh()
            list.postDelayed(this,30000)
        }
    }
    internal var popup: Dialog? = null

    private val cards = object : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getViewTypeCount() = 3
        override fun getItemViewType(position: Int) = if (showingCompact) 2 else if (showingGallery) 1 else 0
        override fun getView(position: Int, old: View?, parent: ViewGroup): View {
            val entry = getItem(position)
            if (showingCompact) {
                val row = old as? CompactCell ?: CompactCell(this@BrowseFavorites)
                row.bind(entry, cloud.state.view?.waiting?.contains(entry.id) == true)
                return row
            }
            val card = old as? FavoriteCell ?: FavoriteCell(this@BrowseFavorites,showingGallery)
            card.bind(entry, cloud.state.view?.waiting?.contains(entry.id) == true)
            return card
        }
    }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = colors
        window.statusBarColor = c.surface
        window.navigationBarColor = c.surface
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !c.night
            isAppearanceLightNavigationBars = !c.night
        }
        kind = savedInstanceState?.getString("kind").orEmpty()
        group = savedInstanceState?.getString("folder").orEmpty()
        query = savedInstanceState?.getString("query").orEmpty()
        nextIndex = savedInstanceState?.getInt("first") ?: 0
        val root = line(true).apply {
            setBackgroundColor(c.surface)
            place(horizontal().apply {
                setPadding(dp(17),0,dp(6),0)
                place(txt("我的收藏",24,c.ink,true).apply { paint.isFakeBoldText = true },-2,48)
                count = txt("",14,c.quiet,true)
                place(count,0,48,1f,left=8)
                cloudIcon = Symbol(context,Mark.CLOUD,c.primary,19)
                status = txt("",13,c.primary,true)
                sync = horizontal().apply {
                    setPadding(dp(6),0,dp(7),0)
                    place(cloudIcon,21,44)
                    place(status,-2,44,left=4)
                    press { onSync() }
                }
                place(sync,-2,48)
                organize = txt("整理",15,c.primary,true).apply {
                    gravity = Gravity.CENTER
                    visibility = View.GONE
                    press("整理收藏") {
                        hideKeys()
                        if (cloud.state.pending > 0) {
                            toast("请先同步待传收藏再整理")
                            cloud.refresh()
                        } else startActivity(Intent(context,CloudEditor::class.java))
                    }
                }
                place(organize,48,48)
                place(Symbol(context, Mark.SETTINGS,c.body,23).apply {
                    press("设置与检查更新") {
                        hideKeys()
                        startActivity(Intent(context,Setup::class.java))
                    }
                },48,48)
            },h=66)
            place(searchBar(),h=48)
            tabs = horizontal().apply { setPadding(dp(10),0,dp(10),0) }
            place(tabs,h=54)
            place(View(context).apply { setBackgroundColor(c.hairline) },h=1)
            list = GridView(context).apply {
                numColumns = 1
                stretchMode = GridView.STRETCH_COLUMN_WIDTH
                setPadding(dp(14),dp(12),dp(14),dp(18))
                clipToPadding = false
                horizontalSpacing = dp(10)
                verticalSpacing = dp(10)
                selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
                isVerticalScrollBarEnabled = false
                adapter = cards
                setOnScrollListener(object : AbsListView.OnScrollListener {
                    override fun onScrollStateChanged(view: AbsListView?, state: Int) {
                        if (state == AbsListView.OnScrollListener.SCROLL_STATE_TOUCH_SCROLL) hideKeys()
                    }
                    override fun onScroll(view: AbsListView?, start: Int, visible: Int, total: Int) {
                        if (visible > 0 && start + visible >= total-8 && total < matched && !requested)
                            load(append = true)
                    }
                })
            }
            placeholder = line(true).apply { gravity = Gravity.CENTER; setPadding(dp(22),0,dp(22),0) }
            place(FrameLayout(context).apply {
                setBackgroundColor(c.page)
                addView(list)
                addView(placeholder)
            },h=0,weight=1f)
            place(View(context).apply { setBackgroundColor(c.hairline) },h=1)
            actionsBar = horizontal().apply {
                setPadding(dp(15),0,dp(15),0)
                place(control(Mark.EDIT,"新建文字",c.field,c.ink) { createText() },0,48,1f)
                place(control(Mark.DESKTOP,"发截图到电脑",c.cta,Color.WHITE) {
                    hideKeys()
                    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        type = "image/*"
                        addCategory(Intent.CATEGORY_OPENABLE)
                    }, 2)
                },0,48,1.33f,10)
            }
            place(actionsBar,h=72)
            isFocusableInTouchMode = true
            requestFocus()
        }
        privateContent(root,c.surface)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            actionsBar.visibility = if (insets.isVisible(WindowInsetsCompat.Type.ime())) View.GONE else View.VISIBLE
            insets
        }
        drawTabs()
        empty("正在读取收藏…")
    }

    private fun searchBar() = horizontal().apply {
        val c = colors
        setPadding(dp(15),0,dp(15),0)
        place(horizontal().apply {
            setPadding(dp(12),0,0,0)
            background = round(c.field,13)
            place(Symbol(context,Mark.SEARCH,c.quiet,20),21,42)
            val clear = Symbol(context,Mark.CLOSE,c.quiet,17).apply {
                visibility = if (query.isBlank()) View.GONE else View.VISIBLE
                press("清空搜索") { search.setText("") }
            }
            search = EditText(context).apply {
                setText(query)
                hint = "搜索收藏"
                background = null
                setPadding(dp(8),0,0,0)
                setTextColor(c.ink)
                setHintTextColor(c.quiet)
                setSingleLine()
                textSize = 15f
                inputType = InputType.TYPE_CLASS_TEXT
                imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                setOnEditorActionListener { _,_,_ -> hideKeys(); true }
                doAfterTextChanged {
                    query = it.toString()
                    clear.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
                    removeCallbacks(filter)
                    postDelayed(filter,150)
                }
            }
            place(search,0,46,1f)
            place(clear,40,44)
        },0,46,1f)
        folderName = txt("收藏夹",14,c.body,true).apply { maxWidth = dp(80) }
        folderButton = horizontal().apply {
            background = round(c.field,13)
            setPadding(dp(11),0,dp(10),0)
            place(Symbol(context,Mark.FOLDER,c.body,19),21,42)
            place(folderName,-2,42,left=5)
            place(Symbol(context,Mark.DOWN,c.body,14),16,42,left=3)
            press("选择收藏夹") { showFolders(folders,group) { selected ->
                group = selected
                load(reset=true)
            } }
        }
        place(folderButton,-2,46,left=9)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if (requestCode == 2 && resultCode == RESULT_OK) data?.data?.let { uri ->
            startActivity(Intent(this, SendImage::class.java).apply {
                action = Intent.ACTION_SEND
                type = "image/*"
                putExtra(Intent.EXTRA_STREAM,uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        }
    }

    internal fun hideKeys() {
        if (search.hasFocus()) {
            getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(search.windowToken,0)
            search.clearFocus()
        }
    }

    private fun drawTabs() {
        tabs.removeAllViews()
        for ((type,title) in listOf("" to "全部","image" to "图片","text" to "文字","link" to "链接","other" to "其他")) {
            val chosen = kind == type
            val tone = if (chosen) colors.primary else colors.quiet
            val tab = line(true).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                place(txt(title,15,tone,chosen).apply { gravity = Gravity.CENTER; paint.isFakeBoldText = chosen },-1,47)
                place(View(context).apply { background = round(if (chosen) tone else Color.TRANSPARENT,3) },26,3)
                isSelected = chosen
                press(title) {
                    hideKeys()
                    if (kind == type) list.smoothScrollToPosition(0)
                    else { kind = type; drawTabs(); load(reset=true) }
                }
            }
            tabs.place(tab,0,51,1f)
        }
        tabs.place(View(this).apply { setBackgroundColor(colors.hairline) },1,17)
        val target = if (!compact) Mark.LIST else if (kind == "image") Mark.GRID else Mark.CARDS
        tabs.place(Symbol(this,target,colors.body,20).apply {
            press(if (compact) "切换到卡片" else "切换到紧凑列表") {
                hideKeys()
                displayPrefs.edit().putBoolean(compactKey,!compact).apply()
                drawTabs()
                val first = list.firstVisiblePosition
                applyLayout()
                cards.notifyDataSetChanged()
                list.setSelection(first.coerceAtLeast(0))
            }
        },48,48)
    }

    private fun applyLayout() {
        showingCompact = compact
        showingGallery = kind == "image" && !showingCompact
        list.setBackgroundColor(if (showingCompact) colors.surface else colors.page)
        list.verticalSpacing = if (showingCompact) 0 else dp(10)
        val pad = if (showingCompact) 0 else dp(14)
        list.setPadding(pad,if (showingCompact) 0 else dp(12),pad,dp(18))
        list.numColumns = if (showingGallery) (resources.configuration.screenWidthDp/165).coerceIn(2,5) else 1
    }

    private fun onSync() {
        hideKeys()
        val s = cloud.state
        when {
            s.loading || s.busy -> Unit
            s.signingIn -> cloud.cancelLogin()
            !s.signedIn || s.expired -> cloud.login { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) }
            else -> cloud.refresh(readAll = true)
        }
    }

    private fun update() {
        val s = cloud.state
        status.text = when {
            s.loading -> "读取中"
            s.signingIn -> "取消登录"
            s.expired -> "重新登录"
            !s.signedIn -> "登录同步"
            s.busy -> "同步中"
            s.pending > 0 -> "待传 " + s.pending
            s.message.isNotBlank() -> "重试"
            s.syncedAt > 0 -> "已同步"
            else -> "同步"
        }
        val warning = s.message.isNotEmpty() || s.expired || s.pending > 0
        val tone = if (warning) colors.amber else colors.primary
        cloudIcon.mark = if (s.signedIn && !s.busy && !warning) Mark.CLOUD else Mark.SYNC
        cloudIcon.tone = tone
        cloudIcon.invalidate()
        status.setTextColor(tone)
        sync.contentDescription = status.text.toString() + if (s.signedIn) "，点击刷新收藏" else ""
        sync.isEnabled = !s.loading && !s.busy
        organize.visibility = if (s.signedIn && !s.expired && !s.loading && !s.signingIn) View.VISIBLE else View.GONE
        status.visibility = if (organize.visibility == View.VISIBLE && !warning) View.GONE else View.VISIBLE
        sync.minimumWidth = dp(44)
        sync.gravity = Gravity.CENTER
        if (s.loading) return
        val switched = accountName != s.name || (previous != null) != (s.view != null)
        val clear = switched && (previous != null || !needsSource)
        if (clear) {
            popup?.dismiss()
            photos.reset()
            items.clear()
            nextIndex = 0
            count.text = ""
            matched = 0
            folders = emptyList()
            group = ""
            kind = ""
            search.setText("")
            search.removeCallbacks(filter)
            drawTabs()
            cards.notifyDataSetChanged()
        }
        accountName = s.name
        if (needsSource || previous !== s.view) {
            previous = s.view
            needsSource = false
            load(replace = true, reset = clear)
        } else if (items.isEmpty() && !requested) showEmpty()
    }

    private var indexed: Any? = null // accessed only on the collection worker
    private var sourceKey: Any = Any()
    private fun load(append: Boolean = false, reset: Boolean = false, replace: Boolean = false) {
        if (isDestroyed || cloud.state.loading || (append && requested)) return
        if (replace) sourceKey = Any()
        if (reset) nextIndex = 0
        else if (!append && items.isNotEmpty()) nextIndex = list.firstVisiblePosition
        val source = sourceKey
        val view = cloud.state.view
        val serial = ++ticket
        val target = group
        val needle = query
        val type = kind
        val from = if (append) items.size else 0
        requested = true
        worker.execute {
            val result = runCatching {
                val raw = if (indexed !== source) view?.source ?: library.snapshot() else null
                val page = checkNotNull(Native.browse(raw,target,needle,type,from))
                indexed = source
                json.fromJson(page, LibraryPage::class.java)
            }
            runOnUiThread {
                if (isDestroyed || ticket != serial || view !== cloud.state.view) return@runOnUiThread
                requested = false
                val page = result.getOrNull()
                if (page == null) {
                    empty("暂时无法打开收藏","请重新读取本机数据。","重试") { load(replace=true) }
                    return@runOnUiThread
                }
                if (!append) {
                    highlight = needle.trim()
                    folders = page.folders
                    val folder = folders.find { it.id == group }
                    if (group.isNotEmpty() && folder == null) {
                        group = ""
                        load(reset=true)
                        return@runOnUiThread
                    }
                    folderName.text = folder?.title ?: "收藏夹"
                    folderButton.background = round(if (folder == null) colors.field else colors.mint,13)
                    folderName.setTextColor(if (folder == null) colors.body else colors.primary)
                    items.clear()
                    applyLayout()
                }
                items.addAll(page.rows)
                matched = page.matched
                count.text = if (page.total > 0) matched.toString() else ""
                placeholder.visibility = View.GONE
                list.visibility = View.VISIBLE
                cards.notifyDataSetChanged()
                if (items.isEmpty()) showEmpty()
                else if (!append) list.setSelection(nextIndex.coerceIn(0,items.lastIndex))
                if (nextIndex >= items.size && items.size < matched && page.rows.isNotEmpty()) {
                    list.post {
                        if (!isDestroyed && serial == ticket && !requested) load(append=true)
                    }
                } else if (append && nextIndex >= from && from != 0) list.setSelection(nextIndex)
            }
        }
    }

    private fun empty(title: String, note: String = "", label: String = "", action: () -> Unit = {}) {
        list.visibility = View.GONE
        placeholder.visibility = View.VISIBLE
        placeholder.removeAllViews()
        placeholder.apply {
            place(Symbol(context, if (query.isBlank()) Mark.BOOK else Mark.SEARCH,colors.primary,31).apply {
                background = round(colors.mint,22)
            },66,66)
            place(txt(title,18,colors.ink,true).apply { gravity = Gravity.CENTER; maxLines = 2 },-1,-2,top=16)
            if (note.isNotEmpty()) place(txt(note,14,colors.quiet).apply {
                gravity = Gravity.CENTER
                maxLines = 4
                setLineSpacing(dp(5).toFloat(),1f)
            },-1,-2,top=9)
            if (label.isNotEmpty()) place(txt(label,15,colors.primary,true).apply {
                gravity = Gravity.CENTER
                background = round(colors.mint,13)
                press(label,13,action)
            },158,48,top=18)
        }
    }

    private fun showEmpty() {
        val s = cloud.state
        when {
            query.isNotBlank() || kind.isNotBlank() || group.isNotBlank() ->
                empty("没有匹配的收藏","换个关键词或切换收藏夹试试。","清除筛选") {
                    group = ""; kind = ""; search.setText("")
                    search.removeCallbacks(filter)
                    drawTabs()
                    hideKeys()
                    load(reset=true)
                }
            s.busy || s.loading -> empty("正在读取收藏…")
            s.signingIn -> empty("等待浏览器授权","登录后返回这里就能看到电脑上的收藏。","取消登录") { onSync() }
            !s.signedIn || s.expired -> empty("让收藏随手可用",
                s.message.ifBlank { "登录同一个 Alinko 账号，查看电脑收藏，\n也能把手机截图发到电脑。" },"登录 Alinko") { onSync() }
            s.message.isNotBlank() -> empty("暂时无法同步",s.message,"重试") { onSync() }
            else -> empty("还没有收藏","新建一条文字，或把相册里的图片发到电脑。","新建文字") { createText() }
        }
    }

    internal fun copyValue(text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("收藏",text))
        if (android.os.Build.VERSION.SDK_INT < 33) toast("已复制")
    }
    internal fun toast(text: String) = Toast.makeText(this,text,Toast.LENGTH_SHORT).show()
    internal fun showAll() {
        kind = ""; group = ""; search.setText("")
        search.removeCallbacks(filter)
        drawTabs()
        load(reset=true,replace=true)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) photos.resume()
    }

    override fun onSaveInstanceState(out: Bundle) {
        out.putString("kind",kind)
        out.putString("folder",group)
        out.putString("query",query)
        out.putInt("first",list.firstVisiblePosition)
        super.onSaveInstanceState(out)
    }
    override fun onStart() {
        super.onStart()
        if (!cloud.state.signedIn) needsSource = true
        cloud.observe(changed)
        timer.run()
    }
    override fun onStop() {
        list.removeCallbacks(timer)
        cloud.remove(changed)
        super.onStop()
    }
    override fun onDestroy() {
        ++ticket
        search.removeCallbacks(filter)
        popup?.dismiss()
        photos.reset()
        worker.shutdownNow()
        super.onDestroy()
    }
}
