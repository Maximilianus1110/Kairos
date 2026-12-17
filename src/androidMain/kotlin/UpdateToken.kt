package de.kairos.tv

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class UpdateToken(context: Context, private val slot: String = "github-release-token") {
    private val alias = if (slot == "github-release-token") "kairos-github-release-token" else "kairos-$slot"
    private val file = AtomicFile(File(context.noBackupFilesDir, slot))
    private val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    fun read(): String? {
        val encrypted = try {
            file.readFully()
        } catch (_: java.io.FileNotFoundException) {
            return null
        }
        val key = keys.getKey(alias, null) as? SecretKey ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, encrypted.copyOfRange(0, IV_SIZE)))
        return cipher.doFinal(encrypted, IV_SIZE, encrypted.size - IV_SIZE).decodeToString()
    }

    fun save(token: String) {
        val key = keys.getKey(alias, null) as? SecretKey ?: KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply {
                init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build())
            }.generateKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        val encrypted = cipher.iv + cipher.doFinal(token.encodeToByteArray())
        val stream = file.startWrite()
        try {
            stream.write(encrypted)
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }

    fun clear() = file.delete()

    private companion object {
        const val IV_SIZE = 12
    }
}
