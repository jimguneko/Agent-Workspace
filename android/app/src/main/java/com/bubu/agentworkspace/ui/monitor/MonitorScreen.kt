package com.bubu.agentworkspace.ui.monitor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import java.text.NumberFormat
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay

/** Formats a quota-reset countdown, e.g. "resets in 2h 14m". Null when unknown. */
fun quotaResetCountdown(resetsAtMillis: Long?, nowMillis: Long = System.currentTimeMillis()): String? {
    if (resetsAtMillis == null) return null
    val remaining = resetsAtMillis - nowMillis
    if (remaining <= 0) return "resetting…"
    val hours = TimeUnit.MILLISECONDS.toHours(remaining)
    val minutes = TimeUnit.MILLISECONDS.toMinutes(remaining) % 60
    return if (hours > 0) "resets in ${hours}h ${minutes}m" else "resets in ${minutes}m"
}

@Composable
fun MonitorScreen(viewModel: MonitorViewModel, roomId: String, modifier: Modifier = Modifier) {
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
    Box(modifier, contentAlignment = Alignment.TopCenter) {
    Column(Modifier.widthIn(max = 840.dp).fillMaxWidth().padding(16.dp)) {
        Text("Monitor", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (r in UsageRange.entries) {
                FilterChip(
                    selected = range == r,
                    onClick = { viewModel.setRange(r, roomId) },
                    label = { Text(when (r) { UsageRange.TODAY -> "Today"; UsageRange.LAST_7_DAYS -> "7 days"; UsageRange.LAST_30_DAYS -> "30 days" }) },
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        when (val s = state) {
            MonitorUiState.Loading -> CircularProgressIndicator()
            is MonitorUiState.Error -> Text("Could not load usage: ${s.message}")
            is MonitorUiState.Ready -> {
                Text("Total tokens: ${NumberFormat.getInstance().format(s.monitor.totalTokens)}  •  Messages: ${s.monitor.totalMessages}  •  Errors: ${s.monitor.totalErrors}")
                Spacer(Modifier.height(12.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(s.monitor.agents) { summary -> AgentUsageCard(summary, nowMillis) }
                }
            }
        }
    }
    }
}

@Composable
fun AgentUsageCard(summary: MonitorSummary, nowMillis: Long = System.currentTimeMillis()) {
    val usage = summary.usage
    Card(Modifier.fillMaxWidth()) {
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
                    "Quota ${summary.quotaUsed} / $limit (${(fraction.coerceIn(0f, 1f) * 100).toInt()}%)" +
                        (quotaResetCountdown(summary.quotaResetsAtMillis, nowMillis)?.let { " • $it" } ?: " • reset: —"),
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(6.dp))
            }
            Text(
                "Tokens ${NumberFormat.getInstance().format(usage.totalTokens)} " +
                    "(in ${usage.tokensIn} / out ${usage.tokensOut}) • " +
                    "Messages ${usage.messagesSent + usage.messagesReceived} • " +
                    "API calls ${usage.apiCalls} • Errors ${usage.errors} • " +
                    "Avg response ${usage.avgResponseMillis} ms",
                style = MaterialTheme.typography.bodySmall,
            )
            // v1.2 item 7: team activity statistics per agent. "—" when no data — never invented.
            Text(
                "Tickets completed: ${summary.ticketsCompleted} • " +
                    "Avg open → done: ${summary.avgOpenToDoneMillis?.let { "$it ms" } ?: "—"}",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
