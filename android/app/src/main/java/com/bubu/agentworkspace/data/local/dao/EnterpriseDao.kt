package com.bubu.agentworkspace.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.bubu.agentworkspace.data.local.entity.ProxyPoolEntity
import com.bubu.agentworkspace.data.local.entity.ScheduledNotificationEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ProxyPoolDao {
    @Query("SELECT * FROM proxy_pool ORDER BY name ASC")
    fun all(): Flow<List<ProxyPoolEntity>>

    @Query("SELECT * FROM proxy_pool WHERE id = :id LIMIT 1")
    suspend fun byId(id: String): ProxyPoolEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(proxy: ProxyPoolEntity)

    @Delete
    suspend fun delete(proxy: ProxyPoolEntity)

    @Query("UPDATE proxy_pool SET lastExitIp = :ip, lastLatencyMs = :latency, lastHealthOk = :ok WHERE id = :id")
    suspend fun updateHealth(id: String, ip: String?, latency: Long?, ok: Boolean)
}

@Dao
interface ScheduledNotificationDao {
    @Query("SELECT * FROM scheduled_notifications ORDER BY triggerAtMillis ASC")
    fun all(): Flow<List<ScheduledNotificationEntity>>

    @Query("SELECT * FROM scheduled_notifications WHERE enabled = 1")
    suspend fun enabledOnce(): List<ScheduledNotificationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: ScheduledNotificationEntity)

    @Delete
    suspend fun delete(item: ScheduledNotificationEntity)

    @Query("UPDATE scheduled_notifications SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean)
}
