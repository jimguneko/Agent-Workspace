package com.bubu.agentworkspace.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Collaboration runs + steps (v1.2, Group B item 5; Room v4).
 * Mirrors the backend tables in database/migrations/005.
 * Step outputs are real adapter replies (or null); a failed step
 * keeps its short error code, never an invented reply.
 */
@Entity(
    tableName = "collaboration_runs",
    foreignKeys = [
        ForeignKey(entity = RoomEntity::class, parentColumns = ["id"], childColumns = ["roomId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("roomId"), Index("createdAtMillis")],
)
data class CollaborationRunEntity(
    @PrimaryKey val id: String,
    val roomId: String,
    /** CollaborationMode.name: COMMANDER / A2A_RELAY / PARALLEL / REVIEW */
    val mode: String,
    val commanderId: String? = null,
    val task: String,
    val rounds: Int = 2,
    val maxRevisions: Int = 2,
    /** CollabRunStatus.name: RUNNING / DONE / FAILED */
    val status: String = "RUNNING",
    val summary: String? = null,
    val ticketId: String? = null,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

@Entity(
    tableName = "collaboration_steps",
    foreignKeys = [
        ForeignKey(entity = CollaborationRunEntity::class, parentColumns = ["id"], childColumns = ["runId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("runId"), Index("createdAtMillis")],
)
data class CollaborationStepEntity(
    @PrimaryKey val id: String,
    val runId: String,
    val agentId: String,
    val agentName: String,
    val label: String,
    /** CollabStepStatus.name: PENDING / RUNNING / DONE / FAILED */
    val status: String = "PENDING",
    val output: String? = null,
    val error: String? = null,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)
