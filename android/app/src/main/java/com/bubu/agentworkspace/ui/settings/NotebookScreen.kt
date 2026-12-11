package com.bubu.agentworkspace.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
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
import com.bubu.agentworkspace.data.local.entity.KnowledgeEntryEntity
import com.bubu.agentworkspace.ui.common.MarkdownText

/**
 * Global Notebook screen (v1.2, Group C item 8). Reached from
 * Settings (Settings is its home — it is NOT an Office tab).
 * Global entries only; Markdown is rendered, not shown raw.
 * Create / append / rewrite / Undo / delete all reuse the Group A
 * KnowledgeUseCase guards via [NotebookViewModel].
 */
@Composable
fun NotebookScreen(viewModel: NotebookViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsState()
    var showCreate by remember { mutableStateOf(false) }
    var appendTarget by remember { mutableStateOf<KnowledgeEntryEntity?>(null) }
    var rewriteTarget by remember { mutableStateOf<KnowledgeEntryEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<KnowledgeEntryEntity?>(null) }

    Column(modifier.padding(16.dp)) {
        Text("Global Notebook", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Shared Markdown notes for all rooms. Injected into adapter prompts " +
                "after room knowledge (PromptBuilder). AI may append only when " +
                "\"AI append\" is on; rewrite / delete needs your confirmation, " +
                "and a rewrite can be undone.",
            style = MaterialTheme.typography.bodySmall,
        )
        state.error?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        state.notice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        Row(Modifier.padding(top = 8.dp)) {
            Button(onClick = { showCreate = true }) { Text("New note") }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            items(state.entries, key = { it.id }) { entry ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(entry.title, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "AI read: ${if (entry.allowAiRead) "yes" else "no"}" +
                                " • AI append: ${if (entry.allowAiAppend) "yes" else "no"}",
                            style = MaterialTheme.typography.labelSmall,
                        )
                        MarkdownText(entry.bodyMd, Modifier.padding(top = 4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 8.dp)) {
                            OutlinedButton(onClick = { appendTarget = entry }) { Text("Append") }
                            OutlinedButton(onClick = { rewriteTarget = entry }) { Text("Rewrite") }
                            if (entry.previousBodyMd != null) {
                                OutlinedButton(onClick = { viewModel.undoRewrite(entry) }) { Text("Undo") }
                            }
                            OutlinedButton(onClick = { deleteTarget = entry }) { Text("Delete") }
                        }
                    }
                }
            }
            if (state.entries.isEmpty()) {
                item { Text("No notebook entries yet.", style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }

    if (showCreate) {
        CreateNotebookDialog(
            defaultAllowAiAppend = state.defaultAllowAiAppend,
            onDismiss = { showCreate = false },
            onCreate = { title, body, allowAppend ->
                viewModel.create(title, body, allowAppend)
                showCreate = false
            },
        )
    }
    appendTarget?.let { entry ->
        NotebookTextDialog(
            title = "Append to ${entry.title}",
            label = "Text to append",
            confirmLabel = "Append",
            onDismiss = { appendTarget = null },
            onConfirm = { text -> viewModel.append(entry, text); appendTarget = null },
        )
    }
    rewriteTarget?.let { entry ->
        NotebookTextDialog(
            title = "Rewrite ${entry.title}",
            label = "New body (Markdown). The old body is kept for Undo.",
            initial = entry.bodyMd,
            confirmLabel = "Rewrite (confirmed)",
            onDismiss = { rewriteTarget = null },
            onConfirm = { text -> viewModel.rewrite(entry, text, confirmed = true); rewriteTarget = null },
        )
    }
    deleteTarget?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete ${entry.title}?") },
            text = { Text("This deletes the notebook entry. Human confirmation is required — AI cannot delete entries.") },
            confirmButton = {
                TextButton(onClick = { viewModel.delete(entry); deleteTarget = null }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun CreateNotebookDialog(
    defaultAllowAiAppend: Boolean,
    onDismiss: () -> Unit,
    onCreate: (String, String, Boolean) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var allowAppend by remember { mutableStateOf(defaultAllowAiAppend) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New notebook note") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Body (Markdown)") }, modifier = Modifier.fillMaxWidth(), minLines = 4)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = allowAppend, onCheckedChange = { allowAppend = it })
                    Text("Allow AI append", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onCreate(title, body, allowAppend) }, enabled = title.isNotBlank() && body.isNotBlank()) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun NotebookTextDialog(
    title: String,
    label: String,
    initial: String = "",
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text(label) }, modifier = Modifier.fillMaxWidth(), minLines = 4)
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
