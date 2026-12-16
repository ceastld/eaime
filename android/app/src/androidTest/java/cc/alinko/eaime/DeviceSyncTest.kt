package cc.alinko.eaime

import androidx.test.platform.app.InstrumentationRegistry
import android.content.Intent
import android.content.ContentValues
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.google.gson.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/** All remote responses are synthetic and this interceptor never calls proceed(). */
class DeviceSyncTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private fun main(run: () -> Unit) = instrumentation.runOnMainSync(run)
    private fun view(root: View, label: String): TextView? {
        if (root is TextView && root.text.toString() == label) return root
        if (root is ViewGroup) for (i in 0 until root.childCount)
            view(root.getChildAt(i),label)?.let { return it }
        return null
    }
    private fun await(check: () -> Boolean) {
        repeat(150) {
            var ok = false
            main { ok = check() }
            if (ok) return
            Thread.sleep(100)
        }
        fail("Timed out waiting for account state")
    }

    @Test fun signInReadSaveAndLogOut() {
        val vault = Vault(context, "instrumentation-test")
        // Resolve the actual manifest paths, including the APK MIME type.
        val apk = context.cacheDir.resolve("updates/EaIme.apk")
        val uriForInstall = androidx.core.content.FileProvider.getUriForFile(
            context, context.packageName + ".updates", apk)
        assertEquals("content", uriForInstall.scheme)
        assertEquals("application/vnd.android.package-archive", context.contentResolver.getType(uriForInstall))
        vault.clear()
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val pub = keys.public as RSAPublicKey
        fun encode(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        val jwk = mapOf("kty" to "RSA","kid" to "fixture","n" to encode(pub.modulus.toByteArray()),
            "e" to encode(pub.publicExponent.toByteArray()))
        lateinit var nonce: String
        val sample = context.assets.open("favorites.json").bufferedReader().use { it.readText() }
        val captured = ArrayBlockingQueue<JsonObject>(1)
        val ready = ArrayBlockingQueue<HttpUrl>(1)
        val revoked = ArrayBlockingQueue<Boolean>(1)
        var version = 8
        val posted = ArrayBlockingQueue<ByteArray>(1)
        val resumeUpload = java.util.concurrent.CountDownLatch(1)
        val png = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=")
        val transport = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            val payload: Any = when (req.url.encodedPath.substringAfterLast('/')) {
                "jwks" -> mapOf("keys" to listOf(jwk))
                "access_token" -> {
                    val claims = mapOf("aud" to CLIENT,"sub" to "lab-user","nonce" to nonce,
                        "owner" to "alinko","iss" to ISSUER,"tokenType" to "id-token","iat" to nowSeconds(),
                        "exp" to nowSeconds()+3600, "name" to "测试账号")
                    val input = encode("""{"alg":"RS256","kid":"fixture"}""".toByteArray()) + "." +
                        encode(json.toJson(claims).toByteArray())
                    val proof = Signature.getInstance("SHA256withRSA").run {
                        initSign(keys.private); update(input.toByteArray()); encode(sign())
                    }
                    mapOf("id_token" to "$input.$proof","access_token" to "test-access",
                        "refresh_token" to "test-refresh","token_type" to "Bearer","expires_in" to 3600)
                }
                "grant" -> mapOf("grant" to "fixture")
                "head" -> mapOf("version" to version)
                "missing" -> mapOf("missing" to listOf(png.digestHex()))
                png.digestHex() -> {
                    if (!req.url.encodedPath.contains("/upload/")) throw java.io.IOException()
                    posted.add(Buffer().apply { req.body!!.writeTo(this) }.readByteArray())
                    check(resumeUpload.await(20,TimeUnit.SECONDS))
                    emptyMap<String,String>()
                }
                "read" -> json.fromJson(sample,JsonObject::class.java)
                "commit" -> {
                    val body = Buffer().apply { req.body!!.writeTo(this) }.readUtf8()
                    captured.add(json.fromJson(body,JsonObject::class.java))
                    mapOf("version" to ++version)
                }
                "revoke" -> { revoked.add(true); emptyMap<String,String>() }
                else -> throw java.io.IOException()
            }
            Response.Builder().protocol(Protocol.HTTP_1_1).code(200).message("OK").request(req)
                .body(json.toJson(payload).toResponseBody()).build()
        }.build()
        lateinit var manager: Alinko
        main { manager = Alinko(context, { CloudApi(transport) }, vault) }
        await { !manager.state.loading }
        main { manager.login { ready.add(it.toHttpUrl()) } }
        val url = checkNotNull(ready.poll(10,TimeUnit.SECONDS))
        assertEquals("https://alinko.cc/account?app=eaime", url.newBuilder().fragment(null).build().toString())
        val params = ("https://alinko.cc/?" + url.fragment).toHttpUrl()
        nonce = checkNotNull(params.queryParameter("nonce"))
        val port = checkNotNull(params.queryParameter("port")).toInt()
        Socket("127.0.0.1",port).use { socket ->
            val query = "code=lab&iss=$ISSUER&state=" + params.queryParameter("state")
            socket.getOutputStream().write(("GET /oauth/callback?$query HTTP/1.1\r\n" +
                "Host: 127.0.0.1:$port\r\n\r\n").toByteArray())
            assertTrue(socket.getInputStream().bufferedReader().readLine().contains("200 OK"))
        }
        await { manager.state.syncedAt > 0 && !manager.state.busy }
        assertEquals("lab-user", vault.restore()?.subject)
        val mirror = vault.restore("lab-user")
        assertTrue(Native.project(mirror.base!!, "work")!!.contains("有进展就回复你"))
        assertTrue(runCatching { vault.restore("different-user") }.isFailure)
        val reply = "  手机上的常用语 🌿\n下一行  "
        main { manager.save({ listOf(Addition(reply)) }) {} }
        val request = checkNotNull(captured.poll(15,TimeUnit.SECONDS))
        assertEquals(8L,request["baseVersion"].asLong)
        val row = request["upserts"].asJsonObject.entrySet().single().value.asJsonObject["record"]
        assertEquals(reply,row.asJsonObject["bodyText"].asString)
        await { !manager.state.busy && manager.state.pending == 0 }
        val cached = vault.restore("lab-user")
        assertTrue(cached.pending.isEmpty())
        assertTrue(Native.project(cached.base!!, "")!!.contains("手机上的常用语"))
        val encrypted = context.noBackupFilesDir.resolve("instrumentation-test-favorites.bin").readBytes()
        assertFalse(encrypted.decodeToString().contains("手机上的常用语"))
        // Exercise the share target through Android's actual MediaStore provider.
        val shared = Alinko::class.java.getDeclaredField("instance").apply { isAccessible = true }
        val previous = shared.get(null)
        val resolver = context.contentResolver
        val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME,"eaime-fixture.png")
            put(MediaStore.Images.Media.MIME_TYPE,"image/png")
        }))
        try {
            checkNotNull(resolver.openOutputStream(uri)).use { it.write(png) }
            shared.set(null, manager)
            val screen = instrumentation.startActivitySync(Intent(context, SendImage::class.java).apply {
                action = Intent.ACTION_SEND
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM,uri)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
            val button = "收藏并发到电脑"
            await { view(screen.window.decorView,button) != null }
            assertTrue(posted.isEmpty())
            main { checkNotNull(view(screen.window.decorView,button)).performClick() }
            assertArrayEquals(png,posted.poll(15,TimeUnit.SECONDS))
            val queued = vault.restore("lab-user").pending.single()
            assertNull(queued.content)
            assertArrayEquals(png,vault.photo("lab-user",queued.id))
            assertTrue(runCatching { vault.photo("other",queued.id) }.isFailure)
            resumeUpload.countDown()
            val op = checkNotNull(captured.poll(15,TimeUnit.SECONDS))
            val image = op["upserts"].asJsonObject.entrySet().single().value.asJsonObject["record"]
            assertEquals("ImageClipItem",image.asJsonObject["kind"].asString)
            await { view(screen.window.decorView,"已同步到 Alinko 收藏") != null && !manager.state.busy }
            assertTrue(runCatching { vault.photo("lab-user",queued.id) }.isFailure)
            main { screen.finish() }
        } finally {
            resumeUpload.countDown()
            shared.set(null,previous)
            resolver.delete(uri,null,null)
        }
        main { manager.logout(); assertNull(manager.state.view) }
        await { !manager.state.loading }
        assertNull(vault.restore())
        assertNull(vault.restore("lab-user").base)
        assertEquals(true, revoked.poll(10,TimeUnit.SECONDS))
    }
}
