package com.mototube.app.data

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal object Vault {
    private const val alias = "mototube.v1"
    private const val prefix = "vault1:"
    private val secret by lazy {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        store.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }
    private fun encrypt(field: String, value: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, secret)
        c.updateAAD(field.toByteArray())
        require(c.iv.size == 12)
        return prefix + Base64.encodeToString(c.iv + c.doFinal(value.toByteArray()), Base64.NO_WRAP)
    }
    private fun decrypt(field: String, value: String): String {
        val bytes = Base64.decode(value.removePrefix(prefix), Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(128, bytes, 0, 12))
        c.updateAAD(field.toByteArray())
        return String(c.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
    }

    // Replace the legacy value only after verifying the encrypted round trip.
    @Synchronized fun read(p: SharedPreferences, field: String): String? {
        val raw = p.getString(field, null) ?: return null
        if (raw.startsWith(prefix)) return runCatching { decrypt(field, raw) }.getOrNull()
        write(p, field, raw)
        return raw
    }

    @Synchronized fun write(p: SharedPreferences, field: String, value: String,
                            extra: SharedPreferences.Editor.() -> Unit = {}): Boolean = runCatching {
        val sealed = encrypt(field, value)
        check(decrypt(field, sealed) == value)
        p.edit().putString(field, sealed).apply(extra).apply()
        true
    }.getOrDefault(false)

    @Synchronized fun clear(p: SharedPreferences) = p.edit().clear().apply()
}
