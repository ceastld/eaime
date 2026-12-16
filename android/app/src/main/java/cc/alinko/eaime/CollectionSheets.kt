package cc.alinko.eaime

import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.*

private fun BrowseFavorites.sheet(title: String, build: LinearLayout.(Dialog) -> Unit): Dialog {
    hideKeys()
    popup?.dismiss()
    val dialog = Dialog(this).apply {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setCanceledOnTouchOutside(true)
    }
    val content = line(true).apply {
        background = round(colors.surface,23)
        setPadding(dp(17),dp(7),dp(17),dp(18))
        place(horizontal().apply {
            place(txt(title,19,colors.ink,true).apply { paint.isFakeBoldText = true },0,54,1f,left=3)
            place(Symbol(context,Mark.CLOSE,colors.quiet,20).apply {
                press("关闭") { dialog.dismiss() }
            },44,48)
        },h=56)
        build(dialog)
    }
    dialog.setContentView(content)
    dialog.window?.apply {
        setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        setGravity(Gravity.BOTTOM)
        setDimAmount(.35f)
        setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        decorView.setPadding(dp(8),dp(8),dp(8),dp(9))
    }
    dialog.show()
    dialog.window?.setLayout(dp(resources.configuration.screenWidthDp.coerceAtMost(620)), -2)
    popup = dialog
    return dialog
}

internal fun BrowseFavorites.showFolders(folders: List<Directory>, selected: String, picked: (String) -> Unit) {
    val c = colors
    val entries = listOf(Directory("","全部收藏",0)) + folders
    sheet("选择收藏夹") { dialog ->
        val list = ListView(this@showFolders).apply {
            divider = null
            adapter = object : BaseAdapter() {
                override fun getCount() = entries.size
                override fun getItem(position: Int) = entries[position]
                override fun getItemId(position: Int) = position.toLong()
                override fun getView(position: Int, convert: View?, parent: ViewGroup): View {
                    val folder = getItem(position)
                    val chosen = folder.id == selected
                    return horizontal().apply {
                        val fg = if (chosen) c.primary else c.body
                        background = round(if (chosen) c.mint else Color.TRANSPARENT,12)
                        place(Symbol(context,if (position == 0) Mark.BOOK else Mark.FOLDER,fg,20),26,52,
                            left=10+folder.depth.coerceAtMost(6)*15)
                        place(txt(folder.title.ifBlank { "未命名" },16,fg,chosen),0,52,1f,left=10)
                        if (chosen) place(Symbol(context,Mark.CHECK,c.primary,20),44,50)
                        press(folder.title) { dialog.dismiss(); picked(folder.id) }
                    }
                }
            }
        }
        place(list,h=(entries.size*52).coerceAtMost((resources.configuration.screenHeightDp*.62).toInt()))
        list.setSelection(entries.indexOfFirst { it.id == selected }.coerceAtLeast(0))
        if (folders.isEmpty()) place(txt("暂无其他收藏夹",14,c.quiet),h=42,left=10)
    }
}

internal fun BrowseFavorites.showDetail(row: FavoriteEntry) {
    val c = colors
    val body = row.text
    sheet(row.heading()) { dialog ->
        val viewer = txt(body ?: "这条收藏需要在电脑端查看。",17,c.ink).apply {
            maxLines = Int.MAX_VALUE
            ellipsize = null
            setTextIsSelectable(true)
            setLineSpacing(dp(6).toFloat(),1f)
            setPadding(dp(6),dp(12),dp(6),dp(16))
        }
        val details = listOfNotNull(row.folder,row.whenSaved().takeIf { it.isNotBlank() }).joinToString("   ·   ")
        if (details.isNotBlank()) place(txt(details,13,c.quiet),h=24,left=6)
        val textBox = ScrollView(context).apply { addView(viewer) }
        val limit = (resources.configuration.screenHeightDp*.54).toInt()
        viewer.measure(View.MeasureSpec.makeMeasureSpec(dp(resources.configuration.screenWidthDp.coerceAtMost(620)-62),
            View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
        place(textBox,h=(viewer.measuredHeight/resources.displayMetrics.density).toInt().coerceIn(76,limit.coerceAtLeast(76)))
        if (body != null) place(horizontal().apply {
            val link = if (row.category == "link") Uri.parse(body.trim()) else null
            if (link != null && link.scheme?.lowercase() in listOf("https","http") && !link.host.isNullOrEmpty()) {
                place(control(Mark.OPEN,"浏览器打开",c.field,c.ink) {
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW,link)) }.onFailure { toast("没有可用的浏览器") }
                },0,48,1f)
                place(View(context),10,1)
            }
            place(control(Mark.COPY,"复制全文",c.cta,Color.WHITE) {
                copyValue(body)
                dialog.dismiss()
            },0,48,1f)
        },h=52,top=6)
    }
}

internal fun BrowseFavorites.createText() {
    val c = colors
    val signed = cloud.state.signedIn
    val edit = EditText(this).apply {
        gravity = Gravity.TOP or Gravity.START
        textSize = 16f
        setTextColor(c.ink)
        setHintTextColor(c.quiet)
        background = round(c.field,14)
        setPadding(dp(14),dp(12),dp(14),dp(12))
        hint = "输入或粘贴要收藏的文字"
        setHorizontallyScrolling(false)
        minLines = 3
    }
    val dialog = sheet("新建文字收藏") { dialog ->
        place(edit,h=130,top=4)
        place(txt(if (signed) "保存到 Alinko 收藏，自动同步到电脑" else "保存在本机，登录后可迁移到账号",13,c.quiet),h=40)
        lateinit var save: LinearLayout
        save = control(Mark.BOOK,"保存收藏",c.cta,Color.WHITE) {
            val text = edit.text.toString()
            when {
                text.isBlank() -> edit.error = "请输入内容"
                text.length > 16384 -> edit.error = "最多可保存 16384 个字符"
                signed != cloud.state.signedIn || cloud.state.loading -> toast("账号已变更，请重新打开")
                else -> {
                    save.isEnabled = false
                    edit.isEnabled = false
                    val done: (Boolean) -> Unit = { ok ->
                        if (!isDestroyed) {
                            if (ok) {
                                dialog.dismiss()
                                showAll()
                                toast(if (signed) "已加入收藏" else "已存入本机")
                            } else {
                                save.isEnabled = true
                                edit.isEnabled = true
                                toast("未能保存，请检查账号或剩余空间")
                            }
                        }
                    }
                    if (signed) cloud.save({ listOf(Addition(text)) }, done)
                    else worker.execute {
                        val ok = runCatching { library.save(text) }.getOrDefault(false)
                        runOnUiThread { done(ok) }
                    }
                }
            }
        }
        place(save,h=48)
    }
    dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
        WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    edit.requestFocus()
}
