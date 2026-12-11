package com.bubu.agentworkspace.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.bubu.agentworkspace.data.local.entity.AgentSkillCrossRef
import com.bubu.agentworkspace.data.local.entity.SkillEntity
import kotlinx.coroutines.flow.Flow

/** Skills + agent↔skill links (v1.2, Group C item 9; docs/03 §7.4). */
@Dao
interface SkillDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(skill: SkillEntity)

    @Update
    suspend fun update(skill: SkillEntity)

    @Query("DELETE FROM skills WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT * FROM skills WHERE id = :id LIMIT 1")
    suspend fun byId(id: String): SkillEntity?

    @Query("SELECT * FROM skills ORDER BY name ASC")
    fun allSkills(): Flow<List<SkillEntity>>

    /** Shared pool: ownerless skills + skills flagged shared. */
    @Query("SELECT * FROM skills WHERE ownerAgentId IS NULL OR isShared = 1 ORDER BY name ASC")
    fun sharedSkills(): Flow<List<SkillEntity>>

    @Query(
        "SELECT s.* FROM skills s INNER JOIN agent_skills l ON l.skillId = s.id " +
            "WHERE l.agentId = :agentId ORDER BY s.name ASC",
    )
    fun skillsForAgent(agentId: String): Flow<List<SkillEntity>>

    @Query("SELECT * FROM agent_skills WHERE agentId = :agentId")
    suspend fun linksForAgent(agentId: String): List<AgentSkillCrossRef>

    /** Agent ids holding a skill (Skills screen assignment map). */
    @Query("SELECT agentId FROM agent_skills WHERE skillId = :skillId")
    suspend fun linksForSkill(skillId: String): List<String>

    /** Assign / transfer target: REPLACE makes re-assign idempotent. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun assign(link: AgentSkillCrossRef)

    @Query("DELETE FROM agent_skills WHERE agentId = :agentId AND skillId = :skillId")
    suspend fun unassign(agentId: String, skillId: String)

    @Query("DELETE FROM agent_skills WHERE agentId = :agentId")
    suspend fun deleteLinksForAgent(agentId: String)
}
