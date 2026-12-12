package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.PersonOutline
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.ai.BackgroundControlConfig
import com.example.ai.ButlerAiRepository
import com.example.ai.IntegrationsPreferencesStore
import com.example.ai.MarkMultiAgentEngine
import com.example.ai.PrivacyConsentConfig
import com.example.ai.UnifiedAiEngine
import com.example.ai.configureAppCheck
import com.example.ui.components.PrivacyConsentBanner
import com.example.ui.components.PrivacyPolicyDialog
import kotlinx.coroutines.launch
import com.example.alarm.ButlerAlarmScheduler
import com.example.data.ButlerRepository
import com.example.data.EmployeeRepository
import com.example.data.MarkCrmRepository
import com.example.data.local.AppDatabase
import com.example.employee.AutonomousEmployeeEngine
import com.example.model.ApprovalDecisionStatus
import com.example.model.SocialPlatform
import com.example.network.LiveIntelRepository
import com.example.network.MarkConnectorClient
import com.example.network.MarkResearchNetworkClient
import com.example.ui.components.AurelObsidianBackground
import com.example.ui.screens.AurelCoreScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.MarkAiScreen
import com.example.ui.screens.MemoryAndIdentityScreen
import com.example.ui.screens.WakeAlarmScreen
import com.example.ui.theme.AurelTheme
import com.example.ui.theme.DeepAnthracite
import com.example.ui.theme.IceBlue
import com.example.ui.theme.MutedSilver
import com.example.ui.theme.ObsidianBlack
import com.example.viewmodel.ButlerViewModel
import com.example.viewmodel.EmployeeAiContextSnapshot
import com.example.viewmodel.EmployeeViewModel
import com.example.viewmodel.MarkViewModel
import com.example.viewmodel.StreamState
import com.example.voice.AurelVoiceEngine

private enum class AurelTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    CORE("Aurel", Icons.Filled.AutoAwesome, Icons.Outlined.AutoAwesome),
    DASHBOARD("Dashboard", Icons.Filled.Dashboard, Icons.Outlined.Dashboard),
    MARK("Mark AI", Icons.Filled.Hub, Icons.Outlined.Hub),
    ALARM("Sveglia", Icons.Filled.Alarm, Icons.Outlined.Alarm),
    IDENTITY("Identità", Icons.Filled.PersonOutline, Icons.Outlined.PersonOutline)
}

class MainActivity : ComponentActivity() {

    private var pendingWakeAlarm by mutableStateOf<Triple<Int, Int, Boolean>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        configureAppCheck(this, intent)
        handleWakeIntent(intent)

        enableEdgeToEdge()
        setContent {
            AurelTheme {
                AppRoot(
                    pendingWakeAlarm = pendingWakeAlarm,
                    onConsumeWakeAlarm = { pendingWakeAlarm = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        configureAppCheck(this, intent)
        handleWakeIntent(intent)
    }

    private fun handleWakeIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(ButlerAlarmScheduler.EXTRA_WAKE_ALARM_TRIGGERED, false) == true) {
            val hour = intent.getIntExtra(ButlerAlarmScheduler.EXTRA_ALARM_HOUR, 7)
            val minute = intent.getIntExtra(ButlerAlarmScheduler.EXTRA_ALARM_MINUTE, 0)
            val autoBriefing = intent.getBooleanExtra(ButlerAlarmScheduler.EXTRA_AUTO_BRIEFING, true)
            pendingWakeAlarm = Triple(hour, minute, autoBriefing)
            intent.removeExtra(ButlerAlarmScheduler.EXTRA_WAKE_ALARM_TRIGGERED)
        }
    }
}

private const val LOCAL_USER_ID = "local_user"

@Composable
private fun AppRoot(
    pendingWakeAlarm: Triple<Int, Int, Boolean>?,
    onConsumeWakeAlarm: () -> Unit
) {
    MainButlerShell(
        currentUserId = LOCAL_USER_ID,
        userDisplayName = null,
        pendingWakeAlarm = pendingWakeAlarm,
        onConsumeWakeAlarm = onConsumeWakeAlarm
    )
}

@Composable
private fun MainButlerShell(
    currentUserId: String,
    userDisplayName: String?,
    pendingWakeAlarm: Triple<Int, Int, Boolean>?,
    onConsumeWakeAlarm: () -> Unit
) {
    val context = LocalContext.current
    val sharedUnifiedAi = remember(currentUserId) { UnifiedAiEngine(appContext = context.applicationContext) }
    val sharedPrefsStore = remember(context) { IntegrationsPreferencesStore(context.applicationContext) }
    val appScope = rememberCoroutineScope()

    val viewModel: ButlerViewModel = viewModel(
        key = "butler_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val db = AppDatabase.getInstance(app.applicationContext)
                ButlerViewModel(
                    appContext = app.applicationContext,
                    repository = ButlerRepository(db),
                    liveIntel = LiveIntelRepository(),
                    aiRepository = ButlerAiRepository(sharedUnifiedAi),
                    voiceEngine = AurelVoiceEngine(app.applicationContext),
                    currentUserId = currentUserId,
                    userDisplayName = userDisplayName
                )
            }
        }
    )

    val markViewModel: MarkViewModel = viewModel(
        key = "mark_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val db = AppDatabase.getInstance(app.applicationContext)
                MarkViewModel(
                    crmRepo = MarkCrmRepository(db),
                    researchClient = MarkResearchNetworkClient(),
                    connectorClient = MarkConnectorClient(),
                    unifiedAi = sharedUnifiedAi,
                    agentEngine = MarkMultiAgentEngine(sharedUnifiedAi),
                    prefsStore = IntegrationsPreferencesStore(app.applicationContext),
                    currentUserId = currentUserId
                )
            }
        }
    )

    val employeeViewModel: EmployeeViewModel = viewModel(
        key = "employee_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val db = AppDatabase.getInstance(app.applicationContext)
                EmployeeViewModel(
                    repository = EmployeeRepository(db),
                    unifiedAi = sharedUnifiedAi,
                    engine = AutonomousEmployeeEngine(sharedUnifiedAi),
                    currentUserId = currentUserId
                )
            }
        }
    )

    var selectedTab by remember { mutableStateOf(AurelTab.CORE) }
    var requestedMarkSection by remember { mutableStateOf<com.example.ui.screens.MarkSection?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    val profileState by viewModel.profileState.collectAsStateWithLifecycle()
    val memoriesState by viewModel.memoriesState.collectAsStateWithLifecycle()
    val agendaState by viewModel.agendaState.collectAsStateWithLifecycle()
    val alarmsState by viewModel.alarmsState.collectAsStateWithLifecycle()
    val conversationsState by viewModel.conversationsState.collectAsStateWithLifecycle()
    val briefingsState by viewModel.briefingsState.collectAsStateWithLifecycle()

    val coreState by viewModel.coreState.collectAsStateWithLifecycle()
    val audioLevel by viewModel.voiceEngine.audioLevel.collectAsStateWithLifecycle()
    val partialTranscript by viewModel.voiceEngine.partialTranscript.collectAsStateWithLifecycle()
    val voiceError by viewModel.voiceEngine.voiceError.collectAsStateWithLifecycle()

    val weather by viewModel.weather.collectAsStateWithLifecycle()
    val news by viewModel.news.collectAsStateWithLifecycle()
    val markets by viewModel.markets.collectAsStateWithLifecycle()
    val deviceEvents by viewModel.deviceEvents.collectAsStateWithLifecycle()
    val morningBriefing by viewModel.morningBriefing.collectAsStateWithLifecycle()
    val visualStage by viewModel.visualStage.collectAsStateWithLifecycle()
    val isRefreshingIntel by viewModel.isRefreshingIntel.collectAsStateWithLifecycle()
    val isGeneratingBriefing by viewModel.isGeneratingBriefing.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val alarmScheduleStatus by viewModel.alarmScheduleStatus.collectAsStateWithLifecycle()
    val isBackgroundActive by viewModel.isBackgroundActive.collectAsStateWithLifecycle()
    val capabilities by viewModel.capabilities.collectAsStateWithLifecycle()
    val elevenLabsConfig by viewModel.elevenLabsConfig.collectAsStateWithLifecycle()
    val elevenLabsStatus by viewModel.elevenLabsStatus.collectAsStateWithLifecycle()
    val isTestingVoice by viewModel.isTestingVoice.collectAsStateWithLifecycle()

    // MARK AI States
    val markLeadsState by markViewModel.leadsState.collectAsStateWithLifecycle()
    val markContactsState by markViewModel.contactsState.collectAsStateWithLifecycle()
    val markDealsState by markViewModel.dealsState.collectAsStateWithLifecycle()
    val markCampaignsState by markViewModel.campaignsState.collectAsStateWithLifecycle()
    val markLogsState by markViewModel.logsState.collectAsStateWithLifecycle()
    val markInsightsState by markViewModel.insightsState.collectAsStateWithLifecycle()
    val markReportSummary by markViewModel.reportSummary.collectAsStateWithLifecycle()
    val freeLlmConfig by markViewModel.freeLlmConfig.collectAsStateWithLifecycle()
    val connectorConfig by markViewModel.connectorConfig.collectAsStateWithLifecycle()
    val aiTelemetry by markViewModel.aiTelemetry.collectAsStateWithLifecycle()
    val activeAgentActivity by markViewModel.activeAgentActivity.collectAsStateWithLifecycle()
    val isRunningPipeline by markViewModel.isRunningPipeline.collectAsStateWithLifecycle()
    val markBanner by markViewModel.markBanner.collectAsStateWithLifecycle()
    val freeLlmTestStatus by markViewModel.freeLlmTestStatus.collectAsStateWithLifecycle()
    val followUpRec by markViewModel.followUpRecommendation.collectAsStateWithLifecycle()

    // Autonomous Employee States
    val empTasksState by employeeViewModel.tasksState.collectAsStateWithLifecycle()
    val empApprovalsState by employeeViewModel.approvalsState.collectAsStateWithLifecycle()
    val empDocsState by employeeViewModel.documentsState.collectAsStateWithLifecycle()
    val empVideosState by employeeViewModel.videoProjectsState.collectAsStateWithLifecycle()
    val empSocialState by employeeViewModel.socialPostsState.collectAsStateWithLifecycle()
    val empProactiveState by employeeViewModel.proactiveState.collectAsStateWithLifecycle()
    val empAuditState by employeeViewModel.auditLogsState.collectAsStateWithLifecycle()
    val empInboxState by employeeViewModel.inboxItemsState.collectAsStateWithLifecycle()
    val isRunningAutonomous by employeeViewModel.isRunningAutonomous.collectAsStateWithLifecycle()
    val isAnalyzingDocument by employeeViewModel.isAnalyzingDocument.collectAsStateWithLifecycle()
    val isProcessingVideo by employeeViewModel.isProcessingVideo.collectAsStateWithLifecycle()
    val isOrganizingFolder by employeeViewModel.isOrganizingFolder.collectAsStateWithLifecycle()
    val isCreatingStudioArtifact by employeeViewModel.isCreatingStudioArtifact.collectAsStateWithLifecycle()
    val selectedVideoMeta by employeeViewModel.selectedVideoMeta.collectAsStateWithLifecycle()
    val lastFolderSummary by employeeViewModel.lastFolderSummary.collectAsStateWithLifecycle()
    val generatedArtifacts by employeeViewModel.generatedArtifacts.collectAsStateWithLifecycle()
    val socialSnapshots by employeeViewModel.socialSnapshots.collectAsStateWithLifecycle()
    val socialAnalysis by employeeViewModel.socialAnalysis.collectAsStateWithLifecycle()
    val isAnalyzingSocial by employeeViewModel.isAnalyzingSocial.collectAsStateWithLifecycle()
    val employeeBanner by employeeViewModel.employeeBanner.collectAsStateWithLifecycle()
    val bgControlConfig by sharedPrefsStore.backgroundControlConfig.collectAsStateWithLifecycle(
        initialValue = BackgroundControlConfig()
    )
    val loadedPrivacyConfig by produceState<PrivacyConsentConfig?>(
        initialValue = null,
        key1 = sharedPrefsStore
    ) {
        sharedPrefsStore.privacyConsentConfig.collect { value = it }
    }
    val privacyConfig = loadedPrivacyConfig ?: PrivacyConsentConfig()
    val mediaConsentGranted = privacyConfig.externalServicesConsent && privacyConfig.mediaEmbedsConsent
    var forceShowConsentBanner by remember { mutableStateOf(false) }
    var showPrivacyPolicyDialog by remember { mutableStateOf(false) }

    LaunchedEffect(sharedPrefsStore, sharedUnifiedAi) {
        sharedPrefsStore.freeLlmConfig.collect { cfg ->
            sharedUnifiedAi.updateConfig(cfg)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.updateConnectivity(context)
        viewModel.refreshDeviceCalendar(context)
        viewModel.refreshCapabilities(context)
    }

    val assistantRoleLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshCapabilities(context)
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshCapabilities(context)
        viewModel.ensureAlwaysOnActiveIfEnabled(context)
    }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        val currentProfile = (profileState as? StreamState.Success)?.data
        if (bgControlConfig.alwaysOnEnabled) {
            val micOk = ContextCompat.checkSelfPermission(
                context, Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            val notifOk = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    context, Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            val wantWake = bgControlConfig.wakeWordEnabled && (currentProfile?.wakeWordEnabled != false) && micOk
            viewModel.voiceEngine.stopWakeWordListening()
            if (micOk || notifOk) {
                runCatching {
                    com.example.background.AurelBackgroundService.startAlwaysOn(context, enableWakeWord = wantWake)
                }
            }
        }
    }

    LaunchedEffect(isRunningPipeline, isRunningAutonomous, isOrganizingFolder, isCreatingStudioArtifact) {
        viewModel.setExternalExecuting(
            isRunningPipeline || isRunningAutonomous || isOrganizingFolder || isCreatingStudioArtifact
        )
    }

    LaunchedEffect(pendingWakeAlarm) {
        if (pendingWakeAlarm != null) {
            selectedTab = AurelTab.CORE
            viewModel.triggerWakeAlarmSequence(
                hour = pendingWakeAlarm.first,
                minute = pendingWakeAlarm.second,
                autoBriefing = pendingWakeAlarm.third
            )
            onConsumeWakeAlarm()
        }
    }

    LaunchedEffect(statusBanner) {
        statusBanner?.let { msg ->
            snackbarHostState.showSnackbar(
                message = msg,
                withDismissAction = true,
                duration = SnackbarDuration.Short
            )
            viewModel.clearBanner()
        }
    }

    LaunchedEffect(markBanner) {
        markBanner?.let {
            snackbarHostState.showSnackbar(it)
            markViewModel.clearBanner()
        }
    }

    LaunchedEffect(employeeBanner) {
        employeeBanner?.let {
            snackbarHostState.showSnackbar(it)
            employeeViewModel.clearBanner()
        }
    }

    BackHandler(enabled = selectedTab != AurelTab.CORE) {
        selectedTab = AurelTab.CORE
    }

    val profile = (profileState as? StreamState.Success)?.data
    val memories = (memoriesState as? StreamState.Success)?.data.orEmpty()
    val agendaItems = (agendaState as? StreamState.Success)?.data.orEmpty()
    val wakeAlarm = (alarmsState as? StreamState.Success)?.data?.firstOrNull()
    val conversations = (conversationsState as? StreamState.Success)?.data.orEmpty()
    val savedBriefings = (briefingsState as? StreamState.Success)?.data.orEmpty()

    val markLeads = (markLeadsState as? StreamState.Success)?.data.orEmpty()
    val markContacts = (markContactsState as? StreamState.Success)?.data.orEmpty()
    val markDeals = (markDealsState as? StreamState.Success)?.data.orEmpty()
    val markCampaigns = (markCampaignsState as? StreamState.Success)?.data.orEmpty()
    val markLogs = (markLogsState as? StreamState.Success)?.data.orEmpty()
    val markInsights = (markInsightsState as? StreamState.Success)?.data.orEmpty()

    val empTasks = (empTasksState as? StreamState.Success)?.data.orEmpty()
    val empApprovals = (empApprovalsState as? StreamState.Success)?.data.orEmpty()
    val pendingApprovalsCount = empApprovals.count { it.status == ApprovalDecisionStatus.PENDING.name }
    val empDocs = (empDocsState as? StreamState.Success)?.data.orEmpty()
    val empVideos = (empVideosState as? StreamState.Success)?.data.orEmpty()
    val empSocial = (empSocialState as? StreamState.Success)?.data.orEmpty()
    val empProactive = (empProactiveState as? StreamState.Success)?.data.orEmpty()
    val empAudit = (empAuditState as? StreamState.Success)?.data.orEmpty()
    val empInbox = (empInboxState as? StreamState.Success)?.data.orEmpty()

    val sharedEmployeeContextSummary = remember(
        profile, memories, agendaItems, markLeads, markDeals, empDocs, empVideos, empInbox
    ) {
        buildString {
            appendLine("Città: ${profile?.cityName ?: "Milano"}")
            if (memories.isNotEmpty()) appendLine("Memorie: ${memories.take(6).joinToString("; ") { it.content }}")
            if (agendaItems.isNotEmpty()) appendLine("Agenda: ${agendaItems.filter { !it.completed }.take(5).joinToString("; ") { it.title }}")
            if (empInbox.isNotEmpty()) appendLine("Posta/Messaggi: ${empInbox.take(4).joinToString("; ") { "${it.sender}: ${it.bodyPreview.take(60)}" }}")
            if (markLeads.isNotEmpty()) appendLine("Clienti/Lead: ${markLeads.take(5).joinToString(", ") { it.companyName }}")
            if (markDeals.isNotEmpty()) appendLine("Trattative: ${markDeals.take(4).joinToString(", ") { "${it.companyName} (€${it.estimatedValueEur})" }}")
            if (empDocs.isNotEmpty()) appendLine("Documenti: ${empDocs.take(4).joinToString(", ") { it.title }}")
            if (empVideos.isNotEmpty()) appendLine("Video studio: ${empVideos.take(3).joinToString(", ") { it.title }}")
        }
    }

    LaunchedEffect(empTasks, empApprovals, empDocs, empVideos, empSocial, markLeads, empInbox) {
        viewModel.employeeContextSnapshot = EmployeeAiContextSnapshot(
            activeTasks = empTasks,
            pendingApprovals = empApprovals.filter { it.status == ApprovalDecisionStatus.PENDING.name },
            recentDocuments = empDocs,
            recentVideos = empVideos,
            recentSocialPosts = empSocial,
            leadNamesSummary = markLeads.take(8).joinToString(", ") { "${it.companyName} (${it.category})" },
            recentInbox = empInbox
        )
    }

    LaunchedEffect(agendaItems.size, markLeads.size, markDeals.size, empDocs.size) {
        if (agendaItems.isNotEmpty() || markLeads.isNotEmpty() || markDeals.isNotEmpty() || empDocs.isNotEmpty()) {
            employeeViewModel.runProactiveScan(agendaItems, deviceEvents, markLeads, markDeals)
        }
    }

    LaunchedEffect(sharedEmployeeContextSummary, bgControlConfig.authorizedFolderUri) {
        viewModel.onStartAutonomousGoal = { goal ->
            employeeViewModel.startAutonomousGoal(goal, sharedEmployeeContextSummary)
        }
        viewModel.onProactiveCheckRequested = {
            employeeViewModel.runProactiveScan(agendaItems, deviceEvents, markLeads, markDeals)
        }
        viewModel.onCreateSocialDraftRequested = { platformRaw, topic ->
            employeeViewModel.createSocialDraft(
                platform = SocialPlatform.fromRaw(platformRaw),
                topic = topic,
                videoProject = empVideos.firstOrNull(),
                contextSummary = sharedEmployeeContextSummary
            )
        }
        viewModel.onAnalyzeSocialRequested = { platformRaw ->
            val platformFilter = platformRaw?.takeIf { it.isNotBlank() }?.let { SocialPlatform.fromRaw(it) }
            employeeViewModel.analyzeSocialAccountSituation(platformFilter, sharedEmployeeContextSummary)
        }
        viewModel.onReadInboxRequested = {
            employeeViewModel.markAllInboxRead()
        }
        viewModel.onReplyInboxRequested = { target, message, channelHint ->
            employeeViewModel.replyByTargetName(context, target, message, channelHint)
        }
        viewModel.onOrganizeFolderRequested = {
            employeeViewModel.organizeAuthorizedFolder(context, bgControlConfig.authorizedFolderUri)
        }
        viewModel.onCreatePresentationRequested = { topic ->
            employeeViewModel.createPresentation(context, topic, sharedEmployeeContextSummary)
        }
        viewModel.onCreateDocumentRequested = { topic ->
            employeeViewModel.createDocument(context, topic, sharedEmployeeContextSummary)
        }
        viewModel.onRunAutopilotRequested = {
            val db = AppDatabase.getInstance(context.applicationContext)
            employeeViewModel.runCorrelatedAutopilot(
                context = context,
                butlerRepo = ButlerRepository(db),
                markRepo = MarkCrmRepository(db),
                liveIntel = LiveIntelRepository(),
                prefsStore = sharedPrefsStore
            )
        }
    }

    val workOverview = remember(empTasks, empApprovals, markLeads, markDeals, empDocs, empVideos, empSocial) {
        employeeViewModel.computeOverviewReport(markLeads, markDeals)
    }

    AurelObsidianBackground {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isWideScreen = maxWidth >= 600.dp

            Scaffold(
                containerColor = androidx.compose.ui.graphics.Color.Transparent,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    if (!isWideScreen) {
                        NavigationBar(
                            containerColor = ObsidianBlack.copy(alpha = 0.96f),
                            modifier = Modifier.navigationBarsPadding()
                        ) {
                            AurelTab.entries.forEach { tab ->
                                val selected = selectedTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { selectedTab = tab },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = tab.label,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            fontSize = 11.sp
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = ObsidianBlack,
                                        selectedTextColor = IceBlue,
                                        indicatorColor = IceBlue,
                                        unselectedIconColor = MutedSilver,
                                        unselectedTextColor = MutedSilver
                                    ),
                                    modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (isWideScreen) {
                        NavigationRail(
                            containerColor = ObsidianBlack.copy(alpha = 0.94f),
                            modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                        ) {
                            AurelTab.entries.forEach { tab ->
                                val selected = selectedTab == tab
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { selectedTab = tab },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = { Text(tab.label) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = ObsidianBlack,
                                        selectedTextColor = IceBlue,
                                        indicatorColor = IceBlue,
                                        unselectedIconColor = MutedSilver,
                                        unselectedTextColor = MutedSilver
                                    ),
                                    modifier = Modifier.testTag("rail_tab_${tab.name.lowercase()}")
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        when (selectedTab) {
                            AurelTab.CORE -> AurelCoreScreen(
                                profile = profile,
                                coreState = coreState,
                                audioLevel = audioLevel,
                                partialTranscript = partialTranscript,
                                voiceError = voiceError,
                                weather = weather,
                                news = news,
                                markets = markets,
                                agendaItems = agendaItems,
                                conversations = conversations,
                                visualStage = visualStage,
                                morningBriefing = morningBriefing,
                                isOnline = isOnline,
                                canReplaySpeech = viewModel.voiceEngine.canResumeLastSpeech(),
                                activeAiProvider = aiTelemetry.lastProviderLabel,
                                markAgentActivity = activeAgentActivity,
                                onMicClick = { granted -> viewModel.onMicTapped(granted) },
                                onInterruptClick = { viewModel.interruptSpeaking() },
                                onReplayClick = { viewModel.replayLastSpeech() },
                                onToggleWakeWord = { enabled, granted ->
                                    viewModel.toggleWakeWordMode(enabled, granted)
                                },
                                onSubmitTextQuery = { q -> viewModel.submitUserQuery(q, speakReply = true) },
                                onGenerateBriefing = {
                                    viewModel.generateMorningBriefing(speakAloud = true)
                                },
                                onDismissVisualStage = { viewModel.dismissVisualStage() },
                                onOpenBriefingTab = { selectedTab = AurelTab.DASHBOARD },
                                onOpenIdentitySettings = { selectedTab = AurelTab.IDENTITY },
                                onOpenFreeLlmConfig = {
                                    requestedMarkSection = com.example.ui.screens.MarkSection.CONNECTORS
                                    selectedTab = AurelTab.MARK
                                },
                                onSyncWeatherLocation = { viewModel.syncGpsWeather(context) },
                                onOpenMarkAiTab = { selectedTab = AurelTab.MARK },
                                isBackgroundActive = isBackgroundActive,
                                accessibilityActive = capabilities.accessibilityActive,
                                defaultAssistantActive = capabilities.defaultAssistantActive,
                                onToggleBackground = { enable ->
                                    if (enable) {
                                        val micGranted = ContextCompat.checkSelfPermission(
                                            context, Manifest.permission.RECORD_AUDIO
                                        ) == PackageManager.PERMISSION_GRANTED
                                        viewModel.toggleAlwaysOnBackground(
                                            context = context,
                                            enable = true,
                                            enableWakeWord = micGranted
                                        )
                                    } else {
                                        viewModel.toggleAlwaysOnBackground(context, enable = false, enableWakeWord = false)
                                    }
                                },
                                onSetupPowerButtonAssistant = {
                                    val intent = com.example.control.DeviceControlManager.createDigitalAssistantSetupIntent(context)
                                    runCatching { assistantRoleLauncher.launch(intent) }
                                        .onFailure {
                                            runCatching {
                                                context.startActivity(Intent(android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS))
                                            }
                                        }
                                },
                                proactiveSuggestions = empProactive,
                                pendingApprovalsCount = pendingApprovalsCount,
                                isRunningAutonomous = isRunningAutonomous,
                                onStopAllAutonomous = { employeeViewModel.stopAllAutonomousTasks() },
                                onActOnSuggestion = { sug ->
                                    employeeViewModel.startAutonomousGoal(sug.actionPrompt, sharedEmployeeContextSummary)
                                    employeeViewModel.dismissSuggestion(sug.id)
                                    selectedTab = AurelTab.DASHBOARD
                                },
                                onDismissSuggestion = { id -> employeeViewModel.dismissSuggestion(id) },
                                mediaConsentGranted = mediaConsentGranted,
                                onRequirePrivacyConsent = { forceShowConsentBanner = true }
                            )

                            AurelTab.DASHBOARD -> DashboardScreen(
                                morningBriefing = morningBriefing,
                                savedBriefings = savedBriefings,
                                isGeneratingBriefing = isGeneratingBriefing,
                                isRefreshingIntel = isRefreshingIntel,
                                agendaItems = agendaItems,
                                deviceEvents = deviceEvents,
                                news = news,
                                weather = weather,
                                markets = markets,
                                conversations = conversations,
                                onGenerateBriefing = { viewModel.generateMorningBriefing(speakAloud = false) },
                                onSpeakBriefing = { script -> viewModel.voiceEngine.speak(script) },
                                onRefreshIntel = { viewModel.refreshLiveIntel() },
                                onRefreshDeviceCalendar = { viewModel.refreshDeviceCalendar(context) },
                                onAddAgendaItem = { title, notes, type, whenMs, priority ->
                                    viewModel.addAgendaItem(title, notes, type, whenMs, priority)
                                },
                                onToggleAgendaCompleted = { id, completed ->
                                    viewModel.toggleAgendaCompleted(id, completed)
                                },
                                onDeleteAgendaItem = { id -> viewModel.deleteAgendaItem(id) },
                                onClearConversations = { viewModel.clearConversations() },
                                onRunVoiceCommandPrompt = { prompt ->
                                    selectedTab = AurelTab.CORE
                                    viewModel.submitUserQuery(prompt, speakReply = true)
                                },
                                workOverview = workOverview,
                                isRunningAutonomous = isRunningAutonomous,
                                autonomousTasks = empTasks,
                                pendingApprovals = empApprovals,
                                proactiveSuggestions = empProactive,
                                workDocuments = empDocs,
                                isAnalyzingDocument = isAnalyzingDocument,
                                selectedVideoMeta = selectedVideoMeta,
                                isProcessingVideo = isProcessingVideo,
                                videoProjects = empVideos,
                                socialPosts = empSocial,
                                auditLogs = empAudit,
                                capabilities = capabilities,
                                activeAiProvider = aiTelemetry.lastProviderLabel,
                                onStartAutonomousGoal = { goal ->
                                    employeeViewModel.startAutonomousGoal(goal, sharedEmployeeContextSummary)
                                },
                                onStopAllAutonomous = { employeeViewModel.stopAllAutonomousTasks() },
                                onRunProactiveScan = {
                                    employeeViewModel.runProactiveScan(agendaItems, deviceEvents, markLeads, markDeals)
                                },
                                onDecideApproval = { app, approved ->
                                    employeeViewModel.decideApproval(app, approved, sharedEmployeeContextSummary)
                                },
                                onActOnSuggestion = { sug ->
                                    employeeViewModel.startAutonomousGoal(sug.actionPrompt, sharedEmployeeContextSummary)
                                    employeeViewModel.dismissSuggestion(sug.id)
                                },
                                onDismissSuggestion = { id -> employeeViewModel.dismissSuggestion(id) },
                                onPickDocumentUri = { uri -> employeeViewModel.analyzeImportedDocument(context, uri) },
                                onDeleteDocument = { id -> employeeViewModel.deleteDocument(id) },
                                onPickVideoUri = { uri -> employeeViewModel.inspectPickedVideo(context, uri) },
                                onAnalyzeVideo = { meta, brief, fmt ->
                                    employeeViewModel.analyzeVideoInStudio(meta, brief, fmt)
                                },
                                onExportTrimmedMp4 = { proj, startMs, endMs, mute ->
                                    employeeViewModel.trimAndExportVideo(context, proj, startMs, endMs, mute)
                                },
                                onShareExportedMp4 = { proj -> employeeViewModel.shareExportedVideo(context, proj) },
                                onDeleteVideoProject = { id -> employeeViewModel.deleteVideoProject(id) },
                                onCreateSocialPost = { plat, topic, vid ->
                                    employeeViewModel.createSocialDraft(plat, topic, vid, sharedEmployeeContextSummary)
                                },
                                onShareSocialPost = { post -> employeeViewModel.approveAndShareSocialPost(context, post) },
                                onDeleteSocialPost = { id -> employeeViewModel.deleteSocialPost(id) },
                                onOpenIdentitySettings = { selectedTab = AurelTab.IDENTITY },
                                inboxItems = empInbox,
                                authorizedFolderUri = bgControlConfig.authorizedFolderUri,
                                autoOrganizeFolder = bgControlConfig.autoOrganizeFolder,
                                isOrganizingFolder = isOrganizingFolder,
                                lastFolderSummary = lastFolderSummary,
                                isCreatingStudioArtifact = isCreatingStudioArtifact,
                                generatedArtifacts = generatedArtifacts,
                                onReplyToInboxItem = { item, replyText ->
                                    employeeViewModel.replyToInboxItem(context, item, replyText)
                                },
                                onMarkAllInboxRead = { employeeViewModel.markAllInboxRead() },
                                onDeleteInboxItem = { id -> employeeViewModel.deleteInboxItem(id) },
                                onSummarizeInboxAloud = {
                                    selectedTab = AurelTab.CORE
                                    viewModel.submitUserQuery(
                                        "Leggimi e riassumi con calma le mie email e i messaggi di oggi.",
                                        speakReply = true
                                    )
                                },
                                onPickFolderUri = { uri ->
                                    employeeViewModel.setAuthorizedFolderUri(context, sharedPrefsStore, uri)
                                },
                                onToggleAutoOrganizeFolder = { enable ->
                                    appScope.launch {
                                        sharedPrefsStore.saveAutopilotAndFolderConfig(autoOrganizeFolder = enable)
                                    }
                                },
                                onOrganizeFolderNow = {
                                    employeeViewModel.organizeAuthorizedFolder(context, bgControlConfig.authorizedFolderUri)
                                },
                                onCreatePresentation = { topic ->
                                    employeeViewModel.createPresentation(context, topic, sharedEmployeeContextSummary)
                                },
                                onCreateDocument = { topic ->
                                    employeeViewModel.createDocument(context, topic, sharedEmployeeContextSummary)
                                },
                                onOpenOrShareArtifact = { path, mime, title ->
                                    employeeViewModel.openOrShareArtifact(context, path, mime, title)
                                },
                                onRunAutopilotNow = {
                                    val db = AppDatabase.getInstance(context.applicationContext)
                                    employeeViewModel.runCorrelatedAutopilot(
                                        context = context,
                                        butlerRepo = ButlerRepository(db),
                                        markRepo = MarkCrmRepository(db),
                                        liveIntel = LiveIntelRepository(),
                                        prefsStore = sharedPrefsStore
                                    )
                                },
                                socialSnapshots = socialSnapshots,
                                socialAnalysis = socialAnalysis,
                                isAnalyzingSocial = isAnalyzingSocial,
                                onOpenAccessibilitySettings = { employeeViewModel.openAccessibilitySettings(context) },
                                onOpenSocialApp = { platform -> employeeViewModel.openSocialApp(context, platform) },
                                onRefreshActiveSocialScreen = { employeeViewModel.refreshActiveSocialScreen() },
                                onAnalyzeSocialSituation = { platform ->
                                    employeeViewModel.analyzeSocialAccountSituation(platform, sharedEmployeeContextSummary)
                                },
                                mediaConsentGranted = mediaConsentGranted,
                                onRequirePrivacyConsent = { forceShowConsentBanner = true }
                            )

                            AurelTab.MARK -> MarkAiScreen(
                                leads = markLeads,
                                contacts = markContacts,
                                deals = markDeals,
                                campaigns = markCampaigns,
                                logs = markLogs,
                                insights = markInsights,
                                reportSummary = markReportSummary,
                                freeLlmConfig = freeLlmConfig,
                                connectorConfig = connectorConfig,
                                aiTelemetry = aiTelemetry,
                                activeAgentActivity = activeAgentActivity,
                                isRunningPipeline = isRunningPipeline,
                                freeLlmTestStatus = freeLlmTestStatus,
                                followUpRecommendation = followUpRec,
                                onDismissFollowUp = { markViewModel.clearFollowUpRecommendation() },
                                onRunMission = { q, offer -> markViewModel.runAutonomousMission(q, offer, context) },
                                onGenerateProposal = { lead, offer -> markViewModel.generateProposalForLead(lead, offer) },
                                onUpdateDealStage = { deal, st, valEur -> markViewModel.updateDealStage(deal, st, valEur) },
                                onGenerateFollowUp = { deal -> markViewModel.generateFollowUpForDeal(deal) },
                                onApproveAndSendEmail = { camp, deal, email ->
                                    markViewModel.approveAndDispatchEmailCampaign(context, camp, deal, email)
                                },
                                onRecordReply = { camp, deal -> markViewModel.recordCampaignReply(camp, deal) },
                                onMarkOptOut = { camp -> markViewModel.markCampaignOptOut(camp) },
                                onGenerateInsight = { markViewModel.generateReportInsight() },
                                onSyncToConnector = { type, lead, deal -> markViewModel.syncToConnector(type, lead, deal) },
                                onDeleteLead = { id -> markViewModel.deleteLead(id) },
                                onSaveFreeLlm = { cfg -> markViewModel.saveFreeLlmSettings(cfg) },
                                onTestFreeLlm = { url, key -> markViewModel.testFreeLlmConnection(url, key) },
                                onSaveConnectors = { cfg -> markViewModel.saveConnectorSettings(cfg, context) },
                                onAutoDiscoverFreeLlm = { key -> markViewModel.autoDiscoverAndSaveFreeLlm(key) },
                                onAddAndTestInAppProvider = { presetId, name, url, key, model ->
                                    markViewModel.addAndTestInAppProvider(presetId, name, url, key, model)
                                },
                                onToggleInAppProvider = { id, en ->
                                    markViewModel.toggleInAppProvider(id, en)
                                },
                                onTestInAppProvider = { prov ->
                                    markViewModel.testExistingInAppProvider(prov)
                                },
                                onPromoteInAppProvider = { id ->
                                    markViewModel.promoteInAppProvider(id)
                                },
                                onRemoveInAppProvider = { id ->
                                    markViewModel.removeInAppProvider(id)
                                },
                                onSelectAiEngineMode = { mode ->
                                    markViewModel.setAiEngineMode(mode)
                                },
                                onTestActiveAiEngine = {
                                    markViewModel.testActiveAiEngine()
                                },
                                requestedSection = requestedMarkSection,
                                onConsumedRequestedSection = { requestedMarkSection = null }
                            )

                            AurelTab.ALARM -> WakeAlarmScreen(
                                alarm = wakeAlarm,
                                scheduleStatus = alarmScheduleStatus,
                                onSaveAlarm = { h, m, days, enabled, vg, vol, mode, autoB ->
                                    viewModel.saveAndScheduleAlarm(
                                        context = context,
                                        hour = h,
                                        minute = m,
                                        daysOfWeek = days,
                                        enabled = enabled,
                                        voiceGender = vg,
                                        volumePercent = vol,
                                        wakeMode = mode,
                                        autoBriefing = autoB
                                    )
                                },
                                onTestWakeNow = { h, m, autoB ->
                                    selectedTab = AurelTab.CORE
                                    viewModel.triggerWakeAlarmSequence(h, m, autoB)
                                }
                            )

                            AurelTab.IDENTITY -> MemoryAndIdentityScreen(
                                profile = profile,
                                memories = memories,
                                isOnline = isOnline,
                                speechSupported = viewModel.voiceEngine.isSpeechRecognitionSupported,
                                activeAiProvider = aiTelemetry.lastProviderLabel,
                                selectedEngineMode = freeLlmConfig.engineMode,
                                onSelectEngineMode = { mode ->
                                    markViewModel.setAiEngineMode(mode)
                                },
                                onOpenFreeLlmConfig = {
                                    requestedMarkSection = com.example.ui.screens.MarkSection.CONNECTORS
                                    selectedTab = AurelTab.MARK
                                },
                                mistralProvider = freeLlmConfig.inAppProviders.firstOrNull { it.presetId == "mistral" },
                                aiRouterStatus = freeLlmTestStatus,
                                onSaveMistralProvider = { presetId, name, url, key, model ->
                                    markViewModel.addAndTestInAppProvider(presetId, name, url, key, model)
                                },
                                onUpdateProfile = { hon, vg, cont, wwEn, ww, city, ints, prov, num, consent ->
                                    viewModel.updateProfileSettings(
                                        hon, vg, cont, wwEn, ww, city, ints, prov, num, consent
                                    )
                                },
                                onAddMemory = { cat, content -> viewModel.addMemory(cat, content) },
                                onUpdateMemory = { id, cat, content -> viewModel.updateMemory(id, cat, content) },
                                onDeleteMemory = { id -> viewModel.deleteMemory(id) },
                                capabilities = capabilities,
                                isBackgroundActive = isBackgroundActive,
                                onToggleBackground = { enable, wake ->
                                    viewModel.toggleAlwaysOnBackground(context, enable, wake)
                                },
                                onRefreshCapabilities = { viewModel.refreshCapabilities(context) },
                                autopilotEnabled = bgControlConfig.autopilotEnabled,
                                onToggleAutopilot = { enable ->
                                    appScope.launch {
                                        sharedPrefsStore.saveAutopilotAndFolderConfig(autopilotEnabled = enable)
                                    }
                                },
                                privacyConfig = privacyConfig,
                                onUpdatePrivacyConfig = { updated ->
                                    val newlyEnabledExternal = !privacyConfig.externalServicesConsent && updated.externalServicesConsent
                                    appScope.launch {
                                        sharedPrefsStore.savePrivacyConsentConfig(updated)
                                        if (newlyEnabledExternal) {
                                            viewModel.refreshLiveIntel(bypassConsentCheck = true)
                                        }
                                        snackbarHostState.showSnackbar("Impostazioni Privacy e Dati Titolare salvati.")
                                    }
                                },
                                onOpenPrivacyPolicy = { showPrivacyPolicyDialog = true },
                                onOpenConsentBanner = { forceShowConsentBanner = true },
                                elevenLabsConfig = elevenLabsConfig,
                                elevenLabsStatus = elevenLabsStatus,
                                isTestingVoice = isTestingVoice,
                                onSaveElevenLabsConfig = { cfg, autoDiscover ->
                                    viewModel.saveAndDiscoverElevenLabsConfig(cfg, autoDiscover)
                                },
                                onTestVoice = { gender, cfg ->
                                    viewModel.testVoicePreview(gender, cfg)
                                }
                            )
                        }
                    }
                }
            }

            val shouldShowBanner = loadedPrivacyConfig != null &&
                (!privacyConfig.consentDecided || forceShowConsentBanner)
            if (shouldShowBanner) {
                PrivacyConsentBanner(
                    currentConfig = privacyConfig,
                    onAcceptAll = {
                        forceShowConsentBanner = false
                        appScope.launch {
                            sharedPrefsStore.savePrivacyConsentConfig(
                                privacyConfig.copy(
                                    consentDecided = true,
                                    externalServicesConsent = true,
                                    mediaEmbedsConsent = true,
                                    analyticsConsent = true,
                                    consentTimestampMs = System.currentTimeMillis()
                                )
                            )
                            viewModel.refreshLiveIntel(bypassConsentCheck = true)
                        }
                    },
                    onRejectAll = {
                        forceShowConsentBanner = false
                        appScope.launch {
                            sharedPrefsStore.savePrivacyConsentConfig(
                                privacyConfig.copy(
                                    consentDecided = true,
                                    externalServicesConsent = false,
                                    mediaEmbedsConsent = false,
                                    analyticsConsent = false,
                                    consentTimestampMs = System.currentTimeMillis()
                                )
                            )
                        }
                    },
                    onSaveCustom = { ext, media, ana ->
                        forceShowConsentBanner = false
                        appScope.launch {
                            sharedPrefsStore.savePrivacyConsentConfig(
                                privacyConfig.copy(
                                    consentDecided = true,
                                    externalServicesConsent = ext,
                                    mediaEmbedsConsent = media,
                                    analyticsConsent = ana,
                                    consentTimestampMs = System.currentTimeMillis()
                                )
                            )
                            if (ext) {
                                viewModel.refreshLiveIntel(bypassConsentCheck = true)
                            }
                        }
                    },
                    onOpenPrivacyPolicy = { showPrivacyPolicyDialog = true },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                )
            }

            if (showPrivacyPolicyDialog) {
                PrivacyPolicyDialog(
                    privacyConfig = privacyConfig,
                    onReopenBanner = { forceShowConsentBanner = true },
                    onDismiss = { showPrivacyPolicyDialog = false }
                )
            }
        }
    }
}
