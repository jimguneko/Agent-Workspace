package com.bubu.agentworkspace.ui.office

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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

/**
 * Chat bubbles with inline quoted replies + @mention chips (docs/04 §1.2–1.3).
 * The quoted bubble shows author + truncated text; tapping it calls
 * [onJumpToQuoted] with the quoted message id.
 */
@Composable
fun ChatMessageList(
    messages: List<ChatMessage>,
    onReply: (String) -> Unit,
    onJumpToQuoted: (String) -> Unit,
    onAck: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier) {
        items(messages, key = { it.id }) { message ->
            ChatBubble(message, onReply, onJumpToQuoted, onAck)
        }
    }
}

@Composable
fun ChatBubble(
    message: ChatMessage,
    onReply: (String) -> Unit,
    onJumpToQuoted: (String) -> Unit,
    onAck: (String) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (message.senderType == "system")
                MaterialTheme.colorScheme.surfaceVariant
            else MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(Modifier.padding(10.dp)) {
            Text("${message.senderName} • ${message.senderType}", style = MaterialTheme.typography.labelMedium)
            message.replyTo?.let { quoted ->
                Card(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                        .clickable { onJumpToQuoted(quoted.messageId) },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Column(Modifier.padding(8.dp)) {
                        Text(quoted.authorName, style = MaterialTheme.typography.labelSmall)
                        Text(quoted.text.take(200), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(message.body)
            if (message.mentions.isNotEmpty()) {
                Row(Modifier.padding(top = 6.dp)) {
                    message.mentions.forEach { mention ->
                        MentionChip(mention)
                    }
                }
            }
            if (message.attachments.isNotEmpty()) {
                message.attachments.forEach { attachment ->
                    Text(
                        when (attachment.kind) {
                            AttachmentKind.FILE -> "📎 ${attachment.displayName?.takeIf { it.isNotBlank() } ?: "file"}"
                            AttachmentKind.TICKET -> "🎫 Ticket: ${attachment.displayName?.takeIf { it.isNotBlank() } ?: attachment.ref}"
                            AttachmentKind.TASK -> "✅ Task: ${attachment.displayName?.takeIf { it.isNotBlank() } ?: "Task"}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            Row {
                TextButton(onClick = { onReply(message.id) }) { Text("Reply") }
                TextButton(onClick = { onAck(message.id) }) { Text("Ack") }
            }
        }
    }
}

/** Dynamic @mention chip: @name(role) — role from the agent's role prompt. */
@Composable
fun MentionChip(mention: MentionTarget) {
    AssistChip(
        onClick = {},
        label = {
            Text("@" + mention.displayName + (mention.role?.let { " ($it)" } ?: ""))
        },
    )
}

/**
 * Sticky composer (docs/04 §1.4): text input + Send + attachment actions.
 * File = generic file (max 20 MB, enforced in the ViewModel), Ticket =
 * attach an existing ticket, + Task = create a ticket from the draft.
 * Attachments are passed by reference only — never base64 inline.
 *
 * v1.1 (docs/11): [pendingAttachment] is a file/ticket picked outside
 * the composer (SAF file picker / ticket picker); it is consumed once
 * via [onPendingAttachmentConsumed]. + Task is disabled while the
 * message text is blank — v1 added an empty "Attached:" row for it.
 */
@Composable
fun StickyComposer(
    replyingTo: String?,
    onCancelReply: () -> Unit,
    onSend: (String, List<ComposerAttachment>) -> Unit,
    onAttachFile: () -> Unit,
    onAttachTicket: () -> Unit,
    pendingAttachment: ComposerAttachment? = null,
    onPendingAttachmentConsumed: () -> Unit = {},
    /** Smart Switch (v1.2 item 6): null = no button (callers that do not have agents). */
    onSmartSwitch: (() -> Unit)? = null,
    /** Agent NAME to @-mention into the text (set by Smart Switch); consumed once. */
    insertMention: String? = null,
    onInsertMentionConsumed: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var text by remember { mutableStateOf("") }
    var attachments by remember { mutableStateOf(emptyList<ComposerAttachment>()) }
    androidx.compose.runtime.LaunchedEffect(pendingAttachment) {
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
                Text("Replying…", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onCancelReply) { Text("Cancel") }
            }
        }
        if (attachments.isNotEmpty()) {
            attachments.forEach { attachment ->
                Text(
                    "Attached: ${attachment.displayName?.takeIf { it.isNotBlank() } ?: attachment.kind.name}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Row {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Message…  @name, @ai, @all") },
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = {
                    onSend(text, attachments)
                    text = ""
                    attachments = emptyList()
                },
                modifier = Modifier.padding(start = 8.dp),
            ) { Text("Send") }
        }
        Row {
            TextButton(onClick = onAttachFile) { Text("📎 File") }
            TextButton(onClick = onAttachTicket) { Text("🎫 Ticket") }
            // Smart Switch (v1.2 item 6): @-mention the agent with the
            // most remaining quota. The pick + its reason are shown as
            // a notice above the tabs by the ViewModel.
            onSmartSwitch?.let { switch ->
                TextButton(onClick = switch) { Text("⚡ Smart Switch") }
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
            ) { Text("+ Task") }
        }
    }
}
