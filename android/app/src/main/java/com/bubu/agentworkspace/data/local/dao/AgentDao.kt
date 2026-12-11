package com.bubu.agentworkspace.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.bubu.agentworkspace.data.local.entity.AgentEntity
import com.bubu.agentworkspace.data.local.entity.RoomEntity
import com.bubu.agentworkspace.data.local.entity.UserEntity
import kotlinx.coroutines.flow.Flow

/** Agents / rooms / users — the parent tables every other feature FKs into. */
@Dao
interface AgentDao {
    @Query("SELECT * FROM agents ORDER BY name ASC")
    fun allAgents(): Flow<List<AgentEntity>>

    @Query("SELECT * FROM agents ORDER BY name ASC")
    suspend fun allAgentsOnce(): List<AgentEntity>

    @Query("SELECT * FROM agents WHERE id = :id LIMIT 1")
    suspend fun byId(id: String): AgentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(agent: AgentEntity)

    @Delete
    suspend fun delete(agent: AgentEntity)

    @Query("UPDATE agents SET lastSeenAtMillis = :atMillis WHERE id = :agentId")
    suspend fun updateLastSeen(agentId: String, atMillis: Long)

    @Query("UPDATE agents SET status = :status WHERE id = :agentId")
    suspend fun updateStatus(agentId: String, status: String)

    /** Self-approve toggle (v1.2 item 2): default FALSE, 4-eyes rule still applies. */
    @Query("UPDATE agents SET canSelfApprove = :allowed WHERE id = :agentId")
    suspend fun updateCanSelfApprove(agentId: String, allowed: Boolean)
}

@Dao
interface RoomDao {
    @Query("SELECT * FROM rooms ORDER BY name ASC")
    fun allRooms(): Flow<List<RoomEntity>>

    @Query("SELECT * FROM rooms ORDER BY name ASC")
    suspend fun allRoomsOnce(): List<RoomEntity>

    @Query("SELECT * FROM rooms WHERE id = :id LIMIT 1")
    suspend fun byId(id: String): RoomEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(room: RoomEntity)
}

@Dao
interface UserDao {
    @Query("SELECT * FROM users WHERE id = :id LIMIT 1")
    suspend fun byId(id: String): UserEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(user: UserEntity)
}
