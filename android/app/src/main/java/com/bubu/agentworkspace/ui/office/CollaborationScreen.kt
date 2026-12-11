package com.bubu.agentworkspace.ui.office

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bubu.agentworkspace.data.local.entity.CollaborationRunEntity
import com.bubu.agentworkspace.domain.model.Agent
import com.bubu.agentworkspace.domain.model.CollaborationMode
import com.bubu.agentworkspace.ui.wallpaper.translucentCardColors

/**
 * Collaborate tab (v1.2, Group B item 5): start one of the four
 * group-chat collaboration modes and watch the runs.
 *
 * Each run card shows the mode, task, status, rounds, every step
 * (agent + label + status + real output / short error code) and the
 * final summary. Step outputs are real adapter replies — a step
 * whose agent has no adapter shows "no_adapter", never an invented
 * reply. The summary is also posted as a message in the Chat tab.
 */
@Composable
fun CollaborationScreen(
    viewModel: CollaborationViewModel,
    isIndonesian: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val agents by viewModel.agents.collectAsState()
    val runs by viewModel.runs.collectAsState()
    val busy by viewModel.busy.collectAsState()
    val error by viewModel.error.collectAsState()
    val notice by viewModel.notice.collectAsState()
    val roomId by viewModel.roomId.collectAsState()
    var mode by remember { mutableStateOf(CollaborationMode.COMMANDER) }
    var task by remember { mutableStateOf("") }

  Box(modifier, contentAlignment = Alignment.TopCenter) {
    LazyColumn(
        Modifier.widthIn(max = 1024.dp).fillMaxWidth().padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Text(if (isIndonesian) "Kolaborasi" else "Collaborate", style = MaterialTheme.typography.titleMedium)
            if (roomId == null) {
                Text(if (isIndonesian) "Belum ada channel dipilih — pilih channel dulu." else "No channel selected — pick a channel first.", style = MaterialTheme.typography.bodyMedium)
            }
            error?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            notice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                CollaborationMode.entries.forEach { m ->
                    FilterChip(
                        selected = mode == m,
                        onClick = { mode = m },
                        label = { Text(modeLabel(m, isIndonesian)) },
                    )
                }
            }
            OutlinedTextField(
                value = task,
                onValueChange = { task = it },
                label = { Text(if (mode == CollaborationMode.PARALLEL) if (isIndonesian) "Pertanyaan" else "Question" else if (isIndonesian) "Tugas" else "Task") },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            when (mode) {
                CollaborationMode.COMMANDER -> CommanderForm(
                    agents = agents, busy = busy, task = task, isIndonesian = isIndonesian,
                    onStart = { commanderId, delegateIds, rounds ->
                        viewModel.startCommander(commanderId, delegateIds, task, rounds)
                    },
                )
                CollaborationMode.A2A_RELAY -> RelayForm(
                    agents = agents, busy = busy, task = task, isIndonesian = isIndonesian,
                    onStart = { ids -> viewModel.startRelay(ids, task) },
                )
                CollaborationMode.PARALLEL -> ParallelForm(
                    agents = agents, busy = busy, task = task, isIndonesian = isIndonesian,
                    onStart = { ids -> viewModel.startParallel(ids, task) },
                )
                CollaborationMode.REVIEW -> ReviewForm(
                    agents = agents, busy = busy, task = task, isIndonesian = isIndonesian,
                    onStart = { authorId, reviewerId, ticketId ->
                        viewModel.startReview(authorId, reviewerId, task, ticketId)
                    },
                )
            }
        }
        if (runs.isEmpty()) {
            item { Text(if (isIndonesian) "Belum ada kolaborasi di channel ini." else "No collaboration runs yet in this channel.", style = MaterialTheme.typography.bodyMedium) }
        }
        items(runs, key = { it.id }) { run ->
            CollaborationRunCard(run = run, viewModel = viewModel, isIndonesian = isIndonesian)
        }
    }
  }
}

private fun modeLabel(mode: CollaborationMode, isIndonesian: Boolean = true): String = when (mode) {
    CollaborationMode.COMMANDER -> if (isIndonesian) "Komandan" else "Commander"
    CollaborationMode.A2A_RELAY -> "A2A Relay"
    CollaborationMode.PARALLEL -> if (isIndonesian) "Paralel" else "Parallel"
    CollaborationMode.REVIEW -> if (isIndonesian) "Tinjauan" else "Review"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AgentDropdown(
    label: String,
    agents: List<Agent>,
    selectedId: String?,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = agents.firstOrNull { it.id == selectedId }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selected?.name ?: "",
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.menuAnchor().fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            agents.forEach { agent ->
                DropdownMenuItem(
                    text = { Text(agent.name) },
                    onClick = { onSelect(agent.id); expanded = false },
                )
            }
        }
    }
}

@Composable
private fun CommanderForm(
    agents: List<Agent>,
    busy: Boolean,
    task: String,
    isIndonesian: Boolean = true,
    onStart: (String, List<String>, Int) -> Unit,
) {
    var commanderId by remember { mutableStateOf<String?>(null) }
    var delegateIds by remember { mutableStateOf(emptySet<String>()) }
    var rounds by remember { mutableStateOf(2) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AgentDropdown(if (isIndonesian) "Agen komandan" else "Commander agent", agents, commanderId) { commanderId = it }
        Text(if (isIndonesian) "Delegasi (sub-tugas paralel):" else "Delegates (parallel sub-tasks):", style = MaterialTheme.typography.bodySmall)
        agents.filter { it.id != commanderId }.forEach { agent ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = delegateIds.contains(agent.id),
                    onCheckedChange = { checked ->
                        delegateIds = if (checked) delegateIds + agent.id else delegateIds - agent.id
                    },
                )
                Text(agent.name)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (isIndonesian) "Ronde:" else "Rounds:", style = MaterialTheme.typography.bodySmall)
            (1..3).forEach { r ->
                FilterChip(selected = rounds == r, onClick = { rounds = r }, label = { Text("$r") }, modifier = Modifier.padding(start = 4.dp))
            }
            Text(if (isIndonesian) "(bawaan 2)" else "(default 2)", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 4.dp))
        }
        Button(
            onClick = { commanderId?.let { onStart(it, delegateIds.toList(), rounds) } },
            enabled = !busy && task.isNotBlank(),
        ) { Text(if (isIndonesian) "Mulai delegasi" else "Start delegation") }
    }
}

@Composable
private fun RelayForm(
    agents: List<Agent>,
    busy: Boolean,
    task: String,
    isIndonesian: Boolean = true,
    onStart: (List<String>) -> Unit,
) {
    var order by remember { mutableStateOf(emptyList<String>()) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (isIndonesian) "Ketuk agen sesuai urutan serah-terima (hasil tiap agen jadi masukan berikutnya):" else "Tap agents in handoff order (each output feeds the next):", style = MaterialTheme.typography.bodySmall)
        agents.forEach { agent ->
            val position = order.indexOf(agent.id)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = { if (position < 0) order = order + agent.id },
                    enabled = position < 0,
                ) { Text(if (position < 0) agent.name else "${position + 1}. ${agent.name}") }
                if (position >= 0) {
                    TextButton(onClick = { order = order - agent.id }) { Text(if (isIndonesian) "Hapus" else "Remove") }
                }
            }
        }
        Row {
            Button(onClick = { onStart(order) }, enabled = !busy && task.isNotBlank() && order.size >= 2) {
                Text(if (isIndonesian) "Mulai relay" else "Start relay")
            }
            TextButton(onClick = { order = emptyList() }) { Text(if (isIndonesian) "Bersihkan" else "Clear") }
        }
    }
}

@Composable
private fun ParallelForm(
    agents: List<Agent>,
    busy: Boolean,
    task: String,
    isIndonesian: Boolean = true,
    onStart: (List<String>) -> Unit,
) {
    var picked by remember { mutableStateOf(emptySet<String>()) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (isIndonesian) "Tanyakan ke semua agen terpilih sekaligus:" else "Ask the question to all picked agents at once:", style = MaterialTheme.typography.bodySmall)
        agents.forEach { agent ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = picked.contains(agent.id),
                    onCheckedChange = { checked ->
                        picked = if (checked) picked + agent.id else picked - agent.id
                    },
                )
                Text(agent.name)
            }
        }
        Button(onClick = { onStart(picked.toList()) }, enabled = !busy && task.isNotBlank() && picked.isNotEmpty()) {
            Text(if (isIndonesian) "Tanya semua" else "Ask all")
        }
    }
}

@Composable
private fun ReviewForm(
    agents: List<Agent>,
    busy: Boolean,
    task: String,
    isIndonesian: Boolean = true,
    onStart: (String, String, String?) -> Unit,
) {
    var authorId by remember { mutableStateOf<String?>(null) }
    var reviewerId by remember { mutableStateOf<String?>(null) }
    var ticketId by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AgentDropdown(if (isIndonesian) "Agen penulis (draf)" else "Author agent (drafts)", agents, authorId) { authorId = it }
        AgentDropdown(if (isIndonesian) "Agen peninjau (harus beda dari penulis)" else "Reviewer agent (must differ from author)", agents, reviewerId) { reviewerId = it }
        OutlinedTextField(
            value = ticketId,
            onValueChange = { ticketId = it },
            label = { Text(if (isIndonesian) "ID tiket yang ditautkan (opsional)" else "Ticket id to link (optional)") },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            if (isIndonesian) {
                "4-mata: peninjau harus agen yang berbeda dari penulis. " +
                    "Bila diminta perubahan, penulis merevisi (maks 2 ronde), lalu hasilnya dicatat. " +
                    "Tiket yang ditautkan tidak pernah diubah statusnya oleh proses ini."
            } else {
                "4-eyes: the reviewer must be a different agent from the author. " +
                    "On request-changes the author revises (max 2 rounds), then the result is recorded. " +
                    "A linked ticket is never state-changed by the run."
            },
            style = MaterialTheme.typography.bodySmall,
        )
        Button(
            onClick = {
                if (authorId != null && reviewerId != null) onStart(authorId!!, reviewerId!!, ticketId.ifBlank { null })
            },
            enabled = !busy && task.isNotBlank() && authorId != null && reviewerId != null,
        ) { Text(if (isIndonesian) "Mulai tinjauan" else "Start review") }
    }
}

@Composable
private fun CollaborationRunCard(
    run: CollaborationRunEntity,
    viewModel: CollaborationViewModel,
    isIndonesian: Boolean = true,
) {
    val steps by viewModel.stepsForRun(run.id).collectAsState(initial = emptyList())
    Card(Modifier.fillMaxWidth(), colors = translucentCardColors()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                "${modeLabel(runCatching { CollaborationMode.valueOf(run.mode) }.getOrDefault(CollaborationMode.PARALLEL), isIndonesian)} • ${run.status}",
                style = MaterialTheme.typography.titleSmall,
            )
            Text(run.task.take(200), style = MaterialTheme.typography.bodyMedium)
            if (run.mode == CollaborationMode.COMMANDER.name) {
                Text("${if (isIndonesian) "Ronde" else "Rounds"}: ${run.rounds}", style = MaterialTheme.typography.bodySmall)
            }
            run.ticketId?.let { Text("${if (isIndonesian) "Tiket tertaut" else "Linked ticket"}: $it", style = MaterialTheme.typography.bodySmall) }
            steps.forEach { step ->
                Column(Modifier.padding(start = 8.dp, top = 4.dp)) {
                    Text(
                        "${step.agentName} — ${step.label}: ${step.status}" +
                            (step.error?.let { " ($it)" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    step.output?.let {
                        Text(it.take(500), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            run.summary?.let {
                Spacer(Modifier.height(4.dp))
                Text("${if (isIndonesian) "Ringkasan" else "Summary"}: $it", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
