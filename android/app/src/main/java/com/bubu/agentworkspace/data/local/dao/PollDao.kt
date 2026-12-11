package com.bubu.agentworkspace.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.bubu.agentworkspace.data.local.entity.PollEntity
import com.bubu.agentworkspace.data.local.entity.PollVoteEntity
import kotlinx.coroutines.flow.Flow

/** Polls + votes (v1.2, Group B item 11). */
@Dao
interface PollDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPoll(poll: PollEntity)

    @Update
    suspend fun updatePoll(poll: PollEntity)

    @Query("SELECT * FROM polls WHERE id = :id LIMIT 1")
    suspend fun pollById(id: String): PollEntity?

    /** Polls for a room, newest first. */
    @Query("SELECT * FROM polls WHERE roomId = :roomId ORDER BY createdAtMillis DESC")
    fun pollsForRoom(roomId: String): Flow<List<PollEntity>>

    /**
     * One vote per voter (PK pollId+voterId): REPLACE = changeable
     * until close, never a second row for the same voter.
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVote(vote: PollVoteEntity)

    @Query("SELECT * FROM poll_votes WHERE pollId = :pollId ORDER BY votedAtMillis ASC")
    fun votesForPoll(pollId: String): Flow<List<PollVoteEntity>>

    @Query("SELECT * FROM poll_votes WHERE pollId = :pollId ORDER BY votedAtMillis ASC")
    suspend fun votesForPollOnce(pollId: String): List<PollVoteEntity>

    @Query("SELECT * FROM poll_votes WHERE pollId = :pollId AND voterId = :voterId LIMIT 1")
    suspend fun voteBy(pollId: String, voterId: String): PollVoteEntity?
}
