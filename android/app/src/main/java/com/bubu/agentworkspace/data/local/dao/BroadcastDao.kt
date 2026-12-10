package com.bubu.agentworkspace.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.bubu.agentworkspace.data.local.entity.BroadcastEntity
import com.bubu.agentworkspace.data.local.entity.BroadcastRecipientEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BroadcastDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertBroadcast(broadcast: BroadcastEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecipients(recipients: List<BroadcastRecipientEntity>)

    @Update
    suspend fun updateRecipient(recipient: BroadcastRecipientEntity)

    @Query("SELECT * FROM broadcast_recipients WHERE broadcastId = :broadcastId")
    fun recipientsFor(broadcastId: String): Flow<List<BroadcastRecipientEntity>>

    @Query("SELECT * FROM broadcast_recipients WHERE broadcastId = :broadcastId")
    suspend fun recipientsForOnce(broadcastId: String): List<BroadcastRecipientEntity>

    @Query("SELECT * FROM broadcasts WHERE roomId = :roomId ORDER BY createdAtMillis DESC LIMIT :limit")
    fun recentBroadcasts(roomId: String, limit: Int = 20): Flow<List<BroadcastEntity>>

    /** Epoch millis of the most recent broadcast in this room — for the 60 s rate limit. */
    @Query("SELECT MAX(createdAtMillis) FROM broadcasts WHERE roomId = :roomId")
    suspend fun lastBroadcastAtMillis(roomId: String): Long?

    @Transaction
    suspend fun insertBroadcastWithRecipients(
        broadcast: BroadcastEntity,
        recipients: List<BroadcastRecipientEntity>,
    ) {
        insertBroadcast(broadcast)
        insertRecipients(recipients)
    }
}
