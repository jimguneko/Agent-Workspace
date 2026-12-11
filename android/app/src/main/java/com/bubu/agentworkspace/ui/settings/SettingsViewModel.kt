package com.bubu.agentworkspace.ui.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bubu.agentworkspace.data.local.dao.BriefingScheduleDao
import com.bubu.agentworkspace.data.local.dao.RoomDao
import com.bubu.agentworkspace.data.local.entity.BriefingScheduleEntity
import com.bubu.agentworkspace.data.local.entity.RoomEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Settings screen state (v1.2, Group C item 16).
 *
 * - Language: DataStore preference `system | id | en`, applied via
 *   AppCompatDelegate (see [LanguageSettings]).
 * - Solo/Remote mode: Solo is the only working mode. Remote
 *   (Tailscale) is honestly shown as "not configured" — never faked.
 * - Room ID + PIN: no join flow exists yet, so this is an honest
 *   "not set up yet" placeholder.
 * - Briefing time: wires to the existing BriefingSchedule rows
 *   (one per room, HH:mm WIB). No new schedule system is invented.
 * - Notebook permission: the default `allow_ai_append` for entries
 *   created from the Notebook screen (default false).
 * - App Lock: a shortcut to the Session screen, where the toggle
 *   lives — the toggle is NOT duplicated here.
 */
data class BriefingRow(
    val roomId: String,
    val roomName: String,
    val enabled: Boolean,
    val timeWib: String,
)

data class SettingsUiState(
    val language: String = LanguageSettings.SYSTEM,
    val notebookAiAppendDefault: Boolean = false,
    val rooms: List<RoomEntity> = emptyList(),
    val briefingRows: List<BriefingRow> = emptyList(),
    val notice: String? = null,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    private val roomDao: RoomDao,
    private val briefingScheduleDao: BriefingScheduleDao,
) : ViewModel() {

    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                LanguageSettings.languageFlow(dataStore),
                LanguageSettings.notebookAiAppendDefaultFlow(dataStore),
                roomDao.allRooms(),
            ) { language, aiAppendDefault, rooms ->
                Triple(language, aiAppendDefault, rooms)
            }.collect { (language, aiAppendDefault, rooms) ->
                val schedules = rooms.mapNotNull { room ->
                    briefingScheduleDao.forRoom(room.id)?.let { room to it }
                }.toMap()
                _state.value = _state.value.copy(
                    language = language,
                    notebookAiAppendDefault = aiAppendDefault,
                    rooms = rooms,
                    briefingRows = rooms.map { room ->
                        val s = schedules[room]
                        BriefingRow(
                            roomId = room.id,
                            roomName = room.name,
                            enabled = s?.enabled ?: room.briefingEnabled,
                            timeWib = s?.timeWib ?: room.briefingTimeWib,
                        )
                    },
                )
            }
        }
    }

    fun setLanguage(language: String) {
        viewModelScope.launch {
            LanguageSettings.setLanguage(dataStore, language)
            LanguageSettings.apply(language)
            _state.value = _state.value.copy(notice = "Language set to $language")
        }
    }

    fun setNotebookAiAppendDefault(allowed: Boolean) {
        viewModelScope.launch {
            LanguageSettings.setNotebookAiAppendDefault(dataStore, allowed)
            _state.value = _state.value.copy(notice = "Notebook AI-append default: ${if (allowed) "allowed" else "off"}")
        }
    }

    /** HH:mm WIB, 00:00–23:59. Invalid input is rejected, never stored. */
    fun setBriefing(roomId: String, enabled: Boolean, timeWib: String) {
        val time = timeWib.trim()
        if (!Regex("^([01]\\d|2[0-3]):[0-5]\\d$").matches(time)) {
            _state.value = _state.value.copy(notice = "Briefing time must be HH:mm (00:00–23:59)")
            return
        }
        viewModelScope.launch {
            briefingScheduleDao.upsert(
                BriefingScheduleEntity(roomId = roomId, enabled = enabled, timeWib = time),
            )
            _state.value = _state.value.copy(notice = "Briefing updated for this room")
        }
    }

    fun clearNotice() {
        _state.value = _state.value.copy(notice = null)
    }
}
