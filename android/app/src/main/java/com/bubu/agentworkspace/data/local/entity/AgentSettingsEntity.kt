package com.bubu.agentworkspace.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey

/**
 * Per-agent settings. Keep-Alive interval 0 = off (default).
 * Global keep-alive lives in DataStore (app_settings), see KeepAliveUseCase.
 */
@Entity(
    tableName = "agent_settings",
    foreignKeys = [
        ForeignKey(entity = AgentEntity::class, parentColumns = ["id"], childColumns = ["agentId"], onDelete = ForeignKey.CASCADE),
    ],
)
data class AgentSettingsEntity(
    @PrimaryKey val agentId: String,
    val keepAliveIntervalMinutes: Int = 0, // 0 / 15 / 30 / 60
    val keepAliveEnabled: Boolean = false,
)
