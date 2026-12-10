package com.bubu.agentworkspace.ui.office

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bubu.agentworkspace.domain.usecase.MentionParser

/**
 * Office screen (docs/04 §1): sidebar + Chat / Tasks tabs.
 * The sidebar is hidden on narrow screens in the real app (the caller
 * decides); this composable lays out sidebar + content side by side.
 */
@Composable
fun OfficeScreen(
    viewModel: OfficeViewModel,
    members: List<MentionParser.RoomMember>,
    onCreateChannel: () -> Unit,
    onAttachFile: () -> Unit,
    onAttachTicket: () -> Unit,
    onOpenAgentDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsState()
    var tab by remember { mutableIntStateOf(0) }
    val selected = state.channels.firstOrNull { it.id == state.selectedChannelId }
    Row(modifier.fillMaxSize()) {
        ChannelSidebar(
            channels = state.channels,
            selectedChannelId = state.selectedChannelId,
            canCreateChannel = viewModel.canCreateChannel(),
            onSelectChannel = { viewModel.selectChannel(it) },
            onCreateChannel = onCreateChannel,
        )
        Column(Modifier.weight(1f).padding(8.dp)) {
            state.error?.let { Text(it) }
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Chat") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Tasks") })
            }
            when (tab) {
                0 -> Column(Modifier.weight(1f)) {
                    ChatMessageList(
                        messages = state.messages,
                        onReply = { viewModel.startReply(it) },
                        onJumpToQuoted = { /* scroll-to is handled by the caller in the full app */ },
                        onAck = { viewModel.ackMessage(it) },
                        modifier = Modifier.weight(1f),
                    )
                    StickyComposer(
                        replyingTo = state.replyToId,
                        onCancelReply = { viewModel.cancelReply() },
                        onSend = { body, attachments ->
                            viewModel.sendMessage(body, members, selected?.coManagerAgentId, attachments)
                        },
                        onAttachFile = onAttachFile,
                        onAttachTicket = onAttachTicket,
                    )
                }
                1 -> TaskBoardScreen(
                    tickets = state.tickets,
                    onMoveTicket = { ticket, to -> viewModel.moveTicket(ticket, to) },
                    onOpenAgent = onOpenAgentDetail,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
