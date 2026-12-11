package com.bubu.agentworkspace.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Office / queue / briefing / knowledge entities (docs/04).
 *
 * NOTE — shared-file boundary: the Broadcast agent owns AppDatabase.kt
 * and AgentEntity.kt (agents/rooms/users). These entities are NOT yet
 * registered there. See docs/05-office-queue-briefing-notes.md §"Shared-file
 * TODO" for the exact registration patch (add entities + DAOs, bump
 * version to 2, add a Migration). Do not hand-edit AppDatabase blindly
 * while the parallel Broadcast build is in flight.
 *
 * Room columns that still need adding to the shared tables (same TODO):
 *   rooms.channel_type, rooms.is_dm, rooms.co_manager_agent_id,
 *   rooms.briefing_enabled, rooms.briefing_time_wib
 *   agents.can_self_approve, agents.webhook_url
 *   tickets.is_queued, tickets.queued_at (TicketEntity below is the
 *   Solo-side ticket table; the flag lives here until the shared
 *   ticket table exists)
 */

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(entity = RoomEntity::class, parentColumns = ["id"], childColumns = ["roomId"], onDelete = ForeignKey.CASCADE),
        // reply_to_id is a self-FK by id only; Room cannot express a
        // self-referencing FK on a nullable column cleanly here, so the
        // same-room rule is enforced in code (OfficeViewModel + server).
    ],
    indices = [Index("roomId"), Index("createdAtMillis"), Index("replyToId")],
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val roomId: String,
    val senderId: String,
    val senderName: String,
    val senderType: String = "human", // human | agent | system
    val body: String,
    /** Inline quoted reply (docs/04 §1.3). Null = not a reply. */
    val replyToId: String? = null,
    /** Comma-separated mention target ids, resolved by MentionParser. */
    val mentionTargetIds: String = "",
    /** Serialized JSON array of ComposerAttachment references (never inline file bytes). */
    val attachmentsJson: String = "",
    val createdAtMillis: Long,
)

@Entity(
    tableName = "tickets",
    foreignKeys = [
        ForeignKey(entity = RoomEntity::class, parentColumns = ["id"], childColumns = ["roomId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("roomId"), Index("state"), Index("assigneeId"), Index("isQueued")],
)
data class TicketEntity(
    @PrimaryKey val id: String,
    val roomId: String,
    val title: String,
    val description: String = "",
    /** TicketState.name: OPEN / CLAIMED / IN_PROGRESS / BLOCKED / REVIEW / DONE / STAMPED */
    val state: String = "OPEN",
    val assigneeId: String? = null,
    val assigneeType: String? = null, // agent | human
    val createdById: String,
    /** KontenHub "Queued" — a FLAG, not a state (docs/04 §2.1). */
    val isQueued: Boolean = false,
    val queuedAtMillis: Long? = null,
    /** Set when the ticket first reaches DONE (v1.2: avg open→done stats). Null until then. */
    val completedAtMillis: Long? = null,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

@Entity(
    tableName = "ticket_approvers",
    primaryKeys = ["ticketId", "approverId"],
    foreignKeys = [
        ForeignKey(entity = TicketEntity::class, parentColumns = ["id"], childColumns = ["ticketId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("approverId")],
)
data class TicketApproverEntity(
    val ticketId: String,
    val approverId: String,
    val grantedById: String,
    val grantedAtMillis: Long,
)

@Entity(
    tableName = "room_approvers",
    primaryKeys = ["roomId", "userOrAgentId"],
    foreignKeys = [
        ForeignKey(entity = RoomEntity::class, parentColumns = ["id"], childColumns = ["roomId"], onDelete = ForeignKey.CASCADE),
    ],
)
data class RoomApproverEntity(
    val roomId: String,
    val userOrAgentId: String,
    val scope: String = "ticket", // ticket | broadcast | all
    val grantedById: String,
    val grantedAtMillis: Long,
)

@Entity(
    tableName = "job_queue",
    foreignKeys = [
        ForeignKey(entity = TicketEntity::class, parentColumns = ["id"], childColumns = ["ticketId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("status"), Index("createdAtMillis"), Index("nextRetryAtMillis")],
)
data class JobQueueEntity(
    @PrimaryKey val id: String,
    val ticketId: String,
    val attempts: Int = 0,
    val maxAttempts: Int = 3,
    /** JobStatus.name: QUEUED / RUNNING / FAILED / DONE */
    val status: String = "QUEUED",
    val nextRetryAtMillis: Long? = null,
    val lastError: String? = null, // short code only
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

@Entity(
    tableName = "knowledge_entries",
    indices = [Index("roomId"), Index("isGlobal"), Index("updatedAtMillis")],
)
data class KnowledgeEntryEntity(
    @PrimaryKey val id: String,
    /** Null = global entry (Diehao Global Notebook family). */
    val roomId: String? = null,
    val title: String,
    val bodyMd: String,
    val tagsCsv: String = "",
    val isGlobal: Boolean = false,
    val allowAiRead: Boolean = true,
    val allowAiAppend: Boolean = false,
    val createdById: String,
    val updatedAtMillis: Long,
    /** Last body before a rewrite — Undo support (docs/04 §4). */
    val previousBodyMd: String? = null,
)

@Entity(
    tableName = "briefing_schedules",
    primaryKeys = ["roomId"],
    foreignKeys = [
        ForeignKey(entity = RoomEntity::class, parentColumns = ["id"], childColumns = ["roomId"], onDelete = ForeignKey.CASCADE),
    ],
)
data class BriefingScheduleEntity(
    val roomId: String,
    val enabled: Boolean = false,
    /** HH:mm WIB (Asia/Jakarta). Default 08:00. */
    val timeWib: String = "08:00",
    val timezone: String = "Asia/Jakarta",
    val lastRunAtMillis: Long? = null,
)

@Entity(
    tableName = "message_acks",
    primaryKeys = ["messageId", "ackerId"],
    foreignKeys = [
        ForeignKey(entity = MessageEntity::class, parentColumns = ["id"], childColumns = ["messageId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("messageId")],
)
data class MessageAckEntity(
    val messageId: String,
    val ackerId: String, // agent or human id that acked (docs/04 §5)
    val ackedAtMillis: Long,
)
