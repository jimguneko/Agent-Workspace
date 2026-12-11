package com.bubu.agentworkspace.ui.dashboard

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.bubu.agentworkspace.domain.model.Agent
import com.bubu.agentworkspace.domain.model.Provider
import com.bubu.agentworkspace.ui.monitor.quotaResetCountdown
import kotlinx.coroutines.delay

/**
 * Agent Management Dashboard (spec §4A): slot limit, Add Account,
 * agent cards (avatar, name, email/ID, status), Open / Edit / Delete /
 * Logout Session per agent, global Refresh, pending-messages banner.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onOpenAgent: (String) -> Unit,
    onLogoutAgent: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val agents by viewModel.agents.collectAsState()
    val workingAgentIds by viewModel.workingAgentIds.collectAsState()
    val smartPickId by viewModel.smartPickId.collectAsState()
    val pendingCount by viewModel.pendingCount.collectAsState()
    val message by viewModel.message.collectAsState()
    var showAdd by remember { mutableStateOf(false) }
    var agentToDelete by remember { mutableStateOf<Agent?>(null) }
    // Quota reset countdown (v1.2 item 6): ticks once a minute so the
    // "resets in …" text stays live; "—" when no reset is set.
    var nowMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            nowMillis = System.currentTimeMillis()
        }
    }

    LazyColumn(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("Agent Workspace", style = MaterialTheme.typography.headlineSmall)
            Text("Design by Jimmy x Muse", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${agents.size}/${DashboardViewModel.MAX_AGENTS} accounts",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = { viewModel.refresh() }) { Text("Refresh") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { viewModel.smartSwitch() }) { Text("Smart Switch") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { showAdd = true }, enabled = agents.size < DashboardViewModel.MAX_AGENTS) {
                    Text("Add Account")
                }
            }
            if (pendingCount > 0) {
                Spacer(Modifier.height(8.dp))
                Card(Modifier.fillMaxWidth()) {
                    Text(
                        "$pendingCount tasks waiting for an agent",
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            message?.let {
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(8.dp))
        }
        items(agents, key = { it.id }) { agent ->
            AgentCard(
                agent = agent,
                isWorking = workingAgentIds.contains(agent.id),
                isSmartPick = smartPickId == agent.id,
                nowMillis = nowMillis,
                onOpen = { onOpenAgent(agent.id) },
                onEdit = { onOpenAgent(agent.id) },
                onDelete = { agentToDelete = agent },
                onLogout = { onLogoutAgent(agent.id) },
            )
        }
        if (agents.isEmpty()) {
            item {
                Text(
                    "No agents yet. Tap Add Account to register an AI agent.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }

    if (showAdd) {
        AddAgentDialog(
            onDismiss = { showAdd = false },
            onAdd = { name, emailOrId, provider, apiKey ->
                viewModel.addAgent(name, emailOrId, provider, apiKey)
                showAdd = false
            },
        )
    }
    agentToDelete?.let { agent ->
        AlertDialog(
            onDismissRequest = { agentToDelete = null },
            title = { Text("Delete ${agent.name}?") },
            text = { Text("This removes the agent, its session and its Keystore entry. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = { viewModel.deleteAgent(agent); agentToDelete = null }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { agentToDelete = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun AgentCard(
    agent: Agent,
    isWorking: Boolean = false,
    isSmartPick: Boolean = false,
    nowMillis: Long = System.currentTimeMillis(),
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onLogout: () -> Unit,
) {
    // Pulsing "Working" badge (v1.2 item 8): set while an adapter call
    // for this agent is in flight (WorkingTracker).
    val pulse = rememberInfiniteTransition(label = "working-pulse")
    val pulseAlpha by pulse.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "working-alpha",
    )
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    agent.name.take(1).uppercase(),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.size(40.dp),
                )
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(agent.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        if (isSmartPick) {
                            Text(
                                "★ Smart pick",
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(end = 8.dp),
                            )
                        }
                        if (isWorking) {
                            Text(
                                "● Working",
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.graphicsLayer { alpha = pulseAlpha },
                            )
                        }
                    }
                    Text(agent.emailOrId, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "${agent.provider} • ${agent.status}" +
                            (agent.lastSeenAtMillis?.let { " • last seen ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it))}" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            // Compact quota progress bar (v1.2 item 6): used/limit +
            // percent, live reset countdown, "—" when no reset is set.
            // A bar only renders when a limit is set; an agent with no
            // limit shows its used count (unlimited) or "—" when it has
            // no quota data at all — never a fake bar.
            val resetText = quotaResetCountdown(agent.quotaResetsAtMillis, nowMillis)
                ?.let { " • $it" } ?: " • reset: —"
            val limit = agent.quotaLimit
            if (limit != null && limit > 0) {
                val fraction = agent.quotaFraction ?: 0f
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                Text(
                    "Quota: ${agent.quotaUsed} / $limit (${(fraction * 100).toInt()}%)$resetText",
                    style = MaterialTheme.typography.bodySmall,
                )
            } else if (agent.quotaUsed > 0 || agent.quotaResetsAtMillis != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Quota used: ${agent.quotaUsed} (unlimited)$resetText",
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                Spacer(Modifier.height(8.dp))
                Text("Quota: —", style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpen) { Text("Open") }
                OutlinedButton(onClick = onEdit) { Text("Edit") }
                OutlinedButton(onClick = onDelete) { Text("Delete") }
                OutlinedButton(onClick = onLogout) { Text("Logout Session") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddAgentDialog(onDismiss: () -> Unit, onAdd: (String, String, Provider, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var emailOrId by remember { mutableStateOf("") }
    var provider by remember { mutableStateOf(Provider.OPENAI) }
    var apiKey by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Account") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Agent name") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = emailOrId, onValueChange = { emailOrId = it }, label = { Text("Email / ID") }, modifier = Modifier.fillMaxWidth())
                ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                    OutlinedTextField(
                        value = provider.name, onValueChange = {}, readOnly = true,
                        label = { Text("Provider") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                        modifier = Modifier.menuAnchor().fillMaxWidth(),
                    )
                    ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        Provider.entries.forEach { p ->
                            DropdownMenuItem(text = { Text(p.name) }, onClick = { provider = p; expanded = false })
                        }
                    }
                }
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (provider == Provider.OPENAI) {
                    Text("The provider API key is stored in Android Keystore when the adapter is built — never in the database.", style = MaterialTheme.typography.bodySmall)
                } else {
                    Text("Adapter untuk $provider belum tersedia — agent bisa ditambahkan, tapi belum bisa bekerja sampai adaptornya ada.", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(name, emailOrId, provider, apiKey) }) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
