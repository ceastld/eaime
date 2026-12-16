package cc.alinko.eaime

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class Setup : Activity() {
    private lateinit var updates: UpdatePanel
    private val library by lazy { Library(this) }
    private val cloud by lazy { Alinko.from(this) }
    private lateinit var account: android.widget.LinearLayout
    private lateinit var offline: android.widget.LinearLayout
    private val update: () -> Unit = { refresh() }
    private lateinit var summary: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("keyboard", MODE_PRIVATE)
        val page = line(true).apply {
            setBackgroundColor(base)
            setPadding(dp(16), dp(26), dp(16), dp(20))
            updates = UpdatePanel(this@Setup, savedInstanceState)
            put(line().apply {
                gravity = android.view.Gravity.CENTER_VERTICAL
                put(label("Ea 输入法", 26), 48, 1.6f, 0)
                put(updates.button, 48, 1f, 0)
            }, 54)
            put(label("同一账号，手机和电脑共用收藏", 14, muted), 32)
            put(line().apply {
                put(key("发截图到电脑", accent, 16) {
                    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        type = "image/*"
                        addCategory(Intent.CATEGORY_OPENABLE)
                    }, 2)
                }, 52, 1.45f)
                put(key("我的收藏", Color.WHITE, 16) {
                    startActivity(Intent(this@Setup, BrowseFavorites::class.java))
                }, 52, 1f)
            }, 56)
            put(label("也可在截图或相册里点「分享 → 发到电脑 · Ea 收藏」。无需切换输入法。", 13, muted), 52)
            account = line(true)
            addView(account)
            put(label("输入法设置", 18), 42)
            put(key("1   在系统设置中启用", accent) {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            }, 48)
            put(key("2   选择 Ea 输入法") {
                getSystemService(InputMethodManager::class.java).showInputMethodPicker()
            }, 48)
            put(label("试一试", 18), 44)
            put(EditText(this@Setup).apply {
                hint = "试试 nh 或九键 64426，选出「你好」"
                textSize = 16f
                setBackgroundColor(Color.WHITE)
                setPadding(dp(12),dp(6),dp(12),dp(6))
            }, 80)
            put(Switch(this@Setup).apply {
                text = "记录新复制的文字"
                isChecked = prefs.getBoolean("listen", false)
                setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("listen", on).apply() }
            }, 46)
            put(label("仅默认输入法可用。最多暂存 20 条，关闭即清空。标记为敏感的内容会跳过。", 13, muted), 52)
            offline = line(true)
            addView(offline)
        }
        offline.apply {
            put(label("本机常用语", 18), 40)
            summary = label("", 13, muted)
            put(summary, 48)
            put(line().apply {
                put(key("载入示例") { load { assets.open("favorites.json") } }, 44, 1f)
                put(key("导入收藏 JSON") {
                    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        type = "*/*"; addCategory(Intent.CATEGORY_OPENABLE)
                    }, 1)
                }, 44, 1f)
            }, 48)
            put(line().apply {
                put(key("移除导入内容", soft) { confirm("移除导入内容") { library.clearSource() } }, 42, 1f)
                put(key("清空本机收藏", soft) { confirm("清空本机收藏") { library.clearLocal() } }, 42, 1f)
            }, 46)
            put(label("未登录时使用本机收藏。导入仅支持 BetterClip v1 收藏快照，最大 1 MiB。示例和导入内容不会上传。", 13, muted), 72)
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(base)
            addView(page)
            if (android.os.Build.VERSION.SDK_INT >= 35) {
                setOnApplyWindowInsetsListener { view, insets ->
                    val type = android.view.WindowInsets.Type.systemBars() or
                        android.view.WindowInsets.Type.displayCutout() or android.view.WindowInsets.Type.ime()
                    val padding = insets.getInsets(type)
                    view.setPadding(padding.left, padding.top, padding.right, padding.bottom)
                    insets
                }
            }
        })
    }

    private fun confirm(title: String, action: () -> Unit) {
        AlertDialog.Builder(this).setMessage("$title？").setNegativeButton("取消", null)
            .setPositiveButton("确认") { _, _ -> action(); refresh() }.show()
    }

    private fun refresh() {
        summary.text = getString(R.string.summary, if (library.hasSource) "已载入收藏快照" else "未载入快照", library.count)
        val s = cloud.state
        offline.visibility = if (s.signedIn || s.loading) android.view.View.GONE else android.view.View.VISIBLE
        account.removeAllViews()
        account.apply {
            put(label("Alinko 收藏", 18), 36)
            when {
                s.loading -> put(label("正在打开本机缓存…", 14, muted), 52)
                s.signingIn -> put(key("等待浏览器授权 · 取消", soft) { cloud.cancelLogin() }, 46)
                else -> {
                    val note = when {
                        s.message.isNotBlank() -> s.message
                        !s.signedIn -> "登录电脑上使用的 Alinko 账号。电脑端需在 BetterClip 开启云端收藏。"
                        s.busy -> "正在同步收藏…"
                        s.syncedAt > 0 -> "上次同步 " + android.text.format.DateFormat.format("HH:mm:ss", s.syncedAt)
                        else -> "正在使用账号缓存"
                    }
                    val status = if (!s.signedIn) note else
                        s.name.orEmpty().take(24) + " · " + s.pendingLabel() + "\n" + note
                    put(label(status, 14, muted), 58)
                    put(line().apply {
                        if (s.signedIn && !s.expired) {
                            put(key(if (s.busy) "同步中…" else "立即同步", accent) { cloud.refresh() },46,2f)
                        } else {
                            put(key(if (s.expired) "重新登录" else "登录 Alinko", accent) {
                                cloud.login { url -> startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
                            },46,2f)
                        }
                        if (s.signedIn) put(key("退出", soft) {
                            val warning = if (s.pending > 0) "，将丢弃 ${s.pending} 条待同步收藏" else ""
                            confirm("退出 Alinko 并清除本机账号缓存$warning") { cloud.logout() }
                        },46,1f)
                    },50)
                    if (s.signedIn && !s.expired && library.count > 0) {
                        put(key("将 ${library.count} 条本机收藏加入账号", Color.WHITE, 14) {
                            confirm("将本机收藏加入当前账号并保留本机副本") {
                                cloud.save(library::localAdditions) { ok ->
                                    Toast.makeText(this@Setup, if (ok) "已加入账号收藏" else "未能加入", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },42)
                    }
                    if (s.signedIn) put(label("键盘中的常用语来自这个账号。点「收藏」会同步到已开启云端收藏的电脑。", 13, muted), 50)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        cloud.observe(update)
        cloud.refresh()
    }
    override fun onStop() {
        cloud.remove(update)
        super.onStop()
    }
    override fun onResume() { super.onResume(); refresh(); updates.resume() }
    override fun onSaveInstanceState(outState: Bundle) {
        updates.save(outState)
        super.onSaveInstanceState(outState)
    }
    override fun onDestroy() {
        updates.close()
        super.onDestroy()
    }
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 2 && resultCode == RESULT_OK) data?.data?.let { uri ->
            startActivity(Intent(this, SendImage::class.java).apply {
                action = Intent.ACTION_SEND
                type = "image/*"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        }
        if (requestCode == 1 && resultCode == RESULT_OK) data?.data?.let { uri ->
            load { checkNotNull(contentResolver.openInputStream(uri)) }
        }
    }

    private fun load(open: () -> java.io.InputStream) {
        Thread {
            val ok = runCatching {
                val bytes = open().use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        require(out.size() + count <= 1024 * 1024)
                        out.write(buffer, 0, count)
                    }
                    out.toByteArray()
                }
                library.replace(bytes.decodeToString(throwOnInvalidSequence = true))
            }.getOrDefault(false)
            runOnUiThread {
                refresh()
                Toast.makeText(this, if (ok) "已载入收藏" else "无法读取，请检查格式和大小", Toast.LENGTH_SHORT).show()
            }
        }.start()
    }
}
