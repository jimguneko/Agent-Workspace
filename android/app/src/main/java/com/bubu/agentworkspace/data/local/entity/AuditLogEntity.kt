package com.bubu.agentworkspace.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Solo audit log (v1.2, Group A item 4).
 *
 * Metadata only: action / actor / target / short detail. No message
 * text, no prompt text, no keys, no tokens — ever. The audit log is
 * what Agent Detail "Recent activity" reads (last 10 rows for the
 * agent, as actor or as target).
 */
@Entity(
    tableName = "audit_logs",
    indices = [Index("targetId"), Index("actorId"), Index("createdAtMillis")],
)
data class AuditLogEntity(
    @PrimaryKey val id: String,
    /** e.g. "ticket.transition", "ticket.approved", "knowledge.injected". */
    val action: String,
    /** Agent or human id that performed the action. */
    val actorId: String,
    /** Ticket / agent / room / broadcast / knowledge id the action is about. */
    val targetId: String,
    /** "ticket" | "agent" | "room" | "broadcast" | "knowledge". */
    val targetType: String,
    /** Short code/note only (max 140 chars), e.g. "REVIEW->DONE" or "entries=2". */
    val detail: String = "",
    val createdAtMillis: Long,
)
