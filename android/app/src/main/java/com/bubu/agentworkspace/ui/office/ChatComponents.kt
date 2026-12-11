package com.bubu.agentworkspace.ui.office

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bubu.agentworkspace.domain.model.AttachmentKind
import com.bubu.agentworkspace.domain.model.ChatMessage
import com.bubu.agentworkspace.domain.model.ComposerAttachment
import com.bubu.agentworkspace.domain.model.MentionTarget
import com.bubu.agentworkspace.ui.wallpaper.translucentCardColors

@Composable
fun ChatMessageList(
    messages: List<ChatMessage>,
    onReply: (String) -> Unit,
    onJumpToQuoted: (String) -> Unit,
    onAck: (String) -> Unit,
    isIndonesian: Boolean = true,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier) {
        items(messages, key = { it.id }) { message ->
            ChatBubble(message, onReply, onJumpToQuoted, onAck, isIndonesian)
        }
    }
}

@Composable
fun ChatBubble(
    message: ChatMessage,
    onReply: (String) -> Unit,
    onJumpToQuoted: (String) -> Unit,
    onAck: (String) -> Unit,
    isIndonesian: Boolean = true,
) {
    val containerColor = when (message.senderType) {
        "system" -> MaterialTheme.colorScheme.surfaceVariant
        "agent" -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surface
    }
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = translucentCardColors(containerColor),
    ) {
        Column(Modifier.padding(10.dp)) {
            Text(
                "${message.senderName} • " + when (message.senderType) {
                    "system" -> if (isIndonesian) "Sistem" else "System"
                    "agent" -> if (isIndonesian) "Agen" else "Agent"
                    "human" -> if (isIndonesian) "Pengguna" else "User"
                    else -> message.senderType
                },
                style = MaterialTheme.typography.labelMedium,
            )
            message.replyTo?.let { quoted ->
                Card(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                        .clickable { onJumpToQuoted(quoted.messageId) },
                    colors = translucentCardColors(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Column(Modifier.padding(8.dp)) {
                        Text("↩ ${quoted.authorName}", style = MaterialTheme.typography.labelSmall)
                        Text(quoted.text.take(200), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(message.body)
            if (message.mentions.isNotEmpty()) {
                Row(
                    modifier = Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    message.mentions.forEach { mention ->
                        MentionChip(mention)
                    }
                }
            }
            if (message.attachments.isNotEmpty()) {
                message.attachments.forEach { attachment ->
                    Text(
                        when (attachment.kind) {
                            AttachmentKind.FILE -> "📎 ${attachment.displayName?.takeIf { it.isNotBlank() } ?: if (isIndonesian) "berkas" else "file"}"
                            AttachmentKind.TICKET -> "🎫 ${if (isIndonesian) "Tiket" else "Ticket"}: ${attachment.displayName?.takeIf { it.isNotBlank() } ?: attachment.ref}"
                            AttachmentKind.TASK -> "✅ ${if (isIndonesian) "Tugas dibuat" else "Task created"}: ${attachment.displayName?.takeIf { it.isNotBlank() } ?: "Task"}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            Row {
                TextButton(onClick = { onReply(message.id) }) { Text(if (isIndonesian) "Balas" else "Reply") }
                val ackLabel = if (message.acknowledgedBy.isEmpty()) "Ack" else "Ack (${message.acknowledgedBy.size})"
                TextButton(onClick = { onAck(message.id) }) { Text(ackLabel) }
            }
        }
    }
}

@Composable
fun MentionChip(mention: MentionTarget) {
    AssistChip(
        onClick = {},
        label = {
            Text("@" + mention.displayName + (mention.role?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""))
        },
    )
}

@Composable
fun StickyComposer(
    replyingTo: String?,
    onCancelReply: () -> Unit,
    onSend: (String, List<ComposerAttachment>) -> Unit,
    onAttachFile: () -> Unit,
    onAttachTicket: () -> Unit,
    quickMentions: List<String> = listOf("@ai", "@all"),
    pendingAttachment: ComposerAttachment? = null,
    onPendingAttachmentConsumed: () -> Unit = {},
    /** Smart Switch (v1.2 item 6): null = no button (callers that do not have agents). */
    onSmartSwitch: (() -> Unit)? = null,
    /** Agent NAME to @-mention into the text (set by Smart Switch); consumed once. */
    insertMention: String? = null,
    onInsertMentionConsumed: () -> Unit = {},
    isIndonesian: Boolean = true,
    modifier: Modifier = Modifier,
) {
    var text by remember { mutableStateOf("") }
    var attachments by remember { mutableStateOf(emptyList<ComposerAttachment>()) }
    LaunchedEffect(pendingAttachment) {
        pendingAttachment?.let {
            if (it !in attachments) attachments = attachments + it
            onPendingAttachmentConsumed()
        }
    }
    androidx.compose.runtime.LaunchedEffect(insertMention) {
        insertMention?.let {
            val mention = "@$it "
            if (!text.contains(mention)) text += mention
            onInsertMentionConsumed()
        }
    }
    Column(modifier.fillMaxWidth().padding(8.dp)) {
        if (replyingTo != null) {
            Row {
                Text(if (isIndonesian) "Membalas pesan…" else "Replying to message…", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onCancelReply) { Text(if (isIndonesian) "Batal" else "Cancel") }
            }
        }
        if (attachments.isNotEmpty()) {
            attachments.forEach { attachment ->
                Text(
                    (if (isIndonesian) "Terlampir: " else "Attached: ") +
                        (attachment.displayName?.takeIf { it.isNotBlank() } ?: attachment.kind.name),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        if (quickMentions.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                quickMentions.forEach { token ->
                    AssistChip(
                        onClick = {
                            val prefix = if (text.isBlank() || text.endsWith(" ")) text else "$text "
                            text = "$prefix$token "
                        },
                        label = { Text(token) },
                    )
                }
            }
        }
        Row {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(if (isIndonesian) "Pesan… @ai, @NamaAgen, @all" else "Message… @ai, @AgentName, @all") },
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = {
                    onSend(text, attachments)
                    text = ""
                    attachments = emptyList()
                },
                enabled = text.isNotBlank() || attachments.isNotEmpty(),
                modifier = Modifier.padding(start = 8.dp),
            ) { Text(if (isIndonesian) "Kirim" else "Send") }
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            TextButton(onClick = onAttachFile) { Text("📎 File", maxLines = 1) }
            TextButton(onClick = onAttachTicket) { Text(if (isIndonesian) "🎫 Tiket" else "🎫 Ticket", maxLines = 1) }
            // Smart Switch (v1.2 item 6): @-mention the agent with the
            // most remaining quota. The pick + its reason are shown as
            // a notice above the tabs by the ViewModel.
            onSmartSwitch?.let { switch ->
                TextButton(onClick = switch) { Text("⚡ Smart Switch", maxLines = 1) }
            }
            // v1 bug (docs/10 §4.1): + Task with blank text added an empty
            // "Attached:" row. Disabled until there is draft text to turn
            // into a task, and guarded in the click handler too.
            TextButton(
                onClick = {
                    if (text.isNotBlank()) {
                        attachments = attachments + ComposerAttachment(AttachmentKind.TASK, displayName = text.take(80))
                    }
                },
                enabled = text.isNotBlank(),
            ) { Text(if (isIndonesian) "+ Tugas" else "+ Task", maxLines = 1) }
        }
    }
}
