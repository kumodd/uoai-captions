package com.uoai.captions.core.uoai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

interface CredentialStore {
    fun save(token: String, clientId: String?)
    fun loadToken(): String?
    fun loadClientId(): String?
    fun clear()
    fun hasToken(): Boolean = loadToken() != null
}

object TokenRedactor {
    private val tokenPattern = Regex("""(Bearer\s+)?uoai_[A-Za-z0-9._-]+""", RegexOption.IGNORE_CASE)

    fun redact(input: String?): String {
        if (input.isNullOrEmpty()) return ""
        return tokenPattern.replace(input, "[REDACTED_UOAI_TOKEN]")
    }
}

/**
 * Encrypts the UOAI Bearer token with a non-exportable AES-256-GCM key in Android Keystore.
 * Tokens are never written to Room, Logcat, notifications, or external storage.
 */
@Singleton
class AndroidKeystoreCredentialStore @Inject constructor(
    @ApplicationContext context: Context,
) : CredentialStore {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    override fun save(token: String, clientId: String?) {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        }
        val encrypted = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        val encoded = Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
        prefs.edit().apply {
            putString(KEY_TOKEN, encoded)
            if (!clientId.isNullOrBlank()) {
                putString(KEY_CLIENT_ID, clientId)
            }
        }.apply()
    }

    override fun loadToken(): String? {
        val raw = prefs.getString(KEY_TOKEN, null) ?: return null
        return runCatching {
            val bytes = Base64.decode(raw, Base64.NO_WRAP)
            if (bytes.size <= GCM_IV_LENGTH) return null
            val iv = bytes.copyOfRange(0, GCM_IV_LENGTH)
            val cipher = Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            }
            String(cipher.doFinal(bytes, GCM_IV_LENGTH, bytes.size - GCM_IV_LENGTH), Charsets.UTF_8)
        }.getOrNull()
    }

    override fun loadClientId(): String? = prefs.getString(KEY_CLIENT_ID, null)

    override fun clear() {
        prefs.edit().remove(KEY_TOKEN).remove(KEY_CLIENT_ID).apply()
    }

    companion object {
        private const val PREFS_NAME = "uoai_captions_keystore_creds"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "uoai_captions_bearer_aes_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_LENGTH = 12
        private const val GCM_TAG_BITS = 128
        private const val KEY_TOKEN = "enc_token"
        private const val KEY_CLIENT_ID = "client_id"
    }
}
