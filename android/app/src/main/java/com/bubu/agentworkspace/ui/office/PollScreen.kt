package com.bubu.agentworkspace.ui.office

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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bubu.agentworkspace.data.local.entity.PollEntity
import com.bubu.agentworkspace.domain.model.Agent
import com.bubu.agentworkspace.domain.model.PollStatus
import com.bubu.agentworkspace.domain.model.tallyVotes
import com.bubu.agentworkspace.ui.wallpaper.translucentCardColors

/**
 * Polls tab (v1.2, Group B item 11): create a poll (question + 2–5
 * options, optional close time), vote by tapping an option (one vote
 * per human, changeable until close), ask an agent to vote (its
 * adapter reply "VOTE:<n>" is parsed; no adapter = no vote, never
 * an invented one), and a live tally (counts + percent). Closed
 * polls are read-only.
 */
@Composable
fun PollScreen(
    viewModel: PollViewModel,
    canClose: Boolean,
    isIndonesian: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val polls by viewModel.polls.collectAsState()
    val error by viewModel.error.collectAsState()
    val notice by viewModel.notice.collectAsState()
    val roomId by viewModel.roomId.collectAsState()
    val agents by viewModel.agents.collectAsState()
    val currentUserId by viewModel.currentUserId.collectAsState()

    var question by remember { mutableStateOf("") }
    var optionTexts by remember { mutableStateOf(List(5) { "" }) }
    var closesInHours by remember { mutableStateOf("") }

  Box(modifier, contentAlignment = Alignment.TopCenter) {
    LazyColumn(
        Modifier.widthIn(max = 1024.dp).fillMaxWidth().padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Text(if (isIndonesian) "Polling" else "Polls", style = MaterialTheme.typography.titleMedium)
            if (roomId == null) {
                Text(if (isIndonesian) "Belum ada channel dipilih — pilih channel dulu." else "No channel selected — pick a channel first.", style = MaterialTheme.typography.bodyMedium)
            }
            error?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            notice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            OutlinedTextField(
                value = question,
                onValueChange = { question = it },
                label = { Text(if (isIndonesian) "Pertanyaan" else "Question") },
                modifier = Modifier.fillMaxWidth(),
            )
            optionTexts.forEachIndexed { index, option ->
                OutlinedTextField(
                    value = option,
                    onValueChange = { value ->
                        optionTexts = optionTexts.toMutableList().also { it[index] = value }
                    },
                    label = { Text("${if (isIndonesian) "Pilihan" else "Option"} ${index + 1}" + if (index < 2) " *" else if (isIndonesian) " (opsional)" else " (optional)") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            OutlinedTextField(
                value = closesInHours,
                onValueChange = { closesInHours = it },
                label = { Text(if (isIndonesian) "Tutup dalam … jam (opsional)" else "Closes in … hours (optional)") },
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    viewModel.createPoll(question, optionTexts, closesInHours)
                    question = ""
                    optionTexts = List(5) { "" }
                    closesInHours = ""
                },
                enabled = roomId != null && question.isNotBlank(),
            ) { Text(if (isIndonesian) "Buat polling" else "Create poll") }
        }
        if (polls.isEmpty()) {
            item { Text(if (isIndonesian) "Belum ada polling di channel ini." else "No polls yet in this channel.", style = MaterialTheme.typography.bodyMedium) }
        }
        items(polls, key = { it.id }) { poll ->
            PollCard(
                poll = poll,
                agents = agents,
                currentUserId = currentUserId,
                canClose = canClose,
                viewModel = viewModel,
                isIndonesian = isIndonesian,
            )
        }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PollCard(
    poll: PollEntity,
    agents: List<Agent>,
    currentUserId: String,
    canClose: Boolean,
    viewModel: PollViewModel,
    isIndonesian: Boolean = true,
) {
    val votes by viewModel.votesForPoll(poll.id).collectAsState(initial = emptyList())
    val options = poll.options()
    // Tally from the vote rows (mapped to the domain model at the boundary).
    val tally = tallyVotes(
        votes.map {
            com.bubu.agentworkspace.domain.model.PollVote(
                pollId = it.pollId, voterId = it.voterId, voterType = it.voterType,
                optionIndex = it.optionIndex, votedAtMillis = it.votedAtMillis,
            )
        },
        options.size,
    )
    val closed = poll.status == PollStatus.CLOSED.name ||
        (poll.closesAtMillis != null && System.currentTimeMillis() >= poll.closesAtMillis)
    val myVote = votes.firstOrNull { it.voterId == currentUserId && it.voterType == "human" }?.optionIndex
    var askAgentId by remember { mutableStateOf<String?>(null) }
    var askExpanded by remember { mutableStateOf(false) }

    Card(Modifier.fillMaxWidth(), colors = translucentCardColors()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(poll.question, style = MaterialTheme.typography.titleSmall)
            Text(
                (if (closed) if (isIndonesian) "Ditutup" else "Closed" else if (isIndonesian) "Terbuka" else "Open") +
                    (poll.closesAtMillis?.let {
                        " • ${if (isIndonesian) "tutup" else "closes"} " +
                            java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it))
                    } ?: ""),
                style = MaterialTheme.typography.bodySmall,
            )
            options.forEachIndexed { index, option ->
                val count = tally.counts.getOrNull(index) ?: 0
                Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${index + 1}. $option — $count ${if (isIndonesian) "suara" else if (count == 1) "vote" else "votes"} (${tally.percent(index)}%)",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        if (!closed) {
                            TextButton(onClick = { viewModel.vote(poll, index) }) {
                                Text(if (myVote == index) if (isIndonesian) "✓ Sudah memilih" else "✓ Voted" else if (isIndonesian) "Pilih" else "Vote")
                            }
                        }
                    }
                    LinearProgressIndicator(
                        progress = { (tally.percent(index) / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            val agentVotes = votes.filter { it.voterType == "agent" }
            if (agentVotes.isNotEmpty()) {
                Text(
                    (if (isIndonesian) "Suara agen: " else "Agent votes: ") + agentVotes.joinToString(", ") { vote ->
                        val name = agents.firstOrNull { it.id == vote.voterId }?.name ?: vote.voterId.take(8)
                        "$name → ${vote.optionIndex + 1}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text("${if (isIndonesian) "Total suara" else "Total votes"}: ${tally.total}", style = MaterialTheme.typography.bodySmall)
            if (!closed) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ExposedDropdownMenuBox(expanded = askExpanded, onExpandedChange = { askExpanded = it }) {
                        OutlinedTextField(
                            value = agents.firstOrNull { it.id == askAgentId }?.name ?: "",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(if (isIndonesian) "Minta agen memilih" else "Ask agent to vote") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(askExpanded) },
                            modifier = Modifier.menuAnchor().weight(1f),
                        )
                        ExposedDropdownMenu(expanded = askExpanded, onDismissRequest = { askExpanded = false }) {
                            agents.forEach { agent ->
                                DropdownMenuItem(
                                    text = { Text(agent.name) },
                                    onClick = { askAgentId = agent.id; askExpanded = false },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { askAgentId?.let { viewModel.askAgentToVote(poll, it) } },
                        enabled = askAgentId != null,
                        modifier = Modifier.padding(start = 8.dp),
                    ) { Text(if (isIndonesian) "Minta" else "Ask") }
                }
                if (canClose) {
                    OutlinedButton(onClick = { viewModel.closePoll(poll) }) { Text(if (isIndonesian) "Tutup polling" else "Close poll") }
                }
            }
        }
    }
}
