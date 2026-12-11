package com.bubu.agentworkspace.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Enterprise v1.5: shared proxy pool entry. Password is NEVER here — Keystore slot proxypool_<id>. */
@Entity(tableName = "proxy_pool")
data class ProxyPoolEntity(
    @PrimaryKey val id: String,
    val name: String,
    val type: String = "HTTP", // HTTP | SOCKS5
    val host: String,
    val port: Int,
    val username: String? = null,
    val lastExitIp: String? = null,
    val lastLatencyMs: Long? = null,
    val lastHealthOk: Boolean? = null,
    val createdAtMillis: Long = 0L,
)

/** Enterprise v1.5: user scheduled persistent notification (WorkManager). */
@Entity(tableName = "scheduled_notifications")
data class ScheduledNotificationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val body: String = "",
    val triggerAtMillis: Long,
    val repeatDaily: Boolean = false,
    val enabled: Boolean = true,
    val createdAtMillis: Long = 0L,
)
