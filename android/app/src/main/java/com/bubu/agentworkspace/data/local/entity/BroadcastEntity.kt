package com.bubu.agentworkspace.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "broadcasts",
    foreignKeys = [
        ForeignKey(entity = RoomEntity::class, parentColumns = ["id"], childColumns = ["roomId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = UserEntity::class, parentColumns = ["id"], childColumns = ["senderId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("roomId"), Index("createdAtMillis")],
)
data class BroadcastEntity(
    @PrimaryKey val id: String,
    val roomId: String,
    val senderId: String,
    val body: String, // max 2000 chars, enforced before insert
    val createdAtMillis: Long,
)

@Entity(
    tableName = "broadcast_recipients",
    foreignKeys = [
        ForeignKey(entity = BroadcastEntity::class, parentColumns = ["id"], childColumns = ["broadcastId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = AgentEntity::class, parentColumns = ["id"], childColumns = ["agentId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("broadcastId"), Index("agentId")],
)
data class BroadcastRecipientEntity(
    @PrimaryKey val id: String,
    val broadcastId: String,
    val agentId: String,
    val status: String, // RecipientStatus.name: QUEUED / SENT / FAILED / ACKNOWLEDGED
    val error: String? = null, // short code only, never a key or message body
    val deliveredAtMillis: Long? = null,
)
