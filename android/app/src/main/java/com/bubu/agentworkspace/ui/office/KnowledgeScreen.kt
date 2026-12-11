package com.bubu.agentworkspace.ui.office

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import com.bubu.agentworkspace.ui.wallpaper.LocalDialogAlpha
import com.bubu.agentworkspace.ui.wallpaper.translucentCardColors

/**
 * Shared Knowledge / Brand Rules UI (v1.2 item 3; docs/04 §4).
 *
 * List entries (room + global), create, AI-guarded append, human
 * rewrite with confirmation + Undo (previousBodyMd), delete.
 * Injection order (room knowledge -> notebook -> role -> message) is
 * enforced when prompts are built (PromptBuilder), not here.
 */
@Composable
fun KnowledgeScreen(
    viewModel: KnowledgeViewModel,
    isIndonesian: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsState()
    var showCreate by remember { mutableStateOf(false) }
    var appendTarget by remember { mutableStateOf<KnowledgeEntryEntity?>(null) }
    var rewriteTarget by remember { mutableStateOf<KnowledgeEntryEntity?>(null) }

  Box(modifier, contentAlignment = Alignment.TopCenter) {
    Column(Modifier.widthIn(max = 1024.dp).fillMaxWidth().fillMaxHeight().padding(8.dp)) {
        Text(if (isIndonesian) "Pengetahuan Bersama" else "Shared Knowledge", style = MaterialTheme.typography.titleMedium)
        Text(
            if (isIndonesian) {
                "Aturan room + Notebook Global. Disuntikkan ke prompt adapter berurutan: " +
                    "pengetahuan room → notebook → peran → pesan. Audit hanya mencatat ID entri, bukan isinya."
            } else {
                "Room rules + Global Notebook. Injected into adapter prompts in order: " +
                    "room knowledge → notebook → role → message. Audit logs entry IDs only, never the text."
            },
            style = MaterialTheme.typography.bodySmall,
        )
        state.error?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        state.notice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        Row(Modifier.padding(top = 8.dp)) {
            Button(onClick = { showCreate = true }) { Text(if (isIndonesian) "Entri baru" else "New entry") }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            items(state.entries, key = { it.id }) { entry ->
                Card(Modifier.fillMaxWidth(), colors = translucentCardColors()) {
                    Column(Modifier.padding(10.dp)) {
                        Text(entry.title, style = MaterialTheme.typography.titleSmall)
                        Text(
                            (if (entry.isGlobal) "Global" else "Room") +
                                " • ${if (isIndonesian) "AI baca" else "AI read"}: ${if (entry.allowAiRead) if (isIndonesian) "ya" else "yes" else if (isIndonesian) "tidak" else "no"}" +
                                " • ${if (isIndonesian) "AI tambah" else "AI append"}: ${if (entry.allowAiAppend) if (isIndonesian) "ya" else "yes" else if (isIndonesian) "tidak" else "no"}",
                            style = MaterialTheme.typography.labelSmall,
                        )
                        Text(entry.bodyMd.take(300), style = MaterialTheme.typography.bodySmall)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                        ) {
                            OutlinedButton(onClick = { appendTarget = entry }) { Text(if (isIndonesian) "Tambah" else "Append") }
                            OutlinedButton(onClick = { rewriteTarget = entry }) { Text(if (isIndonesian) "Tulis ulang" else "Rewrite") }
                            if (entry.previousBodyMd != null) {
                                OutlinedButton(onClick = { viewModel.undoRewrite(entry) }) { Text(if (isIndonesian) "Urungkan" else "Undo") }
                            }
                            OutlinedButton(onClick = { viewModel.delete(entry) }) { Text(if (isIndonesian) "Hapus" else "Delete") }
                        }
                    }
                }
            }
            if (state.entries.isEmpty()) {
                item { Text(if (isIndonesian) "Belum ada entri pengetahuan." else "No knowledge entries yet.", style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
  }

    if (showCreate) {
        CreateKnowledgeDialog(
            isIndonesian = isIndonesian,
            onDismiss = { showCreate = false },
            onCreate = { title, body, isGlobal, allowAppend ->
                viewModel.create(title, body, isGlobal, allowAppend)
                showCreate = false
            },
        )
    }
    appendTarget?.let { entry ->
        TextInputDialog(
            isIndonesian = isIndonesian,
            title = if (isIndonesian) "Tambah ke ${entry.title}" else "Append to ${entry.title}",
            label = if (isIndonesian) "Teks yang ditambahkan" else "Text to append",
            confirmLabel = if (isIndonesian) "Tambah" else "Append",
            onDismiss = { appendTarget = null },
            onConfirm = { text ->
                viewModel.append(entry, text)
                appendTarget = null
            },
        )
    }
    rewriteTarget?.let { entry ->
        TextInputDialog(
            isIndonesian = isIndonesian,
            title = if (isIndonesian) "Tulis ulang ${entry.title}" else "Rewrite ${entry.title}",
            label = if (isIndonesian) "Isi baru (Markdown). Isi lama disimpan untuk Urungkan."
                else "New body (Markdown). The old body is kept for Undo.",
            initial = entry.bodyMd,
            confirmLabel = if (isIndonesian) "Tulis ulang (dikonfirmasi)" else "Rewrite (confirmed)",
            onDismiss = { rewriteTarget = null },
            onConfirm = { text ->
                viewModel.rewrite(entry, text, confirmed = true)
                rewriteTarget = null
            },
        )
    }
}

@Composable
private fun CreateKnowledgeDialog(
    isIndonesian: Boolean = true,
    onDismiss: () -> Unit,
    onCreate: (String, String, Boolean, Boolean) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var isGlobal by remember { mutableStateOf(false) }
    var allowAppend by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = LocalDialogAlpha.current),
        title = { Text(if (isIndonesian) "Entri pengetahuan baru" else "New knowledge entry") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text(if (isIndonesian) "Judul" else "Title") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text(if (isIndonesian) "Isi (Markdown)" else "Body (Markdown)") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = isGlobal, onCheckedChange = { isGlobal = it })
                    Text(if (isIndonesian) "Entri global (semua room)" else "Global entry (all rooms)")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = allowAppend, onCheckedChange = { allowAppend = it })
                    Text(if (isIndonesian) "Izinkan AI menambah" else "Allow AI append")
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (title.isNotBlank() && body.isNotBlank()) onCreate(title, body, isGlobal, allowAppend) },
                enabled = title.isNotBlank() && body.isNotBlank(),
            ) { Text(if (isIndonesian) "Buat" else "Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (isIndonesian) "Batal" else "Cancel") } },
    )
}

@Composable
private fun TextInputDialog(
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
            OutlinedTextField(
                value = text, onValueChange = { text = it }, label = { Text(label) },
                modifier = Modifier.fillMaxWidth(), minLines = 3,
            )
        },
        confirmButton = {
            TextButton(onClick = { if (text.isNotBlank()) onConfirm(text) }, enabled = text.isNotBlank()) {
                Text(confirmLabel)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (isIndonesian) "Batal" else "Cancel") } },
    )
}
