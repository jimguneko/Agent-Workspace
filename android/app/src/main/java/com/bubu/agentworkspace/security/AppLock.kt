package com.bubu.agentworkspace.security

import android.content.Context
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * App lock (docs/11): gate shown BEFORE any app content on every cold
 * start, and again when the app returns from background after 60 s idle.
 *
 * Two methods, chosen by the user at first-run setup:
 * - BIOMETRIC: fingerprint / face via BiometricPrompt, falling back to
 *   the system PIN / pattern / password (DEVICE_CREDENTIAL). No secret
 *   is stored by the app at all — Android verifies the credential.
 * - PIN: an in-app 4–6 digit PIN. Only a salted slow hash is stored
 *   (PBKDF2-HMAC-SHA256, 210 000 iterations, 16-byte random salt,
 *   32-byte key) — never the PIN itself, never plaintext.
 *
 * NOTE on Argon2: the Room PIN rule (docs/01) uses Argon2 on the
 * Python backend. Android has no Argon2 in its standard library, and
 * bundling a native Argon2 JVM library would add native .so blobs to
 * the APK for a 4–6 digit PIN that is already protected by a 5-in-15-min
 * lockout. PBKDF2-HMAC-SHA256 is the NIST-approved, dependency-free
 * equivalent on Android and satisfies the same rule (slow salted hash
 * + lockout). If the project later adopts a native Argon2 library,
 * only [hashPin] needs to change — the stored format is versioned
 * by [PIN_HASH_VERSION].
 *
 * Lockout (same rule as the Room PIN): 5 wrong PIN attempts lock the
 * lock screen for 15 minutes. There is NO backdoor and NO "forgot PIN"
 * reset inside the app: a forgotten in-app PIN can only be cleared by
 * clearing the app's data (reinstall), which also wipes the local
 * Room database. That trade-off is stated on the lock screen.
 */
enum class LockMethod { BIOMETRIC, PIN }

data class AppLockState(
    /** True once the user has completed first-run setup (or skipped it). */
    val isSetup: Boolean = false,
    val enabled: Boolean = false,
    val method: LockMethod? = null,
    val failedAttempts: Int = 0,
    /** Epoch millis until which PIN entry is locked out, 0 = not locked. */
    val lockoutUntilMillis: Long = 0L,
) {
    fun isLockedOut(nowMillis: Long = System.currentTimeMillis()): Boolean =
        lockoutUntilMillis > nowMillis
}

sealed interface PinResult {
    data object Success : PinResult
    /** Wrong PIN. [remaining] attempts left before the 15-minute lockout. */
    data class Wrong(val remaining: Int) : PinResult
    /** Locked out until [untilMillis] (epoch millis). */
    data class LockedOut(val untilMillis: Long) : PinResult
}

class AppLockManager(private val dataStore: DataStore<Preferences>) {

    companion object {
        const val MAX_FAILED_ATTEMPTS = 5
        const val LOCKOUT_MILLIS = 15L * 60 * 1000 // 15 minutes
        const val MIN_PIN_LENGTH = 4
        const val MAX_PIN_LENGTH = 6
        const val BACKGROUND_RELOCK_MILLIS = 60_000L // 60 s idle -> lock again

        private const val PIN_HASH_VERSION = "pbkdf2-sha256-v1"
        private const val PBKDF2_ITERATIONS = 210_000
        private const val SALT_BYTES = 16
        private const val KEY_BYTES = 32

        private val SETUP_KEY = booleanPreferencesKey("app_lock_setup_done")
        private val ENABLED_KEY = booleanPreferencesKey("app_lock_enabled")
        private val METHOD_KEY = stringPreferencesKey("app_lock_method")
        private val PIN_HASH_KEY = stringPreferencesKey("app_lock_pin_hash")
        private val PIN_SALT_KEY = stringPreferencesKey("app_lock_pin_salt")
        private val FAILED_KEY = intPreferencesKey("app_lock_failed_attempts")
        private val LOCKOUT_KEY = longPreferencesKey("app_lock_lockout_until")

        /** True when the device can show a biometric prompt or the system credential screen. */
        fun isBiometricAvailable(context: Context): Boolean {
            val result = BiometricManager.from(context)
                .canAuthenticate(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)
            return result == BiometricManager.BIOMETRIC_SUCCESS
        }
    }

    val state: Flow<AppLockState> = dataStore.data.map { prefs ->
        AppLockState(
            isSetup = prefs[SETUP_KEY] ?: false,
            enabled = prefs[ENABLED_KEY] ?: false,
            method = prefs[METHOD_KEY]?.let { runCatching { LockMethod.valueOf(it) }.getOrNull() },
            failedAttempts = prefs[FAILED_KEY] ?: 0,
            lockoutUntilMillis = prefs[LOCKOUT_KEY] ?: 0L,
        )
    }

    suspend fun currentState(): AppLockState = state.first()

    /** First-run setup finished without a lock (user tapped "Not now"). */
    suspend fun markSetupSkipped() {
        dataStore.edit {
            it[SETUP_KEY] = true
            it[ENABLED_KEY] = false
            it.remove(METHOD_KEY)
        }
    }

    suspend fun enableBiometric() {
        dataStore.edit {
            it[SETUP_KEY] = true
            it[ENABLED_KEY] = true
            it[METHOD_KEY] = LockMethod.BIOMETRIC.name
            it.remove(PIN_HASH_KEY)
            it.remove(PIN_SALT_KEY)
            it[FAILED_KEY] = 0
            it[LOCKOUT_KEY] = 0L
        }
    }

    /** Create (or replace, after re-auth) the in-app PIN. Returns false if the PIN is invalid. */
    suspend fun setPin(pin: String): Boolean {
        if (!isValidPin(pin)) return false
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val hash = hashPin(pin, salt)
        dataStore.edit {
            it[SETUP_KEY] = true
            it[ENABLED_KEY] = true
            it[METHOD_KEY] = LockMethod.PIN.name
            it[PIN_HASH_KEY] = PIN_HASH_VERSION + ":" + Base64.encodeToString(hash, Base64.NO_WRAP)
            it[PIN_SALT_KEY] = Base64.encodeToString(salt, Base64.NO_WRAP)
            it[FAILED_KEY] = 0
            it[LOCKOUT_KEY] = 0L
        }
        return true
    }

    suspend fun disable() {
        dataStore.edit {
            it[ENABLED_KEY] = false
            it.remove(METHOD_KEY)
            it.remove(PIN_HASH_KEY)
            it.remove(PIN_SALT_KEY)
            it[FAILED_KEY] = 0
            it[LOCKOUT_KEY] = 0L
        }
    }

    suspend fun verifyPin(pin: String): PinResult {
        val prefs = dataStore.data.first()
        val now = System.currentTimeMillis()
        val lockoutUntil = prefs[LOCKOUT_KEY] ?: 0L
        if (lockoutUntil > now) return PinResult.LockedOut(lockoutUntil)
        val stored = prefs[PIN_HASH_KEY] ?: return PinResult.Wrong(MAX_FAILED_ATTEMPTS)
        val saltB64 = prefs[PIN_SALT_KEY] ?: return PinResult.Wrong(MAX_FAILED_ATTEMPTS)
        val parts = stored.split(":")
        if (parts.size != 2 || parts[0] != PIN_HASH_VERSION) {
            return PinResult.Wrong(MAX_FAILED_ATTEMPTS)
        }
        val expected = Base64.decode(parts[1], Base64.NO_WRAP)
        val salt = Base64.decode(saltB64, Base64.NO_WRAP)
        val actual = hashPin(pin, salt)
        return if (MessageDigest.isEqual(expected, actual)) {
            dataStore.edit { it[FAILED_KEY] = 0; it[LOCKOUT_KEY] = 0L }
            PinResult.Success
        } else {
            val failed = (prefs[FAILED_KEY] ?: 0) + 1
            if (failed >= MAX_FAILED_ATTEMPTS) {
                dataStore.edit { it[FAILED_KEY] = 0; it[LOCKOUT_KEY] = now + LOCKOUT_MILLIS }
                PinResult.LockedOut(now + LOCKOUT_MILLIS)
            } else {
                dataStore.edit { it[FAILED_KEY] = failed }
                PinResult.Wrong(MAX_FAILED_ATTEMPTS - failed)
            }
        }
    }

    fun isValidPin(pin: String): Boolean =
        pin.length in MIN_PIN_LENGTH..MAX_PIN_LENGTH && pin.all { it.isDigit() }

    private fun hashPin(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_BYTES * 8)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }
}
