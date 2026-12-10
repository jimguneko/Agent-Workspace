package com.bubu.agentworkspace.domain.usecase

import com.bubu.agentworkspace.ai.adapter.AgentAdapter
import com.bubu.agentworkspace.data.local.dao.AgentSettingsDao
import com.bubu.agentworkspace.data.local.entity.AgentSettingsEntity
import com.bubu.agentworkspace.domain.model.KeepAlive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * Keep-Alive settings (doc 03 §3). Default OFF.
 * Global on/off + interval live in DataStore via [globalStore];
 * per-agent overrides live in Room ([AgentSettingsEntity]).
 * The actual ping loop lives in OrchestratorService — this class
 * only decides *whether* an agent should be pinged and how often.
 */
class KeepAliveUseCase(
    private val settingsDao: AgentSettingsDao,
    /** Minimal DataStore facade so this class stays testable without Android. */
    private val globalStore: KeepAliveGlobalStore,
) {
    interface KeepAliveGlobalStore {
        val globalEnabled: Flow<Boolean>
        val globalIntervalMinutes: Flow<Int>
        suspend fun setGlobal(enabled: Boolean, intervalMinutes: Int)
    }

    fun settingsFor(agentId: String): Flow<AgentSettingsEntity?> =
        settingsDao.settingsFor(agentId)

    /** Global toggle / interval flows, for the Session screen. */
    fun globalEnabled(): Flow<Boolean> = globalStore.globalEnabled
    fun globalIntervalMinutes(): Flow<Int> = globalStore.globalIntervalMinutes

    suspend fun setPerAgent(agentId: String, enabled: Boolean, intervalMinutes: Int) {
        require(intervalMinutes in KeepAlive.INTERVALS_MINUTES) {
            "Keep-alive interval must be one of ${KeepAlive.INTERVALS_MINUTES}, got $intervalMinutes"
        }
        settingsDao.upsert(
            AgentSettingsEntity(
                agentId = agentId,
                keepAliveEnabled = enabled,
                keepAliveIntervalMinutes = if (enabled) intervalMinutes else 0,
            ),
        )
    }

    suspend fun setGlobal(enabled: Boolean, intervalMinutes: Int) {
        require(!enabled || intervalMinutes in KeepAlive.INTERVALS_MINUTES - 0) {
            "Keep-alive interval must be one of ${KeepAlive.INTERVALS_MINUTES}, got $intervalMinutes"
        }
        globalStore.setGlobal(enabled, if (enabled) intervalMinutes else 0)
    }

    /** Effective interval for one agent: 0 = off. Global off disables everything. */
    suspend fun intervalFor(agentId: String): Int {
        if (!globalStore.globalEnabled.first()) return 0
        val perAgent = settingsDao.settingsFor(agentId).first()
        if (perAgent?.keepAliveEnabled == true) return perAgent.keepAliveIntervalMinutes
        return globalStore.globalIntervalMinutes.first()
    }

    /** One heartbeat tick for a single agent. Returns false when the ping failed. */
    suspend fun heartbeat(adapter: AgentAdapter, onLastSeen: suspend (agentId: String, atMillis: Long) -> Unit): Boolean {
        return try {
            val ok = adapter.ping()
            if (ok) onLastSeen(adapter.agentId, System.currentTimeMillis())
            ok
        } catch (_: Exception) {
            false
        }
    }

    fun isAway(lastSeenAtMillis: Long?, nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (lastSeenAtMillis == null) return true
        return nowMillis - lastSeenAtMillis > KeepAlive.IDLE_AWAY_THRESHOLD_MILLIS
    }
}
