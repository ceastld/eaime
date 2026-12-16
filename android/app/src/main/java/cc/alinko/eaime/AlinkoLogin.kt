package cc.alinko.eaime

import com.google.gson.JsonObject

import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.Closeable
import java.math.BigInteger
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import java.util.concurrent.TimeUnit

internal const val ISSUER = "https://account.alinko.cc"
internal const val CLIENT = "dd938c2f1425d2f23fab" // public native client
internal class Account(val subject: String, val name: String, val access: String, val refresh: String, val expires: Long)
internal class SignInRequired : Exception()
internal fun nowSeconds() = System.currentTimeMillis() / 1000
private fun encode(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
private fun decode(value: String) = Base64.getUrlDecoder().decode(value)
private fun secret() = encode(ByteArray(32).also(SecureRandom()::nextBytes))
private fun digest(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())

/** The browser owns the password and cookies. Only a one-time code returns to this phone. */
internal class LoginAttempt : Closeable {
    private val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
    private val host = "127.0.0.1:" + server.localPort
    private val redirect = "http://$host/oauth/callback"
    private val state = secret()
    private val verifier = secret()
    val nonce = secret()
    val url = "$ISSUER/login/oauth/authorize".toHttpUrl().newBuilder().apply {
        addQueryParameter("client_id", CLIENT)
        addQueryParameter("response_type", "code")
        addQueryParameter("redirect_uri", redirect)
        addQueryParameter("scope", "openid profile offline_access")
        addQueryParameter("state", state)
        addQueryParameter("nonce", nonce)
        addQueryParameter("code_challenge_method", "S256")
        addQueryParameter("code_challenge", encode(digest(verifier)))
    }.build()

    fun form(code: String) = FormBody.Builder().add("grant_type", "authorization_code")
        .add("client_id", CLIENT).add("redirect_uri", redirect).add("code", code)
        .add("code_verifier", verifier).build()

    private fun verify(headers: String): String? {
        val lines = headers.split("\r\n")
        val first = lines.first().split(' ')
        if (first.size != 3 || first[0] != "GET" || !first[1].startsWith("/oauth/callback?")) return null
        val hosts = lines.filter { it.startsWith("Host:", true) }
        if (hosts.singleOrNull()?.substringAfter(':')?.trim() != host) return null
        val query = "http://$host${first[1]}".toHttpUrl()
        if (query.queryParameterValues("state") != listOf(state)) return null
        val issuers = query.queryParameterValues("iss")
        if (issuers.isNotEmpty() && issuers != listOf(ISSUER)) return null
        if ("error" in query.queryParameterNames) return ""
        return query.queryParameterValues("code").singleOrNull()?.takeIf { it.isNotBlank() }
    }

    fun waitForCode(): String {
        val end = System.nanoTime() + TimeUnit.MINUTES.toNanos(5)
        while (System.nanoTime() < end) {
            server.soTimeout = TimeUnit.NANOSECONDS.toMillis(end - System.nanoTime()).toInt().coerceAtLeast(1)
            server.accept().use { socket ->
                socket.soTimeout = 2000
                val code = runCatching {
                    val input = socket.getInputStream().buffered()
                    val line = StringBuilder()
                    val limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
                    while (line.length < 16384 && System.nanoTime() < limit) {
                        val byte = input.read()
                        if (byte == -1) break
                        line.append(byte.toChar())
                        if (byte == 10 && line.endsWith("\r\n\r\n")) break
                    }
                    verify(line.toString())
                }.getOrNull()
                val status = if (code != null) "200 OK" else "400 Bad Request"
                val msg = if (code.isNullOrEmpty()) "授权未完成" else "已收到授权"
                val page = """<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1">
                    <body style="font:18px sans-serif;color:#145747;text-align:center;padding:22vh 20px">
                    <h2>$msg</h2>请返回 Ea 输入法查看登录结果。</body>"""
                runCatching {
                    socket.getOutputStream().write(("HTTP/1.1 $status\r\nContent-Type: text/html; charset=utf-8\r\n" +
                        "Cache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n$page").toByteArray())
                }
                if (code != null) return code.also { require(it.isNotEmpty()) }
            }
        }
        throw SocketTimeoutException()
    }
    override fun close() = server.close()
}

internal fun validatedAccount(tokens: JsonObject, keys: JsonObject, attempt: LoginAttempt? = null,
                              code: String? = null, previous: Account? = null): Account {
    val pieces = tokens.requiredString("id_token").split('.')
    require(pieces.size == 3)
    fun part(index: Int) = json.fromJson(decode(pieces[index]).decodeToString(), JsonObject::class.java)
    val header = part(0)
    val kid = header.requiredString("kid")
    require(header.requiredString("alg") == "RS256" && kid.isNotBlank() && !header.has("crit"))
    val key = keys["keys"].asJsonArray.single { it.asJsonObject["kid"]?.asString == kid }.asJsonObject
    require(key.requiredString("kty") == "RSA" && (!key.has("alg") || key["alg"].asString == "RS256"))
    require(!key.has("use") || key["use"].asString == "sig")
    val n = BigInteger(1, decode(key.requiredString("n")))
    require(n.bitLength() in 2048..8192)
    val spec = RSAPublicKeySpec(n, BigInteger(1, decode(key.requiredString("e"))))
    val verifier = Signature.getInstance("SHA256withRSA")
    verifier.initVerify(KeyFactory.getInstance("RSA").generatePublic(spec))
    verifier.update((pieces[0] + "." + pieces[1]).toByteArray())
    require(verifier.verify(decode(pieces[2])))
    val claims = part(1)
    val aud = claims["aud"]
    require((if (aud.isJsonArray) aud.asJsonArray.single() else aud).asString == CLIENT)
    require(!claims.has("azp") || claims["azp"].asString == CLIENT)
    require(claims.requiredString("iss") == ISSUER && claims.requiredString("owner") == "alinko")
    require(claims.requiredString("tokenType") == "id-token")
    val subject = claims.requiredString("sub")
    val now = nowSeconds()
    val exp = claims["exp"].asLong
    val issued = claims["iat"].asLong
    require(issued in now - 360..now + 60 && exp > now + 30 && exp > issued)
    require(!claims.has("nbf") || claims["nbf"].asLong <= now + 60)
    val ttl = tokens["expires_in"].asLong
    require(ttl in 31..86400 && tokens.requiredString("token_type").equals("Bearer", true))
    val access = tokens.requiredString("access_token")
    val refresh = tokens.requiredString("refresh_token")
    require(subject.length in 1..255 && listOf(subject, access, refresh).all { s ->
        s.isNotEmpty() && s.all { it.code in 33..126 }
    })
    fun checkHash(field: String, value: String) {
        if (claims.has(field)) require(claims.requiredString(field) == encode(digest(value).copyOf(16)))
    }
    checkHash("at_hash", access)
    if (attempt != null) {
        require(claims.requiredString("nonce") == attempt.nonce)
        checkHash("c_hash", requireNotNull(code))
    } else require(previous?.subject == subject)
    val name = listOf("name", "preferred_username").mapNotNull { claims.get(it)?.takeIf { v -> v.isJsonPrimitive }?.asString }
        .firstOrNull { it.isNotBlank() }?.filter { !it.isISOControl() && it.category != CharCategory.FORMAT }?.take(64)
    return Account(subject, name ?: "Alinko", access, refresh, minOf(exp, now + ttl))
}
