package cc.alinko.eaime

import com.google.gson.JsonObject
import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

private fun parse(raw: String) = json.fromJson(raw, JsonObject::class.java)
private fun operation(version: Long, entries: Any, roots: List<String> = emptyList(),
                      removes: List<String> = emptyList()) = json.toJson(mapOf(
    "requestId" to Addition("").id, "baseVersion" to version,
    "upserts" to entries, "roots" to roots, "removes" to removes
))

class SyncTest {
    private val empty = """{"version":0,"roots":[],"entries":{}}"""
    private val account = Account("test", "test", "unused", "unused", 0)
    private val text = "  手机收藏 🌿\n第二行  "

    private class Memory : FavoritesRemote {
        var body = """{"version":0,"roots":[],"entries":{}}"""
        val received = mutableListOf<String>()
        var onRead: (() -> Unit)? = null
        var fail = false
        override fun version(account: Account) = parse(body)["version"].asLong
        override fun read(account: Account): String { onRead?.invoke(); return body }
        override fun commit(account: Account, operation: String): Long {
            received.add(operation)
            if (fail) throw IOException()
            val change = parse(operation)
            val base = parse(body)
            base.add("entries", change.get("upserts"))
            base.addProperty("version", 1)
            body = base.toString()
            return 1
        }
    }

    @Test fun offlineAdditionSurvivesRestartAndRacesWithFirstDownload() {
        var disk = ""
        val shelf = Shelf(Replica(), { disk = json.toJson(it) })
        val server = Memory()
        server.fail = true
        server.onRead = { shelf.add(text) }
        assertThrows(IOException::class.java) { shelf.sync(server, account) }
        assertEquals(1, shelf.view.pending)
        val copy = Shelf(json.fromJson(disk, Replica::class.java), {})
        server.fail = false
        copy.sync(server, account)
        assertEquals(0, copy.view.pending)
        assertEquals(server.received.first(),server.received.last())
        assertEquals(1, parse(copy.view.source)["entries"].asJsonObject.size())
    }

    @Test fun failureToSaveDoesNotQueueOrUpload() {
        val shelf = Shelf(Replica(empty), { throw IOException() })
        assertThrows(IOException::class.java) { shelf.add(text) }
        assertEquals(0, shelf.view.pending)
        val server = Memory()
        shelf.sync(server, account)
        assertTrue(server.received.isEmpty())
    }

    @Test fun malformedDownloadDoesNotEraseCachedFavorites() {
        val shelf = Shelf(Replica(empty), {})
        val prior = shelf.view
        val server = Memory()
        server.body = """{"version":5,"roots":["missing"],"entries":{}}"""
        assertThrows(InvalidSnapshot::class.java) { shelf.sync(server, account) }
        assertSame(prior, shelf.view)
    }

    @Test fun realServiceAndDesktopStore() {
        val service = System.getenv("ALINKO_FAVORITES_DIR")
        val desktop = System.getenv("EAIME_DESKTOP_FIXTURE")
        assumeTrue("Optional workspace integration", !service.isNullOrBlank() && !desktop.isNullOrBlank())
        fun desktopCall(mode: String, data: String = ""): String {
            val process = ProcessBuilder(desktop!!, mode).redirectError(ProcessBuilder.Redirect.INHERIT).start()
            process.outputStream.bufferedWriter().use { it.write(data) }
            val response = process.inputStream.bufferedReader().use { it.readText() }
            assertTrue(process.waitFor(15, TimeUnit.SECONDS))
            assertEquals(0, process.exitValue())
            return response.trim()
        }
        val node = ProcessBuilder("node","fixture.mjs").directory(File(service!!))
            .redirectError(ProcessBuilder.Redirect.INHERIT).start()
        try {
            val info = parse(node.inputStream.bufferedReader().readLine())
            val fixture = Account("fixture","fixture",info["token"].asString.removePrefix("Bearer "),"unused",nowSeconds()+3600)
            var dropReply = false
            var conflicts = 0
            val transport = OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                val url = request.url.newBuilder().scheme("http").host("127.0.0.1")
                    .port(info["port"].asInt).build()
                val response = chain.proceed(request.newBuilder().url(url).build())
                if (response.code == 409) conflicts++
                if (dropReply && url.encodedPath.endsWith("/commit") && response.isSuccessful) {
                    dropReply = false
                    response.close()
                    throw IOException()
                }
                response
            }.build()
            val pc = CloudApi(transport)
            val ime = CloudApi(transport)
            val secret = ime.editorLaunch(fixture)
            val launch = okhttp3.Request.Builder().url("$ISSUER/betterclip/v1/favorites/web/session")
                .post(json.toJson(mapOf("launch" to secret)).toRequestBody("application/json".toMediaType())).build()
            transport.newCall(launch).execute().use {
                assertEquals(200, it.code)
                assertEquals(64, parse(it.body!!.string())["session"].asString.length)
            }
            val seed = parse(desktopCall("seed"))["entries"].asJsonObject
            val key = seed.keySet().single()
            val folderId = "e".repeat(32)
            val roots = listOf(folderId)
            val folder = seed[key].deepCopy().asJsonObject
            folder["record"].asJsonObject.apply {
                addProperty("id",folderId); addProperty("name","工作")
                addProperty("kind","FavoriteClipItem"); addProperty("isFolder",true)
                add("children",json.toJsonTree(listOf(key.removePrefix("favor/"))))
            }
            seed.add("favor/$folderId",folder)
            assertEquals(1L, pc.commit(fixture,operation(0,seed,roots)))
            var disk = ""
            val phone = Shelf(Replica(), { disk = json.toJson(it) })
            phone.sync(ime,fixture)
            fun rows(s: Shelf, group: String) = parse(checkNotNull(Native.project(s.view.source,group)))["rows"].asJsonArray
            assertEquals("电脑原文\r\n第二行 🌱  ",rows(phone,folderId).single().asJsonObject["text"].asString)
            phone.add(text)
            // Desktop concurrently updates an existing entry. Force a stale-base retry.
            seed[key].asJsonObject["record"].asJsonObject.addProperty("bodyText","来自电脑的新版本")
            assertEquals(2L, pc.commit(fixture,operation(1,seed,roots)))
            dropReply = true
            assertThrows(IOException::class.java) { phone.sync(ime, fixture) }
            assertEquals(1, conflicts)
            assertEquals(1, phone.view.pending)
            val restarted = Shelf(json.fromJson(disk, Replica::class.java), {})
            restarted.sync(ime,fixture)
            assertEquals(0, restarted.view.pending)
            val after = parse(pc.read(fixture))
            assertEquals(3L, after["version"].asLong)
            assertEquals(roots.single(), after["roots"].asJsonArray.single().asString)
            val entries = after["entries"].asJsonObject
            assertEquals(3,entries.size())
            assertEquals(seed[key], entries[key])
            assertEquals("来自电脑的新版本",rows(restarted,folderId).single().asJsonObject["text"].asString)
            val phoneKey = entries.keySet().single { !seed.has(it) }
            after.addProperty("phone",phoneKey.removePrefix("favor/"))
            assertEquals("desktop verified",desktopCall("verify",after.toString()))
            pc.commit(fixture,operation(3,emptyMap<String,String>(),roots,listOf(phoneKey)))
            restarted.sync(ime,fixture)
            assertEquals(1, rows(restarted,"").size())
            // Real content-addressed upload, a restart and an independent PC download.
            val png = java.util.Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=")
            val photo = Photo(png.digestHex(), png.size, "png")
            val addition = Addition("手机截图", image=photo, content=png)
            val imageShelf = Shelf(Replica(restarted.view.source), { disk = json.toJson(it) })
            imageShelf.enqueue(listOf(Addition(text), addition))
            assertFalse(disk.contains("iVBOR"))
            val restored = Shelf(json.fromJson(disk, Replica::class.java), {}, { png })
            restored.sync(ime,fixture)
            assertEquals(0,restored.view.pending)
            val transferred = parse(pc.read(fixture))
            val synced = transferred["entries"].asJsonObject
            val imageRow = rows(restored,"").map { it.asJsonObject }.single { it["kind"].asString == "ImageClipItem" }
            assertEquals(photo.sha256,imageRow["photo"].asJsonObject["sha256"].asString)
            val contents = pc.download(fixture,photo)
            assertArrayEquals(png,contents)
            val phoneId = synced.keySet().single { it !in seed.keySet() && it != "favor/" + addition.id }
            transferred.addProperty("phone", phoneId.removePrefix("favor/"))
            transferred.addProperty("photoId", addition.id)
            transferred.addProperty("photoHash", photo.sha256)
            transferred.add("photoBytes",json.toJsonTree(contents.map { it.toInt() and 255 }))
            assertEquals("desktop verified",desktopCall("verify", transferred.toString()))
        } finally {
            node.outputStream.close()
            if (!node.waitFor(5,TimeUnit.SECONDS)) node.destroyForcibly()
        }
    }
}
