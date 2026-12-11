package com.bubu.agentworkspace.security

import android.content.Context
import android.content.SharedPreferences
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

/**
 * API key storage (audit v1.1 fix #1).
 *
 * Keys are encrypted with one AES-256/GCM key held in the Android Keystore
 * (alias [KEY_ALIAS]); only the ciphertext lives in a private
 * SharedPreferences file. Keys NEVER go into Room, logs, or UsageRecorder.
 * Every failure is fail-closed: a missing or unreadable key behaves as
 * "no key", never as a partial or guessed value.
 */
@Singleton
class ApiKeyStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "agent_workspace_api_keys"
        private const val PREFS_NAME = "agent_workspace_api_keys"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val GCM_IV_BYTES = 12
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** True when an encrypted key is stored for this agent (it may still fail to decrypt). */
    fun hasApiKey(agentId: String): Boolean = prefs.contains(keyFor(agentId))

    /** Encrypt and store. Returns false on any failure (nothing partial is kept). */
    fun saveApiKey(agentId: String, apiKey: String): Boolean {
        val cleaned = apiKey.trim()
        if (cleaned.isEmpty()) return false
        return try {
            val secretKey = getOrCreateKey() ?: return false
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(cleaned.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(iv.size + ciphertext.size)
            iv.copyInto(combined)
            ciphertext.copyInto(combined, iv.size)
            prefs.edit().putString(keyFor(agentId), Base64.encodeToString(combined, Base64.NO_WRAP)).apply()
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Decrypt and return the key, or null when absent or unreadable. Never logged. */
    fun loadApiKey(agentId: String): String? {
        return try {
            val encoded = prefs.getString(keyFor(agentId), null) ?: return null
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size <= GCM_IV_BYTES) return null
            val iv = combined.copyOfRange(0, GCM_IV_BYTES)
            val ciphertext = combined.copyOfRange(GCM_IV_BYTES, combined.size)
            val secretKey = getOrCreateKey() ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8).trim().ifEmpty { null }
        } catch (_: Exception) {
            null
        }
    }

    /** Remove the stored key for this agent. No-op when absent. */
    fun deleteApiKey(agentId: String) {
        try {
            prefs.edit().remove(keyFor(agentId)).apply()
        } catch (_: Exception) {
            // Best effort only: a stale entry is harmless, loadApiKey fails closed.
        }
    }

    private fun keyFor(agentId: String): String = "key_$agentId"

    private fun getOrCreateKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }
}
