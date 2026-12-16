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
    private val photos = File(context.noBackupFilesDir, "$prefix-photos")
    private fun photoFile(id: String): AtomicFile {
        require(id.matches(Regex("[a-f0-9]{32}")))
        return AtomicFile(File(photos, "$id.bin"))
    }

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
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).bufferedWriter().use { json.toJson(value, it) }
        encrypt(file, purpose, bytes.toByteArray())
    }

    private fun encrypt(file: AtomicFile, purpose: String, bytes: ByteArray) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(purpose.toByteArray())
        val encrypted = cipher.doFinal(bytes)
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
        val payload = decrypt(file, purpose)
        return GZIPInputStream(payload.inputStream()).bufferedReader().use { requireNotNull(json.fromJson(it, type)) }
    }

    private fun decrypt(file: AtomicFile, purpose: String): ByteArray {
        val bytes = file.readFully()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        cipher.updateAAD(purpose.toByteArray())
        return cipher.doFinal(bytes, 12, bytes.size - 12)
    }

    @Synchronized fun restore() = read(session, "login", Account::class.java)
    @Synchronized fun remember(account: Account) = write(session, "login", account)
    @Synchronized fun restore(subject: String): Replica {
        val result = read(shelf, "shelf/$subject", Replica::class.java) ?: Replica()
        prune(result)
        return result
    }

    private fun prune(replica: Replica) {
        val keep = replica.pending.filter { it.image != null }.map { it.id + ".bin" }.toSet()
        photos.listFiles()?.forEach { if (it.name !in keep) it.delete() }
    }

    @Synchronized fun photo(subject: String, id: String) =
        decrypt(photoFile(id), "photo/$subject/$id")

    @Synchronized fun save(subject: String, replica: Replica) {
        // Publish encrypted attachments before the queue references them.
        // Delete acknowledged files only after the new queue is durable.
        for (item in replica.pending) {
            val meta = item.image ?: continue
            val file = photoFile(item.id)
            val content = item.content
            if (content != null) {
                meta.validate(content)
                encrypt(file, "photo/$subject/" + item.id, content)
                item.content = null
            } else check(file.baseFile.exists())
        }
        write(shelf, "shelf/$subject", replica)
        prune(replica)
    }
    @Synchronized fun clear() {
        session.delete()
        shelf.delete()
        prune(Replica())
        store().deleteEntry(alias)
    }
}
