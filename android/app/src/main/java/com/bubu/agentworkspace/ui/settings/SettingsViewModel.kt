package com.bubu.agentworkspace.ui.settings

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.bubu.agentworkspace.ai.adapter.ProxyClientBuilder
import com.bubu.agentworkspace.data.local.SeedDataInitializer
import com.bubu.agentworkspace.data.local.dao.AgentDao
import com.bubu.agentworkspace.data.local.dao.AuditLogDao
import com.bubu.agentworkspace.data.local.dao.BriefingScheduleDao
import com.bubu.agentworkspace.data.local.dao.RoomDao
import com.bubu.agentworkspace.data.local.entity.AuditLogEntity
import com.bubu.agentworkspace.data.local.entity.BriefingScheduleEntity
import com.bubu.agentworkspace.data.local.entity.RoomEntity
import com.bubu.agentworkspace.di.AdapterRegistry
import com.bubu.agentworkspace.security.ApiKeyStore
import com.bubu.agentworkspace.service.BriefingWorker
import com.bubu.agentworkspace.ui.wallpaper.WallpaperSettings
import com.bubu.agentworkspace.ui.wallpaper.Wallpapers
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

data class SettingsPrefs(
    val language: String = "id", // "id" | "en"
    val workspaceMode: String = "SOLO", // "SOLO" | "REMOTE"
    val remoteServerUrl: String = "http://100.64.0.1:8000",
    val remoteRoomId: String = "",
    val briefingEnabled: Boolean = true,
    val briefingTimeWib: String = "08:00",
    val wallpaperId: Int = Wallpapers.DEFAULT_ID,
    val wallpaperOpacity: Float = Wallpapers.DEFAULT_OPACITY,
)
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
    private val agentDao: AgentDao,
    private val roomDao: RoomDao,
    private val briefingScheduleDao: BriefingScheduleDao,
    private val auditLogDao: AuditLogDao,
    private val apiKeyStore: ApiKeyStore,
    private val adapterRegistry: AdapterRegistry,
    private val seedDataInitializer: SeedDataInitializer,
) : ViewModel() {

    companion object {
        val KEY_LANGUAGE = stringPreferencesKey("app_language")
        val KEY_MODE = stringPreferencesKey("workspace_mode")
        val KEY_REMOTE_URL = stringPreferencesKey("remote_server_url")
        val KEY_REMOTE_ROOM = stringPreferencesKey("remote_room_id")
        val KEY_BRIEFING_TIME = stringPreferencesKey("briefing_time_wib")
        val KEY_BRIEFING_ENABLED = stringPreferencesKey("briefing_enabled_flag")
        private const val ROOM_PIN_KEYSTORE_ID = "__remote_room_pin__"
    }

    val prefs: StateFlow<SettingsPrefs> = dataStore.data
        .map { p ->
            SettingsPrefs(
                language = p[KEY_LANGUAGE] ?: "id",
                workspaceMode = p[KEY_MODE] ?: "SOLO",
                remoteServerUrl = p[KEY_REMOTE_URL] ?: "http://100.64.0.1:8000",
                remoteRoomId = p[KEY_REMOTE_ROOM] ?: "",
                briefingEnabled = (p[KEY_BRIEFING_ENABLED] ?: "true") == "true",
                briefingTimeWib = p[KEY_BRIEFING_TIME] ?: "08:00",
                wallpaperId = p[WallpaperSettings.KEY_WALLPAPER_ID] ?: Wallpapers.DEFAULT_ID,
                wallpaperOpacity = (p[WallpaperSettings.KEY_WALLPAPER_OPACITY]
                    ?: Wallpapers.DEFAULT_OPACITY).coerceIn(0f, Wallpapers.MAX_OPACITY),
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsPrefs())

    val proxyAgentCount: StateFlow<Int> = agentDao.allAgents()
        .map { list -> list.count { !it.proxyUrl.isNullOrBlank() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val auditLogs: StateFlow<List<AuditLogEntity>> = auditLogDao.recentAll(25)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _networkReport = MutableStateFlow<String?>(null)
    val networkReport: StateFlow<String?> = _networkReport.asStateFlow()

    // v1.2 Settings state (Group C item 16): language + notebook default +
    // per-room briefing rows, driven by LanguageSettings + Room/Briefing DAOs.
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

    fun hasRemotePin(): Boolean = apiKeyStore.hasApiKey(ROOM_PIN_KEYSTORE_ID)

    /**
     * Language (merged): writes the LanguageSettings key (`system | id | en`,
     * applied via AppCompatDelegate) AND the v1.1 KEY_LANGUAGE key that
     * MainActivity reads for its ID/EN switch ("system" maps to "id" there,
     * matching an Indonesian system locale).
     */
    fun setLanguage(lang: String) {
        viewModelScope.launch {
            LanguageSettings.setLanguage(dataStore, lang)
            LanguageSettings.apply(lang)
            dataStore.edit { it[KEY_LANGUAGE] = if (lang == "system") "id" else lang }
            _state.value = _state.value.copy(notice = "Language set to $lang")
            _statusMessage.value = if (lang == "id") "Bahasa diubah ke Indonesia" else "Language switched to English"
        }
    }

    /** Wallpaper latar (v1.2.2): id 0 = tanpa wallpaper, 1..20 pilihan. */
    fun setWallpaper(id: Int) {
        viewModelScope.launch { WallpaperSettings.setId(dataStore, id) }
    }

    fun setWallpaperOpacity(opacity: Float) {
        viewModelScope.launch { WallpaperSettings.setOpacity(dataStore, opacity) }
    }

    fun setNotebookAiAppendDefault(allowed: Boolean) {
        viewModelScope.launch {
            LanguageSettings.setNotebookAiAppendDefault(dataStore, allowed)
            _state.value = _state.value.copy(notice = "Notebook AI-append default: ${if (allowed) "allowed" else "off"}")
        }
    }

    /** HH:mm WIB, 00:00–23:59 (per-room briefing row). Invalid input is rejected, never stored. */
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

    fun saveWorkspaceMode(mode: String, serverUrl: String, roomId: String, pin: String) {
        val cleanPin = pin.trim()
        if (cleanPin.isNotEmpty() && (cleanPin.length != 4 || !cleanPin.all { it.isDigit() })) {
            _statusMessage.value = "Room PIN harus 4 digit angka"
            return
        }
        viewModelScope.launch {
            dataStore.edit {
                it[KEY_MODE] = mode
                it[KEY_REMOTE_URL] = serverUrl.trim().ifEmpty { "http://100.64.0.1:8000" }
                it[KEY_REMOTE_ROOM] = roomId.trim()
            }
            if (cleanPin.isNotEmpty()) {
                apiKeyStore.saveApiKey(ROOM_PIN_KEYSTORE_ID, cleanPin)
            }
            auditLogDao.insert(
                AuditLogEntity(
                    id = UUID.randomUUID().toString(),
                    action = "settings.mode_updated",
                    actorId = "Owner",
                    targetId = "",
                    targetType = "room",
                    detail = "Mode workspace disimpan: $mode",
                    createdAtMillis = System.currentTimeMillis(),
                ),
            )
            _statusMessage.value = "Konfigurasi $mode tersimpan"
        }
    }

    fun testRemoteConnection(serverUrl: String) {
        val base = serverUrl.trim().trimEnd('/')
        if (!base.startsWith("http://") && !base.startsWith("https://")) {
            _statusMessage.value = "URL server harus diawali http:// atau https://"
            return
        }
        viewModelScope.launch {
            _statusMessage.value = "Menghubungi $base/health …"
            val started = System.currentTimeMillis()
            val client = ProxyClientBuilder.build()
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val req = Request.Builder().url("$base/health").get().build()
                    client.newCall(req).execute().use { resp ->
                        resp.code to resp.body?.string().orEmpty()
                    }
                }
            }
            val elapsed = System.currentTimeMillis() - started
            result.fold(
                onSuccess = { (code, body) ->
                    if (code in 200..299) {
                        _statusMessage.value = "✅ Remote FastAPI server aktif ($code, ${elapsed} ms): ${body.take(60)}"
                    } else {
                        _statusMessage.value = "⚠️ Server merespons HTTP $code (${elapsed} ms)"
                    }
                },
                onFailure = {
                    _statusMessage.value = "❌ Tidak dapat terhubung ke $base (pastikan Tailscale & backend aktif)"
                },
            )
        }
    }

    fun checkVpnAndPublicIp(context: Context) {
        viewModelScope.launch {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val activeNetwork = cm?.activeNetwork
            val caps = activeNetwork?.let { cm.getNetworkCapabilities(it) }
            val vpnActive = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            val wifiActive = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            val cellActive = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
            val transport = buildList {
                if (vpnActive) add("VPN/Tailscale ACTIVE")
                if (wifiActive) add("Wi-Fi")
                if (cellActive) add("Cellular")
            }.ifEmpty { listOf("Offline / Unknown") }.joinToString(" + ")

            _networkReport.value = "Transport: $transport — mengecek IP publik…"
            val client = ProxyClientBuilder.build()
            val ip = withContext(Dispatchers.IO) {
                runCatching {
                    val req = Request.Builder().url("https://api.ipify.org?format=json").get().build()
                    client.newCall(req).execute().use { resp ->
                        if (resp.code in 200..299) {
                            JSONObject(resp.body?.string().orEmpty()).optString("ip", "")
                        } else ""
                    }
                }.getOrDefault("")
            }
            _networkReport.value = buildString {
                append("Transport: $transport")
                append(" • VPN: ${if (vpnActive) "ON" else "OFF"}")
                if (ip.isNotBlank()) append(" • Public IP: $ip")
            }
        }
    }

    fun saveBriefingSchedule(context: Context, enabled: Boolean, timeWib: String) {
        val cleanTime = timeWib.trim()
        val parts = cleanTime.split(":")
        val h = parts.getOrNull(0)?.toIntOrNull()
        val m = parts.getOrNull(1)?.toIntOrNull()
        if (parts.size != 2 || h == null || m == null || h !in 0..23 || m !in 0..59) {
            _statusMessage.value = "Format jam briefing harus HH:mm (contoh 08:00)"
            return
        }
        val normalized = String.format(java.util.Locale.US, "%02d:%02d", h, m)
        viewModelScope.launch {
            dataStore.edit {
                it[KEY_BRIEFING_ENABLED] = enabled.toString()
                it[KEY_BRIEFING_TIME] = normalized
            }
            val rooms = roomDao.allRoomsOnce()
            val targetRoomId = rooms.firstOrNull { it.name == "general" }?.id
                ?: rooms.firstOrNull()?.id
                ?: SeedDataInitializer.ROOM_GENERAL_ID
            briefingScheduleDao.upsert(
                BriefingScheduleEntity(
                    roomId = targetRoomId,
                    enabled = enabled,
                    timeWib = normalized,
                ),
            )
            if (enabled) {
                BriefingWorker.enqueue(context, targetRoomId, normalized)
            }
            _statusMessage.value = "Jadwal Morning Briefing disimpan: ${if (enabled) "$normalized WIB" else "OFF"}"
        }
    }

    fun runBriefingNow(context: Context) {
        viewModelScope.launch {
            val rooms = roomDao.allRoomsOnce()
            val targetRoomId = rooms.firstOrNull { it.name == "general" }?.id
                ?: rooms.firstOrNull()?.id
                ?: run {
                    _statusMessage.value = "Belum ada channel untuk memposting briefing"
                    return@launch
                }
            val req = OneTimeWorkRequestBuilder<BriefingWorker>()
                .setInputData(
                    workDataOf(
                        BriefingWorker.KEY_ROOM_ID to targetRoomId,
                        BriefingWorker.KEY_FORCE_NOW to true,
                    ),
                )
                .build()
            WorkManager.getInstance(context).enqueue(req)
            _statusMessage.value = "Morning Briefing dikirim ke channel #${rooms.firstOrNull { it.id == targetRoomId }?.name ?: "general"}"
        }
    }

    fun reseedSampleData() {
        viewModelScope.launch {
            seedDataInitializer.seedSampleWorkspace()
            _statusMessage.value = "Data contoh (3 manusia, 10 agen, channel, tiket) berhasil dimuat"
        }
    }

    fun clearAllAgents() {
        viewModelScope.launch {
            agentDao.allAgentsOnce().forEach {
                adapterRegistry.unregister(it.id)
                apiKeyStore.deleteApiKey(it.id)
            }
            agentDao.deleteAll()
            auditLogDao.insert(
                AuditLogEntity(
                    id = UUID.randomUUID().toString(),
                    action = "workspace.agents_cleared",
                    actorId = "Owner",
                    targetId = "",
                    targetType = "room",
                    detail = "Semua slot agen dikosongkan (0/20)",
                    createdAtMillis = System.currentTimeMillis(),
                ),
            )
            _statusMessage.value = "Semua slot agen dikosongkan (0/20)"
        }
    }
}
