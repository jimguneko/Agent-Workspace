package com.bubu.agentworkspace.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * One row per agent per day (day = yyyy-MM-dd, device timezone).
 * Counts only — no message text, no prompt/completion text.
 */
@Entity(
    tableName = "agent_usage_daily",
    primaryKeys = ["agentId", "day"],
    foreignKeys = [
        ForeignKey(entity = AgentEntity::class, parentColumns = ["id"], childColumns = ["agentId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("day")],
)
data class AgentUsageEntity(
    val agentId: String,
    val day: String,
    val messagesSent: Long = 0,
    val messagesReceived: Long = 0,
    val tokensIn: Long = 0,
    val tokensOut: Long = 0,
    val apiCalls: Long = 0,
    val errors: Long = 0,
    val totalResponseMillis: Long = 0,
    val lastActiveAtMillis: Long? = null,
)
