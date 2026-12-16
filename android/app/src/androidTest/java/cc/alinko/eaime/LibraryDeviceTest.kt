package cc.alinko.eaime

import android.content.Intent
import android.graphics.*
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.Instant

/** The authenticated library test runs solely against a mock transport and private fixture vault. */
class LibraryDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var screen: BrowseFavorites
    private fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)
    private fun waitUntil(label: String, check: () -> Boolean) {
        repeat(120) {
            var ready = false
            main { ready = check() }
            if (ready) return
            Thread.sleep(80)
        }
        fail(label)
    }
    private fun nodes(root: View): List<View> = buildList {
        add(root)
        if (root is ViewGroup) for (i in 0 until root.childCount) addAll(nodes(root.getChildAt(i)))
    }
    private val views get() = nodes(screen.window.decorView)
    private fun grid() = views.filterIsInstance<GridView>().single()
    private fun text(label: String) = views.filterIsInstance<TextView>().any { it.text.toString() == label }
    private fun click(label: String) = main { check(views.first { it.contentDescription == label }.performClick()) }

    // Distinct pictures and aspect ratios make incorrect view recycling visible.
    private fun sample(n: Int): ByteArray {
        val w = 800
        val h = if (n == 2) 1680 else 450
        val bitmap = Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val hues = listOf(182f,219f,24f,155f,332f,252f)
        fun color(t: Float,v: Float) = Color.HSVToColor(floatArrayOf(hues[n],t,v))
        p.shader = LinearGradient(0f,0f,0f,h*.76f,color(.49f,.90f),0xffffedc7.toInt(),Shader.TileMode.CLAMP)
        canvas.drawPaint(p)
        p.shader = null
        p.color = 0xfffff2c9.toInt()
        canvas.drawCircle(if (n%2==0) 558f else 250f,h*.40f,78f,p)
        for (i in 0..2) {
            p.color = color(.51f+.1f*i,.65f-.17f*i)
            val path = Path()
            path.moveTo(0f,h.toFloat())
            for (j in 0..12) {
                val y = .52f + .136f*i - .18f*kotlin.math.sin(.89f*j + i*2.3f+n) + .05f*kotlin.math.cos(2.5f*j)
                path.lineTo(j*70f,h*y)
            }
            path.lineTo(840f,h.toFloat())
            canvas.drawPath(path,p)
        }
        return ByteArrayOutputStream().apply { bitmap.compress(Bitmap.CompressFormat.PNG,100,this) }.toByteArray()
    }

    private fun screenshot(name: String) {
        if (InstrumentationRegistry.getArguments().getString("demo") != "true") return
        instrumentation.waitForIdleSync()
        Thread.sleep(260)
        main {
            val root = screen.window.decorView
            val result = Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
            root.draw(Canvas(result))
            context.cacheDir.resolve(name + ".png").outputStream().use {
                result.compress(Bitmap.CompressFormat.PNG,100,it)
            }
        }
    }

    @Test fun browseAccount() {
        val vault = Vault(context,"test-library")
        vault.clear()
        val images = (0..5).map { sample(it) }.associateBy { it.digestHex() }
        val titles = listOf("海边的日落","蓝调时刻","秋日长图","森林步道","晚霞","远山")
        val now = Instant.now()
        val entries = images.entries.mapIndexed { i, (hash, bytes) ->
            Addition(titles[i],created=now.minusSeconds(1200+i*9000L).toString(),image=Photo(hash,bytes.size,"png"))
        } + listOf(
            Addition("周末出行清单\n充电宝、耳机、相机和雨伞",created=now.minusSeconds(180).toString()),
            Addition("https://alinko.cc/favorites",created=now.minusSeconds(4400).toString())
        )
        val seed = context.assets.open("favorites.json").bufferedReader().use { it.readText() }
        val snapshot = Replica(seed,entries).plan().view
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val last = request.url.encodedPath.substringAfterLast('/')
            val body = when (last) {
                "grant" -> "{\"grant\":\"fixture\"}".toResponseBody()
                "head" -> "{\"version\":9}".toResponseBody()
                else -> checkNotNull(images[last]).toResponseBody()
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body).build()
        }.build()
        val singleton = Alinko::class.java.getDeclaredField("instance").apply { isAccessible=true }
        val layoutPrefs = context.getSharedPreferences("collection_display",0)
        val compact = layoutPrefs.getBoolean("compact",false)
        val compactPictures = layoutPrefs.getBoolean("compact_pictures",false)
        layoutPrefs.edit().clear().commit()
        val previous = singleton.get(null)
        vault.remember(Account("library-fixture","示例账号","fixture","unused",nowSeconds()+3600))
        vault.save("library-fixture",Replica(snapshot))
        try {
            main { singleton.set(null,Alinko(context,{ CloudApi(client) },vault)) }
            screen = instrumentation.startActivitySync(Intent(context,BrowseFavorites::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as BrowseFavorites
            waitUntil("initial data") { grid().count == 12 && text("周末出行清单") }
            waitUntil("thumbnail") { views.filterIsInstance<ImageView>().any { it.drawable != null } }
            screenshot("home")
            click("切换到紧凑列表")
            waitUntil("compact") { grid().getChildAt(0) is CompactCell }
            screenshot("compact")
            click("切换到卡片")
            click("图片")
            waitUntil("gallery") { grid().numColumns == 2 && grid().count == 6 &&
                views.filterIsInstance<ImageView>().count { it.drawable != null } >= 4 }
            screenshot("gallery")
            main { grid().getChildAt(0).performClick() }
            waitUntil("original loaded") { screen.popup?.window?.decorView?.let { v ->
                nodes(v).any { it.contentDescription == "保存原图" } } == true }
            main { screen.popup!!.dismiss() }
            click("全部")
            waitUntil("list") { grid().numColumns == 1 && grid().count == 12 }
            main { views.filterIsInstance<EditText>().single().setText("项目反馈") }
            waitUntil("search description") { grid().count == 1 && text("确认收到") }
            click("清空搜索")
            waitUntil("clear") { grid().count == 12 }
            click("选择收藏夹")
            main { nodes(screen.popup!!.window!!.decorView).first { it.contentDescription == "工作" }.performClick() }
            waitUntil("folder") { grid().count == 3 && text("稍后回复") }
            click("链接")
            waitUntil("filter") { grid().count == 1 && text("文档") }
            if (InstrumentationRegistry.getArguments().getString("onlineDemo") == "true") {
                val editor = instrumentation.startActivitySync(Intent(context,CloudEditor::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as CloudEditor
                main { editor.showEditor("demo") }
                Thread.sleep(8000)
                instrumentation.uiAutomation.takeScreenshot().let { shot ->
                    context.cacheDir.resolve("online.png").outputStream().use {
                        shot.compress(Bitmap.CompressFormat.PNG,100,it)
                    }
                }
                main { editor.finish() }
            }
        } finally {
            main { if (::screen.isInitialized) screen.finish(); singleton.set(null,previous) }
            layoutPrefs.edit().putBoolean("compact",compact).putBoolean("compact_pictures",compactPictures).commit()
            vault.clear()
        }
    }
}
