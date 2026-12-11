package com.bubu.agentworkspace.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.bubu.agentworkspace.ai.adapter.AdapterFactory
import com.bubu.agentworkspace.data.local.dao.AgentDao
import com.bubu.agentworkspace.di.AdapterRegistry
import com.bubu.agentworkspace.domain.model.AgentStatus
import com.bubu.agentworkspace.domain.usecase.KeepAliveUseCase
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Solo-mode Foreground Service (doc 03 §3).
 *
 * - Owns the Keep-Alive heartbeat loop (`adapter.ping()`).
 * - Guards against duplicate coroutine loops when `onStartCommand` is called
 *   multiple times.
 * - Restores Keystore-backed adapters automatically on service startup.
 */
@AndroidEntryPoint
class OrchestratorService : Service() {

    companion object {
        const val CHANNEL_ID = "agent_workspace_orchestrator"
        const val NOTIFICATION_ID = 1001
        const val ACTION_STOP = "com.bubu.agentworkspace.STOP_ORCHESTRATOR"

        fun setRunning(context: Context, enabled: Boolean) {
            runCatching {
                if (enabled) {
                    ContextCompat.startForegroundService(
                        context,
                        Intent(context, OrchestratorService::class.java),
                    )
                } else {
                    context.stopService(Intent(context, OrchestratorService::class.java))
                }
            }
        }
    }

    @Inject lateinit var keepAliveUseCase: KeepAliveUseCase
    @Inject lateinit var adapterRegistry: AdapterRegistry
    @Inject lateinit var adapterFactory: AdapterFactory
    @Inject lateinit var agentDao: AgentDao
    @Inject lateinit var webViewSessionManager: com.bubu.agentworkspace.ai.webview.WebViewSessionManager

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var heartbeatJob: Job? = null
    private val tickMillis: Long = 60_000L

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
        if (heartbeatJob?.isActive != true) {
            heartbeatJob = scope.launch {
                adapterFactory.restoreAll()
                while (isActive) {
                    runHeartbeatTick()
                    delay(tickMillis)
                }
            }
        }
        return START_STICKY
    }

    private suspend fun runHeartbeatTick() {
        if (::webViewSessionManager.isInitialized) {
            // Phase 3 battery guard: evict any idle hidden WebViews > 2 min old.
            runCatching { webViewSessionManager.trimIdleWebViews() }
        }
        if (!::keepAliveUseCase.isInitialized || !::adapterRegistry.isInitialized) return
        val snapshot = adapterRegistry.adapters.entries.toList()
        for ((agentId, adapter) in snapshot) {
            val interval = keepAliveUseCase.intervalFor(agentId)
            if (interval <= 0) continue
            val minute = (System.currentTimeMillis() / 60_000L) % 60
            if (minute % interval != 0L) continue
            val ok = keepAliveUseCase.heartbeat(adapter) { id, at ->
                agentDao.updateLastSeen(id, at)
                agentDao.updateStatus(id, AgentStatus.IDLE.name)
            }
            if (!ok) {
                agentDao.updateStatus(agentId, AgentStatus.ERROR.name)
            }
        }
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Agent Workspace orchestrator",
            NotificationManager.IMPORTANCE_LOW,
        ).apply { description = "Keeps the local orchestrator, WebView sessions, and keep-alive heartbeats running." }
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
        if (::webViewSessionManager.isInitialized) {
            CoroutineScope(Dispatchers.Main.immediate).launch {
                runCatching { webViewSessionManager.releaseAllWebViews() }
            }
        }
        heartbeatJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }
}
