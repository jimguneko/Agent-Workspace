package com.bubu.agentworkspace.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.bubu.agentworkspace.data.local.entity.SkillEntity
import com.bubu.agentworkspace.ui.wallpaper.LocalDialogAlpha
import com.bubu.agentworkspace.ui.wallpaper.translucentCardColors

/**
 * Shared Skills screen (v1.2, Group C item 9). Reached from
 * Settings (route `settings/skills`).
 *
 * Shared pool + per-agent assignment. Create/edit validate the
 * template: a skill must not contain an API key (`api_key`,
 * `sk-`, `Bearer `) — see SkillRules. Transfer copies the link
 * to another agent; the source keeps its copy, never a
 * destructive move. Role prompts live in Agent Detail, not here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkillsScreen(viewModel: SkillsViewModel, isIndonesian: Boolean = true, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsState()
    var showCreate by remember { mutableStateOf(false) }
    var editTarget by remember { mutableStateOf<SkillEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<SkillEntity?>(null) }
    var transferTarget by remember { mutableStateOf<SkillEntity?>(null) }

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    Column(Modifier.widthIn(max = 1024.dp).fillMaxWidth().fillMaxHeight().padding(16.dp)) {
        Text(if (isIndonesian) "Skill & Prompt Peran" else "Skills & Role Prompts", style = MaterialTheme.typography.headlineSmall)
        Text(
            if (isIndonesian) {
                "Hanya template prompt — bukan kode yang dapat dieksekusi, bukan kredensial. " +
                    "Template yang berisi API key akan ditolak. Transfer menyalin " +
                    "skill ke agen lain; sumbernya tetap menyimpan salinannya. " +
                    "Prompt peran diedit di Detail Agen."
            } else {
                "Prompt templates only — never executable code, never credentials. " +
                    "A template containing an API key is rejected. Transfer copies a " +
                    "skill to another agent; the source keeps its copy. " +
                    "Role prompts are edited in Agent Detail."
            },
            style = MaterialTheme.typography.bodySmall,
        )
        state.error?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        state.notice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        Row(Modifier.padding(top = 8.dp)) {
            Button(onClick = { showCreate = true }) { Text(if (isIndonesian) "Skill baru" else "New skill") }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f).padding(top = 8.dp)) {
            items(state.skills, key = { it.id }) { skill ->
                val holders = (state.assignments[skill.id] ?: emptyList())
                    .mapNotNull { id -> state.agents.firstOrNull { it.id == id }?.name }
                Card(Modifier.fillMaxWidth(), colors = translucentCardColors()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(skill.name, style = MaterialTheme.typography.titleSmall)
                        Text(
                            (if (skill.isShared) { if (isIndonesian) "Dibagikan" else "Shared" } else { if (isIndonesian) "Pribadi" else "Private" }) +
                                (if (isIndonesian) " • Agen: " else " • Agents: ") +
                                holders.joinToString().ifBlank { "—" },
                            style = MaterialTheme.typography.labelSmall,
                        )
                        if (skill.description.isNotBlank()) Text(skill.description, style = MaterialTheme.typography.bodySmall)
                        Text(skill.promptTemplate.take(300), style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 8.dp)) {
                            OutlinedButton(onClick = { editTarget = skill }) { Text("Edit") }
                            OutlinedButton(onClick = { transferTarget = skill }) { Text("Transfer") }
                            OutlinedButton(onClick = {
                                viewModel.create(skill.name + if (isIndonesian) " (salinan)" else " (copy)",
                                    skill.description, skill.promptTemplate, skill.isShared)
                            }) { Text(if (isIndonesian) "Duplikat" else "Duplicate") }
                            OutlinedButton(onClick = { deleteTarget = skill }) { Text(if (isIndonesian) "Hapus" else "Delete") }
                        }
                        // Per-agent assignment.
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            var expanded by remember { mutableStateOf(false) }
                            var picked by remember { mutableStateOf(state.agents.firstOrNull()) }
                            ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                                OutlinedTextField(
                                    value = picked?.name ?: if (isIndonesian) "Tidak ada agen" else "No agents",
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text(if (isIndonesian) "Tugaskan ke agen" else "Assign to agent") },
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                                    modifier = Modifier.menuAnchor().weight(1f),
                                )
                                ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                    state.agents.forEach { agent ->
                                        DropdownMenuItem(
                                            text = { Text(agent.name) },
                                            onClick = { picked = agent; expanded = false },
                                        )
                                    }
                                }
                            }
                            Button(
                                onClick = { picked?.let { viewModel.assign(skill.id, it.id) } },
                                enabled = picked != null,
                            ) { Text(if (isIndonesian) "Tugaskan" else "Assign") }
                        }
                        holders.forEach { name ->
                            val agentId = state.agents.firstOrNull { it.name == name }?.id ?: return@forEach
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("• $name", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                TextButton(onClick = { viewModel.unassign(skill.id, agentId) }) { Text(if (isIndonesian) "Lepas" else "Remove") }
                            }
                        }
                    }
                }
            }
            if (state.skills.isEmpty()) {
                item { Text(if (isIndonesian) "Belum ada skill." else "No skills yet.", style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
    }

    if (showCreate) {
        SkillFormDialog(
            isIndonesian = isIndonesian,
            title = if (isIndonesian) "Skill baru" else "New skill",
            onDismiss = { showCreate = false },
            onSave = { name, desc, template, shared ->
                viewModel.create(name, desc, template, shared)
                showCreate = false
            },
        )
    }
    editTarget?.let { skill ->
        SkillFormDialog(
            isIndonesian = isIndonesian,
            title = "Edit ${skill.name}",
            initialName = skill.name,
            initialDescription = skill.description,
            initialTemplate = skill.promptTemplate,
            initialShared = skill.isShared,
            onDismiss = { editTarget = null },
            onSave = { name, desc, template, shared ->
                viewModel.update(skill, name, desc, template, shared)
                editTarget = null
            },
        )
    }
    deleteTarget?.let { skill ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = LocalDialogAlpha.current),
            title = { Text(if (isIndonesian) "Hapus ${skill.name}?" else "Delete ${skill.name}?") },
            text = { Text(if (isIndonesian) "Ini menghapus template skill. Agen yang terhubung akan kehilangan tautannya." else "This deletes the skill template. Agents linked to it lose the link.") },
            confirmButton = {
                TextButton(onClick = { viewModel.delete(skill); deleteTarget = null }) { Text(if (isIndonesian) "Hapus" else "Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(if (isIndonesian) "Batal" else "Cancel") } },
        )
    }
    transferTarget?.let { skill ->
        TransferDialog(
            isIndonesian = isIndonesian,
            skill = skill,
            agents = state.agents,
            holders = state.assignments[skill.id] ?: emptyList(),
            onDismiss = { transferTarget = null },
            onTransfer = { fromId, toId ->
                viewModel.transfer(skill.id, fromId, toId)
                transferTarget = null
            },
        )
    }
}

@Composable
private fun SkillFormDialog(
    isIndonesian: Boolean = true,
    title: String,
    initialName: String = "",
    initialDescription: String = "",
    initialTemplate: String = "",
    initialShared: Boolean = true,
    onDismiss: () -> Unit,
    onSave: (String, String, String, Boolean) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var description by remember { mutableStateOf(initialDescription) }
    var template by remember { mutableStateOf(initialTemplate) }
    var shared by remember { mutableStateOf(initialShared) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = LocalDialogAlpha.current),
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(if (isIndonesian) "Nama" else "Name") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text(if (isIndonesian) "Deskripsi" else "Description") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = template, onValueChange = { template = it }, label = { Text(if (isIndonesian) "Template prompt (tanpa API key)" else "Prompt template (no API keys)") }, modifier = Modifier.fillMaxWidth(), minLines = 4)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = shared, onCheckedChange = { shared = it })
                    Text(if (isIndonesian) "Pool bersama (terlihat oleh semua agen)" else "Shared pool (visible to all agents)", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, description, template, shared) }, enabled = name.isNotBlank() && template.isNotBlank()) { Text(if (isIndonesian) "Simpan" else "Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (isIndonesian) "Batal" else "Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TransferDialog(
    isIndonesian: Boolean = true,
    skill: SkillEntity,
    agents: List<com.bubu.agentworkspace.domain.model.Agent>,
    holders: List<String>,
    onDismiss: () -> Unit,
    onTransfer: (String, String) -> Unit,
) {
    val holderAgents = agents.filter { holders.contains(it.id) }
    var from by remember { mutableStateOf(holderAgents.firstOrNull()) }
    var to by remember { mutableStateOf(agents.firstOrNull { !holders.contains(it.id) }) }
    var fromExpanded by remember { mutableStateOf(false) }
    var toExpanded by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = LocalDialogAlpha.current),
        title = { Text("Transfer ${skill.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (isIndonesian) "Menyalin tautan skill ke agen lain. Sumbernya tetap menyimpan salinannya — ini bukan pemindahan yang merusak." else "Copies the skill link to another agent. The source keeps its copy — this is never a destructive move.", style = MaterialTheme.typography.bodySmall)
                if (holderAgents.isEmpty()) {
                    Text(if (isIndonesian) "Belum ada agen yang memiliki skill ini — tugaskan dulu." else "No agent has this skill yet — assign it first.", style = MaterialTheme.typography.bodySmall)
                } else {
                    ExposedDropdownMenuBox(expanded = fromExpanded, onExpandedChange = { fromExpanded = it }) {
                        OutlinedTextField(value = from?.name ?: "", onValueChange = {}, readOnly = true, label = { Text(if (isIndonesian) "Dari agen" else "From agent") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(fromExpanded) }, modifier = Modifier.menuAnchor().fillMaxWidth())
                        ExposedDropdownMenu(expanded = fromExpanded, onDismissRequest = { fromExpanded = false }) {
                            holderAgents.forEach { agent ->
                                DropdownMenuItem(text = { Text(agent.name) }, onClick = { from = agent; fromExpanded = false })
                            }
                        }
                    }
                    ExposedDropdownMenuBox(expanded = toExpanded, onExpandedChange = { toExpanded = it }) {
                        OutlinedTextField(value = to?.name ?: "", onValueChange = {}, readOnly = true, label = { Text(if (isIndonesian) "Ke agen" else "To agent") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(toExpanded) }, modifier = Modifier.menuAnchor().fillMaxWidth())
                        ExposedDropdownMenu(expanded = toExpanded, onDismissRequest = { toExpanded = false }) {
                            agents.filter { !holders.contains(it.id) }.forEach { agent ->
                                DropdownMenuItem(text = { Text(agent.name) }, onClick = { to = agent; toExpanded = false })
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (from != null && to != null) onTransfer(from!!.id, to!!.id) },
                enabled = from != null && to != null && from!!.id != to!!.id,
            ) { Text(if (isIndonesian) "Transfer (salin)" else "Transfer (copy)") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (isIndonesian) "Batal" else "Cancel") } },
    )
}
