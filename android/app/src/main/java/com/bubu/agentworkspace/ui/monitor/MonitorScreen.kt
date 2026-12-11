package com.bubu.agentworkspace.ui.monitor

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bubu.agentworkspace.domain.model.MonitorSummary
import com.bubu.agentworkspace.domain.model.UsageRange
import com.bubu.agentworkspace.ui.wallpaper.translucentCardColors
import java.text.NumberFormat
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay

/** Formats a quota-reset countdown, e.g. "resets in 2h 14m". Null when unknown. */
fun quotaResetCountdown(
    resetsAtMillis: Long?,
    nowMillis: Long = System.currentTimeMillis(),
    isIndonesian: Boolean = true,
): String? {
    if (resetsAtMillis == null) return null
    val remaining = resetsAtMillis - nowMillis
    if (remaining <= 0) return if (isIndonesian) "sedang reset…" else "resetting…"
    val hours = TimeUnit.MILLISECONDS.toHours(remaining)
    val minutes = TimeUnit.MILLISECONDS.toMinutes(remaining) % 60
    return if (isIndonesian) {
        if (hours > 0) "reset dalam ${hours}j ${minutes}m" else "reset dalam ${minutes}m"
    } else {
        if (hours > 0) "resets in ${hours}h ${minutes}m" else "resets in ${minutes}m"
    }
}

@Composable
fun MonitorScreen(viewModel: MonitorViewModel, roomId: String, isIndonesian: Boolean = true, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsState()
    val range by viewModel.range.collectAsState()
    // Quota reset countdown (v1.2 item 6): ticks once a minute so the
    // "resets in …" text stays live; "—" when no reset is set.
    var nowMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            nowMillis = System.currentTimeMillis()
        }
    }
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    Column(Modifier.widthIn(max = 1024.dp).fillMaxWidth().fillMaxHeight().padding(16.dp)) {
        Text("Monitor", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (r in UsageRange.entries) {
                FilterChip(
                    selected = range == r,
                    onClick = { viewModel.setRange(r, roomId) },
                    label = { Text(when (r) { UsageRange.TODAY -> if (isIndonesian) "Hari ini" else "Today"; UsageRange.LAST_7_DAYS -> if (isIndonesian) "7 hari" else "7 days"; UsageRange.LAST_30_DAYS -> if (isIndonesian) "30 hari" else "30 days" }) },
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        when (val s = state) {
            MonitorUiState.Loading -> CircularProgressIndicator()
            is MonitorUiState.Error -> Text(if (isIndonesian) "Gagal memuat penggunaan: ${s.message}" else "Could not load usage: ${s.message}")
            is MonitorUiState.Ready -> {
                Text(if (isIndonesian) "Total token: ${NumberFormat.getInstance().format(s.monitor.totalTokens)}  •  Pesan: ${s.monitor.totalMessages}  •  Kesalahan: ${s.monitor.totalErrors}" else "Total tokens: ${NumberFormat.getInstance().format(s.monitor.totalTokens)}  •  Messages: ${s.monitor.totalMessages}  •  Errors: ${s.monitor.totalErrors}")
                Spacer(Modifier.height(12.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                    items(s.monitor.agents) { summary -> AgentUsageCard(summary, nowMillis, isIndonesian) }
                }
            }
        }
    }
    }
}

@Composable
fun AgentUsageCard(summary: MonitorSummary, nowMillis: Long = System.currentTimeMillis(), isIndonesian: Boolean = true) {
    val usage = summary.usage
    Card(Modifier.fillMaxWidth(), colors = translucentCardColors()) {
        Column(Modifier.padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    "${summary.agentName} (${summary.provider})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(summary.status.name, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 8.dp))
            }
            Spacer(Modifier.height(6.dp))
            // Compact quota progress bar (Diehao-style) + reset countdown.
            summary.quotaLimit?.let { limit ->
                val fraction = summary.quotaUsed.toFloat() / limit.coerceAtLeast(1)
                LinearProgressIndicator(progress = { fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                Text(
                    (if (isIndonesian) "Kuota" else "Quota") +
                        " ${summary.quotaUsed} / $limit (${(fraction.coerceIn(0f, 1f) * 100).toInt()}%)" +
                        (quotaResetCountdown(summary.quotaResetsAtMillis, nowMillis, isIndonesian)?.let { " • $it" } ?: " • reset: —"),
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(6.dp))
            }
            Text(
                if (isIndonesian) {
                    "Token ${NumberFormat.getInstance().format(usage.totalTokens)} " +
                        "(masuk ${usage.tokensIn} / keluar ${usage.tokensOut}) • " +
                        "Pesan ${usage.messagesSent + usage.messagesReceived} • " +
                        "Panggilan API ${usage.apiCalls} • Kesalahan ${usage.errors} • " +
                        "Rata-rata respons ${usage.avgResponseMillis} ms"
                } else {
                    "Tokens ${NumberFormat.getInstance().format(usage.totalTokens)} " +
                        "(in ${usage.tokensIn} / out ${usage.tokensOut}) • " +
                        "Messages ${usage.messagesSent + usage.messagesReceived} • " +
                        "API calls ${usage.apiCalls} • Errors ${usage.errors} • " +
                        "Avg response ${usage.avgResponseMillis} ms"
                },
                style = MaterialTheme.typography.bodySmall,
            )
            // v1.2 item 7: team activity statistics per agent. "—" when no data — never invented.
            Text(
                if (isIndonesian) {
                    "Tiket selesai: ${summary.ticketsCompleted} • " +
                        "Rata-rata dibuka → selesai: ${summary.avgOpenToDoneMillis?.let { "$it ms" } ?: "—"}"
                } else {
                    "Tickets completed: ${summary.ticketsCompleted} • " +
                        "Avg open → done: ${summary.avgOpenToDoneMillis?.let { "$it ms" } ?: "—"}"
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
