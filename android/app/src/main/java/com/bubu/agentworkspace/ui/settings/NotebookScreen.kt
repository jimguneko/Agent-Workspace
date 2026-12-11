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
import com.bubu.agentworkspace.ui.wallpaper.LocalDialogAlpha
import com.bubu.agentworkspace.ui.wallpaper.translucentCardColors

/**
 * Global Notebook screen (v1.2, Group C item 8). Reached from
 * Settings (Settings is its home — it is NOT an Office tab).
 * Global entries only; Markdown is rendered, not shown raw.
 * Create / append / rewrite / Undo / delete all reuse the Group A
 * KnowledgeUseCase guards via [NotebookViewModel].
 */
@Composable
fun NotebookScreen(viewModel: NotebookViewModel, isIndonesian: Boolean = true, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsState()
    var showCreate by remember { mutableStateOf(false) }
    var appendTarget by remember { mutableStateOf<KnowledgeEntryEntity?>(null) }
    var rewriteTarget by remember { mutableStateOf<KnowledgeEntryEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<KnowledgeEntryEntity?>(null) }

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    Column(Modifier.widthIn(max = 1024.dp).fillMaxWidth().fillMaxHeight().padding(16.dp)) {
        Text(if (isIndonesian) "Notebook Global" else "Global Notebook", style = MaterialTheme.typography.headlineSmall)
        Text(
            if (isIndonesian) {
                "Catatan Markdown bersama untuk semua ruang. Disisipkan ke prompt adapter " +
                    "setelah pengetahuan ruang (PromptBuilder). AI hanya boleh menambahkan bila " +
                    "\"Tambah oleh AI\" aktif; penulisan ulang / penghapusan memerlukan konfirmasi Anda, " +
                    "dan penulisan ulang dapat dibatalkan."
            } else {
                "Shared Markdown notes for all rooms. Injected into adapter prompts " +
                    "after room knowledge (PromptBuilder). AI may append only when " +
                    "\"AI append\" is on; rewrite / delete needs your confirmation, " +
                    "and a rewrite can be undone."
            },
            style = MaterialTheme.typography.bodySmall,
        )
        state.error?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        state.notice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        Row(Modifier.padding(top = 8.dp)) {
            Button(onClick = { showCreate = true }) { Text(if (isIndonesian) "Catatan baru" else "New note") }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f).padding(top = 8.dp)) {
            items(state.entries, key = { it.id }) { entry ->
                Card(Modifier.fillMaxWidth(), colors = translucentCardColors()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(entry.title, style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (isIndonesian) {
                                "Baca oleh AI: ${if (entry.allowAiRead) "ya" else "tidak"}" +
                                    " • Tambah oleh AI: ${if (entry.allowAiAppend) "ya" else "tidak"}"
                            } else {
                                "AI read: ${if (entry.allowAiRead) "yes" else "no"}" +
                                    " • AI append: ${if (entry.allowAiAppend) "yes" else "no"}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                        )
                        MarkdownText(entry.bodyMd, Modifier.padding(top = 4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 8.dp)) {
                            OutlinedButton(onClick = { appendTarget = entry }) { Text(if (isIndonesian) "Tambahkan" else "Append") }
                            OutlinedButton(onClick = { rewriteTarget = entry }) { Text(if (isIndonesian) "Tulis ulang" else "Rewrite") }
                            if (entry.previousBodyMd != null) {
                                OutlinedButton(onClick = { viewModel.undoRewrite(entry) }) { Text(if (isIndonesian) "Urungkan" else "Undo") }
                            }
                            OutlinedButton(onClick = { deleteTarget = entry }) { Text(if (isIndonesian) "Hapus" else "Delete") }
                        }
                    }
                }
            }
            if (state.entries.isEmpty()) {
                item { Text(if (isIndonesian) "Belum ada catatan notebook." else "No notebook entries yet.", style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
    }

    if (showCreate) {
        CreateNotebookDialog(
            isIndonesian = isIndonesian,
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
            isIndonesian = isIndonesian,
            title = if (isIndonesian) "Tambahkan ke ${entry.title}" else "Append to ${entry.title}",
            label = if (isIndonesian) "Teks yang ditambahkan" else "Text to append",
            confirmLabel = if (isIndonesian) "Tambahkan" else "Append",
            onDismiss = { appendTarget = null },
            onConfirm = { text -> viewModel.append(entry, text); appendTarget = null },
        )
    }
    rewriteTarget?.let { entry ->
        NotebookTextDialog(
            isIndonesian = isIndonesian,
            title = if (isIndonesian) "Tulis ulang ${entry.title}" else "Rewrite ${entry.title}",
            label = if (isIndonesian) "Isi baru (Markdown). Isi lama disimpan untuk Urungkan." else "New body (Markdown). The old body is kept for Undo.",
            initial = entry.bodyMd,
            confirmLabel = if (isIndonesian) "Tulis ulang (dikonfirmasi)" else "Rewrite (confirmed)",
            onDismiss = { rewriteTarget = null },
            onConfirm = { text -> viewModel.rewrite(entry, text, confirmed = true); rewriteTarget = null },
        )
    }
    deleteTarget?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = LocalDialogAlpha.current),
            title = { Text(if (isIndonesian) "Hapus ${entry.title}?" else "Delete ${entry.title}?") },
            text = { Text(if (isIndonesian) "Ini menghapus catatan notebook. Konfirmasi manusia wajib — AI tidak dapat menghapus catatan." else "This deletes the notebook entry. Human confirmation is required — AI cannot delete entries.") },
            confirmButton = {
                TextButton(onClick = { viewModel.delete(entry); deleteTarget = null }) { Text(if (isIndonesian) "Hapus" else "Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(if (isIndonesian) "Batal" else "Cancel") } },
        )
    }
}

@Composable
private fun CreateNotebookDialog(
    isIndonesian: Boolean = true,
    defaultAllowAiAppend: Boolean,
    onDismiss: () -> Unit,
    onCreate: (String, String, Boolean) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var allowAppend by remember { mutableStateOf(defaultAllowAiAppend) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = LocalDialogAlpha.current),
        title = { Text(if (isIndonesian) "Catatan notebook baru" else "New notebook note") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text(if (isIndonesian) "Judul" else "Title") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text(if (isIndonesian) "Isi (Markdown)" else "Body (Markdown)") }, modifier = Modifier.fillMaxWidth(), minLines = 4)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = allowAppend, onCheckedChange = { allowAppend = it })
                    Text(if (isIndonesian) "Izinkan AI menambahkan" else "Allow AI append", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onCreate(title, body, allowAppend) }, enabled = title.isNotBlank() && body.isNotBlank()) { Text(if (isIndonesian) "Buat" else "Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (isIndonesian) "Batal" else "Cancel") } },
    )
}

@Composable
private fun NotebookTextDialog(
    isIndonesian: Boolean = true,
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
        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = LocalDialogAlpha.current),
        title = { Text(title) },
        text = {
            OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text(label) }, modifier = Modifier.fillMaxWidth(), minLines = 4)
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (isIndonesian) "Batal" else "Cancel") } },
    )
}
