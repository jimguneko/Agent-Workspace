package com.bubu.agentworkspace.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.bubu.agentworkspace.data.local.dao.AgentDao
import com.bubu.agentworkspace.di.AdapterRegistry
import com.bubu.agentworkspace.domain.usecase.KeepAliveUseCase
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Solo-mode Foreground Service (doc 03 §3).
 *
 * - Runs the local orchestrator (Broadcast fan-out is driven by
 *   BroadcastUseCase; this service owns the Keep-Alive loop).
 * - Heartbeat loop: every [intervalMinutes] per agent, calls
 *   `adapter.ping()` only — never a chat message, never a key in
 *   the body. Failures are recorded as usage errors, never retried
 *   aggressively (next tick only).
 * - Default OFF: if no agent has keep-alive enabled, the loop sleeps
 *   and the service still shows its persistent notification while
 *   the orchestrator is running, per Android foreground-service rules.
 * - Battery: the Session screen shows the warning before the user
 *   can enable this; this service does not hide that cost.
 */
@AndroidEntryPoint
class OrchestratorService : Service() {

    companion object {
        const val CHANNEL_ID = "agent_workspace_orchestrator"
        const val NOTIFICATION_ID = 1001
        const val ACTION_STOP = "com.bubu.agentworkspace.STOP_ORCHESTRATOR"
    }

    // Injected by Hilt (di/AppModule). NOTE (11 Des 2026, run 6): do NOT
    // inject Map<String, AgentAdapter> or a suspend lambda here — Kotlin
    // wildcards make Dagger miss the SingletonC binding in ServiceC
    // ("MissingBinding Map<String, ? extends AgentAdapter>" /
    // "Function3 ... cannot be provided"). Inject the concrete
    // AdapterRegistry and AgentDao instead; the adapters map is empty
    // until agents are registered and their Keystore-backed adapters
    // are built.
    @Inject
    lateinit var keepAliveUseCase: KeepAliveUseCase

    @Inject
    lateinit var adapterRegistry: AdapterRegistry

    @Inject
    lateinit var agentDao: AgentDao

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tickMillis: Long = 60_000L // re-check enabled agents every minute

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIFICATION_ID, notification("Agent Workspace orchestrator running"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        scope.launch {
            while (isActive) {
                runHeartbeatTick()
                delay(tickMillis)
            }
        }
        return START_STICKY
    }

    private suspend fun runHeartbeatTick() {
        if (!::keepAliveUseCase.isInitialized || !::adapterRegistry.isInitialized) return
        for ((agentId, adapter) in adapterRegistry.adapters) {
            val interval = keepAliveUseCase.intervalFor(agentId)
            if (interval <= 0) continue
            // Coarse scheduling: ping on ticks whose minute is a multiple
            // of the interval. Exact per-agent timers are out of scope
            // for MVP; 15/30/60 all divide 60, so this is exact enough.
            val minute = (System.currentTimeMillis() / 60_000L) % 60
            if (minute % interval != 0L) continue
            keepAliveUseCase.heartbeat(adapter) { id, at ->
                agentDao.updateLastSeen(id, at)
            }
        }
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID, "Agent Workspace orchestrator",
            NotificationManager.IMPORTANCE_LOW,
        ).apply { description = "Keeps the local orchestrator and keep-alive heartbeats running." }
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    private fun notification(text: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Agent Workspace")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setOngoing(true)
            .build()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
