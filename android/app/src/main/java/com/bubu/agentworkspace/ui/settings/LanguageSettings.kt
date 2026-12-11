package com.bubu.agentworkspace.ui.settings

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Satu sumber kebenaran bahasa aplikasi (diperbaiki v1.2.3, poin 5
 * revisi tes laptop v1.2.2).
 *
 * Akar masalah lama: ada DUA kunci DataStore — `language`
 * (system|id|en, untuk radio Settings + AppCompatDelegate) dan
 * `app_language` (id|en, yang dibaca MainActivity untuk switch
 * ID/EN). Instalasi lama yang hanya punya `app_language` membuat
 * radio Settings kembali menampilkan "System default" setelah
 * update, walau tampilan tetap Indonesia.
 *
 * Sekarang:
 * - Kunci utama `language` (system|id|en), default INDONESIA
 *   (aturan Master), bukan system.
 * - Migrasi: bila `language` belum ada tapi kunci lama
 *   `app_language` ada, nilai lama yang dipakai.
 * - setLanguage menulis kedua kunci dalam SATU edit atomik
 *   (kunci lama tetap disinkronkan untuk keamanan downgrade),
 *   jadi radio Settings, AppCompatDelegate, dan switch ID/EN
 *   tidak pernah berbeda lagi.
 * - [isIndonesian] menyelesaikan system -> locale perangkat;
 *   [AppLanguage] cache untuk ViewModel/pesan non-Compose.
 */
object LanguageSettings {
    const val SYSTEM = "system"
    const val INDONESIAN = "id"
    const val ENGLISH = "en"

    val LANGUAGE_KEY = stringPreferencesKey("language")

    /** Kunci lama v1.1 (id|en). Hanya untuk migrasi + sinkronisasi. */
    val LEGACY_LANGUAGE_KEY = stringPreferencesKey("app_language")

    val NOTEBOOK_AI_APPEND_DEFAULT_KEY = booleanPreferencesKey("notebook_ai_append_default")

    /** Nilai tersimpan persis (system|id|en), dengan migrasi kunci lama. */
    fun languageFlow(dataStore: DataStore<Preferences>): Flow<String> =
        dataStore.data.map { prefs ->
            prefs[LANGUAGE_KEY]
                ?: prefs[LEGACY_LANGUAGE_KEY]?.let { if (it == ENGLISH) ENGLISH else INDONESIAN }
                ?: INDONESIAN
        }

    /** Simpan pilihan Master secara atomik ke kedua kunci. */
    suspend fun setLanguage(dataStore: DataStore<Preferences>, language: String) {
        val normalized = when (language) {
            ENGLISH -> ENGLISH
            SYSTEM -> SYSTEM
            else -> INDONESIAN
        }
        dataStore.edit { prefs ->
            prefs[LANGUAGE_KEY] = normalized
            prefs[LEGACY_LANGUAGE_KEY] = if (normalized == ENGLISH) ENGLISH else INDONESIAN
        }
        AppLanguage.isIndonesian = isIndonesian(normalized)
    }

    /** system mengikuti locale perangkat; id/en eksplisit. */
    fun isIndonesian(language: String): Boolean = when (language) {
        ENGLISH -> false
        INDONESIAN -> true
        else -> Locale.getDefault().language in setOf("in", "id")
    }

    fun notebookAiAppendDefaultFlow(dataStore: DataStore<Preferences>): Flow<Boolean> =
        dataStore.data.map { it[NOTEBOOK_AI_APPEND_DEFAULT_KEY] ?: false }

    suspend fun setNotebookAiAppendDefault(dataStore: DataStore<Preferences>, allowed: Boolean) {
        dataStore.edit { it[NOTEBOOK_AI_APPEND_DEFAULT_KEY] = allowed }
    }

    /** Terapkan bahasa tersimpan. "system" membersihkan override. */
    fun apply(language: String) {
        AppLanguage.isIndonesian = isIndonesian(language)
        val locales = when (language) {
            INDONESIAN -> LocaleListCompat.forLanguageTags("in")
            ENGLISH -> LocaleListCompat.forLanguageTags("en")
            else -> LocaleListCompat.create()
        }
        AppCompatDelegate.setApplicationLocales(locales)
    }
}

/**
 * Cache bahasa efektif untuk kode non-Compose (pesan ViewModel,
 * snackbar, error). Diperbarui oleh LanguageSettings.apply /
 * setLanguage setiap bahasa berubah atau aplikasi mulai.
 * UI Compose tetap memakai parameter isIndonesian (state-driven).
 */
object AppLanguage {
    @Volatile
    var isIndonesian: Boolean = true

    fun t(indonesian: String, english: String): String =
        if (isIndonesian) indonesian else english
}
