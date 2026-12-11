package com.bubu.agentworkspace.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Shared Skills (v1.2, Group C item 9; docs/03 §7.4). Prompt templates
 * only — never executable code, never credentials. `ownerAgentId = null`
 * means the skill is in the shared pool. Room v6.
 */
@Entity(
    tableName = "skills",
    foreignKeys = [
        ForeignKey(
            entity = AgentEntity::class,
            parentColumns = ["id"],
            childColumns = ["ownerAgentId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index("ownerAgentId"), Index("isShared")],
)
data class SkillEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val promptTemplate: String,
    val ownerAgentId: String? = null,
    val isShared: Boolean = true,
    val createdById: String = "owner",
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

/** Link table: which agents have which skill. Transfer = copy a row. */
@Entity(
    tableName = "agent_skills",
    primaryKeys = ["agentId", "skillId"],
    foreignKeys = [
        ForeignKey(
            entity = AgentEntity::class,
            parentColumns = ["id"],
            childColumns = ["agentId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = SkillEntity::class,
            parentColumns = ["id"],
            childColumns = ["skillId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("skillId")],
)
data class AgentSkillCrossRef(
    val agentId: String,
    val skillId: String,
)
