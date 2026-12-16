package cc.alinko.eaime

import com.google.gson.JsonObject
import com.google.gson.GsonBuilder
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

internal val json = GsonBuilder().disableHtmlEscaping().serializeNulls().create()
internal fun JsonObject.requiredString(key: String): String =
    get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
        ?: throw IllegalArgumentException("Missing string field")

internal class HttpFailure(val status: Int) : IOException()

private class Limited(input: InputStream, var left: Long) : FilterInputStream(input) {
    override fun read(): Int = super.read().also { if (it >= 0) require(--left >= 0) }
    override fun read(buf: ByteArray, off: Int, len: Int): Int {
        val count = super.read(buf, off, len)
        if (count > 0) {
            left -= count
            require(left >= 0)
        }
        return count
    }
}

/** Called on one worker, including refresh rotation. Bearer credentials never follow redirects. */
internal class CloudApi(client: OkHttpClient = OkHttpClient()) : FavoritesRemote {
    private val http = client.newBuilder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(90, TimeUnit.SECONDS).build()
    private var grant: String? = null
    private var grantedTo: Account? = null
    private var grantUntil = 0L

    @Volatile private var closed = false
    fun cancel() { closed = true; http.dispatcher.cancelAll() }

    private fun <T> send(request: Request, limit: Long, read: (InputStream) -> T): T {
        require(request.url.isHttps && request.url.host == "account.alinko.cc" && request.url.port == 443)
        val call = http.newCall(request)
        if (closed) throw IOException()
        call.execute().use { response ->
            if (response.code != 200) throw HttpFailure(response.code)
            val body = requireNotNull(response.body)
            require(body.contentLength() <= limit)
            return read(Limited(body.byteStream(), limit))
        }
    }
    private fun obj(request: Request) = send(request, 262144) {
        requireNotNull(json.fromJson(it.reader(), JsonObject::class.java))
    }

    fun exchange(attempt: LoginAttempt? = null, code: String? = null, previous: Account? = null): Account {
        val keys = obj(Request.Builder().url("$ISSUER/.well-known/jwks").build())
        val form = attempt?.form(requireNotNull(code)) ?: FormBody.Builder()
            .add("grant_type", "refresh_token").add("client_id", CLIENT)
            .add("refresh_token", requireNotNull(previous).refresh).build()
        val tokens = try {
            obj(Request.Builder().url("$ISSUER/api/login/oauth/access_token").post(form).build())
        } catch (e: HttpFailure) {
            if (e.status in listOf(400, 401, 403)) throw SignInRequired()
            throw e
        }
        if (tokens.has("error")) throw SignInRequired()
        return validatedAccount(tokens, keys, attempt, code, previous)
    }

    fun revoke(account: Account) {
        grant = null
        grantedTo = null
        val form = FormBody.Builder().add("client_id", CLIENT).add("token_type_hint", "refresh_token")
            .add("token", account.refresh).build()
        send(Request.Builder().url("$ISSUER/api/login/oauth/revoke").post(form).build(), 4096) {}
    }

    private fun post(account: Account, path: String, payload: Any = emptyMap<String, String>()): Request {
        val request = Request.Builder().url("$ISSUER/betterclip/v1/favorites/$path")
            .header("Authorization", "Bearer " + account.access)
        if (path != "grant") {
            if (grantedTo !== account || System.nanoTime() >= grantUntil) {
                val result = obj(post(account, "grant", mapOf("scope" to "favorites:sync")))
                require(result["webLaunch"]?.asBoolean != true)
                grant = result.requiredString("grant").also { require(it.isNotBlank()) }
                grantedTo = account
                grantUntil = System.nanoTime() + TimeUnit.SECONDS.toNanos(180)
            }
            request.header("X-Favorites-Grant", requireNotNull(grant))
        }
        val body = payload as? RequestBody ?: json.toJson(payload).toRequestBody("application/json".toMediaType())
        return request.post(body).build()
    }

    override fun version(account: Account) = obj(post(account, "head"))["version"].asLong

    // Publish only the SHA-256 challenge. The editor redeems the random value
    // once, through the existing Alinko web launch protocol.
    fun editorLaunch(account: Account): String {
        val secret = ByteArray(32).also(java.security.SecureRandom()::nextBytes)
            .joinToString("") { "%02x".format(it) }
        val payload = mapOf("scope" to "favorites:sync", "webLaunch" to secret.toByteArray().digestHex())
        val result = obj(post(account, "grant", payload))
        check(result["webLaunch"]?.asBoolean == true)
        return secret
    }

    override fun upload(account: Account, photo: Photo, read: () -> ByteArray) {
        val hash = photo.sha256
        require(hash.matches(Regex("[0-9a-f]{64}")))
        val missing = obj(post(account, "missing", mapOf("hashes" to listOf(hash))))["missing"].asJsonArray
        if (missing.size() == 0) return
        require(missing.single().asString == hash)
        val bytes = read().also(photo::validate)
        obj(post(account, "upload/$hash", bytes.toRequestBody("application/octet-stream".toMediaType())))
    }

    fun download(account: Account, photo: Photo): ByteArray {
        require(photo.sha256.matches(Regex("[0-9a-f]{64}")))
        return send(post(account, "download/" + photo.sha256), MAX_PHOTO.toLong()) {
            it.readBytes().also(photo::validate)
        }
    }

    override fun read(account: Account): String =
        send(post(account, "read"), 64L * 1024 * 1024) { it.bufferedReader().readText() }

    override fun commit(account: Account, operation: String): Long {
        val body = operation.toRequestBody("application/json".toMediaType())
        return obj(post(account, "commit", body))["version"].asLong
    }
}
