package com.bubu.agentworkspace.ui.settings

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Language + notebook-permission preferences (v1.2, Group C item 16;
 * docs/03 §8). Language is stored in DataStore as `system | id | en`
 * and applied via AppCompatDelegate.setApplicationLocales — no app
 * restart is required. `values/strings.xml` is English,
 * `values-in/strings.xml` is Bahasa Indonesia.
 *
 * Honest scope: only the Settings screen + bottom navigation strings
 * are translated in this batch (see docs/13). Feature screens keep
 * their existing text until their strings are translated.
 */
object LanguageSettings {
    const val SYSTEM = "system"
    const val INDONESIAN = "id"
    const val ENGLISH = "en"

    val LANGUAGE_KEY = stringPreferencesKey("language")
    val NOTEBOOK_AI_APPEND_DEFAULT_KEY = booleanPreferencesKey("notebook_ai_append_default")

    fun languageFlow(dataStore: DataStore<Preferences>): Flow<String> =
        dataStore.data.map { it[LANGUAGE_KEY] ?: SYSTEM }

    suspend fun setLanguage(dataStore: DataStore<Preferences>, language: String) {
        dataStore.edit { it[LANGUAGE_KEY] = language }
    }

    fun notebookAiAppendDefaultFlow(dataStore: DataStore<Preferences>): Flow<Boolean> =
        dataStore.data.map { it[NOTEBOOK_AI_APPEND_DEFAULT_KEY] ?: false }

    suspend fun setNotebookAiAppendDefault(dataStore: DataStore<Preferences>, allowed: Boolean) {
        dataStore.edit { it[NOTEBOOK_AI_APPEND_DEFAULT_KEY] = allowed }
    }

    /** Apply the stored language. "system" clears the override. */
    fun apply(language: String) {
        val locales = when (language) {
            INDONESIAN -> LocaleListCompat.forLanguageTags("in")
            ENGLISH -> LocaleListCompat.forLanguageTags("en")
            else -> LocaleListCompat.getEmpty()
        }
        AppCompatDelegate.setApplicationLocales(locales)
    }
}
