package cc.alinko.eaime.probe

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.os.PersistableBundle
import android.widget.*

/** Test-only foreground editor, installed with a separate UID on the disposable emulator. */
class Source : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val clipboard = getSystemService(ClipboardManager::class.java)
        val sample = "跨应用测试 🌿\n第二行  "
        val editor = EditText(this).apply { hint = "测试输入区"; minLines = 3 }
        val status = TextView(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40,80,40,20)
            addView(TextView(context).apply { text = "EaIme  /  独立测试应用"; textSize = 22f })
            for ((name, value) in listOf("普通复制" to sample, "敏感复制" to "skip-me", "再次复制" to "另一条内容")) {
                addView(Button(context).apply {
                    text = name
                    setOnClickListener {
                        val clip = ClipData.newPlainText("probe", value)
                        if (value == "skip-me") clip.description.extras = PersistableBundle().apply {
                            putBoolean("android.content.extra.IS_SENSITIVE", true)
                        }
                        clipboard.setPrimaryClip(clip)
                    }
                })
            }
            addView(editor)
            addView(Button(context).apply {
                text = "核对结果"
                setOnClickListener {
                    val same = clipboard.primaryClip?.getItemAt(0)?.text?.toString() == "另一条内容"
                    val exact = editor.text.toString() == "你好" + sample
                    status.text = "exact=$exact clipboard=$same"
                }
            })
            addView(status)
        }
        setContentView(page)
    }
}
