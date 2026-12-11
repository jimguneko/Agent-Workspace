package com.bubu.agentworkspace.ui.dashboard

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.bubu.agentworkspace.domain.model.Agent
import com.bubu.agentworkspace.domain.model.Provider
import com.bubu.agentworkspace.ui.broadcast.BroadcastDeliveryReportDialog
import com.bubu.agentworkspace.ui.broadcast.BroadcastDialog
import com.bubu.agentworkspace.ui.common.AvatarImage
import com.bubu.agentworkspace.ui.monitor.quotaResetCountdown
import com.bubu.agentworkspace.ui.wallpaper.LocalDialogAlpha
import com.bubu.agentworkspace.ui.wallpaper.translucentCardColors
import kotlinx.coroutines.delay

/**
 * Agent Management Dashboard (spec §4A): slot limit (20), Add/Edit Account
 * with Keystore API key + role + model + proxy, Ping test, Broadcast trigger,
 * Logout Session, and responsive phone-friendly card layout.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onOpenAgent: (String) -> Unit,
    onLogoutAgent: (String) -> Unit = {},
    isIndonesian: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val agents by viewModel.agents.collectAsState()
    val workingAgentIds by viewModel.workingAgentIds.collectAsState()
    val smartPickId by viewModel.smartPickId.collectAsState()
    val pendingCount by viewModel.pendingCount.collectAsState()
    val message by viewModel.message.collectAsState()
    // Quota reset countdown (v1.2 item 6): ticks once a minute so the
    // "resets in …" text stays live; "—" when no reset is set.
    var nowMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            nowMillis = System.currentTimeMillis()
        }
    }
    val broadcastReport by viewModel.broadcastReport.collectAsState()

    var showAdd by remember { mutableStateOf(false) }
    var agentToEdit by remember { mutableStateOf<Agent?>(null) }
    var agentToDelete by remember { mutableStateOf<Agent?>(null) }
    var showBroadcast by remember { mutableStateOf(false) }

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    LazyColumn(
        Modifier.widthIn(max = 1024.dp).fillMaxWidth().fillMaxHeight().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text("Agent Workspace", style = MaterialTheme.typography.headlineSmall)
            Text("Design by Jimmy x Muse", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (isIndonesian) "${agents.size}/${DashboardViewModel.MAX_AGENTS} akun agen"
                    else "${agents.size}/${DashboardViewModel.MAX_AGENTS} accounts",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = { viewModel.refresh() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (isIndonesian) "Muat ulang" else "Refresh", maxLines = 1) }
            }
            Spacer(Modifier.height(6.dp))
            // v1.2.1: on phones (<600dp) the three actions stack so no
            // label clips at 360dp; on tablets they share one row.
            // All buttons get a 48dp minimum touch target.
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                if (maxWidth < 600.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { showAdd = true },
                            enabled = agents.size < DashboardViewModel.MAX_AGENTS,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text(if (isIndonesian) "+ Tambah Akun" else "+ Add Account", maxLines = 1)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { viewModel.smartSwitch() },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) { Text("Smart Switch", maxLines = 1) }
                            OutlinedButton(
                                onClick = { showBroadcast = true },
                                enabled = agents.isNotEmpty(),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) { Text("Broadcast", maxLines = 1) }
                        }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { viewModel.smartSwitch() },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("Smart Switch", maxLines = 1) }
                        Button(
                            onClick = { showAdd = true },
                            enabled = agents.size < DashboardViewModel.MAX_AGENTS,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) {
                            Text(if (isIndonesian) "+ Tambah Akun" else "+ Add Account", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { showBroadcast = true },
                            enabled = agents.isNotEmpty(),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text("Broadcast", maxLines = 1) }
                    }
                }
            }
            if (agents.size >= DashboardViewModel.MAX_AGENTS) {
                Text(
                    if (isIndonesian) "Slot ${DashboardViewModel.MAX_AGENTS}/${DashboardViewModel.MAX_AGENTS} terisi — tap Edit pada kartu agen untuk memasukkan API key Anda."
                    else "${DashboardViewModel.MAX_AGENTS}/${DashboardViewModel.MAX_AGENTS} slots filled — tap Edit on any agent card to enter your API key.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            if (pendingCount > 0) {
                Spacer(Modifier.height(8.dp))
                Card(Modifier.fillMaxWidth(), colors = translucentCardColors()) {
                    Text(
                        if (isIndonesian) "$pendingCount tiket menunggu review / tindakan"
                        else "$pendingCount tasks waiting for review / action",
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            message?.let {
                Spacer(Modifier.height(4.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(4.dp))
        }
        items(agents, key = { it.id }) { agent ->
            AgentCard(
                isIndonesian = isIndonesian,
                agent = agent,
                isWorking = workingAgentIds.contains(agent.id),
                isSmartPick = smartPickId == agent.id,
                nowMillis = nowMillis,
                onOpen = { onOpenAgent(agent.id) },
                onEdit = { agentToEdit = agent },
                onPing = { viewModel.pingAgent(agent) },
                onDelete = { agentToDelete = agent },
                onLogout = {
                    viewModel.logoutAgent(agent)
                    onLogoutAgent(agent.id)
                },
            )
        }
        if (agents.isEmpty()) {
            item {
                Text(
                    if (isIndonesian) "Belum ada agen. Tap '+ Tambah Akun' untuk mendaftarkan agen AI."
                    else "No agents yet. Tap Add Account to register an AI agent.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
    }

    if (showAdd) {
        AgentFormDialog(
            isIndonesian = isIndonesian,
            title = if (isIndonesian) "Tambah Akun Agen" else "Add Account",
            existing = null,
            defaultModelFor = viewModel::defaultModelFor,
            onDismiss = { showAdd = false },
            onSave = { form ->
                viewModel.addAgent(
                    name = form.name,
                    emailOrId = form.emailOrId,
                    provider = form.provider,
                    apiKey = form.apiKey,
                    rolePrompt = form.rolePrompt,
                    modelName = form.modelName,
                    proxyUrl = form.proxyUrl,
                    webhookUrl = form.webhookUrl,
                    isModerator = form.isModerator,
                    canSelfApprove = form.canSelfApprove,
                )
                showAdd = false
            },
        )
    }

    agentToEdit?.let { editing ->
        AgentFormDialog(
            isIndonesian = isIndonesian,
            title = "Edit ${editing.name}",
            existing = editing,
            defaultModelFor = viewModel::defaultModelFor,
            onDismiss = { agentToEdit = null },
            onSave = { form ->
                viewModel.updateAgent(
                    existingId = editing.id,
                    name = form.name,
                    emailOrId = form.emailOrId,
                    provider = form.provider,
                    newApiKey = form.apiKey,
                    rolePrompt = form.rolePrompt,
                    modelName = form.modelName,
                    proxyUrl = form.proxyUrl,
                    webhookUrl = form.webhookUrl,
                    isModerator = form.isModerator,
                    canSelfApprove = form.canSelfApprove,
                )
                agentToEdit = null
            },
        )
    }

    if (showBroadcast) {
        BroadcastDialog(
            isIndonesian = isIndonesian,
            agents = agents,
            onSend = { body, ids ->
                viewModel.sendBroadcast(body, ids)
                showBroadcast = false
            },
            onDismiss = { showBroadcast = false },
        )
    }

    broadcastReport?.let { report ->
        BroadcastDeliveryReportDialog(
            isIndonesian = isIndonesian,
            report = report,
            agentNames = agents.associate { it.id to it.name },
            onDismiss = { viewModel.clearBroadcastReport() },
        )
    }

    agentToDelete?.let { agent ->
        AlertDialog(
            onDismissRequest = { agentToDelete = null },
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = LocalDialogAlpha.current),
            title = { Text(if (isIndonesian) "Hapus ${agent.name}?" else "Delete ${agent.name}?") },
            text = { Text(if (isIndonesian) "Ini menghapus agen, sesinya, dan entri Keystore-nya. Tindakan ini tidak dapat dibatalkan." else "This removes the agent, its session and its Keystore entry. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = { viewModel.deleteAgent(agent); agentToDelete = null }) { Text(if (isIndonesian) "Hapus" else "Delete") }
            },
            dismissButton = {
                TextButton(onClick = { agentToDelete = null }) { Text(if (isIndonesian) "Batal" else "Cancel") }
            },
        )
    }
}

@Composable
private fun AgentCard(
    isIndonesian: Boolean = true,
    agent: Agent,
    isWorking: Boolean = false,
    isSmartPick: Boolean = false,
    nowMillis: Long = System.currentTimeMillis(),
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onPing: () -> Unit,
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
    Card(Modifier.fillMaxWidth(), colors = translucentCardColors()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AvatarImage(
                    avatarUri = agent.avatarUri,
                    name = agent.name,
                    provider = agent.provider,
                    size = 40.dp,
                )
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(agent.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (isSmartPick) {
                            Text(
                                if (isIndonesian) "★ Pilihan cerdas" else "★ Smart pick",
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(end = 8.dp),
                            )
                        }
                        if (isWorking) {
                            Text(
                                if (isIndonesian) "● Bekerja" else "● Working",
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.graphicsLayer { alpha = pulseAlpha },
                            )
                        }
                        if (agent.isModerator) {
                            Spacer(Modifier.width(6.dp))
                            Text("• MODERATOR", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1)
                        }
                    }
                    Text(agent.emailOrId, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (agent.rolePrompt.isNotBlank()) {
                        Text(agent.rolePrompt, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Text(
                        "${agent.provider} • ${agent.status} • " +
                            (if (agent.hasApiKey) { if (isIndonesian) "🔑 Kunci siap" else "🔑 Key ready" } else { if (isIndonesian) "⚠️ Tidak ada API key" else "⚠️ No API key" }) +
                            (agent.proxyUrl?.let { " • Proxy" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            // Compact quota progress bar (v1.2 item 6): used/limit +
            // percent, live reset countdown, "—" when no reset is set.
            // A bar only renders when a limit is set; an agent with no
            // limit shows its used count (unlimited) or "—" when it has
            // no quota data at all — never a fake bar.
            val resetText = quotaResetCountdown(agent.quotaResetsAtMillis, nowMillis, isIndonesian)
                ?.let { " • $it" } ?: " • reset: —"
            val limit = agent.quotaLimit
            if (limit != null && limit > 0) {
                val fraction = agent.quotaFraction ?: 0f
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                Text(
                    (if (isIndonesian) "Kuota: " else "Quota: ") +
                        "${agent.quotaUsed} / $limit (${(fraction * 100).toInt()}%)$resetText",
                    style = MaterialTheme.typography.bodySmall,
                )
            } else if (agent.quotaUsed > 0 || agent.quotaResetsAtMillis != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    if (isIndonesian) "Kuota terpakai: ${agent.quotaUsed} (tanpa batas)$resetText"
                    else "Quota used: ${agent.quotaUsed} (unlimited)$resetText",
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                Spacer(Modifier.height(8.dp))
                Text(if (isIndonesian) "Kuota: —" else "Quota: —", style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(8.dp))
            // Two compact rows so narrow phone screens never clip buttons.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = onOpen, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Detail", maxLines = 1) }
                OutlinedButton(onClick = onEdit, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(if (isIndonesian) "Edit / Kunci" else "Edit / Key", maxLines = 1) }
                OutlinedButton(onClick = onPing, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Ping", maxLines = 1) }
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onLogout, enabled = agent.hasApiKey, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Text(if (isIndonesian) "Logout Kunci" else "Logout Key", maxLines = 1)
                }
                OutlinedButton(onClick = onDelete, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Text(if (isIndonesian) "Hapus" else "Delete", maxLines = 1)
                }
            }
        }
    }
}

private data class AgentFormData(
    val name: String,
    val emailOrId: String,
    val provider: Provider,
    val apiKey: String,
    val rolePrompt: String,
    val modelName: String,
    val proxyUrl: String,
    val webhookUrl: String,
    val isModerator: Boolean,
    val canSelfApprove: Boolean,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AgentFormDialog(
    isIndonesian: Boolean = true,
    title: String,
    existing: Agent?,
    defaultModelFor: (Provider) -> String,
    onDismiss: () -> Unit,
    onSave: (AgentFormData) -> Unit,
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var emailOrId by remember { mutableStateOf(existing?.emailOrId ?: "") }
    var provider by remember { mutableStateOf(existing?.provider ?: Provider.OPENAI) }
    var apiKey by remember { mutableStateOf("") }
    var rolePrompt by remember { mutableStateOf(existing?.rolePrompt ?: "") }
    var modelName by remember { mutableStateOf(existing?.modelName ?: "") }
    var proxyUrl by remember { mutableStateOf(existing?.proxyUrl ?: "") }
    var webhookUrl by remember { mutableStateOf(existing?.webhookUrl ?: "") }
    var isModerator by remember { mutableStateOf(existing?.isModerator ?: false) }
    var canSelfApprove by remember { mutableStateOf(existing?.canSelfApprove ?: false) }
    var expanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = LocalDialogAlpha.current),
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(if (isIndonesian) "Nama agen" else "Agent name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = emailOrId,
                    onValueChange = { emailOrId = it },
                    label = { Text("Email / ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                    OutlinedTextField(
                        value = provider.name,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(if (isIndonesian) "Provider (kelima provider didukung)" else "Provider (all 5 supported)") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                        modifier = Modifier.menuAnchor().fillMaxWidth(),
                    )
                    ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        Provider.entries.forEach { p ->
                            DropdownMenuItem(
                                text = { Text("${p.name} (${if (isIndonesian) "bawaan" else "default"}: ${defaultModelFor(p)})") },
                                onClick = { provider = p; expanded = false },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = {
                        Text(
                            if (existing?.hasApiKey == true) {
                                if (isIndonesian) "API key baru (kosongkan jika tidak diganti)"
                                else "New API key (leave blank to keep current)"
                            } else {
                                if (isIndonesian) "API key (disimpan di Android Keystore)"
                                else "API key (stored in Android Keystore)"
                            },
                        )
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = rolePrompt,
                    onValueChange = { rolePrompt = it },
                    label = { Text(if (isIndonesian) "Prompt Peran / Sistem (opsional)" else "Role / System Prompt (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = modelName,
                    onValueChange = { modelName = it },
                    label = { Text(if (isIndonesian) "Model (kosong = ${defaultModelFor(provider)})" else "Model (empty = ${defaultModelFor(provider)})") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = proxyUrl,
                    onValueChange = { proxyUrl = it },
                    label = { Text(if (isIndonesian) "Proxy per akun (opsional, mis. http://host:8080)" else "Proxy per account (optional, e.g. http://host:8080)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (provider == Provider.CUSTOM) {
                    OutlinedTextField(
                        value = webhookUrl,
                        onValueChange = { webhookUrl = it },
                        label = { Text("Custom OpenAI Base URL (https://.../v1)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = isModerator, onCheckedChange = { isModerator = it })
                    Text("Moderator (@ai fallback)", style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = canSelfApprove, onCheckedChange = { canSelfApprove = it })
                    Text(if (isIndonesian) "Izinkan persetujuan sendiri (override 4 mata)" else "Allow self-approve (4-eyes override)", style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    if (isIndonesian) "API key dienkripsi AES-256/GCM di Android Keystore — tidak pernah masuk ke database Room atau log."
                    else "The API key is encrypted with AES-256/GCM in the Android Keystore — it never enters the Room database or logs.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        AgentFormData(
                            name = name,
                            emailOrId = emailOrId,
                            provider = provider,
                            apiKey = apiKey,
                            rolePrompt = rolePrompt,
                            modelName = modelName,
                            proxyUrl = proxyUrl,
                            webhookUrl = webhookUrl,
                            isModerator = isModerator,
                            canSelfApprove = canSelfApprove,
                        ),
                    )
                },
            ) { Text(if (existing == null) { if (isIndonesian) "Tambah" else "Add" } else { if (isIndonesian) "Simpan" else "Save" }) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (isIndonesian) "Batal" else "Cancel") } },
    )
}
