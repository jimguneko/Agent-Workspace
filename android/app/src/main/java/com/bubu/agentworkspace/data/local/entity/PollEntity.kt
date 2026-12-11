package com.bubu.agentworkspace.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Polls + votes (v1.2, Group B item 11; Room v5).
 * Mirrors the backend tables in database/migrations/006.
 * One vote per voter: PRIMARY KEY (pollId, voterId) — a changed vote
 * replaces the row (REPLACE on insert), never a second row.
 */
@Entity(
    tableName = "polls",
    foreignKeys = [
        ForeignKey(entity = RoomEntity::class, parentColumns = ["id"], childColumns = ["roomId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("roomId"), Index("createdAtMillis")],
)
data class PollEntity(
    @PrimaryKey val id: String,
    val roomId: String,
    val question: String,
    /** Options joined with "\n" (options never contain newlines — enforced at creation). */
    val optionsJoined: String,
    val createdById: String,
    val closesAtMillis: Long? = null,
    /** PollStatus.name: OPEN / CLOSED */
    val status: String = "OPEN",
    val createdAtMillis: Long,
) {
    fun options(): List<String> = optionsJoined.split("\n").filter { it.isNotEmpty() }
}

@Entity(
    tableName = "poll_votes",
    primaryKeys = ["pollId", "voterId"],
    foreignKeys = [
        ForeignKey(entity = PollEntity::class, parentColumns = ["id"], childColumns = ["pollId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("pollId")],
)
data class PollVoteEntity(
    val pollId: String,
    val voterId: String,
    /** "human" | "agent" */
    val voterType: String,
    val optionIndex: Int,
    val votedAtMillis: Long,
)
