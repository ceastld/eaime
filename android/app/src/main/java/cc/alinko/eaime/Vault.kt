package cc.alinko.eaime

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyStore
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypted account and mirror. The pending writes and their base move together. */
internal class Vault(context: Context, prefix: String = "alinko") {
    private val session = AtomicFile(File(context.noBackupFilesDir, "$prefix-login.bin"))
    private val shelf = AtomicFile(File(context.noBackupFilesDir, "$prefix-favorites.bin"))
    private val alias = "eaime.$prefix.v1"

    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun key(): SecretKey {
        (store().getKey(alias, null) as? SecretKey)?.let { return it }
        val purposes = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, purposes).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }

    private fun write(file: AtomicFile, purpose: String, value: Any) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(purpose.toByteArray())
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).bufferedWriter().use { json.toJson(value, it) }
        val encrypted = cipher.doFinal(bytes.toByteArray())
        val output = file.startWrite()
        try {
            output.write(cipher.iv)
            output.write(encrypted)
            file.finishWrite(output)
        } catch (failure: Exception) {
            file.failWrite(output)
            throw failure
        }
    }

    private fun <T> read(file: AtomicFile, purpose: String, type: Class<T>): T? {
        if (!file.baseFile.exists()) return null
        val bytes = file.readFully()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        cipher.updateAAD(purpose.toByteArray())
        val payload = cipher.doFinal(bytes, 12, bytes.size - 12)
        return GZIPInputStream(payload.inputStream()).bufferedReader().use { requireNotNull(json.fromJson(it, type)) }
    }

    @Synchronized fun restore() = read(session, "login", Account::class.java)
    @Synchronized fun remember(account: Account) = write(session, "login", account)
    @Synchronized fun restore(subject: String) = read(shelf, "shelf/$subject", Replica::class.java) ?: Replica()
    @Synchronized fun save(subject: String, replica: Replica) = write(shelf, "shelf/$subject", replica)
    @Synchronized fun clear() {
        session.delete()
        shelf.delete()
        store().deleteEntry(alias)
    }
}
