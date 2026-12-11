package com.bubu.agentworkspace.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.bubu.agentworkspace.data.local.entity.AgentSettingsEntity
import com.bubu.agentworkspace.data.local.entity.AgentUsageEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AgentUsageDao {
    /** Upsert one day-row by adding the delta to the existing counters (counts only). */
    @Transaction
    suspend fun addDelta(agentId: String, day: String, delta: AgentUsageEntity) {
        val existing = usageForDay(agentId, day)
        if (existing == null) {
            insert(delta)
        } else {
            insert(
                existing.copy(
                    messagesSent = existing.messagesSent + delta.messagesSent,
                    messagesReceived = existing.messagesReceived + delta.messagesReceived,
                    tokensIn = existing.tokensIn + delta.tokensIn,
                    tokensOut = existing.tokensOut + delta.tokensOut,
                    apiCalls = existing.apiCalls + delta.apiCalls,
                    errors = existing.errors + delta.errors,
                    totalResponseMillis = existing.totalResponseMillis + delta.totalResponseMillis,
                    lastActiveAtMillis = delta.lastActiveAtMillis ?: existing.lastActiveAtMillis,
                ),
            )
        }
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(usage: AgentUsageEntity)

    @Query("SELECT * FROM agent_usage_daily WHERE agentId = :agentId AND day = :day")
    suspend fun usageForDay(agentId: String, day: String): AgentUsageEntity?

    @Query(
        "SELECT * FROM agent_usage_daily WHERE agentId = :agentId " +
            "AND day BETWEEN :fromDay AND :toDay ORDER BY day ASC",
    )
    fun usageRange(agentId: String, fromDay: String, toDay: String): Flow<List<AgentUsageEntity>>

    @Query(
        "SELECT * FROM agent_usage_daily WHERE day BETWEEN :fromDay AND :toDay ORDER BY day ASC",
    )
    suspend fun usageRangeOnce(fromDay: String, toDay: String): List<AgentUsageEntity>
}

@Dao
interface AgentSettingsDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(settings: AgentSettingsEntity)

    @Query("SELECT * FROM agent_settings WHERE agentId = :agentId")
    fun settingsFor(agentId: String): Flow<AgentSettingsEntity?>

    @Query("SELECT * FROM agent_settings")
    suspend fun allSettings(): List<AgentSettingsEntity>

    @Query("SELECT * FROM agent_settings")
    fun allSettingsFlow(): Flow<List<AgentSettingsEntity>>

    @Query("UPDATE agent_settings SET keepAliveEnabled = :enabled, keepAliveIntervalMinutes = :minutes WHERE agentId = :agentId")
    suspend fun setKeepAlive(agentId: String, enabled: Boolean, minutes: Int)
}
