package cc.alinko.eaime

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

import java.net.Socket
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

import com.google.gson.JsonObject

class AlinkoLoginTest {
    @Test fun oauthRequiresMatchingStateAndRejectsDuplicateCode() {
        LoginAttempt().use { attempt ->
            val redirect = attempt.url.queryParameter("redirect_uri")!!.toHttpUrl()
            val state = attempt.url.queryParameter("state")!!
            val result = CompletableFuture.supplyAsync { attempt.waitForCode() }
            fun request(q: String) = Socket("127.0.0.1", redirect.port).use { socket ->
                val header = "GET /oauth/callback?$q HTTP/1.1\r\nHost: 127.0.0.1:${redirect.port}\r\n\r\n"
                socket.getOutputStream().write(header.toByteArray())
                socket.getInputStream().bufferedReader().readLine()
            }
            assertTrue(request("code=bad&state=bad").contains("400"))
            assertTrue(request("code=A&code=B&state=$state").contains("400"))
            assertTrue(request("code=good&state=$state").contains("200"))
            assertEquals("good", result.get(4, TimeUnit.SECONDS))
        }
    }

    @Test fun validateIssuerNonceSignatureAndIdentityOnRefresh() {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val pub = pair.public as RSAPublicKey
        fun encode(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        val jwk = mapOf("kty" to "RSA", "kid" to "test", "n" to encode(pub.modulus.toByteArray()),
            "e" to encode(pub.publicExponent.toByteArray()))
        val keys = json.toJsonTree(mapOf("keys" to listOf(jwk))).asJsonObject
        LoginAttempt().use { attempt ->
            fun tokens(nonce: String, subject: String = "user", audience: String = CLIENT): JsonObject {
                val claims = mapOf("aud" to audience, "sub" to subject, "nonce" to nonce, "owner" to "alinko",
                    "iss" to ISSUER, "tokenType" to "id-token", "iat" to nowSeconds(), "exp" to nowSeconds()+3600)
                val unsigned = encode("""{"alg":"RS256","kid":"test"}""".toByteArray()) + "." + encode(json.toJson(claims).toByteArray())
                val sig = Signature.getInstance("SHA256withRSA").run {
                    initSign(pair.private); update(unsigned.toByteArray()); encode(sign())
                }
                return json.toJsonTree(mapOf("id_token" to "$unsigned.$sig", "access_token" to "test",
                    "refresh_token" to "test", "token_type" to "Bearer", "expires_in" to 3600)).asJsonObject
            }
            val account = validatedAccount(tokens(attempt.nonce), keys, attempt, "code")
            assertEquals("user", account.subject)
            assertTrue(runCatching { validatedAccount(tokens("wrong"), keys, attempt, "code") }.isFailure)
            assertTrue(runCatching { validatedAccount(tokens("", "other"), keys, previous = account) }.isFailure)
            assertTrue(runCatching { validatedAccount(tokens("", audience = "wrong"), keys, previous = account) }.isFailure)
            val forged = tokens("")
            forged.addProperty("id_token", forged["id_token"].asString.dropLast(12))
            assertTrue(runCatching { validatedAccount(forged, keys, previous = account) }.isFailure)
        }
    }

}
