package com.example.background

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.MainActivity
import com.example.ai.ButlerAiRepository
import com.example.ai.IntegrationsPreferencesStore
import com.example.ai.UnifiedAiEngine
import com.example.control.DeviceControlManager
import com.example.data.ButlerRepository
import com.example.data.DeviceCalendarReader
import com.example.data.EmployeeRepository
import com.example.data.MarkCrmRepository
import com.example.data.local.AppDatabase
import com.example.employee.AutopilotEngine
import com.example.employee.PresentationStudioEngine
import com.example.employee.SafFolderOrganizer
import com.example.model.AgendaItemType
import com.example.model.ButlerActionType
import com.example.model.ButlerAiReply
import com.example.model.ButlerCoreState
import com.example.model.InboxChannel
import com.example.model.MemoryCategory
import com.example.model.PriorityLevel
import com.example.model.VoiceGender
import com.example.network.LiveIntelRepository
import com.example.ui.components.AurelCoreOrb
import com.example.ui.theme.AurelTheme
import com.example.ui.theme.BrushedSilver
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.GlassBorderIce
import com.example.ui.theme.IceBlue
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SurfaceElevated
import com.example.voice.AurelVoiceEngine
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch

import androidx.compose.runtime.mutableIntStateOf

private const val OVERLAY_USER_ID = "local_user"

class AurelOverlayActivity : ComponentActivity() {

    private lateinit var voiceEngine: AurelVoiceEngine
    private var assistTriggerNonce by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.example.ai.configureAppCheck(this, intent)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        voiceEngine = AurelVoiceEngine(applicationContext)
        enableEdgeToEdge()

        setContent {
            AurelTheme {
                AurelFloatingAssistantSheet(
                    voiceEngine = voiceEngine,
                    assistTriggerNonce = assistTriggerNonce,
                    fromPowerAssist = intent?.getBooleanExtra(EXTRA_FROM_POWER_ASSIST, false) == true,
                    onOpenFullApp = {
                        startActivity(
                            Intent(this, MainActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                            }
                        )
                        finish()
                    },
                    onDismiss = { finish() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        com.example.ai.configureAppCheck(this, intent)
        if (intent.getBooleanExtra(EXTRA_FROM_POWER_ASSIST, false)) {
            assistTriggerNonce++
        }
    }

    override fun onDestroy() {
        voiceEngine.release()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_FROM_POWER_ASSIST = "extra_from_power_assist"
    }
}

@Composable
private fun AurelFloatingAssistantSheet(
    voiceEngine: AurelVoiceEngine,
    assistTriggerNonce: Int,
    fromPowerAssist: Boolean,
    onOpenFullApp: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val db = remember { AppDatabase.getInstance(context.applicationContext) }
    val repository = remember { ButlerRepository(db) }
    val employeeRepo = remember { EmployeeRepository(db) }
    val markRepo = remember { MarkCrmRepository(db) }
    val liveIntel = remember { LiveIntelRepository() }
    val prefsStore = remember { IntegrationsPreferencesStore(context.applicationContext) }
    val unifiedAi = remember { UnifiedAiEngine(appContext = context.applicationContext) }
    val aiRepository = remember { ButlerAiRepository(unifiedAi) }
    val aiTelemetry by unifiedAi.telemetry.collectAsStateWithLifecycle()

    LaunchedEffect(prefsStore, unifiedAi) {
        unifiedAi.setOnAutoConfigured { cfg ->
            scope.launch { prefsStore.saveFreeLlmConfig(cfg) }
        }
        prefsStore.freeLlmConfig.collect { cfg ->
            unifiedAi.updateConfig(cfg)
        }
    }
    LaunchedEffect(prefsStore, voiceEngine) {
        prefsStore.elevenLabsConfig.collect { cfg ->
            voiceEngine.setElevenLabsConfig(cfg)
        }
    }

    val isListening by voiceEngine.isListening.collectAsStateWithLifecycle()
    val isSpeaking by voiceEngine.isSpeaking.collectAsStateWithLifecycle()
    val partialTranscript by voiceEngine.partialTranscript.collectAsStateWithLifecycle()
    val audioLevel by voiceEngine.audioLevel.collectAsStateWithLifecycle()
    val voiceError by voiceEngine.voiceError.collectAsStateWithLifecycle()

    var isThinking by remember { mutableStateOf(false) }
    var isExecuting by remember { mutableStateOf(false) }
    var textInput by remember { mutableStateOf("") }
    var statusText by remember { mutableStateOf("La ascolto, signore. Mi dica pure cosa desidera.") }

    var submitQueryRef: (String) -> Unit = {}

    fun startMic(suppressSilenceError: Boolean = false) {
        voiceEngine.startListening(
            suppressSilenceError = suppressSilenceError,
            onNoSpeech = null
        ) { transcript ->
            if (transcript.isNotBlank()) submitQueryRef(transcript)
        }
    }

    fun submitQuery(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        scope.launch {
            isThinking = true
            unifiedAi.updateConfig(prefsStore.freeLlmConfig.first())
            statusText = "Elaboro (${unifiedAi.telemetry.value.lastProviderLabel}): \"$clean\"..."
            repository.ensureDefaultsInitialized(OVERLAY_USER_ID, null)
            repository.appendConversationMessage(OVERLAY_USER_ID, "USER", clean)

            val profile = repository.observeProfile(OVERLAY_USER_ID).firstOrNull()
            if (profile != null) {
                voiceEngine.setVoiceGender(VoiceGender.fromRaw(profile.voiceGender))
            }
            val memories = repository.observeMemories(OVERLAY_USER_ID).firstOrNull().orEmpty()
            val agenda = repository.observeAgendaItems(OVERLAY_USER_ID).firstOrNull().orEmpty()
            val history = repository.observeConversations(OVERLAY_USER_ID).firstOrNull().orEmpty()
            val inboxItems = employeeRepo.observeInboxItems(OVERLAY_USER_ID).firstOrNull().orEmpty()
            val events = DeviceCalendarReader.readUpcomingEvents(context)

            val wJob = async { liveIntel.fetchWeather(profile?.cityName ?: "Milano", profile?.latitude ?: 45.4642, profile?.longitude ?: 9.19).getOrNull() }
            val nJob = async { liveIntel.fetchLiveNews().getOrNull().orEmpty() }
            val mJob = async { liveIntel.fetchLiveMarkets().getOrNull() }

            val res = aiRepository.askAurel(
                userMessage = clean,
                profile = profile,
                memories = memories,
                agendaItems = agenda,
                deviceEvents = events,
                recentMessages = history,
                weather = wJob.await(),
                news = nJob.await(),
                markets = mJob.await(),
                inboxItems = inboxItems
            )
            isThinking = false

            res.onSuccess { reply ->
                if (reply.actionType != ButlerActionType.NONE) {
                    isExecuting = true
                }
                val actionMsg = try {
                    executeOverlayAction(
                        context = context,
                        repository = repository,
                        employeeRepo = employeeRepo,
                        markRepo = markRepo,
                        liveIntel = liveIntel,
                        prefsStore = prefsStore,
                        unifiedAi = unifiedAi,
                        reply = reply
                    )
                } finally {
                    isExecuting = false
                }
                val finalReply = if (actionMsg.isNotBlank() && !actionMsg.startsWith("App attiva")) {
                    "${reply.spokenReply} $actionMsg".trim()
                } else {
                    reply.spokenReply
                }
                statusText = finalReply
                repository.appendConversationMessage(OVERLAY_USER_ID, "AUREL", finalReply)
                val micGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
                voiceEngine.speak(finalReply, reply.voiceToneStyle) {
                    if (micGranted && (profile?.continuousListening != false)) {
                        startMic(suppressSilenceError = true)
                    }
                }
            }.onFailure { err ->
                statusText = err.localizedMessage ?: "Errore comunicazione con AUREL."
            }
        }
    }

    submitQueryRef = ::submitQuery

    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startMic()
    }

    LaunchedEffect(assistTriggerNonce) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) startMic()
        else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    DisposableEffect(Unit) {
        onDispose { voiceEngine.stopListening() }
    }

    val coreState = when {
        isExecuting -> ButlerCoreState.EXECUTING
        isThinking -> ButlerCoreState.THINKING
        isSpeaking -> ButlerCoreState.SPEAKING
        isListening -> ButlerCoreState.LISTENING
        else -> ButlerCoreState.IDLE
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack.copy(alpha = 0.65f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .navigationBarsPadding()
            .padding(16.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                ),
            shape = RoundedCornerShape(28.dp),
            color = SurfaceElevated.copy(alpha = 0.96f),
            border = BorderStroke(1.dp, GlassBorderIce)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (fromPowerAssist) "AUREL • Assistente Rapido" else "AUREL • Controllo Rapido",
                            style = MaterialTheme.typography.titleMedium,
                            color = IceBlue
                        )
                        Text(
                            text = aiTelemetry.lastProviderLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = BrushedSilver
                        )
                    }
                    Row {
                        TextButton(onClick = onOpenFullApp) {
                            Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, tint = BrushedSilver, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Apri App", color = BrushedSilver)
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Filled.Close, contentDescription = "Chiudi", tint = BrushedSilver)
                        }
                    }
                }

                AurelCoreOrb(
                    coreState = coreState,
                    audioLevel = audioLevel,
                    orbSize = 112.dp,
                    onClick = {
                        if (isSpeaking) voiceEngine.interruptSpeech()
                        else startMic()
                    }
                )
                Spacer(Modifier.height(10.dp))

                Text(
                    text = if (isListening && partialTranscript.isNotBlank()) "«$partialTranscript»" else statusText,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (isListening) CyanGlow else PureWhite
                )

                if (voiceError != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(voiceError.orEmpty(), style = MaterialTheme.typography.bodySmall, color = CoralAlert)
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = textInput,
                        onValueChange = { textInput = it },
                        placeholder = { Text("Scriva un comando o domanda...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    FilledIconButton(
                        onClick = {
                            if (textInput.isNotBlank()) {
                                submitQuery(textInput)
                                textInput = ""
                            } else if (isSpeaking) {
                                voiceEngine.interruptSpeech()
                            } else {
                                startMic()
                            }
                        },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = if (isSpeaking) CoralAlert else IceBlue,
                            contentColor = ObsidianBlack
                        ),
                        modifier = Modifier.size(50.dp)
                    ) {
                        Icon(
                            imageVector = when {
                                textInput.isNotBlank() -> Icons.AutoMirrored.Outlined.Send
                                isSpeaking -> Icons.Filled.Stop
                                else -> Icons.Filled.Mic
                            },
                            contentDescription = "Invia o ascolta"
                        )
                    }
                }
            }
        }
    }
}

private suspend fun executeOverlayAction(
    context: android.content.Context,
    repository: ButlerRepository,
    employeeRepo: EmployeeRepository,
    markRepo: MarkCrmRepository,
    liveIntel: LiveIntelRepository,
    prefsStore: IntegrationsPreferencesStore,
    unifiedAi: UnifiedAiEngine,
    reply: ButlerAiReply
): String {
    val title = reply.actionTitle?.trim().orEmpty()
    when (reply.actionType) {
        ButlerActionType.ADD_REMINDER -> if (title.isNotEmpty()) {
            val whenMs = System.currentTimeMillis() + ((reply.delayMinutes ?: 60).coerceAtLeast(1) * 60_000L)
            repository.addAgendaItem(OVERLAY_USER_ID, title, reply.actionNotes, AgendaItemType.REMINDER, whenMs, PriorityLevel.HIGH)
            return ""
        }
        ButlerActionType.ADD_APPOINTMENT -> if (title.isNotEmpty()) {
            val whenMs = System.currentTimeMillis() + ((reply.delayMinutes ?: 120).coerceAtLeast(1) * 60_000L)
            repository.addAgendaItem(OVERLAY_USER_ID, title, reply.actionNotes, AgendaItemType.APPOINTMENT, whenMs, PriorityLevel.NORMAL)
            return ""
        }
        ButlerActionType.ADD_TASK -> if (title.isNotEmpty()) {
            repository.addAgendaItem(OVERLAY_USER_ID, title, reply.actionNotes, AgendaItemType.TASK, 0L, PriorityLevel.NORMAL)
            return ""
        }
        ButlerActionType.SAVE_MEMORY -> if (title.isNotEmpty()) {
            repository.addMemory(OVERLAY_USER_ID, MemoryCategory.fromRaw(reply.actionCategory), title, "AUREL_CONSENTED")
            return ""
        }
        ButlerActionType.READ_INBOX -> {
            employeeRepo.markAllInboxRead(OVERLAY_USER_ID)
            return ""
        }
        ButlerActionType.REPLY_INBOX -> {
            val body = reply.actionNotes?.trim().orEmpty()
            if (title.isNotBlank() && body.isNotBlank()) {
                val inbox = employeeRepo.observeInboxItems(OVERLAY_USER_ID).firstOrNull().orEmpty()
                val matched = inbox.firstOrNull {
                    it.sender.contains(title, ignoreCase = true) || it.title.contains(title, ignoreCase = true)
                }
                if (matched != null && AurelNotificationListenerService.sendDirectReply(context, matched.replyKey, body)) {
                    employeeRepo.markInboxReplied(OVERLAY_USER_ID, matched.id)
                    return "Risposta inviata a ${matched.sender}."
                }
                val res = if (reply.actionCategory.equals("EMAIL", ignoreCase = true) || matched?.channel == InboxChannel.EMAIL.name) {
                    DeviceControlManager.composeEmail(context, title, "Re: ${matched?.title ?: "Messaggio"}", body)
                } else {
                    DeviceControlManager.composeWhatsApp(context, title, body)
                }
                return res.feedbackIt
            }
            return ""
        }
        ButlerActionType.ORGANIZE_FOLDER -> {
            val folderUri = prefsStore.backgroundControlConfig.first().authorizedFolderUri
            if (folderUri.isBlank()) return "Selezioni una cartella nella scheda Documenti."
            return SafFolderOrganizer.analyzeAndOrganizeFolder(
                context = context,
                userId = OVERLAY_USER_ID,
                treeUri = android.net.Uri.parse(folderUri),
                unifiedAi = unifiedAi
            ).getOrNull()?.summaryIt.orEmpty()
        }
        ButlerActionType.CREATE_PRESENTATION -> {
            val topic = title.ifBlank { reply.actionNotes ?: "Presentazione AUREL" }
            return PresentationStudioEngine.createPresentation(context, topic, "", unifiedAi)
                .getOrNull()?.previewSummary.orEmpty()
        }
        ButlerActionType.CREATE_DOCUMENT -> {
            val topic = title.ifBlank { reply.actionNotes ?: "Documento AUREL" }
            return PresentationStudioEngine.createWrittenDocument(context, topic, "", unifiedAi)
                .getOrNull()?.previewSummary.orEmpty()
        }
        ButlerActionType.RUN_AUTOPILOT -> {
            return AutopilotEngine.runCorrelatedCycle(
                context = context,
                userId = OVERLAY_USER_ID,
                butlerRepo = repository,
                employeeRepo = employeeRepo,
                markRepo = markRepo,
                liveIntel = liveIntel,
                prefsStore = prefsStore,
                unifiedAi = unifiedAi,
                forceFolderOrganization = true
            ).getOrNull()?.spokenDigestIt.orEmpty()
        }
        else -> {
            val res = DeviceControlManager.executeAction(context, reply)
            return if (res.handled) res.feedbackIt else ""
        }
    }
    return ""
}
