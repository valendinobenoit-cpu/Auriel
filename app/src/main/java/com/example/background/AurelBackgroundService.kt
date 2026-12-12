package com.example.background

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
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
import com.example.model.CapturedInboxItem
import com.example.model.InboxChannel
import com.example.model.MemoryCategory
import com.example.model.PriorityLevel
import com.example.model.SocialPlatform
import com.example.model.VoiceGender
import com.example.network.LiveIntelRepository
import com.example.voice.AurelVoiceEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

private const val TAG = "AurelBgService"
private const val LOCAL_USER_ID = "local_user"
private const val CHANNEL_ID = "aurel_always_on_channel"
private const val NOTIFICATION_ID = 4401

class AurelBackgroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var repository: ButlerRepository
    private lateinit var employeeRepo: EmployeeRepository
    private lateinit var markRepo: MarkCrmRepository
    private lateinit var liveIntel: LiveIntelRepository
    private lateinit var prefsStore: IntegrationsPreferencesStore
    private lateinit var unifiedAi: UnifiedAiEngine
    private lateinit var aiRepository: ButlerAiRepository
    private lateinit var voiceEngine: AurelVoiceEngine

    private var wakeWordEnabled = false
    private var wakeAutoPaused = false
    private var configuredWakeWord = "Aurel"
    private var stoppedByUser = false
    private var bootStartedWithoutMicFgs = false
    private var autopilotTickerJob: Job? = null
    private var wakeArmJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        com.example.ai.configureAppCheck(applicationContext, null)
        val db = AppDatabase.getInstance(applicationContext)
        repository = ButlerRepository(db)
        employeeRepo = EmployeeRepository(db)
        markRepo = MarkCrmRepository(db)
        liveIntel = LiveIntelRepository()
        prefsStore = IntegrationsPreferencesStore(applicationContext)
        unifiedAi = UnifiedAiEngine(appContext = applicationContext)
        aiRepository = ButlerAiRepository(unifiedAi)
        voiceEngine = AurelVoiceEngine(applicationContext, isBackgroundEngine = true)
        ensureChannel()

        // Always keep background UnifiedAiEngine synced with FreeLLMAPI settings
        unifiedAi.setOnAutoConfigured { cfg ->
            serviceScope.launch { prefsStore.saveFreeLlmConfig(cfg) }
        }
        serviceScope.launch {
            prefsStore.freeLlmConfig.collect { cfg ->
                unifiedAi.updateConfig(cfg)
            }
        }
        serviceScope.launch {
            prefsStore.elevenLabsConfig.collect { cfg ->
                voiceEngine.setElevenLabsConfig(cfg)
            }
        }
        serviceScope.launch {
            repository.observeProfile(LOCAL_USER_ID).collect { profile ->
                if (profile != null) {
                    voiceEngine.setVoiceGender(VoiceGender.fromRaw(profile.voiceGender))
                    if (profile.wakeWord.isNotBlank()) {
                        configuredWakeWord = profile.wakeWord.trim()
                    }
                }
            }
        }
        startAutopilotTicker()
    }

    private fun startAutopilotTicker() {
        autopilotTickerJob?.cancel()
        autopilotTickerJob = serviceScope.launch {
            delay(90_000L)
            while (isActive) {
                val cfg = runCatching { prefsStore.backgroundControlConfig.first() }.getOrNull()
                val busyVoice = voiceEngine.isListening.value || voiceEngine.isSpeaking.value
                if (cfg?.autopilotEnabled == true && !busyVoice && !stoppedByUser) {
                    AutopilotEngine.runCorrelatedCycle(
                        context = applicationContext,
                        userId = LOCAL_USER_ID,
                        butlerRepo = repository,
                        employeeRepo = employeeRepo,
                        markRepo = markRepo,
                        liveIntel = liveIntel,
                        prefsStore = prefsStore,
                        unifiedAi = unifiedAi,
                        forceFolderOrganization = false
                    ).onSuccess { report ->
                        if (report.correlatedActionsCount > 0 || report.unreadInboxCount > 0) {
                            updateNotification("AUREL • ${report.spokenDigestIt}")
                        }
                    }
                }
                delay(15 * 60_000L)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START_ALWAYS_ON

        if (action == ACTION_STOP_SERVICE) {
            stoppedByUser = true
            wakeWordEnabled = false
            wakeAutoPaused = false
            wakeArmJob?.cancel()
            voiceEngine.stopListening()
            _isRunning.value = false
            _lastBackgroundStatus.value = "Servizio in background disattivato"
            serviceScope.launch {
                prefsStore.saveBackgroundControlConfig(
                    alwaysOnEnabled = false,
                    wakeWordEnabled = false
                )
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        stoppedByUser = false
        val requestedWakeWord = intent?.getBooleanExtra(EXTRA_WAKE_WORD_ENABLED, wakeWordEnabled) ?: wakeWordEnabled
        val allowMicFgs = intent?.getBooleanExtra(EXTRA_ALLOW_MIC_FGS, true) ?: true
        val isAlarmTrigger = action == ACTION_TRIGGER_WAKE_ALARM
        bootStartedWithoutMicFgs = !allowMicFgs && !isAlarmTrigger

        promoteToForeground(
            statusText = when {
                isAlarmTrigger -> "Risveglio mattutino AUREL in corso..."
                bootStartedWithoutMicFgs -> "AUREL pronto dopo il riavvio — tocca \"Parla\" per ascolto \"$configuredWakeWord\""
                requestedWakeWord -> "In ascolto discreto • Dica \"$configuredWakeWord\" o \"Jarvis\""
                else -> "AUREL attivo in background (microfono libero)"
            },
            allowMicrophoneType = allowMicFgs && !isAlarmTrigger && (requestedWakeWord || action == ACTION_SPEAK_OR_LISTEN || action == ACTION_REARM_WAKE_WORD)
        )
        _isRunning.value = true

        when (action) {
            ACTION_START_ALWAYS_ON -> {
                val sameWakeAlreadyActive = wakeWordEnabled == requestedWakeWord &&
                    requestedWakeWord &&
                    !wakeAutoPaused &&
                    voiceEngine.isWakeWordListening.value
                wakeWordEnabled = requestedWakeWord
                wakeAutoPaused = false
                serviceScope.launch {
                    val latestCfg = prefsStore.freeLlmConfig.first()
                    unifiedAi.updateConfig(latestCfg)
                }
                if (wakeWordEnabled && allowMicFgs && hasMicPermission()) {
                    if (!sameWakeAlreadyActive) {
                        scheduleDeferredWakeArm(delayMs = 550L)
                    }
                } else if (bootStartedWithoutMicFgs) {
                    wakeArmJob?.cancel()
                    voiceEngine.stopWakeWordListening()
                    updateNotification("AUREL attivo in background • Tocca \"Parla\" o \"Ascolto\" per \"$configuredWakeWord / Jarvis\"")
                } else {
                    wakeArmJob?.cancel()
                    voiceEngine.stopWakeWordListening()
                    updateNotification("AUREL attivo in background (microfono libero) — usi \"Parla\" o risponda qui.")
                }
            }

            ACTION_SPEAK_OR_LISTEN -> {
                bootStartedWithoutMicFgs = false
                wakeArmJob?.cancel()
                if (hasMicPermission()) {
                    promoteToForeground("AUREL in ascolto vocale...", allowMicrophoneType = true)
                    startBackgroundVoiceCapture(isFollowUp = false)
                } else {
                    updateNotification("Permesso microfono richiesto per ascoltare.")
                }
            }

            ACTION_REARM_WAKE_WORD -> {
                bootStartedWithoutMicFgs = false
                wakeWordEnabled = true
                wakeAutoPaused = false
                if (hasMicPermission()) {
                    promoteToForeground("In ascolto discreto • Dica \"$configuredWakeWord\" o \"Jarvis\"", allowMicrophoneType = true)
                    scheduleDeferredWakeArm(delayMs = 350L)
                } else {
                    updateNotification("Permesso microfono richiesto per parola \"$configuredWakeWord\".")
                }
            }

            ACTION_PAUSE_WAKE_WORD -> {
                wakeWordEnabled = false
                wakeAutoPaused = true
                wakeArmJob?.cancel()
                voiceEngine.stopWakeWordListening()
                serviceScope.launch {
                    prefsStore.saveBackgroundControlConfig(
                        alwaysOnEnabled = true,
                        wakeWordEnabled = false
                    )
                }
                updateNotification("AUREL attivo in background • Microfono in pausa")
            }

            ACTION_REMOTE_COMMAND -> {
                val remoteText = intent?.let { RemoteInput.getResultsFromIntent(it) }
                    ?.getCharSequence(KEY_REMOTE_REPLY)
                    ?.toString()
                    ?: intent?.getStringExtra(EXTRA_REMOTE_TEXT)
                    .orEmpty()
                if (remoteText.isNotBlank()) {
                    handleBackgroundCommand(remoteText, speakAloud = true, fromVoiceConversation = false)
                }
            }

            ACTION_QUICK_BRIEFING -> {
                runBackgroundBriefing()
            }

            ACTION_TRIGGER_WAKE_ALARM -> {
                val hour = intent?.getIntExtra("extra_alarm_hour", 7) ?: 7
                val minute = intent?.getIntExtra("extra_alarm_minute", 0) ?: 0
                val autoBriefing = intent?.getBooleanExtra("extra_auto_briefing", true) ?: true
                runBackgroundWakeAlarm(hour, minute, autoBriefing)
            }
        }

        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (stoppedByUser) return
        // Keep AUREL alive even when the user closes/swipes the app out of Recents
        try {
            val restartIntent = Intent(applicationContext, AurelBackgroundService::class.java).apply {
                action = ACTION_START_ALWAYS_ON
                putExtra(EXTRA_WAKE_WORD_ENABLED, wakeWordEnabled)
                putExtra(EXTRA_ALLOW_MIC_FGS, !bootStartedWithoutMicFgs)
            }
            val pendingFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
            } else {
                PendingIntent.FLAG_ONE_SHOT
            }
            val pending = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                PendingIntent.getForegroundService(applicationContext, 4409, restartIntent, pendingFlags)
            } else {
                PendingIntent.getService(applicationContext, 4409, restartIntent, pendingFlags)
            }
            val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarmManager.set(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + 800L,
                pending
            )
        } catch (e: Exception) {
            Log.w(TAG, "Unable to schedule background task-removed guard", e)
        }
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun promoteToForeground(statusText: String, allowMicrophoneType: Boolean) {
        val notification = buildNotification(statusText)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val fgType = if (allowMicrophoneType && hasMicPermission()) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
            try {
                startForeground(NOTIFICATION_ID, notification, fgType)
            } catch (e: SecurityException) {
                Log.w(TAG, "Falling back to SPECIAL_USE foreground service type", e)
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            }
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        _lastBackgroundStatus.value = statusText
    }

    private fun scheduleDeferredWakeArm(delayMs: Long) {
        wakeArmJob?.cancel()
        wakeArmJob = serviceScope.launch {
            delay(delayMs)
            if (!stoppedByUser && wakeWordEnabled && !bootStartedWithoutMicFgs && hasMicPermission()) {
                armBackgroundWakeWord()
            }
        }
    }

    private fun armBackgroundWakeWord() {
        val word = configuredWakeWord.ifBlank { "Aurel" }
        wakeAutoPaused = false
        serviceScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            unifiedAi.warmupFastProviders()
        }
        updateNotification("In ascolto discreto • Dica \"$word\" o \"Jarvis\"")
        voiceEngine.startWakeWordListening(
            wakeWord = word,
            onAutoPaused = { reason ->
                wakeAutoPaused = true
                updateNotification("$reason Tocca \"Ascolto\" per riprendere.")
            }
        ) { inlineCommand ->
            if (!inlineCommand.isNullOrBlank()) {
                // Single-utterance command: "Aurel/Auriel/Jarvis ..." runs directly and continues dialogue
                handleBackgroundCommand(inlineCommand, speakAloud = true, fromVoiceConversation = true)
            } else {
                // Standalone wake word: "Aurel" / "Auriel" / "Jarvis" -> greet naturally & listen
                voiceEngine.speak("Dimmi pure, ti ascolto.") {
                    startBackgroundVoiceCapture(isFollowUp = true)
                }
            }
        }
    }

    private fun startBackgroundVoiceCapture(isFollowUp: Boolean = false) {
        updateNotification(
            if (isFollowUp) "Conversazione attiva • Continui a parlare..."
            else "AUREL in ascolto vocale..."
        )
        voiceEngine.startListening(
            suppressSilenceError = isFollowUp,
            onNoSpeech = {
                if (!stoppedByUser && wakeWordEnabled && hasMicPermission()) {
                    scheduleDeferredWakeArm(delayMs = 700L)
                }
            }
        ) { transcript ->
            if (transcript.isNotBlank()) {
                handleBackgroundCommand(transcript, speakAloud = true, fromVoiceConversation = true)
            } else if (!stoppedByUser && wakeWordEnabled && hasMicPermission()) {
                scheduleDeferredWakeArm(delayMs = 700L)
            }
        }
    }

    private fun handleBackgroundCommand(
        userText: String,
        speakAloud: Boolean,
        fromVoiceConversation: Boolean = true
    ) {
        serviceScope.launch {
            val profile = repository.observeProfile(LOCAL_USER_ID).firstOrNull()
            val instantReply = aiRepository.tryResolveInstantLocalCommand(userText, profile)
            if (instantReply != null) {
                val actionOutcome = executeButlerAndDeviceAction(instantReply)
                val finalMessage = if (actionOutcome.isNotBlank() && !actionOutcome.startsWith("App attiva")) {
                    "${instantReply.spokenReply} $actionOutcome".trim()
                } else {
                    instantReply.spokenReply
                }
                serviceScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    repository.ensureDefaultsInitialized(LOCAL_USER_ID, null)
                    repository.appendConversationMessage(LOCAL_USER_ID, "USER", userText)
                    repository.appendConversationMessage(
                        userId = LOCAL_USER_ID,
                        role = "AUREL",
                        text = finalMessage,
                        visualTopic = instantReply.visualTopic,
                        visualCategory = instantReply.visualCardType.name
                    )
                }
                updateNotification(finalMessage)
                val keepConversationOpen = fromVoiceConversation &&
                    (profile?.continuousListening != false) &&
                    !stoppedByUser &&
                    hasMicPermission() &&
                    !com.example.voice.AurelMicCoordinator.isForegroundBusy()
                if (speakAloud) {
                    voiceEngine.speak(finalMessage, instantReply.voiceToneStyle) {
                        if (keepConversationOpen) {
                            startBackgroundVoiceCapture(isFollowUp = true)
                        } else if (!stoppedByUser && wakeWordEnabled && hasMicPermission()) {
                            scheduleDeferredWakeArm(delayMs = 900L)
                        }
                    }
                } else if (!stoppedByUser && wakeWordEnabled && hasMicPermission()) {
                    scheduleDeferredWakeArm(delayMs = 900L)
                }
                return@launch
            }

            unifiedAi.updateConfig(prefsStore.freeLlmConfig.first())
            updateNotification("AUREL • Elaboro la richiesta...")
            serviceScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                repository.ensureDefaultsInitialized(LOCAL_USER_ID, null)
                repository.appendConversationMessage(LOCAL_USER_ID, "USER", userText)
            }

            val memoriesJob = async(kotlinx.coroutines.Dispatchers.IO) { repository.observeMemories(LOCAL_USER_ID).firstOrNull().orEmpty() }
            val agendaJob = async(kotlinx.coroutines.Dispatchers.IO) { repository.observeAgendaItems(LOCAL_USER_ID).firstOrNull().orEmpty() }
            val historyJob = async(kotlinx.coroutines.Dispatchers.IO) { repository.observeConversations(LOCAL_USER_ID).firstOrNull().orEmpty() }
            val inboxJob = async(kotlinx.coroutines.Dispatchers.IO) { employeeRepo.observeInboxItems(LOCAL_USER_ID).firstOrNull().orEmpty() }
            val eventsJob = async(kotlinx.coroutines.Dispatchers.IO) { DeviceCalendarReader.readUpcomingEvents(applicationContext) }
            val fetchLiveIntelJob = async(kotlinx.coroutines.Dispatchers.IO) {
                needsLiveIntelForBgQuery(userText) && prefsStore.privacyConsentConfig.first().externalServicesConsent
            }

            val memories = memoriesJob.await()
            val agenda = agendaJob.await()
            val history = historyJob.await()
            val inboxItems = inboxJob.await()
            val deviceEvents = eventsJob.await()
            val allowExternalIntel = fetchLiveIntelJob.await()

            val city = profile?.cityName ?: "Milano"
            val lat = profile?.latitude ?: 45.4642
            val lon = profile?.longitude ?: 9.1900

            val weatherJob = async(kotlinx.coroutines.Dispatchers.IO) {
                if (allowExternalIntel) withTimeoutOrNull(700L) { liveIntel.fetchWeather(city, lat, lon).getOrNull() } else null
            }
            val newsJob = async(kotlinx.coroutines.Dispatchers.IO) {
                if (allowExternalIntel) withTimeoutOrNull(700L) { liveIntel.fetchLiveNews().getOrNull().orEmpty() } ?: emptyList() else emptyList()
            }
            val marketsJob = async(kotlinx.coroutines.Dispatchers.IO) {
                if (allowExternalIntel) withTimeoutOrNull(700L) { liveIntel.fetchLiveMarkets().getOrNull() } else null
            }

            val weatherSnap = weatherJob.await()
            val newsSnap = newsJob.await()
            val marketsSnap = marketsJob.await()

            val replyRes = aiRepository.askAurel(
                userMessage = userText,
                profile = profile,
                memories = memories,
                agendaItems = agenda,
                deviceEvents = deviceEvents,
                recentMessages = history,
                weather = weatherSnap,
                news = newsSnap,
                markets = marketsSnap,
                inboxItems = inboxItems,
                fastQuickMode = fromVoiceConversation
            )

            replyRes.onSuccess { reply ->
                val actionOutcome = executeButlerAndDeviceAction(reply)
                val finalMessage = if (actionOutcome.isNotBlank() && !actionOutcome.startsWith("App attiva")) {
                    "${reply.spokenReply} $actionOutcome".trim()
                } else {
                    reply.spokenReply
                }

                repository.appendConversationMessage(
                    userId = LOCAL_USER_ID,
                    role = "AUREL",
                    text = finalMessage,
                    visualTopic = reply.visualTopic,
                    visualCategory = reply.visualCardType.name
                )
                updateNotification(finalMessage)

                val keepConversationOpen = fromVoiceConversation &&
                    (profile?.continuousListening != false) &&
                    !stoppedByUser &&
                    hasMicPermission() &&
                    !com.example.voice.AurelMicCoordinator.isForegroundBusy()

                if (speakAloud) {
                    voiceEngine.speak(finalMessage, reply.voiceToneStyle) {
                        if (keepConversationOpen) {
                            startBackgroundVoiceCapture(isFollowUp = true)
                        } else if (!stoppedByUser && wakeWordEnabled && hasMicPermission()) {
                            scheduleDeferredWakeArm(delayMs = 900L)
                        }
                    }
                } else if (!stoppedByUser && wakeWordEnabled && hasMicPermission()) {
                    scheduleDeferredWakeArm(delayMs = 900L)
                }
            }.onFailure {
                val localFallback = aiRepository.buildOfflineFallbackReply(
                    userMessage = userText,
                    profile = profile,
                    agendaItems = agenda,
                    deviceEvents = deviceEvents,
                    weather = weatherSnap,
                    news = newsSnap,
                    markets = marketsSnap,
                    inboxItems = inboxItems
                )
                val actionOutcome = if (localFallback.actionType != com.example.model.ButlerActionType.NONE) {
                    executeButlerAndDeviceAction(localFallback)
                } else ""
                val finalMessage = if (actionOutcome.isNotBlank() && !actionOutcome.startsWith("App attiva")) {
                    "${localFallback.spokenReply} $actionOutcome".trim()
                } else {
                    localFallback.spokenReply
                }
                repository.appendConversationMessage(
                    userId = LOCAL_USER_ID,
                    role = "AUREL",
                    text = finalMessage
                )
                updateNotification(
                    if (wakeWordEnabled) "In ascolto discreto • Dica \"$configuredWakeWord\" o \"Jarvis\""
                    else "AUREL pronto in background"
                )
                if (speakAloud) {
                    voiceEngine.speak(finalMessage, localFallback.voiceToneStyle) {
                        if (!stoppedByUser && wakeWordEnabled && hasMicPermission()) {
                            scheduleDeferredWakeArm(delayMs = 900L)
                        }
                    }
                }
            }
        }
    }

    private fun runBackgroundBriefing() {
        serviceScope.launch {
            unifiedAi.updateConfig(prefsStore.freeLlmConfig.first())
            updateNotification("Preparo il briefing della giornata in background...")
            val profile = repository.observeProfile(LOCAL_USER_ID).firstOrNull()
            val memories = repository.observeMemories(LOCAL_USER_ID).firstOrNull().orEmpty()
            val agenda = repository.observeAgendaItems(LOCAL_USER_ID).firstOrNull().orEmpty()
            val inboxItems = employeeRepo.observeInboxItems(LOCAL_USER_ID).firstOrNull().orEmpty()
            val deviceEvents = DeviceCalendarReader.readUpcomingEvents(applicationContext)

            val allowExternalIntel = prefsStore.privacyConsentConfig.first().externalServicesConsent
            val weatherJob = async {
                if (allowExternalIntel) {
                    withTimeoutOrNull(1_200L) {
                        liveIntel.fetchWeather(
                            profile?.cityName ?: "Milano",
                            profile?.latitude ?: 45.4642,
                            profile?.longitude ?: 9.1900
                        ).getOrNull()
                    }
                } else null
            }
            val newsJob = async { if (allowExternalIntel) withTimeoutOrNull(1_200L) { liveIntel.fetchLiveNews().getOrNull().orEmpty() } ?: emptyList() else emptyList() }
            val marketsJob = async { if (allowExternalIntel) withTimeoutOrNull(1_200L) { liveIntel.fetchLiveMarkets().getOrNull() } else null }

            val weather = weatherJob.await()
            val news = newsJob.await()
            val markets = marketsJob.await()

            aiRepository.generateMorningBriefing(
                profile = profile,
                memories = memories,
                agendaItems = agenda,
                deviceEvents = deviceEvents,
                weather = weather,
                news = news,
                markets = markets,
                inboxItems = inboxItems
            ).onSuccess { briefing ->
                repository.saveBriefingRecord(
                    userId = LOCAL_USER_ID,
                    dateKey = briefing.dateKey,
                    greeting = briefing.greeting,
                    summaryText = briefing.spokenScript
                )
                updateNotification(briefing.greeting)
                voiceEngine.speak(briefing.spokenScript) {
                    if (wakeWordEnabled && hasMicPermission()) scheduleDeferredWakeArm(delayMs = 900L)
                }
            }.onFailure {
                val localBriefing = aiRepository.buildLocalMorningBriefing(
                    profile = profile,
                    agendaItems = agenda,
                    deviceEvents = deviceEvents,
                    weather = weather,
                    news = news,
                    markets = markets,
                    inboxItems = inboxItems
                )
                repository.saveBriefingRecord(
                    userId = LOCAL_USER_ID,
                    dateKey = localBriefing.dateKey,
                    greeting = localBriefing.greeting,
                    summaryText = localBriefing.spokenScript
                )
                updateNotification(localBriefing.greeting)
                voiceEngine.speak(localBriefing.spokenScript) {
                    if (wakeWordEnabled && hasMicPermission()) scheduleDeferredWakeArm(delayMs = 900L)
                }
            }
        }
    }

    private fun runBackgroundWakeAlarm(hour: Int, minute: Int, autoBriefing: Boolean) {
        serviceScope.launch {
            val formattedTime = String.format(Locale.ITALIAN, "%d:%02d", hour, minute)
            val wakeSentence =
                "Buongiorno. Sono le $formattedTime. È iniziata una nuova giornata. " +
                    "Ho preparato per lei il riepilogo delle notizie, gli appuntamenti e tutte le informazioni importanti."
            updateNotification(wakeSentence)
            repository.appendConversationMessage(LOCAL_USER_ID, "AUREL", wakeSentence)
            voiceEngine.speak(wakeSentence) {
                if (autoBriefing) {
                    runBackgroundBriefing()
                }
            }
        }
    }

    private suspend fun executeButlerAndDeviceAction(reply: ButlerAiReply): String {
        val title = reply.actionTitle?.trim().orEmpty()
        when (reply.actionType) {
            ButlerActionType.ADD_REMINDER -> if (title.isNotEmpty()) {
                val whenMs = System.currentTimeMillis() + ((reply.delayMinutes ?: 60).coerceAtLeast(1) * 60_000L)
                repository.addAgendaItem(LOCAL_USER_ID, title, reply.actionNotes, AgendaItemType.REMINDER, whenMs, PriorityLevel.HIGH)
                return ""
            }
            ButlerActionType.ADD_APPOINTMENT -> if (title.isNotEmpty()) {
                val whenMs = System.currentTimeMillis() + ((reply.delayMinutes ?: 120).coerceAtLeast(1) * 60_000L)
                repository.addAgendaItem(LOCAL_USER_ID, title, reply.actionNotes, AgendaItemType.APPOINTMENT, whenMs, PriorityLevel.NORMAL)
                return ""
            }
            ButlerActionType.ADD_TASK -> if (title.isNotEmpty()) {
                repository.addAgendaItem(LOCAL_USER_ID, title, reply.actionNotes, AgendaItemType.TASK, 0L, PriorityLevel.NORMAL)
                return ""
            }
            ButlerActionType.SAVE_MEMORY -> if (title.isNotEmpty()) {
                repository.addMemory(LOCAL_USER_ID, MemoryCategory.fromRaw(reply.actionCategory), title, "AUREL_CONSENTED")
                return ""
            }
            ButlerActionType.GENERATE_BRIEFING -> {
                runBackgroundBriefing()
                return ""
            }
            ButlerActionType.READ_INBOX -> {
                employeeRepo.markAllInboxRead(LOCAL_USER_ID)
                return ""
            }
            ButlerActionType.REPLY_INBOX -> {
                val body = reply.actionNotes?.trim().orEmpty()
                if (title.isNotBlank() && body.isNotBlank()) {
                    val inbox = employeeRepo.observeInboxItems(LOCAL_USER_ID).firstOrNull().orEmpty()
                    val matched = inbox.firstOrNull {
                        it.sender.contains(title, ignoreCase = true) || it.title.contains(title, ignoreCase = true)
                    }
                    if (matched != null && AurelNotificationListenerService.sendDirectReply(applicationContext, matched.replyKey, body)) {
                        employeeRepo.markInboxReplied(LOCAL_USER_ID, matched.id)
                        employeeRepo.logAudit(LOCAL_USER_ID, "AURIEL", "Risposta vocale diretta (${matched.sourceApp})", "A ${matched.sender}: $body", false)
                        return "Risposta inviata a ${matched.sender}."
                    }
                    val res = if (reply.actionCategory.equals("EMAIL", ignoreCase = true) || matched?.channel == InboxChannel.EMAIL.name) {
                        DeviceControlManager.composeEmail(applicationContext, title, "Re: ${matched?.title ?: "Messaggio"}", body)
                    } else {
                        DeviceControlManager.composeWhatsApp(applicationContext, title, body)
                    }
                    return res.feedbackIt
                }
                return ""
            }
            ButlerActionType.ORGANIZE_FOLDER -> {
                val folderUri = prefsStore.backgroundControlConfig.first().authorizedFolderUri
                if (folderUri.isBlank()) {
                    return "Per riordinare i file selezioni prima la cartella in Dashboard Documenti."
                }
                val res = SafFolderOrganizer.analyzeAndOrganizeFolder(
                    context = applicationContext,
                    userId = LOCAL_USER_ID,
                    treeUri = android.net.Uri.parse(folderUri),
                    unifiedAi = unifiedAi
                )
                return res.getOrNull()?.let { summary ->
                    summary.analyzedDocuments.forEach { employeeRepo.saveDocument(it) }
                    employeeRepo.logAudit(LOCAL_USER_ID, "AURIEL", "Riordino cartella vocale", summary.summaryIt, true)
                    summary.summaryIt
                } ?: "Non sono riuscito ad accedere alla cartella."
            }
            ButlerActionType.CREATE_PRESENTATION -> {
                val topic = title.ifBlank { reply.actionNotes ?: "Presentazione AUREL" }
                val res = PresentationStudioEngine.createPresentation(applicationContext, topic, "", unifiedAi)
                return res.getOrNull()?.let { art ->
                    employeeRepo.logAudit(LOCAL_USER_ID, "AURIEL", "Creazione PowerPoint", art.previewSummary, true)
                    art.previewSummary
                } ?: ""
            }
            ButlerActionType.CREATE_DOCUMENT -> {
                val topic = title.ifBlank { reply.actionNotes ?: "Documento AUREL" }
                val res = PresentationStudioEngine.createWrittenDocument(applicationContext, topic, "", unifiedAi)
                return res.getOrNull()?.let { art ->
                    employeeRepo.logAudit(LOCAL_USER_ID, "AURIEL", "Redazione documento", art.previewSummary, true)
                    art.previewSummary
                } ?: ""
            }
            ButlerActionType.RUN_AUTOPILOT -> {
                val res = AutopilotEngine.runCorrelatedCycle(
                    context = applicationContext,
                    userId = LOCAL_USER_ID,
                    butlerRepo = repository,
                    employeeRepo = employeeRepo,
                    markRepo = markRepo,
                    liveIntel = liveIntel,
                    prefsStore = prefsStore,
                    unifiedAi = unifiedAi,
                    forceFolderOrganization = true
                )
                return res.getOrNull()?.spokenDigestIt.orEmpty()
            }
            ButlerActionType.ANALYZE_SOCIAL -> {
                AurelAccessibilityService.instance?.captureActiveWindowIfSocial()
                val targetRaw = reply.actionCategory?.takeIf { it.isNotBlank() } ?: title
                val platform = SocialPlatform.fromRaw(targetRaw)
                val snapshots = AurelAccessibilityService.getCapturedSocialSnapshots()
                if (snapshots.isEmpty() && targetRaw.isNotBlank()) {
                    return DeviceControlManager.openSocialPlatformApp(applicationContext, platform).feedbackIt
                }
                return ""
            }
            else -> {
                val deviceRes = DeviceControlManager.executeAction(applicationContext, reply)
                return if (deviceRes.handled) deviceRes.feedbackIt else ""
            }
        }
        return ""
    }

    private fun needsLiveIntelForBgQuery(query: String): Boolean {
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

    private fun updateNotification(body: String) {
        _lastBackgroundStatus.value = body
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(body))
    }

    private fun buildNotification(body: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            101,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val overlayIntent = PendingIntent.getActivity(
            this,
            102,
            Intent(this, AurelOverlayActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val remoteInput = RemoteInput.Builder(KEY_REMOTE_REPLY)
            .setLabel("Scrivi un comando ad Aurel...")
            .build()

        val replyFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }

        val remoteCommandPending = PendingIntent.getService(
            this,
            103,
            Intent(this, AurelBackgroundService::class.java).apply { action = ACTION_REMOTE_COMMAND },
            replyFlags
        )

        val replyAction = NotificationCompat.Action.Builder(
            android.R.drawable.ic_menu_send,
            "Comanda",
            remoteCommandPending
        )
            .addRemoteInput(remoteInput)
            .build()

        val rearmPending = PendingIntent.getService(
            this,
            106,
            Intent(this, AurelBackgroundService::class.java).apply { action = ACTION_REARM_WAKE_WORD },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseMicPending = PendingIntent.getService(
            this,
            107,
            Intent(this, AurelBackgroundService::class.java).apply { action = ACTION_PAUSE_WAKE_WORD },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val briefingPending = PendingIntent.getService(
            this,
            104,
            Intent(this, AurelBackgroundService::class.java).apply { action = ACTION_QUICK_BRIEFING },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopPending = PendingIntent.getService(
            this,
            105,
            Intent(this, AurelBackgroundService::class.java).apply { action = ACTION_STOP_SERVICE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("AUREL • Maggiordomo Sempre Attivo")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(replyAction)
            .addAction(android.R.drawable.ic_btn_speak_now, "Parla", overlayIntent)

        if (bootStartedWithoutMicFgs || wakeAutoPaused || !wakeWordEnabled) {
            builder.addAction(android.R.drawable.ic_btn_speak_now, "Ascolto", rearmPending)
        } else {
            builder.addAction(android.R.drawable.ic_media_pause, "Pausa Mic", pauseMicPending)
        }

        return builder
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPending)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        getString(R.string.bg_channel_name),
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = getString(R.string.bg_channel_description)
                    }
                )
            }
        }
    }

    override fun onDestroy() {
        _isRunning.value = false
        voiceEngine.release()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_ALWAYS_ON = "com.example.action.START_ALWAYS_ON"
        const val ACTION_STOP_SERVICE = "com.example.action.STOP_AUREL_BG"
        const val ACTION_SPEAK_OR_LISTEN = "com.example.action.SPEAK_OR_LISTEN"
        const val ACTION_REARM_WAKE_WORD = "com.example.action.REARM_WAKE_WORD"
        const val ACTION_PAUSE_WAKE_WORD = "com.example.action.PAUSE_WAKE_WORD"
        const val ACTION_REMOTE_COMMAND = "com.example.action.REMOTE_COMMAND"
        const val ACTION_QUICK_BRIEFING = "com.example.action.QUICK_BRIEFING"
        const val ACTION_TRIGGER_WAKE_ALARM = "com.example.action.TRIGGER_WAKE_ALARM"
        const val EXTRA_WAKE_WORD_ENABLED = "extra_wake_word_enabled"
        const val EXTRA_ALLOW_MIC_FGS = "extra_allow_mic_fgs"
        const val EXTRA_REMOTE_TEXT = "extra_remote_text"
        const val KEY_REMOTE_REPLY = "key_aurel_remote_reply"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _lastBackgroundStatus = MutableStateFlow("Servizio in background pronto")
        val lastBackgroundStatus: StateFlow<String> = _lastBackgroundStatus.asStateFlow()

        fun startAlwaysOn(context: Context, enableWakeWord: Boolean) {
            val intent = Intent(context, AurelBackgroundService::class.java).apply {
                action = ACTION_START_ALWAYS_ON
                putExtra(EXTRA_WAKE_WORD_ENABLED, enableWakeWord)
                putExtra(EXTRA_ALLOW_MIC_FGS, true)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun startAlwaysOnAfterBoot(context: Context, enableWakeWord: Boolean) {
            val intent = Intent(context, AurelBackgroundService::class.java).apply {
                action = ACTION_START_ALWAYS_ON
                putExtra(EXTRA_WAKE_WORD_ENABLED, enableWakeWord)
                putExtra(EXTRA_ALLOW_MIC_FGS, false)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stopAlwaysOn(context: Context) {
            val intent = Intent(context, AurelBackgroundService::class.java).apply {
                action = ACTION_STOP_SERVICE
            }
            context.startService(intent)
        }

        fun triggerWakeAlarmInBackground(
            context: Context,
            hour: Int,
            minute: Int,
            autoBriefing: Boolean
        ) {
            val intent = Intent(context, AurelBackgroundService::class.java).apply {
                action = ACTION_TRIGGER_WAKE_ALARM
                putExtra("extra_alarm_hour", hour)
                putExtra("extra_alarm_minute", minute)
                putExtra("extra_auto_briefing", autoBriefing)
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
