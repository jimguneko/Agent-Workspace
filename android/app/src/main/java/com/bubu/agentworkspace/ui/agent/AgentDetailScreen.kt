package com.bubu.agentworkspace.ui.agent

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.bubu.agentworkspace.domain.model.AgentStatus
import com.bubu.agentworkspace.domain.model.TicketState
import com.bubu.agentworkspace.ui.common.AvatarImage
import com.bubu.agentworkspace.ui.wallpaper.translucentCardColors

/**
 * Agent Detail & Performance Recap (docs/04 §5): online status, assigned
 * channels/tasks, job/task statistics, AI usage, recent activity.
 * Token section is Remote-only: Solo agents have no server token.
 * The token value is shown once (from [AgentDetailViewModel.newTokenOnce])
 * and never persisted; [AgentDetail.hasServerToken] only says one exists.
 */
@Composable
fun AgentDetailScreen(
    viewModel: AgentDetailViewModel,
    isRemoteMode: Boolean,
    onIssueToken: (String) -> Unit,
    onRevokeToken: (String) -> Unit,
    /** v1.2 item 8: live Working / Waiting state from WorkingTracker. */
    isWorking: Boolean = false,
    isWaiting: Boolean = false,
    /** v1.2 item 2: per-agent self-approve toggle (default FALSE). Null = hidden. */
    onToggleSelfApprove: ((Boolean) -> Unit)? = null,
    /** v1.2 item 9: role prompt editor. Null = hidden. */
    onSaveRolePrompt: ((String) -> Unit)? = null,
    /** v1.2 item 17: custom avatar. Null = hidden. */
    onPickAvatar: (() -> Unit)? = null,
    onRemoveAvatar: (() -> Unit)? = null,
    isIndonesian: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsState()
    val newToken by viewModel.newTokenOnce.collectAsState()
    val pulse = rememberInfiniteTransition(label = "detail-working-pulse")
    val pulseAlpha by pulse.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "detail-working-alpha",
    )
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    Column(Modifier.widthIn(max = 1024.dp).fillMaxWidth().fillMaxHeight().padding(16.dp)) {
        when (val s = state) {
            AgentDetailUiState.Loading -> CircularProgressIndicator()
            is AgentDetailUiState.Error -> Text(if (isIndonesian) "Gagal memuat agen: ${s.message}" else "Could not load agent: ${s.message}")
            is AgentDetailUiState.Ready -> {
                val detail = s.detail
                val agent = detail.agent
                Row {
                    AvatarImage(
                        avatarUri = agent.avatarUri,
                        name = agent.name,
                        provider = agent.provider,
                        size = 56.dp,
                    )
                    Text(agent.name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f).padding(start = 12.dp))
                    // Working badge (Musenatix doc) + online dot — pulsing while an adapter call is in flight.
                    val statusLabel = when {
                        isWorking -> if (isIndonesian) "● Bekerja" else "● Working"
                        isWaiting -> if (isIndonesian) "● Menunggu" else "● Waiting"
                        agent.status == AgentStatus.WORKING -> if (isIndonesian) "● Bekerja" else "● Working"
                        else -> "● ${agent.status.name}"
                    }
                    Text(
                        statusLabel,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = if (isWorking) Modifier.graphicsLayer { alpha = pulseAlpha } else Modifier,
                    )
                }
                Text("${agent.provider} • ${agent.emailOrId}", style = MaterialTheme.typography.bodyMedium)
                Text(
                    if (detail.isOnline) "Online" else if (isIndonesian) "Offline / terakhir terlihat ${agent.lastSeenAtMillis ?: "tidak diketahui"}" else "Offline / last seen ${agent.lastSeenAtMillis ?: "unknown"}",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (onPickAvatar != null) {
                    Row(modifier = Modifier.padding(top = 8.dp)) {
                        OutlinedButton(onClick = onPickAvatar) { Text(if (isIndonesian) "Ganti avatar" else "Change avatar") }
                        if (agent.avatarUri != null && onRemoveAvatar != null) {
                            OutlinedButton(
                                onClick = onRemoveAvatar,
                                modifier = Modifier.padding(start = 8.dp),
                            ) { Text(if (isIndonesian) "Hapus avatar" else "Remove avatar") }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Card(Modifier.fillMaxWidth(), colors = translucentCardColors()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(if (isIndonesian) "Tugas" else "Tasks", style = MaterialTheme.typography.titleMedium)
                        Text(if (isIndonesian) "Selesai: ${detail.ticketsCompleted} • Sedang ditinjau: ${detail.ticketsInReview} • Terblokir: ${detail.ticketsBlocked}" else "Completed: ${detail.ticketsCompleted} • In review: ${detail.ticketsInReview} • Blocked: ${detail.ticketsBlocked}")
                        TicketState.entries.forEach { ticketState ->
                            val n = detail.ticketsByState[ticketState] ?: 0
                            if (n > 0) Text("- ${ticketState.name}: $n", style = MaterialTheme.typography.bodySmall)
                        }
                        detail.avgResponseMillis?.let { Text(if (isIndonesian) "Rata-rata respons: $it ms" else "Avg response: $it ms", style = MaterialTheme.typography.bodySmall) }
                            ?: Text(if (isIndonesian) "Rata-rata respons: —" else "Avg response: —", style = MaterialTheme.typography.bodySmall)
                        detail.avgOpenToDoneMillis?.let { Text(if (isIndonesian) "Rata-rata dibuka → selesai: $it ms" else "Avg open → done: $it ms", style = MaterialTheme.typography.bodySmall) }
                            ?: Text(if (isIndonesian) "Rata-rata dibuka → selesai: —" else "Avg open → done: —", style = MaterialTheme.typography.bodySmall)
                        Text(
                            if (isIndonesian) "Channel yang ditugaskan (co-manager + ruang tiket): ${detail.assignedChannels.joinToString { it.name }.ifBlank { "—" }}" else "Assigned channels (co-manager + ticket rooms): ${detail.assignedChannels.joinToString { it.name }.ifBlank { "—" }}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Card(Modifier.fillMaxWidth(), colors = translucentCardColors()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(if (isIndonesian) "Penggunaan AI" else "AI usage", style = MaterialTheme.typography.titleMedium)
                        detail.usageToday?.let { Text(if (isIndonesian) "Hari ini: ${it.totalTokens} token, ${it.apiCalls} panggilan API, ${it.errors} kesalahan" else "Today: ${it.totalTokens} tokens, ${it.apiCalls} API calls, ${it.errors} errors") }
                        detail.usage7d?.let { Text(if (isIndonesian) "7 hari: ${it.totalTokens} token, ${it.apiCalls} panggilan API, ${it.errors} kesalahan" else "7 days: ${it.totalTokens} tokens, ${it.apiCalls} API calls, ${it.errors} errors") }
                        if (detail.usageToday == null && detail.usage7d == null) Text(if (isIndonesian) "Belum ada data penggunaan" else "No usage data yet")
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (onSaveRolePrompt != null) {
                    var rolePrompt by remember(agent.id) { mutableStateOf(agent.rolePrompt) }
                    Card(Modifier.fillMaxWidth(), colors = translucentCardColors()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(if (isIndonesian) "Prompt peran" else "Role prompt", style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (isIndonesian) "Ditaruh di awal prompt adapter agen ini (setelah Shared Knowledge dan Notebook). Tetap tersimpan antar-sesi." else "Prepended to this agent's adapter prompts (after Shared Knowledge and Notebook). Persists across sessions.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            OutlinedTextField(
                                value = rolePrompt,
                                onValueChange = { rolePrompt = it },
                                label = { Text(if (isIndonesian) "Prompt peran" else "Role prompt") },
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                minLines = 3,
                            )
                            Button(
                                onClick = { onSaveRolePrompt(rolePrompt) },
                                modifier = Modifier.padding(top = 8.dp),
                            ) { Text(if (isIndonesian) "Simpan prompt peran" else "Save role prompt") }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                Text(if (isIndonesian) "Aktivitas terbaru" else "Recent activity", style = MaterialTheme.typography.titleMedium)
                if (detail.recentActivity.isEmpty()) {
                    Text(if (isIndonesian) "Belum ada aktivitas." else "No activity yet.", style = MaterialTheme.typography.bodySmall)
                }
                LazyColumn {
                    items(detail.recentActivity) { line -> Text("- $line", style = MaterialTheme.typography.bodySmall) }
                }
                if (isRemoteMode) {
                    Spacer(Modifier.height(12.dp))
                    Text(if (isIndonesian) "Token agen (khusus Remote)" else "Agent token (Remote only)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (detail.hasServerToken) { if (isIndonesian) "Token untuk agen ini sudah ada." else "A token exists for this agent." } else { if (isIndonesian) "Belum ada token yang diterbitkan." else "No token issued." },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    newToken?.let { token ->
                        Text(if (isIndonesian) "Salin sekarang — hanya ditampilkan sekali dan tidak pernah disimpan: $token" else "Copy now — this is shown once and never stored: $token", style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = { viewModel.clearIssuedToken() }) { Text(if (isIndonesian) "Sudah saya salin" else "I copied it") }
                    }
                    Row {
                        Button(onClick = { onIssueToken(agent.id) }) { Text(if (isIndonesian) "Terbitkan token" else "Issue token") }
                        Button(onClick = { onRevokeToken(agent.id) }, modifier = Modifier.padding(start = 8.dp)) { Text(if (isIndonesian) "Cabut token" else "Revoke token") }
                    }
                    detail.webhookUrl?.let { Text("Webhook: $it", style = MaterialTheme.typography.bodySmall) }
                }
                Text(
                    if (isIndonesian) "Persetujuan sendiri: ${if (detail.canSelfApprove) "diizinkan (lihat aturan 4 mata)" else "tidak diizinkan"}"
                    else "Self-approve: ${if (detail.canSelfApprove) "allowed (see 4-eyes rule)" else "not allowed"}",
                    style = MaterialTheme.typography.bodySmall,
                )
                // v1.2 item 2: per-agent self-approve toggle. Default FALSE;
                // even when allowed, the room must also allow self-approve
                // (Ticket.canApprove) — there is no owner bypass.
                onToggleSelfApprove?.let { toggle ->
                    OutlinedButton(onClick = { toggle(!detail.canSelfApprove) }) {
                        Text(if (detail.canSelfApprove) { if (isIndonesian) "Nonaktifkan persetujuan sendiri" else "Disable self-approve" } else { if (isIndonesian) "Aktifkan persetujuan sendiri" else "Enable self-approve" })
                    }
                }
            }
        }
    }
    }
}
