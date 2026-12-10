package com.bubu.agentworkspace

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.bubu.agentworkspace.data.local.dao.AgentDao
import com.bubu.agentworkspace.data.local.dao.RoomDao
import com.bubu.agentworkspace.data.local.dao.TicketDao
import com.bubu.agentworkspace.data.local.entity.RoomEntity
import com.bubu.agentworkspace.domain.model.Agent
import com.bubu.agentworkspace.domain.model.AgentDetail
import com.bubu.agentworkspace.domain.model.AgentStatus
import com.bubu.agentworkspace.domain.model.AgentUsageSummary
import com.bubu.agentworkspace.domain.model.Provider
import com.bubu.agentworkspace.domain.model.TicketState
import com.bubu.agentworkspace.domain.usecase.KeepAliveUseCase
import com.bubu.agentworkspace.domain.usecase.MonitorUseCase
import com.bubu.agentworkspace.ui.agent.AgentDetailScreen
import com.bubu.agentworkspace.ui.agent.AgentDetailViewModel
import com.bubu.agentworkspace.ui.dashboard.DashboardScreen
import com.bubu.agentworkspace.ui.dashboard.DashboardViewModel
import com.bubu.agentworkspace.ui.monitor.MonitorScreen
import com.bubu.agentworkspace.ui.monitor.MonitorViewModel
import com.bubu.agentworkspace.ui.office.OfficeScreen
import com.bubu.agentworkspace.ui.office.OfficeViewModel
import com.bubu.agentworkspace.ui.session.SessionScreen
import dagger.hilt.android.AndroidEntryPoint
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.launch

/**
 * Single-activity app shell. Bottom navigation: Dashboard (agents),
 * Office (rooms / chat / tasks), Monitor (usage), Session (login +
 * keep-alive). Agent detail is a separate route.
 *
 * Solo mode is the default: everything here reads Room. Remote mode
 * (FastAPI via Tailscale) reuses the same screens with the Remote
 * MonitorApi / Office APIs — that switch is a follow-up, the screens
 * are already built around the same models.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var agentDao: AgentDao
    @Inject lateinit var roomDao: RoomDao
    @Inject lateinit var ticketDao: TicketDao
    @Inject lateinit var keepAliveUseCase: KeepAliveUseCase
    @Inject lateinit var monitorUseCase: MonitorUseCase

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                AppNav(
                    agentDao = agentDao,
                    roomDao = roomDao,
                    ticketDao = ticketDao,
                    keepAliveUseCase = keepAliveUseCase,
                    monitorUseCase = monitorUseCase,
                )
            }
        }
    }
}

private data class NavItem(val route: String, val label: String, val icon: ImageVector)

@Composable
private fun AppNav(
    agentDao: AgentDao,
    roomDao: RoomDao,
    ticketDao: TicketDao,
    keepAliveUseCase: KeepAliveUseCase,
    monitorUseCase: MonitorUseCase,
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showCreateChannel by remember { mutableStateOf(false) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            val backStackEntry by navController.currentBackStackEntryAsState()
            val currentRoute = backStackEntry?.destination?.route
            val items = listOf(
                NavItem("dashboard", "Dashboard", Icons.Filled.Home),
                NavItem("office", "Office", Icons.Filled.List),
                NavItem("monitor", "Monitor", Icons.Filled.Person),
                NavItem("session", "Session", Icons.Filled.Settings),
            )
            NavigationBar {
                items.forEach { item ->
                    NavigationBarItem(
                        selected = currentRoute == item.route,
                        onClick = { navController.navigate(item.route) { launchSingleTop = true } },
                        icon = { Icon(rememberVectorPainter(item.icon), contentDescription = item.label) },
                        label = { Text(item.label) },
                    )
                }
            }
        },
    ) { padding ->
        NavHost(navController, startDestination = "dashboard", Modifier.padding(padding)) {
            composable("dashboard") {
                val vm: DashboardViewModel = hiltViewModel()
                DashboardScreen(
                    viewModel = vm,
                    onOpenAgent = { navController.navigate("agent/$it") },
                    onLogoutAgent = { navController.navigate("session") },
                )
            }
            composable("office") {
                val vm: OfficeViewModel = hiltViewModel()
                OfficeScreen(
                    viewModel = vm,
                    members = emptyList(), // Room members have no Solo DAO yet; unresolved mentions stay plain text.
                    onCreateChannel = { showCreateChannel = true },
                    onAttachFile = { scope.launch { snackbarHostState.showSnackbar("File attach: pick a file in the next iteration") } },
                    onAttachTicket = { scope.launch { snackbarHostState.showSnackbar("Attach ticket: pick a ticket in the next iteration") } },
                    onOpenAgentDetail = { navController.navigate("agent/$it") },
                )
            }
            composable("monitor") {
                val vm: MonitorViewModel = hiltViewModel()
                LaunchedEffect(Unit) { vm.load("all") }
                MonitorScreen(viewModel = vm, roomId = "all")
            }
            composable("session") {
                SessionTab(agentDao = agentDao, keepAliveUseCase = keepAliveUseCase)
            }
            composable("agent/{agentId}") { backStackEntry ->
                val agentId = backStackEntry.arguments?.getString("agentId") ?: ""
                AgentDetailTab(
                    agentId = agentId,
                    agentDao = agentDao,
                    ticketDao = ticketDao,
                    monitorUseCase = monitorUseCase,
                    onTokenUnavailable = { scope.launch { snackbarHostState.showSnackbar("Agent tokens are Remote-mode only") } },
                )
            }
        }
    }

    if (showCreateChannel) {
        CreateChannelDialog(
            onDismiss = { showCreateChannel = false },
            onCreate = { name ->
                scope.launch {
                    roomDao.insert(RoomEntity(id = UUID.randomUUID().toString(), name = name))
                    showCreateChannel = false
                }
            },
        )
    }
}

@Composable
private fun SessionTab(agentDao: AgentDao, keepAliveUseCase: KeepAliveUseCase) {
    val agents by agentDao.allAgents().collectAsState(initial = emptyList())
    val globalEnabled by keepAliveUseCase.globalEnabled().collectAsState(initial = false)
    val globalInterval by keepAliveUseCase.globalIntervalMinutes().collectAsState(initial = 0)
    val scope = rememberCoroutineScope()
    SessionScreen(
        agents = agents.map { it.toDomainAgent() },
        globalEnabled = globalEnabled,
        globalIntervalMinutes = globalInterval,
        onGlobalChange = { enabled, minutes ->
            scope.launch { keepAliveUseCase.setGlobal(enabled, minutes) }
        },
        onPerAgentChange = { agentId, enabled, minutes ->
            scope.launch { keepAliveUseCase.setPerAgent(agentId, enabled, minutes) }
        },
        onLogout = { /* Session logout (clear adapter + Keystore entry) is wired by the caller in the full app; the Session screen documents this. */ },
    )
}

@Composable
private fun AgentDetailTab(
    agentId: String,
    agentDao: AgentDao,
    ticketDao: TicketDao,
    monitorUseCase: MonitorUseCase,
    onTokenUnavailable: () -> Unit,
) {
    val vm: AgentDetailViewModel = hiltViewModel()
    LaunchedEffect(agentId) {
        val entity = agentDao.byId(agentId)
        if (entity == null) {
            vm.loadError("Agent not found")
        } else {
            val agent = entity.toDomainAgent()
            val tickets = ticketDao.forAssignee(agentId)
            val byState = tickets.groupingBy {
                runCatching { TicketState.valueOf(it.state) }.getOrDefault(TicketState.OPEN)
            }.eachCount()
            val usageToday = monitorUseCase.usageFor(agentId, com.bubu.agentworkspace.domain.model.UsageRange.TODAY)
            val usage7d = monitorUseCase.usageFor(agentId, com.bubu.agentworkspace.domain.model.UsageRange.LAST_7_DAYS)
            vm.load(
                AgentDetail(
                    agent = agent,
                    isOnline = vm.isOnline(agent.lastSeenAtMillis),
                    assignedChannels = emptyList(), // channels come from RoomMember rows (Remote) — Solo has no member DAO yet
                    ticketsByState = byState,
                    ticketsCompleted = byState[TicketState.DONE] ?: 0,
                    ticketsInReview = byState[TicketState.REVIEW] ?: 0,
                    ticketsBlocked = byState[TicketState.BLOCKED] ?: 0,
                    avgResponseMillis = usage7d.avgResponseMillis.takeIf { usage7d.apiCalls > 0 },
                    avgOpenToDoneMillis = null, // needs ticket history timestamps — not stored yet
                    usageToday = AgentUsageSummary(usageToday.messagesSent, usageToday.messagesReceived, usageToday.tokensIn, usageToday.tokensOut, usageToday.apiCalls, usageToday.errors),
                    usage7d = AgentUsageSummary(usage7d.messagesSent, usage7d.messagesReceived, usage7d.tokensIn, usage7d.tokensOut, usage7d.apiCalls, usage7d.errors),
                    recentActivity = emptyList(), // no Solo audit table yet — not invented
                    hasServerToken = false, // Solo agents have no server token
                    webhookUrl = entity.webhookUrl,
                    canSelfApprove = entity.canSelfApprove,
                ),
            )
        }
    }
    AgentDetailScreen(
        viewModel = vm,
        isRemoteMode = false,
        onIssueToken = { onTokenUnavailable() },
        onRevokeToken = { onTokenUnavailable() },
    )
}

private fun com.bubu.agentworkspace.data.local.entity.AgentEntity.toDomainAgent(): Agent =
    Agent(
        id = id,
        name = name,
        emailOrId = emailOrId,
        provider = runCatching { Provider.valueOf(provider) }.getOrDefault(Provider.CUSTOM),
        status = runCatching { AgentStatus.valueOf(status) }.getOrDefault(AgentStatus.OFFLINE),
        quotaLimit = quotaLimit,
        quotaUsed = quotaUsed,
        quotaResetsAtMillis = quotaResetsAtMillis,
        lastSeenAtMillis = lastSeenAtMillis,
    )

@Composable
private fun CreateChannelDialog(onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Channel") },
        text = {
            Column {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Channel name") })
            }
        },
        confirmButton = {
            TextButton(onClick = { if (name.isNotBlank()) onCreate(name.trim()) }, enabled = name.isNotBlank()) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
