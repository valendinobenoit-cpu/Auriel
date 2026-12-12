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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.MainActivity
import com.example.ai.ButlerAiRepository
import com.example.ai.IntegrationsPreferencesStore
import com.example.ai.UnifiedAiEngine
import com.example.control.AurelAccessibilityService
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
import com.example.model.ButlerProfile
import com.example.model.InboxChannel
import com.example.model.MemoryCategory
import com.example.model.PriorityLevel
import com.example.model.SocialPlatform
import com.example.model.VoiceGender
import com.example.model.VoiceToneStyle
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val OVERLAY_USER_ID = "local_user"

class AurelOverlayActivity : ComponentActivity() {

    private lateinit var voiceEngine: AurelVoiceEngine
    private var assistTriggerNonce by mutableIntStateOf(0)
    private var fromPowerAssistState by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.example.ai.configureAppCheck(this, intent)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        fromPowerAssistState = isPowerAssistIntent(intent)
        voiceEngine = AurelVoiceEngine(applicationContext)
        enableEdgeToEdge()

        setContent {
            AurelTheme {
                AurelFloatingAssistantSheet(
                    voiceEngine = voiceEngine,
                    assistTriggerNonce = assistTriggerNonce,
                    fromPowerAssist = fromPowerAssistState,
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
        fromPowerAssistState = isPowerAssistIntent(intent)
        if (fromPowerAssistState) {
            assistTriggerNonce++
        }
    }

    override fun onDestroy() {
        voiceEngine.release()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_FROM_POWER_ASSIST = "extra_from_power_assist"

        fun isPowerAssistIntent(intent: Intent?): Boolean {
            if (intent == null) return false
            if (intent.getBooleanExtra(EXTRA_FROM_POWER_ASSIST, false)) return true
            return intent.action == Intent.ACTION_ASSIST ||
                intent.action == Intent.ACTION_VOICE_COMMAND ||
                intent.action == "android.speech.action.VOICE_COMMAND"
        }
    }
}

@Composable
internal fun AurelFloatingAssistantSheet(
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

    var cachedProfile by remember { mutableStateOf<ButlerProfile?>(null) }

    LaunchedEffect(prefsStore, unifiedAi) {
        unifiedAi.setOnAutoConfigured { cfg ->
            scope.launch { prefsStore.saveFreeLlmConfig(cfg) }
        }
        prefsStore.freeLlmConfig.collect { cfg ->
            unifiedAi.updateConfig(cfg)
            scope.launch(Dispatchers.IO) { unifiedAi.warmupFastProviders() }
        }
    }
    LaunchedEffect(prefsStore, voiceEngine) {
        prefsStore.elevenLabsConfig.collect { cfg ->
            voiceEngine.setElevenLabsConfig(cfg)
        }
    }
    LaunchedEffect(repository, voiceEngine) {
        repository.observeProfile(OVERLAY_USER_ID).collect { prof ->
            cachedProfile = prof
            if (prof != null) {
                voiceEngine.setVoiceGender(VoiceGender.fromRaw(prof.voiceGender))
            }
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
    var statusText by remember {
        mutableStateOf(
            if (fromPowerAssist) "Ti ascolto..." else "La ascolto, signore. Mi dica pure cosa desidera."
        )
    }

    var submitQueryRef: (String) -> Unit = {}

    fun startMic(suppressSilenceError: Boolean = false) {
        voiceEngine.startListening(
            suppressSilenceError = suppressSilenceError,
            onNoSpeech = {
                if (fromPowerAssist) {
                    statusText = "Premi per parlare • Solo voce"
                }
            },
            fastEndpoint = true
        ) { transcript ->
            if (transcript.isNotBlank()) submitQueryRef(transcript)
        }
    }

    fun submitQuery(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        scope.launch {
            val micGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED

            // Ultra-fast <5ms deterministic local command path (ora, data, torcia, DND, volume, apertura app)
            val instantReply = aiRepository.tryResolveInstantLocalCommand(clean, cachedProfile)
            if (instantReply != null) {
                isExecuting = instantReply.actionType != ButlerActionType.NONE
                val actionMsg = try {
                    executeOverlayAction(
                        context = context,
                        repository = repository,
                        employeeRepo = employeeRepo,
                        markRepo = markRepo,
                        liveIntel = liveIntel,
                        prefsStore = prefsStore,
                        unifiedAi = unifiedAi,
                        reply = instantReply
                    )
                } finally {
                    isExecuting = false
                }
                val finalInstant = if (actionMsg.isNotBlank() && !actionMsg.startsWith("App attiva")) {
                    "${instantReply.spokenReply} $actionMsg".trim()
                } else {
                    instantReply.spokenReply.trim()
                }
                statusText = if (fromPowerAssist) "Risposta solo a voce..." else finalInstant
                scope.launch(Dispatchers.IO) {
                    repository.ensureDefaultsInitialized(OVERLAY_USER_ID, null)
                    repository.appendConversationMessage(OVERLAY_USER_ID, "USER", clean)
                    repository.appendConversationMessage(OVERLAY_USER_ID, "AUREL", finalInstant)
                }
                voiceEngine.speak(finalInstant, instantReply.voiceToneStyle) {
                    if (fromPowerAssist) {
                        statusText = "Premi per parlare • Solo voce"
                    }
                    if (micGranted && (cachedProfile?.continuousListening != false)) {
                        startMic(suppressSilenceError = true)
                    }
                }
                return@launch
            }

            isThinking = true
            statusText = if (fromPowerAssist) {
                "Sto pensando..."
            } else {
                "Elaboro (${unifiedAi.telemetry.value.lastProviderLabel}): \"$clean\"..."
            }

            // Persist user message asynchronously without delaying AI inference
            scope.launch(Dispatchers.IO) {
                repository.ensureDefaultsInitialized(OVERLAY_USER_ID, null)
                repository.appendConversationMessage(OVERLAY_USER_ID, "USER", clean)
            }

            val profileJob = async(Dispatchers.IO) { cachedProfile ?: repository.observeProfile(OVERLAY_USER_ID).firstOrNull() }
            val memoriesJob = async(Dispatchers.IO) { repository.observeMemories(OVERLAY_USER_ID).firstOrNull().orEmpty() }
            val agendaJob = async(Dispatchers.IO) { repository.observeAgendaItems(OVERLAY_USER_ID).firstOrNull().orEmpty() }
            val historyJob = async(Dispatchers.IO) { repository.observeConversations(OVERLAY_USER_ID).firstOrNull().orEmpty() }
            val inboxJob = async(Dispatchers.IO) { employeeRepo.observeInboxItems(OVERLAY_USER_ID).firstOrNull().orEmpty() }
            val eventsJob = async(Dispatchers.IO) { DeviceCalendarReader.readUpcomingEvents(context) }
            val intelConsentJob = async(Dispatchers.IO) {
                needsLiveIntelForOverlayQuery(clean) && prefsStore.privacyConsentConfig.first().externalServicesConsent
            }

            val profile = profileJob.await()
            if (profile != null) {
                cachedProfile = profile
                voiceEngine.setVoiceGender(VoiceGender.fromRaw(profile.voiceGender))
            }
            val memories = memoriesJob.await()
            val agenda = agendaJob.await()
            val history = historyJob.await()
            val inboxItems = inboxJob.await()
            val events = eventsJob.await()
            val fetchLiveIntel = intelConsentJob.await()

            val wJob = async(Dispatchers.IO) {
                if (fetchLiveIntel) {
                    withTimeoutOrNull(650L) {
                        liveIntel.fetchWeather(profile?.cityName ?: "Milano", profile?.latitude ?: 45.4642, profile?.longitude ?: 9.19).getOrNull()
                    }
                } else null
            }
            val nJob = async(Dispatchers.IO) {
                if (fetchLiveIntel) withTimeoutOrNull(650L) { liveIntel.fetchLiveNews().getOrNull().orEmpty() } ?: emptyList() else emptyList()
            }
            val mJob = async(Dispatchers.IO) {
                if (fetchLiveIntel) withTimeoutOrNull(650L) { liveIntel.fetchLiveMarkets().getOrNull() } else null
            }

            val weatherSnap = wJob.await()
            val newsSnap = nJob.await()
            val marketsSnap = mJob.await()

            val res = aiRepository.askAurel(
                userMessage = clean,
                profile = profile,
                memories = memories,
                agendaItems = agenda,
                deviceEvents = events,
                recentMessages = history,
                weather = weatherSnap,
                news = newsSnap,
                markets = marketsSnap,
                inboxItems = inboxItems,
                voiceOnlyMode = fromPowerAssist,
                fastQuickMode = true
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
                val rawReply = if (actionMsg.isNotBlank() && !actionMsg.startsWith("App attiva")) {
                    "${reply.spokenReply} $actionMsg".trim()
                } else {
                    reply.spokenReply.trim()
                }
                val finalReply = rawReply.ifBlank { "Fatto. Sono qui se ha bisogno di altro." }
                statusText = if (fromPowerAssist) "Risposta solo a voce..." else finalReply
                repository.appendConversationMessage(OVERLAY_USER_ID, "AUREL", finalReply)
                voiceEngine.speak(finalReply, reply.voiceToneStyle) {
                    if (fromPowerAssist) {
                        statusText = "Premi per parlare • Solo voce"
                    }
                    if (micGranted && (profile?.continuousListening != false)) {
                        startMic(suppressSilenceError = true)
                    }
                }
            }.onFailure {
                val localFallback = aiRepository.buildOfflineFallbackReply(
                    userMessage = clean,
                    profile = profile,
                    agendaItems = agenda,
                    deviceEvents = events,
                    weather = weatherSnap,
                    news = newsSnap,
                    markets = marketsSnap,
                    inboxItems = inboxItems
                )
                if (localFallback.actionType != ButlerActionType.NONE) {
                    isExecuting = true
                }
                val actionMsg = try {
                    if (localFallback.actionType != ButlerActionType.NONE) {
                        executeOverlayAction(
                            context = context,
                            repository = repository,
                            employeeRepo = employeeRepo,
                            markRepo = markRepo,
                            liveIntel = liveIntel,
                            prefsStore = prefsStore,
                            unifiedAi = unifiedAi,
                            reply = localFallback
                        )
                    } else ""
                } finally {
                    isExecuting = false
                }
                val combined = if (actionMsg.isNotBlank() && !actionMsg.startsWith("App attiva")) {
                    "${localFallback.spokenReply} $actionMsg".trim()
                } else {
                    localFallback.spokenReply
                }
                statusText = if (fromPowerAssist) "Risposta solo a voce..." else combined
                repository.appendConversationMessage(OVERLAY_USER_ID, "AUREL", combined)
                voiceEngine.speak(combined, localFallback.voiceToneStyle) {
                    if (fromPowerAssist) {
                        statusText = "Premi per parlare • Solo voce"
                    }
                    if (micGranted && (profile?.continuousListening != false)) {
                        startMic(suppressSilenceError = true)
                    }
                }
            }
        }
    }

    submitQueryRef = ::submitQuery

    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startMic()
    }

    LaunchedEffect(assistTriggerNonce, fromPowerAssist) {
        if (fromPowerAssist) {
            statusText = "Ti ascolto..."
        }
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) startMic()
        else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    LaunchedEffect(voiceError, fromPowerAssist) {
        val err = voiceError
        if (fromPowerAssist && !err.isNullOrBlank() && err.contains("compreso", ignoreCase = true)) {
            voiceEngine.speak("Non ho sentito bene, puoi ripetere?", VoiceToneStyle.EMPATHETIC) {
                statusText = "Premi per parlare • Solo voce"
            }
        }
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

    val displayStatus = if (fromPowerAssist) {
        when {
            isExecuting -> "Eseguo il comando..."
            isThinking -> "Sto pensando..."
            isSpeaking -> "Risposta solo a voce..."
            isListening && partialTranscript.isNotBlank() -> "«$partialTranscript»"
            isListening -> "Ti ascolto..."
            else -> "Premi per parlare • Risposte solo a voce"
        }
    } else {
        if (isListening && partialTranscript.isNotBlank()) "«$partialTranscript»" else statusText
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
                            text = if (fromPowerAssist) "AUREL • Solo Voce" else "AUREL • Controllo Rapido",
                            style = MaterialTheme.typography.titleMedium,
                            color = IceBlue
                        )
                        Text(
                            text = if (fromPowerAssist) "Tasto Spegnimento • Risposte solo a voce" else aiTelemetry.lastProviderLabel,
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
                    orbSize = if (fromPowerAssist) 136.dp else 112.dp,
                    onClick = {
                        if (isSpeaking) voiceEngine.interruptSpeech()
                        else startMic()
                    }
                )
                Spacer(Modifier.height(10.dp))

                Text(
                    text = displayStatus,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (isListening || isSpeaking) CyanGlow else PureWhite,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag(if (fromPowerAssist) "power_assist_voice_status" else "overlay_status_text")
                )

                if (!fromPowerAssist && voiceError != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(voiceError.orEmpty(), style = MaterialTheme.typography.bodySmall, color = BrushedSilver)
                }

                Spacer(Modifier.height(14.dp))
                if (fromPowerAssist) {
                    Button(
                        onClick = {
                            when {
                                isSpeaking -> voiceEngine.interruptSpeech()
                                isListening -> voiceEngine.stopListening()
                                !isThinking && !isExecuting -> startMic()
                            }
                        },
                        enabled = !isThinking && !isExecuting,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = when {
                                isSpeaking -> CoralAlert
                                isListening -> CyanGlow
                                else -> IceBlue
                            },
                            contentColor = ObsidianBlack
                        ),
                        modifier = Modifier
                            .height(52.dp)
                            .testTag("power_assist_voice_button")
                    ) {
                        Icon(
                            imageVector = when {
                                isSpeaking -> Icons.Filled.Stop
                                isListening -> Icons.Filled.GraphicEq
                                else -> Icons.Filled.Mic
                            },
                            contentDescription = "Controllo vocale solo voce"
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = when {
                                isSpeaking -> "Interrompi voce"
                                isListening -> "Sto ascoltando..."
                                isThinking || isExecuting -> "Elaboro risposta vocale..."
                                else -> "Parla ora"
                            }
                        )
                    }
                } else {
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
        ButlerActionType.ANALYZE_SOCIAL -> {
            AurelAccessibilityService.instance?.captureActiveWindowIfSocial()
            val targetRaw = reply.actionCategory?.takeIf { it.isNotBlank() } ?: title
            val platform = SocialPlatform.fromRaw(targetRaw)
            val snapshots = AurelAccessibilityService.getCapturedSocialSnapshots()
            if (snapshots.isEmpty() && targetRaw.isNotBlank()) {
                return DeviceControlManager.openSocialPlatformApp(context, platform).feedbackIt
            }
            if (!AurelAccessibilityService.isConnected()) {
                return "Attivi l'Accessibilità AUREL per leggere e analizzare i suoi social in tempo reale."
            }
            return ""
        }
        else -> {
            val res = DeviceControlManager.executeAction(context, reply)
            return if (res.handled) res.feedbackIt else ""
        }
    }
    return ""
}

private fun needsLiveIntelForOverlayQuery(query: String): Boolean {
    val q = query.lowercase()
    return q.contains("meteo") ||
        q.contains("tempo") ||
        q.contains("piove") ||
        q.contains("sole") ||
        q.contains("temperatura") ||
        q.contains("notizie") ||
        q.contains("news") ||
        q.contains("aggiorn") ||
        q.contains("briefing") ||
        q.contains("mercat") ||
        q.contains("borsa") ||
        q.contains("bitcoin") ||
        q.contains("euro") ||
        q.contains("azione") ||
        q.contains("azioni")
}
