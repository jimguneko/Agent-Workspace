package com.bubu.agentworkspace.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.bubu.agentworkspace.data.local.entity.CollaborationRunEntity
import com.bubu.agentworkspace.data.local.entity.CollaborationStepEntity
import kotlinx.coroutines.flow.Flow

/** Collaboration runs + steps (v1.2, Group B item 5). Persisted so a run survives rotation/restart. */
@Dao
interface CollaborationDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRun(run: CollaborationRunEntity)

    @Update
    suspend fun updateRun(run: CollaborationRunEntity)

    @Query("SELECT * FROM collaboration_runs WHERE id = :id LIMIT 1")
    suspend fun runById(id: String): CollaborationRunEntity?

    /** Runs for a room, newest first (the Collaborate tab). */
    @Query("SELECT * FROM collaboration_runs WHERE roomId = :roomId ORDER BY createdAtMillis DESC")
    fun runsForRoom(roomId: String): Flow<List<CollaborationRunEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStep(step: CollaborationStepEntity)

    @Update
    suspend fun updateStep(step: CollaborationStepEntity)

    /** Steps of one run, in creation order (the chain). */
    @Query("SELECT * FROM collaboration_steps WHERE runId = :runId ORDER BY createdAtMillis ASC")
    fun stepsForRun(runId: String): Flow<List<CollaborationStepEntity>>

    @Query("SELECT * FROM collaboration_steps WHERE runId = :runId ORDER BY createdAtMillis ASC")
    suspend fun stepsForRunOnce(runId: String): List<CollaborationStepEntity>
}
