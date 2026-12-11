package com.bubu.agentworkspace

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricPrompt
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.bubu.agentworkspace.data.local.dao.AgentDao
import com.bubu.agentworkspace.data.local.dao.AuditLogDao
import com.bubu.agentworkspace.data.local.dao.RoomDao
import com.bubu.agentworkspace.data.local.dao.TicketDao
import com.bubu.agentworkspace.data.local.entity.RoomEntity
import com.bubu.agentworkspace.di.AdapterRegistry
import com.bubu.agentworkspace.domain.model.Agent
import com.bubu.agentworkspace.domain.model.AgentDetail
import com.bubu.agentworkspace.domain.model.AgentStatus
import com.bubu.agentworkspace.domain.model.AgentUsageSummary
import com.bubu.agentworkspace.domain.model.AttachmentKind
import com.bubu.agentworkspace.domain.model.ChannelType
import com.bubu.agentworkspace.domain.model.ComposerAttachment
import com.bubu.agentworkspace.domain.model.OfficeChannel
import com.bubu.agentworkspace.domain.model.Provider
import com.bubu.agentworkspace.domain.model.Role
import com.bubu.agentworkspace.domain.model.TicketState
import com.bubu.agentworkspace.domain.usecase.AuditLogger
import com.bubu.agentworkspace.domain.usecase.KeepAliveUseCase
import com.bubu.agentworkspace.domain.usecase.MonitorUseCase
import com.bubu.agentworkspace.domain.usecase.WorkingTracker
import com.bubu.agentworkspace.security.ApiKeyStore
import com.bubu.agentworkspace.security.AppLockManager
import com.bubu.agentworkspace.security.AppLockState
import com.bubu.agentworkspace.security.LockMethod
import com.bubu.agentworkspace.security.StoragePermissions
import com.bubu.agentworkspace.ui.agent.AgentDetailScreen
import com.bubu.agentworkspace.ui.agent.AgentDetailViewModel
import com.bubu.agentworkspace.ui.dashboard.DashboardScreen
import com.bubu.agentworkspace.ui.dashboard.DashboardViewModel
import com.bubu.agentworkspace.ui.lock.AppLockScreen
import com.bubu.agentworkspace.ui.lock.LockSetupScreen
import com.bubu.agentworkspace.ui.lock.PinCreateForm
import com.bubu.agentworkspace.ui.monitor.MonitorScreen
import com.bubu.agentworkspace.ui.monitor.MonitorViewModel
import com.bubu.agentworkspace.ui.office.OfficeScreen
import com.bubu.agentworkspace.ui.office.OfficeViewModel
import com.bubu.agentworkspace.ui.session.SessionScreen
import com.bubu.agentworkspace.ui.settings.LanguageSettings
import com.bubu.agentworkspace.ui.settings.NotebookScreen
import com.bubu.agentworkspace.ui.settings.NotebookViewModel
import com.bubu.agentworkspace.ui.settings.SettingsScreen
import com.bubu.agentworkspace.ui.settings.SettingsViewModel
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
 *
 * v1.1 (docs/11):
 * - App lock gate: [AppLockGate] shows the lock/setup screens BEFORE
 *   any app content on cold start, and re-locks after 60 s in
 *   background. FragmentActivity (not ComponentActivity) because
 *   BiometricPrompt requires it.
 * - File attach: real SAF picker (OpenDocument) with a per-version
 *   storage permission request (Android 12 and below only).
 */
@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject lateinit var agentDao: AgentDao
    @Inject lateinit var roomDao: RoomDao
    @Inject lateinit var ticketDao: TicketDao
    @Inject lateinit var auditLogDao: AuditLogDao
    @Inject lateinit var workingTracker: WorkingTracker
    @Inject lateinit var auditLogger: AuditLogger
    @Inject lateinit var keepAliveUseCase: KeepAliveUseCase
    @Inject lateinit var monitorUseCase: MonitorUseCase
    @Inject lateinit var adapterRegistry: AdapterRegistry
    @Inject lateinit var apiKeyStore: ApiKeyStore
    @Inject lateinit var dataStore: DataStore<Preferences>

    private lateinit var appLock: AppLockManager
    private lateinit var biometricPrompt: BiometricPrompt
    private var biometricCallback: ((Boolean) -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appLock = AppLockManager(dataStore)
        biometricPrompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    biometricCallback?.invoke(true)
                    biometricCallback = null
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    // Includes user cancel and lockout — the UI offers retry.
                    biometricCallback?.invoke(false)
                    biometricCallback = null
                }
                // onAuthenticationFailed: the prompt stays open, the user
                // retries inside it — no callback needed.
            },
        )
        setContent {
            MaterialTheme {
                // Language (v1.2 Group C item 16): apply the stored
                // preference on every start and whenever it changes.
                val language by LanguageSettings.languageFlow(dataStore)
                    .collectAsState(initial = LanguageSettings.SYSTEM)
                LaunchedEffect(language) { LanguageSettings.apply(language) }
                AppLockGate(
                    appLock = appLock,
                    onRequestBiometric = ::requestBiometricAuth,
                    agentDao = agentDao,
                    roomDao = roomDao,
                    ticketDao = ticketDao,
                    auditLogDao = auditLogDao,
                    workingTracker = workingTracker,
                    auditLogger = auditLogger,
                    keepAliveUseCase = keepAliveUseCase,
                    monitorUseCase = monitorUseCase,
                    adapterRegistry = adapterRegistry,
                    apiKeyStore = apiKeyStore,
                )
            }
        }
    }

    /**
     * Shows the system biometric prompt. Fingerprint / face, falling
     * back to the device PIN / pattern / password (DEVICE_CREDENTIAL).
     * With DEVICE_CREDENTIAL allowed, no negative button may be set.
     */
    fun requestBiometricAuth(onResult: (Boolean) -> Unit) {
        biometricCallback = onResult
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Agent Workspace")
            .setSubtitle("Use your fingerprint, face, or device PIN / pattern / password")
            .setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)
            .build()
        biometricPrompt.authenticate(info)
    }
}

private enum class Gate { Loading, Setup, Locked, Unlocked }

/** Overlays shown on top of the app (Session screen lock actions). */
private enum class LockOverlay {
    None, Setup, VerifyDisable, VerifyChangePin, ChangePinForm, VerifyToBiometric, VerifyToPin
}

@Composable
private fun AppLockGate(
    appLock: AppLockManager,
    onRequestBiometric: ((Boolean) -> Unit) -> Unit,
    agentDao: AgentDao,
    roomDao: RoomDao,
    ticketDao: TicketDao,
    auditLogDao: AuditLogDao,
    workingTracker: WorkingTracker,
    auditLogger: AuditLogger,
    keepAliveUseCase: KeepAliveUseCase,
    monitorUseCase: MonitorUseCase,
    adapterRegistry: AdapterRegistry,
    apiKeyStore: ApiKeyStore,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lockState by appLock.state.collectAsState(initial = null)
    val biometricAvailable = remember { AppLockManager.isBiometricAvailable(context) }
    var sessionUnlocked by remember { mutableStateOf(false) }
    var overlay by remember { mutableStateOf(LockOverlay.None) }

    // Re-lock after 60 s in background (docs/11). The observer reads
    // the latest values via rememberUpdatedState so it never goes stale.
    val unlockedRef = rememberUpdatedState(sessionUnlocked)
    val lockEnabledRef = rememberUpdatedState(lockState?.enabled == true)
    val lifecycleOwner = LocalLifecycleOwner.current
    var backgroundedAt by remember { mutableStateOf(0L) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> backgroundedAt = System.currentTimeMillis()
                Lifecycle.Event.ON_RESUME -> {
                    if (unlockedRef.value && lockEnabledRef.value && backgroundedAt > 0L &&
                        System.currentTimeMillis() - backgroundedAt > AppLockManager.BACKGROUND_RELOCK_MILLIS
                    ) {
                        sessionUnlocked = false
                    }
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Capture into a local val: smart-cast on the delegated `lockState`
    // property is impossible (it re-reads the State on every access).
    val currentLock = lockState
    val gate = when {
        currentLock == null -> Gate.Loading
        sessionUnlocked -> Gate.Unlocked
        !currentLock.isSetup -> Gate.Setup
        currentLock.enabled -> Gate.Locked
        else -> Gate.Unlocked
    }

    Box(Modifier.fillMaxSize()) {
        when (gate) {
            Gate.Loading -> Box(Modifier.fillMaxSize()) { Text("Loading…", Modifier.padding(24.dp)) }
            Gate.Setup -> LockSetupScreen(
                biometricAvailable = biometricAvailable,
                onUseBiometric = {
                    scope.launch { appLock.enableBiometric(); sessionUnlocked = true }
                },
                onPinCreated = { pin ->
                    scope.launch { if (appLock.setPin(pin)) sessionUnlocked = true }
                },
                onSkip = { scope.launch { appLock.markSetupSkipped() } },
            )
            Gate.Locked -> AppLockScreen(
                method = lockState?.method ?: LockMethod.PIN,
                onRequestBiometric = onRequestBiometric,
                manager = appLock,
                onUnlocked = { sessionUnlocked = true },
            )
            Gate.Unlocked -> AppNav(
                agentDao = agentDao,
                roomDao = roomDao,
                ticketDao = ticketDao,
                auditLogDao = auditLogDao,
                workingTracker = workingTracker,
                auditLogger = auditLogger,
                keepAliveUseCase = keepAliveUseCase,
                monitorUseCase = monitorUseCase,
                adapterRegistry = adapterRegistry,
                apiKeyStore = apiKeyStore,
                lockState = lockState,
                biometricAvailable = biometricAvailable,
                onLockOverlayChange = { overlay = it },
            )
        }

        // Lock overlays (from the Session screen) sit on top of the app.
        if (gate == Gate.Unlocked) {
            when (overlay) {
                LockOverlay.None -> {}
                LockOverlay.Setup -> Surface(Modifier.fillMaxSize()) {
                    LockSetupScreen(
                        biometricAvailable = biometricAvailable,
                        onUseBiometric = {
                            scope.launch { appLock.enableBiometric(); overlay = LockOverlay.None }
                        },
                        onPinCreated = { pin ->
                            scope.launch { if (appLock.setPin(pin)) overlay = LockOverlay.None }
                        },
                        onSkip = { overlay = LockOverlay.None },
                    )
                }
                LockOverlay.VerifyDisable -> Surface(Modifier.fillMaxSize()) {
                    AppLockScreen(
                        method = lockState?.method ?: LockMethod.PIN,
                        onRequestBiometric = onRequestBiometric,
                        manager = appLock,
                        onUnlocked = { scope.launch { appLock.disable(); overlay = LockOverlay.None } },
                        onCancel = { overlay = LockOverlay.None },
                    )
                }
                LockOverlay.VerifyChangePin -> Surface(Modifier.fillMaxSize()) {
                    AppLockScreen(
                        method = lockState?.method ?: LockMethod.PIN,
                        onRequestBiometric = onRequestBiometric,
                        manager = appLock,
                        onUnlocked = { overlay = LockOverlay.ChangePinForm },
                        onCancel = { overlay = LockOverlay.None },
                    )
                }
                LockOverlay.ChangePinForm -> Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().padding(24.dp)) {
                        PinCreateForm(
                            title = "Set a new app PIN",
                            onPinCreated = { pin ->
                                scope.launch { appLock.setPin(pin); overlay = LockOverlay.None }
                            },
                            onCancel = { overlay = LockOverlay.None },
                        )
                    }
                }
                LockOverlay.VerifyToBiometric -> Surface(Modifier.fillMaxSize()) {
                    AppLockScreen(
                        method = lockState?.method ?: LockMethod.PIN,
                        onRequestBiometric = onRequestBiometric,
                        manager = appLock,
                        onUnlocked = { scope.launch { appLock.enableBiometric(); overlay = LockOverlay.None } },
                        onCancel = { overlay = LockOverlay.None },
                    )
                }
                LockOverlay.VerifyToPin -> Surface(Modifier.fillMaxSize()) {
                    AppLockScreen(
                        method = lockState?.method ?: LockMethod.PIN,
                        onRequestBiometric = onRequestBiometric,
                        manager = appLock,
                        onUnlocked = { overlay = LockOverlay.ChangePinForm },
                        onCancel = { overlay = LockOverlay.None },
                    )
                }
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
    auditLogDao: AuditLogDao,
    workingTracker: WorkingTracker,
    auditLogger: AuditLogger,
    keepAliveUseCase: KeepAliveUseCase,
    monitorUseCase: MonitorUseCase,
    adapterRegistry: AdapterRegistry,
    apiKeyStore: ApiKeyStore,
    lockState: AppLockState?,
    biometricAvailable: Boolean,
    onLockOverlayChange: (LockOverlay) -> Unit,
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showCreateChannel by remember { mutableStateOf(false) }
    var pendingAttachment by remember { mutableStateOf<ComposerAttachment?>(null) }

    // Real file picker (docs/11): SAF OpenDocument — the user picks one
    // file from Android storage. The URI is kept by reference only
    // (never base64), with a persistable read grant; 20 MB max.
    val pickFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            } catch (_: SecurityException) {
                // A one-off read grant is enough to attach; the
                // persistable grant is a bonus, not a requirement.
            }
            val (name, size) = resolveFileInfo(context, uri)
            if (size != null && size > ComposerAttachment.MAX_FILE_BYTES) {
                snackbarHostState.showSnackbar("File is larger than 20 MB.")
            } else {
                pendingAttachment = ComposerAttachment(
                    kind = AttachmentKind.FILE,
                    ref = uri.toString(),
                    displayName = name,
                    sizeBytes = size,
                )
            }
        }
    }
    val storagePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        if (grants.values.any { it }) {
            if (StoragePermissions.isPartialPhotoAccess(grants)) {
                scope.launch {
                    snackbarHostState.showSnackbar(
                        "Only selected photos are accessible — the file picker still lets you choose any single file.",
                    )
                }
            }
            pickFileLauncher.launch(arrayOf("*/*"))
        } else {
            scope.launch {
                snackbarHostState.showSnackbar(
                    "Storage permission denied — file attach needs it on Android 12 and below.",
                )
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            val backStackEntry by navController.currentBackStackEntryAsState()
            val currentRoute = backStackEntry?.destination?.route
            val items = listOf(
                NavItem("dashboard", stringResource(R.string.nav_dashboard), Icons.Filled.Home),
                NavItem("office", stringResource(R.string.nav_office), Icons.Filled.List),
                NavItem("monitor", stringResource(R.string.nav_monitor), Icons.Filled.Person),
                NavItem("session", stringResource(R.string.nav_session), Icons.Filled.Lock),
                NavItem("settings", stringResource(R.string.nav_settings), Icons.Filled.Settings),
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
                // Solo owner is admin (audit v1.1 fix #2): without this
                // the + Channel button stays hidden (role defaults to
                // MEMBER) and Office is unusable on a fresh install.
                LaunchedEffect(Unit) { vm.setIdentity("owner", Role.ADMIN) }
                OfficeScreen(
                    viewModel = vm,
                    members = emptyList(), // Room members have no Solo DAO yet; unresolved mentions stay plain text.
                    onCreateChannel = { showCreateChannel = true },
                    onAttachFile = {
                        // Android 12 and below: ask for the legacy read
                        // permission first. Android 13+: the SAF picker
                        // needs no permission at all (docs/11).
                        if (StoragePermissions.needsRuntimeRequestBeforePicker() &&
                            !StoragePermissions.hasLegacyReadPermission(context)
                        ) {
                            storagePermLauncher.launch(StoragePermissions.requiredPermissions())
                        } else {
                            pickFileLauncher.launch(arrayOf("*/*"))
                        }
                    },
                    // Reached only when there are no tickets at all —
                    // OfficeScreen shows its own ticket picker otherwise.
                    onAttachTicket = { scope.launch { snackbarHostState.showSnackbar("No tickets yet — create a task first.") } },
                    onOpenAgentDetail = { navController.navigate("agent/$it") },
                    pendingAttachment = pendingAttachment,
                    onPendingAttachmentConsumed = { pendingAttachment = null },
                )
            }
            composable("monitor") {
                val vm: MonitorViewModel = hiltViewModel()
                LaunchedEffect(Unit) { vm.load("all") }
                MonitorScreen(viewModel = vm, roomId = "all")
            }
            composable("session") {
                SessionTab(
                    agentDao = agentDao,
                    keepAliveUseCase = keepAliveUseCase,
                    adapterRegistry = adapterRegistry,
                    apiKeyStore = apiKeyStore,
                    onShowSnackbar = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                    lockState = lockState,
                    biometricAvailable = biometricAvailable,
                    onLockOverlayChange = onLockOverlayChange,
                )
            }
            composable("settings") {
                val vm: SettingsViewModel = hiltViewModel()
                SettingsScreen(
                    viewModel = vm,
                    onOpenNotebook = { navController.navigate("settings/notebook") },
                    onOpenSession = { navController.navigate("session") },
                )
            }
            composable("settings/notebook") {
                val vm: NotebookViewModel = hiltViewModel()
                LaunchedEffect(Unit) { vm.load() }
                NotebookScreen(viewModel = vm)
            }
            composable("agent/{agentId}") { backStackEntry ->
                val agentId = backStackEntry.arguments?.getString("agentId") ?: ""
                AgentDetailTab(
                    agentId = agentId,
                    agentDao = agentDao,
                    roomDao = roomDao,
                    ticketDao = ticketDao,
                    auditLogDao = auditLogDao,
                    workingTracker = workingTracker,
                    auditLogger = auditLogger,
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

/** Display name + size of a SAF-picked file, via ContentResolver. */
private fun resolveFileInfo(context: Context, uri: Uri): Pair<String?, Long?> {
    context.contentResolver.query(
        uri,
        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
        null, null, null,
    )?.use { cursor ->
        if (cursor.moveToFirst()) {
            val name = cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
            val size = if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) cursor.getLong(sizeIndex) else null
            return name to size
        }
    }
    return null to null
}

@Composable
private fun SessionTab(
    agentDao: AgentDao,
    keepAliveUseCase: KeepAliveUseCase,
    adapterRegistry: AdapterRegistry,
    apiKeyStore: ApiKeyStore,
    onShowSnackbar: (String) -> Unit,
    lockState: AppLockState?,
    biometricAvailable: Boolean,
    onLockOverlayChange: (LockOverlay) -> Unit,
) {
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
        // Logout session (audit v1.1 fix #1): drop the live adapter and
        // delete the stored API key. The agent row itself stays.
        onLogout = { agentId ->
            scope.launch {
                adapterRegistry.unregister(agentId)
                apiKeyStore.deleteApiKey(agentId)
                onShowSnackbar("Session logged out")
            }
        },
        lockEnabled = lockState?.enabled == true,
        lockMethodLabel = when (lockState?.method) {
            LockMethod.BIOMETRIC -> "Fingerprint / face"
            LockMethod.PIN -> "PIN"
            null -> null
        },
        biometricAvailable = biometricAvailable,
        // Turning the lock OFF requires re-auth (docs/11).
        onLockToggle = { enabled ->
            onLockOverlayChange(if (enabled) LockOverlay.Setup else LockOverlay.VerifyDisable)
        },
        onChangePin = { onLockOverlayChange(LockOverlay.VerifyChangePin) },
        onSwitchToBiometric = { onLockOverlayChange(LockOverlay.VerifyToBiometric) },
        onSwitchToPin = { onLockOverlayChange(LockOverlay.VerifyToPin) },
    )
}

@Composable
private fun AgentDetailTab(
    agentId: String,
    agentDao: AgentDao,
    roomDao: RoomDao,
    ticketDao: TicketDao,
    auditLogDao: AuditLogDao,
    workingTracker: WorkingTracker,
    auditLogger: AuditLogger,
    monitorUseCase: MonitorUseCase,
    onTokenUnavailable: () -> Unit,
) {
    val vm: AgentDetailViewModel = hiltViewModel()
    val scope = rememberCoroutineScope()
    var reloadTick by remember { mutableStateOf(0) }
    val workingIds by workingTracker.working.collectAsState()
    val waitingIds by workingTracker.waiting.collectAsState()
    LaunchedEffect(agentId, reloadTick) {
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
            // Assigned channels (v1.2 item 4), honestly sourced — Solo has
            // no RoomMember DAO, so: rooms the agent co-manages + rooms of
            // tickets assigned to the agent. No membership is invented.
            val allRooms = roomDao.allRoomsOnce()
            val coManaged = allRooms.filter { it.coManagerAgentId == agentId }
            val ticketRooms = tickets.map { it.roomId }.distinct()
                .mapNotNull { roomId -> allRooms.firstOrNull { it.id == roomId } }
            val assignedChannels = (coManaged + ticketRooms).distinctBy { it.id }.map { room ->
                OfficeChannel(
                    id = room.id,
                    name = room.name,
                    channelType = runCatching { ChannelType.valueOf(room.channelType) }
                        .getOrDefault(ChannelType.GENERAL),
                    isDm = room.isDm,
                    coManagerAgentId = room.coManagerAgentId,
                )
            }
            // Recent activity (v1.2 item 4): real Solo audit log, last 10.
            val dateFormat = java.text.DateFormat.getDateTimeInstance()
            val recentActivity = auditLogDao.recentFor(agentId, 10).map { row ->
                val whenText = dateFormat.format(java.util.Date(row.createdAtMillis))
                "${row.action} — ${row.detail.ifBlank { row.targetType }} — $whenText"
            }
            vm.load(
                AgentDetail(
                    agent = agent,
                    isOnline = vm.isOnline(agent.lastSeenAtMillis),
                    assignedChannels = assignedChannels,
                    ticketsByState = byState,
                    ticketsCompleted = byState[TicketState.DONE] ?: 0,
                    ticketsInReview = byState[TicketState.REVIEW] ?: 0,
                    ticketsBlocked = byState[TicketState.BLOCKED] ?: 0,
                    avgResponseMillis = usage7d.avgResponseMillis.takeIf { usage7d.apiCalls > 0 },
                    avgOpenToDoneMillis = ticketDao.avgOpenToDoneMillis(agentId),
                    usageToday = AgentUsageSummary(usageToday.messagesSent, usageToday.messagesReceived, usageToday.tokensIn, usageToday.tokensOut, usageToday.apiCalls, usageToday.errors),
                    usage7d = AgentUsageSummary(usage7d.messagesSent, usage7d.messagesReceived, usage7d.tokensIn, usage7d.tokensOut, usage7d.apiCalls, usage7d.errors),
                    recentActivity = recentActivity,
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
        isWorking = workingIds.contains(agentId),
        isWaiting = waitingIds.containsKey(agentId),
        // Self-approve toggle (v1.2 item 2): Solo owner only, audited.
        onToggleSelfApprove = { allowed ->
            scope.launch {
                agentDao.updateCanSelfApprove(agentId, allowed)
                auditLogger.log("self_approve.changed", "owner", agentId, "agent", if (allowed) "enabled" else "disabled")
                reloadTick++
            }
        },
    )
}

private fun com.bubu.agentworkspace.data.local.entity.AgentEntity.toDomainAgent(): Agent =
    Agent(
        id = id,
        name = name,
        emailOrId = emailOrId,
        provider = runCatching { Provider.valueOf(provider) }.getOrDefault(Provider.CUSTOM),
        status = runCatching { AgentStatus.valueOf(status) }.getOrDefault(AgentStatus.OFFLINE),
        avatarUri = avatarUri,
        rolePrompt = rolePrompt,
        proxyHost = proxyHost,
        proxyPort = proxyPort,
        proxyUsername = proxyUsername,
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
