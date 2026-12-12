package com.example.viewmodel

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.ButlerAiRepository
import com.example.ai.IntegrationsPreferencesStore
import com.example.alarm.ButlerAlarmScheduler
import com.example.background.AurelBackgroundService
import com.example.control.DeviceCapabilitiesSnapshot
import com.example.control.DeviceControlManager
import com.example.data.ButlerRepository
import com.example.data.DeviceCalendarReader
import com.example.model.AgendaItem
import com.example.model.AgendaItemType
import com.example.model.ButlerActionType
import com.example.model.ButlerCoreState
import com.example.model.ButlerMemory
import com.example.model.ButlerProfile
import com.example.model.ButlerVisualStage
import com.example.model.CapturedInboxItem
import com.example.model.ConversationMessage
import com.example.model.DailyBriefingRecord
import com.example.model.DeviceCalendarEvent
import com.example.model.MarketSnapshot
import com.example.model.MemoryCategory
import com.example.model.MorningBriefing
import com.example.model.NewsArticle
import com.example.model.PriorityLevel
import com.example.model.VisualCardType
import com.example.model.VoiceGender
import com.example.model.WakeAlarm
import com.example.model.WakeMode
import com.example.model.WeatherSnapshot
import com.example.network.LiveIntelRepository
import com.example.voice.AurelVoiceEngine
import com.example.voice.ElevenLabsTtsClient
import com.example.voice.ElevenLabsVoiceConfig
import android.location.Location
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val TAG = "ButlerViewModel"
private const val STOP_TIMEOUT_MS = 5000L

sealed interface StreamState<out T> {
    data object Loading : StreamState<Nothing>
    data class Success<T>(val data: T) : StreamState<T>
    data class Error(val message: String) : StreamState<Nothing>
}

class ButlerViewModel(
    private val appContext: Context,
    private val repository: ButlerRepository,
    private val liveIntel: LiveIntelRepository,
    private val aiRepository: ButlerAiRepository,
    val voiceEngine: AurelVoiceEngine,
    val currentUserId: String,
    private val userDisplayName: String?
) : ViewModel() {

    private val prefsStore = IntegrationsPreferencesStore(appContext)

    private fun <T> Flow<T>.toStreamState(fallbackLabel: String): StateFlow<StreamState<T>> =
        this.map<T, StreamState<T>> { StreamState.Success(it) }
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Stream error ($fallbackLabel)", error)
                emit(StreamState.Error(error.localizedMessage ?: fallbackLabel))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = StreamState.Loading
            )

    val profileState: StateFlow<StreamState<ButlerProfile?>> =
        repository.observeProfile(currentUserId).toStreamState("Errore caricamento profilo Aurel")

    val memoriesState: StateFlow<StreamState<List<ButlerMemory>>> =
        repository.observeMemories(currentUserId).toStreamState("Errore caricamento memoria")

    val agendaState: StateFlow<StreamState<List<AgendaItem>>> =
        repository.observeAgendaItems(currentUserId).toStreamState("Errore caricamento agenda")

    val alarmsState: StateFlow<StreamState<List<WakeAlarm>>> =
        repository.observeWakeAlarms(currentUserId).toStreamState("Errore caricamento sveglia")

    val conversationsState: StateFlow<StreamState<List<ConversationMessage>>> =
        repository.observeConversations(currentUserId).toStreamState("Errore cronologia conversazioni")

    val briefingsState: StateFlow<StreamState<List<DailyBriefingRecord>>> =
        repository.observeBriefings(currentUserId).toStreamState("Errore archivio briefing")

    private val _weather = MutableStateFlow<WeatherSnapshot?>(null)
    val weather: StateFlow<WeatherSnapshot?> = _weather.asStateFlow()

    private val _news = MutableStateFlow<List<NewsArticle>>(emptyList())
    val news: StateFlow<List<NewsArticle>> = _news.asStateFlow()

    private val _markets = MutableStateFlow<MarketSnapshot?>(null)
    val markets: StateFlow<MarketSnapshot?> = _markets.asStateFlow()

    private val _deviceEvents = MutableStateFlow<List<DeviceCalendarEvent>>(emptyList())
    val deviceEvents: StateFlow<List<DeviceCalendarEvent>> = _deviceEvents.asStateFlow()

    private val _morningBriefing = MutableStateFlow<MorningBriefing?>(null)
    val morningBriefing: StateFlow<MorningBriefing?> = _morningBriefing.asStateFlow()

    private val _isRefreshingIntel = MutableStateFlow(false)
    val isRefreshingIntel: StateFlow<Boolean> = _isRefreshingIntel.asStateFlow()

    private val _isThinking = MutableStateFlow(false)
    private val _isExecuting = MutableStateFlow(false)
    private val _externalExecuting = MutableStateFlow(false)
    private val _isAlarmActive = MutableStateFlow(false)

    private val _isGeneratingBriefing = MutableStateFlow(false)
    val isGeneratingBriefing: StateFlow<Boolean> = _isGeneratingBriefing.asStateFlow()

    private val _visualStage = MutableStateFlow(ButlerVisualStage())
    val visualStage: StateFlow<ButlerVisualStage> = _visualStage.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _isOnline = MutableStateFlow(true)
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private val _alarmScheduleStatus = MutableStateFlow<ButlerAlarmScheduler.ScheduleStatus?>(null)
    val alarmScheduleStatus: StateFlow<ButlerAlarmScheduler.ScheduleStatus?> = _alarmScheduleStatus.asStateFlow()

    val isBackgroundActive: StateFlow<Boolean> = AurelBackgroundService.isRunning
    val backgroundStatus: StateFlow<String> = AurelBackgroundService.lastBackgroundStatus

    private val _capabilities = MutableStateFlow(
        DeviceControlManager.getCapabilitiesSnapshot(appContext, AurelBackgroundService.isRunning.value)
    )
    val capabilities: StateFlow<DeviceCapabilitiesSnapshot> = _capabilities.asStateFlow()

    val elevenLabsConfig: StateFlow<ElevenLabsVoiceConfig> = prefsStore.elevenLabsConfig.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = ElevenLabsVoiceConfig()
    )

    private val _elevenLabsStatus = MutableStateFlow<String?>(null)
    val elevenLabsStatus: StateFlow<String?> = _elevenLabsStatus.asStateFlow()

    private val _isTestingVoice = MutableStateFlow(false)
    val isTestingVoice: StateFlow<Boolean> = _isTestingVoice.asStateFlow()

    var employeeContextSnapshot: EmployeeAiContextSnapshot = EmployeeAiContextSnapshot()
    var onStartAutonomousGoal: ((String) -> Unit)? = null
    var onProactiveCheckRequested: (() -> Unit)? = null
    var onCreateSocialDraftRequested: ((String, String) -> Unit)? = null
    var onAnalyzeSocialRequested: ((String?) -> Unit)? = null
    var onReadInboxRequested: (() -> Unit)? = null
    var onReplyInboxRequested: ((target: String, message: String, channelHint: String?) -> Unit)? = null
    var onOrganizeFolderRequested: (() -> Unit)? = null
    var onCreatePresentationRequested: ((topic: String) -> Unit)? = null
    var onCreateDocumentRequested: ((topic: String) -> Unit)? = null
    var onRunAutopilotRequested: (() -> Unit)? = null

    fun setExternalExecuting(running: Boolean) {
        _externalExecuting.value = running
    }

    private val executingCombined: Flow<Boolean> = combine(_isExecuting, _externalExecuting) { local, external ->
        local || external
    }

    private val listeningPair: Flow<Pair<Boolean, Boolean>> = combine(
        voiceEngine.isListening,
        voiceEngine.isWakeWordListening
    ) { listening, wakeWord -> listening to wakeWord }

    val coreState: StateFlow<ButlerCoreState> = combine(
        _isAlarmActive,
        executingCombined,
        _isThinking,
        voiceEngine.isSpeaking,
        listeningPair
    ) { alarmActive, executing, thinking, speaking, (listening, wakeWord) ->
        when {
            alarmActive -> ButlerCoreState.ALARM_ACTIVE
            executing -> ButlerCoreState.EXECUTING
            thinking -> ButlerCoreState.THINKING
            speaking -> ButlerCoreState.SPEAKING
            listening -> ButlerCoreState.LISTENING
            wakeWord -> ButlerCoreState.WAKE_WORD_ARMED
            else -> ButlerCoreState.IDLE
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = ButlerCoreState.IDLE
    )

    init {
        initializeUserAndIntel()
        observeVoicePreferences()
    }

    private fun initializeUserAndIntel() {
        viewModelScope.launch {
            val res = repository.ensureDefaultsInitialized(currentUserId, userDisplayName)
            if (res.isFailure) {
                android.util.Log.w("ButlerViewModel", "Default initialization warning", res.exceptionOrNull())
            }
            val bgConfig = prefsStore.backgroundControlConfig.first()
            val notifOk = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            val micOk = ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (bgConfig.alwaysOnEnabled && (micOk || notifOk) && !AurelBackgroundService.isRunning.value) {
                runCatching {
                    AurelBackgroundService.startAlwaysOn(
                        context = appContext,
                        enableWakeWord = bgConfig.wakeWordEnabled && micOk
                    )
                }
            } else if (!bgConfig.alwaysOnEnabled && micOk) {
                val prof = repository.observeProfile(currentUserId).first()
                if (prof?.wakeWordEnabled == true) {
                    armWakeWordIfEnabled(prof.wakeWord)
                }
            }
            val consent = prefsStore.privacyConsentConfig.first()
            if (consent.externalServicesConsent) {
                refreshLiveIntel(cityOverride = null, latOverride = null, lonOverride = null)
            }
        }
    }

    private fun observeVoicePreferences() {
        viewModelScope.launch {
            profileState.collect { state ->
                if (state is StreamState.Success && state.data != null) {
                    val prof = state.data
                    voiceEngine.setVoiceGender(VoiceGender.fromRaw(prof.voiceGender))
                    if (_weather.value == null && prefsStore.privacyConsentConfig.first().externalServicesConsent) {
                        refreshWeatherForCity(prof.cityName, prof.latitude, prof.longitude)
                    }
                }
            }
        }
        viewModelScope.launch {
            alarmsState.collect { state ->
                if (state is StreamState.Success) {
                    val primary = state.data.firstOrNull()
                    if (primary != null) {
                        voiceEngine.setVolumePercent(primary.volumePercent)
                    }
                }
            }
        }
        viewModelScope.launch {
            prefsStore.elevenLabsConfig.collect { cfg ->
                voiceEngine.setElevenLabsConfig(cfg)
            }
        }
    }

    fun saveAndDiscoverElevenLabsConfig(config: ElevenLabsVoiceConfig, autoDiscoverVoices: Boolean = true) {
        viewModelScope.launch {
            val trimmedKey = config.apiKey.trim()
            var toSave = config.copy(apiKey = trimmedKey)
            prefsStore.saveElevenLabsConfig(toSave)
            voiceEngine.setElevenLabsConfig(toSave)

            if (trimmedKey.isBlank()) {
                _elevenLabsStatus.value =
                    "Chiave ElevenLabs rimossa: attiva la Voce Neurale HD locale super-umana."
                return@launch
            }

            if (!autoDiscoverVoices) {
                _elevenLabsStatus.value =
                    "Voci ElevenLabs salvate: Uomo (${toSave.maleVoiceName}) • Donna (${toSave.femaleVoiceName})."
                return@launch
            }

            _isTestingVoice.value = true
            _elevenLabsStatus.value = "Connessione a ElevenLabs e ricerca migliori voci italiane Uomo/Donna..."
            val client = ElevenLabsTtsClient(appContext = appContext)
            val discovered = client.discoverBestItalianPair(trimmedKey)
            _isTestingVoice.value = false

            discovered.onSuccess { pair ->
                toSave = toSave.copy(
                    maleVoiceId = pair.maleVoiceId,
                    maleVoiceName = pair.maleVoiceName,
                    femaleVoiceId = pair.femaleVoiceId,
                    femaleVoiceName = pair.femaleVoiceName,
                    autoDiscoveredAccountVoices = true
                )
                prefsStore.saveElevenLabsConfig(toSave)
                voiceEngine.setElevenLabsConfig(toSave)
                _elevenLabsStatus.value = if (pair.nativeItalianCount > 0) {
                    "ElevenLabs attivo (~0,5s): rilevate ${pair.nativeItalianCount} voci IT native • Uomo: ${pair.maleVoiceName} • Donna: ${pair.femaleVoiceName}"
                } else {
                    "ElevenLabs attivo (~0,5s Flash v2.5 IT): Uomo: ${pair.maleVoiceName} • Donna: ${pair.femaleVoiceName}"
                }
            }.onFailure { err ->
                _elevenLabsStatus.value =
                    "Chiave salvata, ma verifica fallita (${err.localizedMessage ?: "controllare chiave/rete"}). Fallback vocale attivo."
            }
        }
    }

    fun testVoicePreview(gender: VoiceGender, overrideConfig: ElevenLabsVoiceConfig? = null) {
        viewModelScope.launch {
            _isTestingVoice.value = true
            voiceEngine.setVoiceGender(gender)
            val activeCfg = overrideConfig ?: elevenLabsConfig.value
            val sample = if (gender == VoiceGender.MALE) {
                "Buongiorno, signore. Sono Aurel. La mia voce maschile è calibrata per risponderle con naturalezza in mezzo secondo."
            } else {
                "Buongiorno, signore. Sono Aurel. La mia voce femminile è calibrata per risponderle con calore e rapidità."
            }

            if (activeCfg.isConfigured) {
                _elevenLabsStatus.value = "Avvio test vocale ElevenLabs (${gender.labelIt})..."
                val res = voiceEngine.testElevenLabsVoice(gender, sample, activeCfg)
                res.onSuccess { msg ->
                    _elevenLabsStatus.value = "Test completato: $msg"
                }.onFailure { err ->
                    _elevenLabsStatus.value =
                        "ElevenLabs non disponibile (${err.localizedMessage ?: "errore"}); avvio Voce Neurale locale."
                    voiceEngine.speak(sample)
                }
            } else {
                _elevenLabsStatus.value = "Test Voce Neurale Locale (${gender.labelIt}) in corso..."
                voiceEngine.speak(sample)
            }
            _isTestingVoice.value = false
        }
    }

    fun updateConnectivity(context: Context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork
        val caps = if (network != null) cm.getNetworkCapabilities(network) else null
        _isOnline.value = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    fun refreshLiveIntel(
        cityOverride: String? = null,
        latOverride: Double? = null,
        lonOverride: Double? = null,
        bypassConsentCheck: Boolean = false
    ) {
        viewModelScope.launch {
            if (!bypassConsentCheck && !prefsStore.privacyConsentConfig.first().externalServicesConsent) {
                _isRefreshingIntel.value = false
                _statusBanner.value = "Servizi esterni (meteo, notizie, mercati) bloccati prima del consenso Privacy."
                return@launch
            }
            _isRefreshingIntel.value = true
            val prof = (profileState.value as? StreamState.Success)?.data
            val city = cityOverride ?: prof?.cityName ?: "Milano"
            val lat = latOverride ?: prof?.latitude ?: 45.4642
            val lon = lonOverride ?: prof?.longitude ?: 9.1900

            val weatherJob = async { liveIntel.fetchWeather(city, lat, lon) }
            val newsJob = async { liveIntel.fetchLiveNews() }
            val marketsJob = async { liveIntel.fetchLiveMarkets() }

            weatherJob.await().onSuccess { _weather.value = it }
            newsJob.await().onSuccess { _news.value = it }
            marketsJob.await().onSuccess { _markets.value = it }
            _isRefreshingIntel.value = false
        }
    }

    private fun refreshWeatherForCity(city: String, lat: Double, lon: Double) {
        viewModelScope.launch {
            if (!prefsStore.privacyConsentConfig.first().externalServicesConsent) return@launch
            liveIntel.fetchWeather(city, lat, lon).onSuccess { _weather.value = it }
        }
    }

    @SuppressLint("MissingPermission")
    fun syncGpsWeather(context: Context) {
        viewModelScope.launch {
            if (!prefsStore.privacyConsentConfig.first().externalServicesConsent) {
                _statusBanner.value = "Accetta il consenso ai servizi esterni per aggiornare il meteo GPS."
                return@launch
            }
            try {
                val fused = LocationServices.getFusedLocationProviderClient(context)
                val loc: Location? = suspendCancellableCoroutine { cont ->
                    fused.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, null)
                        .addOnSuccessListener { location -> if (cont.isActive) cont.resume(location) }
                        .addOnFailureListener { exc -> if (cont.isActive) cont.resumeWithException(exc) }
                        .addOnCanceledListener { cont.cancel() }
                }
                if (loc != null) {
                    liveIntel.fetchWeather("Posizione attuale", loc.latitude, loc.longitude)
                        .onSuccess { _weather.value = it }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "GPS weather lookup unavailable", e)
            }
        }
    }

    fun refreshDeviceCalendar(context: Context) {
        viewModelScope.launch {
            _deviceEvents.value = DeviceCalendarReader.readUpcomingEvents(context)
        }
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun refreshCapabilities(context: Context = appContext) {
        _capabilities.value = DeviceControlManager.getCapabilitiesSnapshot(
            context,
            AurelBackgroundService.isRunning.value
        )
    }

    fun toggleAlwaysOnBackground(
        context: Context,
        enable: Boolean,
        enableWakeWord: Boolean
    ) {
        val effectiveWake = enable && enableWakeWord
        viewModelScope.launch {
            prefsStore.saveBackgroundControlConfig(
                alwaysOnEnabled = enable,
                wakeWordEnabled = effectiveWake
            )
            val prof = (profileState.value as? StreamState.Success)?.data
            if (prof != null && prof.wakeWordEnabled != effectiveWake) {
                repository.updateProfile(
                    userId = currentUserId,
                    userHonorific = prof.userHonorific,
                    voiceGender = VoiceGender.fromRaw(prof.voiceGender),
                    continuousListening = prof.continuousListening,
                    wakeWordEnabled = effectiveWake,
                    wakeWord = prof.wakeWord.ifBlank { "Aurel" },
                    cityName = prof.cityName,
                    latitude = prof.latitude,
                    longitude = prof.longitude,
                    interests = prof.interests,
                    externalPhoneProvider = prof.externalPhoneProvider,
                    externalPhoneNumber = prof.externalPhoneNumber,
                    memoryConsentGranted = prof.memoryConsentGranted
                )
            }
        }
        if (enable) {
            // Hand microphone cleanly to the background service without dual-recognizer conflicts
            voiceEngine.stopWakeWordListening()
            AurelBackgroundService.startAlwaysOn(context, effectiveWake)
            _statusBanner.value = if (effectiveWake) {
                "AUREL sempre attivo • Dica \"Aurel\" o \"Jarvis\" (microfono gestito senza blocchi)."
            } else {
                "AUREL attivo in background nella barra notifiche (microfono libero)."
            }
        } else {
            AurelBackgroundService.stopAlwaysOn(context)
            _statusBanner.value = "Servizio in background di AUREL disattivato."
        }
        refreshCapabilities(context)
    }

    fun ensureAlwaysOnActiveIfEnabled(context: Context = appContext) {
        viewModelScope.launch {
            val bgConfig = prefsStore.backgroundControlConfig.first()
            if (!bgConfig.alwaysOnEnabled) return@launch
            val micOk = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            val notifOk = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            if (micOk || notifOk) {
                val prof = (profileState.value as? StreamState.Success)?.data
                val wantWake = bgConfig.wakeWordEnabled && (prof?.wakeWordEnabled != false) && micOk
                voiceEngine.stopWakeWordListening()
                runCatching {
                    AurelBackgroundService.startAlwaysOn(context, enableWakeWord = wantWake)
                }
                refreshCapabilities(context)
            }
        }
    }

    fun onMicTapped(hasRecordPermission: Boolean) {
        if (!hasRecordPermission) {
            _statusBanner.value = "Consenta l'accesso al microfono per dialogare con AUREL."
            return
        }
        ensureAlwaysOnActiveIfEnabled(appContext)
        if (voiceEngine.isSpeaking.value) {
            // Barge-in interruption: stop Aurel and listen to the user immediately
            voiceEngine.interruptSpeech()
            _isAlarmActive.value = false
            startVoiceCapture()
            return
        }
        if (voiceEngine.isListening.value) {
            voiceEngine.stopListening()
            return
        }
        startVoiceCapture()
    }

    private fun startVoiceCapture(
        suppressSilenceError: Boolean = false,
        onNoSpeech: (() -> Unit)? = null
    ) {
        voiceEngine.startListening(
            suppressSilenceError = suppressSilenceError,
            onNoSpeech = onNoSpeech
        ) { transcript ->
            if (transcript.isNotBlank()) {
                submitUserQuery(transcript, speakReply = true)
            }
        }
    }

    private fun startFollowUpVoiceCapture() {
        val micOk = ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!micOk) return
        startVoiceCapture(suppressSilenceError = true) {
            val currentProf = (profileState.value as? StreamState.Success)?.data
            if (currentProf?.wakeWordEnabled == true && !AurelBackgroundService.isRunning.value) {
                armWakeWordIfEnabled(currentProf.wakeWord)
            }
        }
    }

    fun interruptSpeaking() {
        voiceEngine.interruptSpeech()
        _isAlarmActive.value = false
    }

    fun replayLastSpeech() {
        if (voiceEngine.canResumeLastSpeech()) {
            voiceEngine.replayLastSpeech()
        }
    }

    fun toggleWakeWordMode(enabled: Boolean, hasRecordPermission: Boolean) {
        val prof = (profileState.value as? StreamState.Success)?.data ?: return
        if (enabled && !hasRecordPermission) {
            _statusBanner.value = "Serve il permesso microfono per attivare la parola di risveglio."
            return
        }
        if (enabled && !voiceEngine.isSpeechRecognitionSupported) {
            _statusBanner.value = "Riconoscimento vocale di sistema non disponibile su questo dispositivo."
            return
        }
        viewModelScope.launch {
            repository.updateProfile(
                userId = currentUserId,
                userHonorific = prof.userHonorific,
                voiceGender = VoiceGender.fromRaw(prof.voiceGender),
                continuousListening = prof.continuousListening,
                wakeWordEnabled = enabled,
                wakeWord = prof.wakeWord,
                cityName = prof.cityName,
                latitude = prof.latitude,
                longitude = prof.longitude,
                interests = prof.interests,
                externalPhoneProvider = prof.externalPhoneProvider,
                externalPhoneNumber = prof.externalPhoneNumber,
                memoryConsentGranted = prof.memoryConsentGranted
            )
            if (enabled) {
                prefsStore.saveBackgroundControlConfig(
                    alwaysOnEnabled = AurelBackgroundService.isRunning.value,
                    wakeWordEnabled = true
                )
                if (AurelBackgroundService.isRunning.value) {
                    voiceEngine.stopWakeWordListening()
                    AurelBackgroundService.startAlwaysOn(appContext, enableWakeWord = true)
                } else {
                    armWakeWordIfEnabled(prof.wakeWord)
                }
            } else {
                prefsStore.saveBackgroundControlConfig(
                    alwaysOnEnabled = AurelBackgroundService.isRunning.value,
                    wakeWordEnabled = false
                )
                voiceEngine.stopWakeWordListening()
                if (AurelBackgroundService.isRunning.value) {
                    AurelBackgroundService.startAlwaysOn(appContext, enableWakeWord = false)
                }
            }
        }
    }

    fun armWakeWordIfEnabled(wakeWord: String = "Aurel") {
        if (AurelBackgroundService.isRunning.value) return
        voiceEngine.startWakeWordListening(wakeWord) { inlineCommand ->
            if (!inlineCommand.isNullOrBlank()) {
                // Single-command flow: "Aurel accendi la torcia" runs directly!
                submitUserQuery(inlineCommand, speakReply = true)
            } else {
                val honorific = (profileState.value as? StreamState.Success)?.data?.userHonorific ?: "signore"
                voiceEngine.speak("Dimmi pure, $honorific.") {
                    startVoiceCapture(suppressSilenceError = true) {
                        armWakeWordIfEnabled(wakeWord)
                    }
                }
            }
        }
    }

    fun submitUserQuery(query: String, speakReply: Boolean = true) {
        val clean = query.trim()
        if (clean.isEmpty()) return

        viewModelScope.launch {
            _isAlarmActive.value = false
            val prof = (profileState.value as? StreamState.Success)?.data
            val mems = (memoriesState.value as? StreamState.Success)?.data.orEmpty()
            val agenda = (agendaState.value as? StreamState.Success)?.data.orEmpty()
            val history = (conversationsState.value as? StreamState.Success)?.data.orEmpty()

            repository.appendConversationMessage(currentUserId, "USER", clean)

            val instantReply = aiRepository.tryResolveInstantLocalCommand(clean, prof)
            if (instantReply != null) {
                repository.appendConversationMessage(
                    userId = currentUserId,
                    role = "AUREL",
                    text = instantReply.spokenReply
                )
                executeButlerAction(instantReply, prof)
                if (speakReply) {
                    voiceEngine.speak(instantReply.spokenReply, instantReply.voiceToneStyle) {
                        val currentProf = (profileState.value as? StreamState.Success)?.data
                        if (currentProf?.continuousListening != false) {
                            startFollowUpVoiceCapture()
                        } else if (currentProf.wakeWordEnabled) {
                            armWakeWordIfEnabled(currentProf.wakeWord)
                        }
                    }
                }
                return@launch
            }

            _isThinking.value = true

            val aiResult = aiRepository.askAurel(
                userMessage = clean,
                profile = prof,
                memories = mems,
                agendaItems = agenda,
                deviceEvents = _deviceEvents.value,
                recentMessages = history,
                weather = _weather.value,
                news = _news.value,
                markets = _markets.value,
                activeTasks = employeeContextSnapshot.activeTasks,
                pendingApprovals = employeeContextSnapshot.pendingApprovals,
                recentDocuments = employeeContextSnapshot.recentDocuments,
                recentVideos = employeeContextSnapshot.recentVideos,
                recentSocialPosts = employeeContextSnapshot.recentSocialPosts,
                leadNamesSummary = employeeContextSnapshot.leadNamesSummary,
                inboxItems = employeeContextSnapshot.recentInbox
            )

            _isThinking.value = false

            aiResult.onSuccess { reply ->
                repository.appendConversationMessage(
                    userId = currentUserId,
                    role = "AUREL",
                    text = reply.spokenReply,
                    visualTopic = reply.visualTopic,
                    visualCategory = reply.visualCardType.name
                )

                updateVisualStageForReply(
                    cardType = reply.visualCardType,
                    topic = reply.visualTopic,
                    wikipediaQuery = reply.wikipediaQuery
                )

                executeButlerAction(reply, prof)

                if (speakReply) {
                    voiceEngine.speak(reply.spokenReply, reply.voiceToneStyle) {
                        val currentProf = (profileState.value as? StreamState.Success)?.data
                        if (currentProf?.continuousListening != false) {
                            startFollowUpVoiceCapture()
                        } else if (currentProf.wakeWordEnabled) {
                            armWakeWordIfEnabled(currentProf.wakeWord)
                        }
                    }
                }
            }.onFailure {
                val localFallback = aiRepository.buildOfflineFallbackReply(
                    userMessage = clean,
                    profile = prof,
                    agendaItems = agenda,
                    deviceEvents = _deviceEvents.value,
                    weather = _weather.value,
                    news = _news.value,
                    markets = _markets.value,
                    inboxItems = employeeContextSnapshot.recentInbox
                )
                repository.appendConversationMessage(
                    userId = currentUserId,
                    role = "AUREL",
                    text = localFallback.spokenReply
                )
                executeButlerAction(localFallback, prof)
                if (speakReply) {
                    voiceEngine.speak(localFallback.spokenReply, localFallback.voiceToneStyle) {
                        val currentProf = (profileState.value as? StreamState.Success)?.data
                        if (currentProf?.continuousListening != false) {
                            startFollowUpVoiceCapture()
                        } else if (currentProf.wakeWordEnabled) {
                            armWakeWordIfEnabled(currentProf.wakeWord)
                        }
                    }
                }
            }
        }
    }

    private suspend fun updateVisualStageForReply(
        cardType: VisualCardType,
        topic: String?,
        wikipediaQuery: String?
    ) {
        when (cardType) {
            VisualCardType.TOPIC_PHOTO -> {
                val query = wikipediaQuery ?: topic
                val consent = prefsStore.privacyConsentConfig.first()
                val allowExternalMedia = consent.externalServicesConsent && consent.mediaEmbedsConsent
                val wiki = if (!query.isNullOrBlank() && allowExternalMedia) {
                    liveIntel.fetchWikipediaVisual(query)
                } else null
                _visualStage.value = ButlerVisualStage(
                    cardType = VisualCardType.TOPIC_PHOTO,
                    title = wiki?.title ?: topic ?: "Approfondimento visivo",
                    subtitle = wiki?.extract ?: if (!allowExternalMedia) {
                        "Contenuto esterno (Wikipedia/media) bloccato fino al consenso Privacy."
                    } else "",
                    wikipediaVisual = wiki
                )
            }
            VisualCardType.NEWS -> {
                val filtered = if (!topic.isNullOrBlank()) {
                    _news.value.filter {
                        it.title.contains(topic, ignoreCase = true) ||
                            it.category.contains(topic, ignoreCase = true)
                    }.ifEmpty { _news.value.take(3) }
                } else {
                    _news.value.take(3)
                }
                _visualStage.value = ButlerVisualStage(
                    cardType = VisualCardType.NEWS,
                    title = topic ?: "Ultime Notizie Verificate",
                    subtitle = "Fonti giornalistiche verificate in tempo reale",
                    highlightedNews = filtered.take(3)
                )
            }
            VisualCardType.FINANCE -> {
                _visualStage.value = ButlerVisualStage(
                    cardType = VisualCardType.FINANCE,
                    title = topic ?: "Mercati e Valute BCE",
                    subtitle = "Quotazioni aggiornate in tempo reale",
                    showConceptualFinanceArt = true
                )
            }
            VisualCardType.WEATHER -> {
                _visualStage.value = ButlerVisualStage(
                    cardType = VisualCardType.WEATHER,
                    title = _weather.value?.cityName ?: "Meteo Attuale",
                    subtitle = _weather.value?.conditionLabelIt ?: ""
                )
            }
            VisualCardType.AGENDA -> {
                _visualStage.value = ButlerVisualStage(
                    cardType = VisualCardType.AGENDA,
                    title = topic ?: "Agenda & Impegni",
                    subtitle = "Organizzazione della giornata"
                )
            }
            VisualCardType.BRIEFING -> {
                _visualStage.value = ButlerVisualStage(
                    cardType = VisualCardType.BRIEFING,
                    title = "Briefing della Giornata",
                    subtitle = "Rassegna completa in 12 punti"
                )
            }
            VisualCardType.NONE -> {
                // Preserve current stage unless cleared explicitly
            }
        }
    }

    private suspend fun executeButlerAction(reply: com.example.model.ButlerAiReply, profile: ButlerProfile?) {
        if (reply.actionType == ButlerActionType.NONE) return
        _isExecuting.value = true
        try {
            val title = reply.actionTitle?.trim().orEmpty()
            when (reply.actionType) {
                ButlerActionType.ADD_REMINDER -> if (title.isNotEmpty()) {
                    val whenMs = System.currentTimeMillis() + ((reply.delayMinutes ?: 60).coerceAtLeast(1) * 60_000L)
                    repository.addAgendaItem(
                        userId = currentUserId,
                        title = title,
                        notes = reply.actionNotes,
                        itemType = AgendaItemType.REMINDER,
                        scheduledAtEpochMs = whenMs,
                        priority = PriorityLevel.HIGH
                    )
                }
                ButlerActionType.ADD_APPOINTMENT -> if (title.isNotEmpty()) {
                    val whenMs = System.currentTimeMillis() + ((reply.delayMinutes ?: 120).coerceAtLeast(1) * 60_000L)
                    repository.addAgendaItem(
                        userId = currentUserId,
                        title = title,
                        notes = reply.actionNotes,
                        itemType = AgendaItemType.APPOINTMENT,
                        scheduledAtEpochMs = whenMs,
                        priority = PriorityLevel.NORMAL
                    )
                }
                ButlerActionType.ADD_TASK -> if (title.isNotEmpty()) {
                    repository.addAgendaItem(
                        userId = currentUserId,
                        title = title,
                        notes = reply.actionNotes,
                        itemType = AgendaItemType.TASK,
                        scheduledAtEpochMs = 0L,
                        priority = PriorityLevel.NORMAL
                    )
                }
                ButlerActionType.SAVE_MEMORY -> if (title.isNotEmpty()) {
                    if (profile?.memoryConsentGranted != false) {
                        repository.addMemory(
                            userId = currentUserId,
                            category = MemoryCategory.fromRaw(reply.actionCategory),
                            content = title,
                            source = "AUREL_CONSENTED"
                        )
                    }
                }
                ButlerActionType.GENERATE_BRIEFING -> {
                    generateMorningBriefing(speakAloud = false)
                }
                ButlerActionType.START_AUTONOMOUS_GOAL -> {
                    val goal = reply.autonomousGoal?.takeIf { it.isNotBlank() } ?: title.ifBlank { reply.spokenReply }
                    onStartAutonomousGoal?.invoke(goal)
                }
                ButlerActionType.PROACTIVE_CHECK -> {
                    onProactiveCheckRequested?.invoke()
                }
                ButlerActionType.CREATE_SOCIAL_DRAFT -> {
                    val topic = title.ifBlank { reply.actionNotes ?: "Aggiornamento attività" }
                    onCreateSocialDraftRequested?.invoke(reply.actionCategory ?: "INSTAGRAM", topic)
                }
                ButlerActionType.ANALYZE_SOCIAL -> {
                    onAnalyzeSocialRequested?.invoke(reply.actionCategory ?: title.ifBlank { null })
                }
                ButlerActionType.READ_INBOX -> {
                    onReadInboxRequested?.invoke()
                }
                ButlerActionType.REPLY_INBOX -> {
                    val recipient = title
                    val body = reply.actionNotes?.trim().orEmpty()
                    if (recipient.isNotBlank() && body.isNotBlank()) {
                        onReplyInboxRequested?.invoke(recipient, body, reply.actionCategory)
                    }
                }
                ButlerActionType.ORGANIZE_FOLDER -> {
                    onOrganizeFolderRequested?.invoke()
                }
                ButlerActionType.CREATE_PRESENTATION -> {
                    val topic = title.ifBlank { reply.actionNotes ?: "Presentazione Aziendale" }
                    onCreatePresentationRequested?.invoke(topic)
                }
                ButlerActionType.CREATE_DOCUMENT -> {
                    val topic = title.ifBlank { reply.actionNotes ?: "Documento Operativo" }
                    onCreateDocumentRequested?.invoke(topic)
                }
                ButlerActionType.RUN_AUTOPILOT -> {
                    onRunAutopilotRequested?.invoke()
                }
                ButlerActionType.NONE -> {}
                else -> {
                    val res = DeviceControlManager.executeAction(appContext, reply)
                    if (res.handled && res.feedbackIt.isNotBlank()) {
                        _statusBanner.value = res.feedbackIt
                    }
                }
            }
            kotlinx.coroutines.delay(550L)
        } finally {
            _isExecuting.value = false
        }
    }

    fun dismissVisualStage() {
        _visualStage.value = ButlerVisualStage()
    }

    fun generateMorningBriefing(speakAloud: Boolean = true) {
        viewModelScope.launch {
            _isGeneratingBriefing.value = true
            val prof = (profileState.value as? StreamState.Success)?.data
            val mems = (memoriesState.value as? StreamState.Success)?.data.orEmpty()
            val agenda = (agendaState.value as? StreamState.Success)?.data.orEmpty()

            val res = aiRepository.generateMorningBriefing(
                profile = prof,
                memories = mems,
                agendaItems = agenda,
                deviceEvents = _deviceEvents.value,
                weather = _weather.value,
                news = _news.value,
                markets = _markets.value,
                inboxItems = employeeContextSnapshot.recentInbox
            )

            _isGeneratingBriefing.value = false
            res.onSuccess { briefing ->
                _morningBriefing.value = briefing
                _visualStage.value = ButlerVisualStage(
                    cardType = VisualCardType.BRIEFING,
                    title = "Briefing del ${briefing.dateKey}",
                    subtitle = briefing.greeting
                )
                repository.saveBriefingRecord(
                    userId = currentUserId,
                    dateKey = briefing.dateKey,
                    greeting = briefing.greeting,
                    summaryText = briefing.spokenScript
                )
                if (speakAloud) {
                    voiceEngine.speak(briefing.spokenScript) {
                        _isAlarmActive.value = false
                    }
                }
            }.onFailure {
                val localBriefing = aiRepository.buildLocalMorningBriefing(
                    profile = prof,
                    agendaItems = agenda,
                    deviceEvents = _deviceEvents.value,
                    weather = _weather.value,
                    news = _news.value,
                    markets = _markets.value,
                    inboxItems = employeeContextSnapshot.recentInbox
                )
                _morningBriefing.value = localBriefing
                _visualStage.value = ButlerVisualStage(
                    cardType = VisualCardType.BRIEFING,
                    title = "Briefing del ${localBriefing.dateKey}",
                    subtitle = localBriefing.greeting
                )
                repository.saveBriefingRecord(
                    userId = currentUserId,
                    dateKey = localBriefing.dateKey,
                    greeting = localBriefing.greeting,
                    summaryText = localBriefing.spokenScript
                )
                if (speakAloud) {
                    voiceEngine.speak(localBriefing.spokenScript) {
                        _isAlarmActive.value = false
                    }
                } else {
                    _isAlarmActive.value = false
                }
            }
        }
    }

    fun triggerWakeAlarmSequence(hour: Int, minute: Int, autoBriefing: Boolean = true) {
        viewModelScope.launch {
            _isAlarmActive.value = true
            val formattedTime = String.format(Locale.ITALIAN, "%d:%02d", hour, minute)
            val wakeSentence =
                "Buongiorno. Sono le $formattedTime. È iniziata una nuova giornata. " +
                    "Ho preparato per lei il riepilogo delle notizie, gli appuntamenti e tutte le informazioni importanti."

            _visualStage.value = ButlerVisualStage(
                cardType = VisualCardType.BRIEFING,
                title = "Risveglio delle $formattedTime",
                subtitle = "Briefing mattutino in preparazione..."
            )

            repository.appendConversationMessage(
                userId = currentUserId,
                role = "AUREL",
                text = wakeSentence,
                visualTopic = "Sveglia $formattedTime",
                visualCategory = VisualCardType.BRIEFING.name
            )

            voiceEngine.speak(wakeSentence) {
                if (autoBriefing) {
                    generateMorningBriefing(speakAloud = true)
                } else {
                    _isAlarmActive.value = false
                }
            }
        }
    }

    fun updateProfileSettings(
        userHonorific: String,
        voiceGender: VoiceGender,
        continuousListening: Boolean,
        wakeWordEnabled: Boolean,
        wakeWord: String,
        cityName: String,
        interests: List<String>,
        externalPhoneProvider: String?,
        externalPhoneNumber: String?,
        memoryConsentGranted: Boolean
    ) {
        viewModelScope.launch {
            val currentProf = (profileState.value as? StreamState.Success)?.data
            var targetCity = cityName.trim().ifBlank { currentProf?.cityName ?: "Milano" }
            var targetLat = currentProf?.latitude ?: 45.4642
            var targetLon = currentProf?.longitude ?: 9.1900

            val externalConsent = prefsStore.privacyConsentConfig.first().externalServicesConsent
            if (targetCity != currentProf?.cityName && externalConsent) {
                val geo = liveIntel.searchCity(targetCity)
                if (geo != null) {
                    targetCity = geo.first
                    targetLat = geo.second
                    targetLon = geo.third
                }
            }

            val res = repository.updateProfile(
                userId = currentUserId,
                userHonorific = userHonorific,
                voiceGender = voiceGender,
                continuousListening = continuousListening,
                wakeWordEnabled = wakeWordEnabled,
                wakeWord = wakeWord,
                cityName = targetCity,
                latitude = targetLat,
                longitude = targetLon,
                interests = interests,
                externalPhoneProvider = externalPhoneProvider,
                externalPhoneNumber = externalPhoneNumber,
                memoryConsentGranted = memoryConsentGranted
            )
            res.onSuccess {
                if (externalConsent) {
                    refreshWeatherForCity(targetCity, targetLat, targetLon)
                }
                _statusBanner.value = "Preferenze di AUREL aggiornate."
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Errore salvataggio preferenze."
            }
        }
    }

    fun saveAndScheduleAlarm(
        context: Context,
        hour: Int,
        minute: Int,
        daysOfWeek: List<String>,
        enabled: Boolean,
        voiceGender: VoiceGender,
        volumePercent: Int,
        wakeMode: WakeMode,
        autoBriefing: Boolean
    ) {
        viewModelScope.launch {
            val res = repository.saveWakeAlarm(
                userId = currentUserId,
                alarmId = "morning",
                label = "Risveglio Mattutino Aurel",
                hour = hour,
                minute = minute,
                daysOfWeek = daysOfWeek,
                enabled = enabled,
                voiceGender = voiceGender,
                volumePercent = volumePercent,
                wakeMode = wakeMode,
                autoBriefing = autoBriefing
            )
            res.onSuccess {
                val alarmObj = WakeAlarm(
                    id = "morning",
                    userId = currentUserId,
                    hour = hour,
                    minute = minute,
                    daysOfWeek = daysOfWeek,
                    enabled = enabled,
                    voiceGender = voiceGender.name,
                    volumePercent = volumePercent,
                    wakeMode = wakeMode.name,
                    autoBriefing = autoBriefing
                )
                val status = ButlerAlarmScheduler.scheduleOrCancel(context, alarmObj)
                _alarmScheduleStatus.value = status
                _statusBanner.value = if (enabled) {
                    "Sveglia di AUREL programmata per le %d:%02d.".format(hour, minute)
                } else {
                    "Sveglia disattivata."
                }
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Errore salvataggio sveglia."
            }
        }
    }

    fun addAgendaItem(
        title: String,
        notes: String?,
        itemType: AgendaItemType,
        scheduledAtEpochMs: Long,
        priority: PriorityLevel
    ) {
        viewModelScope.launch {
            repository.addAgendaItem(currentUserId, title, notes, itemType, scheduledAtEpochMs, priority)
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Errore salvataggio agenda." }
        }
    }

    fun toggleAgendaCompleted(itemId: String, completed: Boolean) {
        viewModelScope.launch {
            repository.toggleAgendaItemCompleted(currentUserId, itemId, completed)
        }
    }

    fun deleteAgendaItem(itemId: String) {
        viewModelScope.launch {
            repository.deleteAgendaItem(currentUserId, itemId)
        }
    }

    fun addMemory(category: MemoryCategory, content: String) {
        viewModelScope.launch {
            repository.addMemory(currentUserId, category, content, "USER")
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Errore salvataggio memoria." }
        }
    }

    fun updateMemory(memoryId: String, category: MemoryCategory, content: String) {
        viewModelScope.launch {
            repository.updateMemory(currentUserId, memoryId, category, content)
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Errore modifica memoria." }
        }
    }

    fun deleteMemory(memoryId: String) {
        viewModelScope.launch {
            repository.deleteMemory(currentUserId, memoryId)
        }
    }

    fun clearConversations() {
        viewModelScope.launch {
            repository.clearConversationHistory(currentUserId)
        }
    }

    override fun onCleared() {
        super.onCleared()
        voiceEngine.release()
    }
}

data class EmployeeAiContextSnapshot(
    val activeTasks: List<com.example.model.AutonomousTask> = emptyList(),
    val pendingApprovals: List<com.example.model.PendingApproval> = emptyList(),
    val recentDocuments: List<com.example.model.WorkDocument> = emptyList(),
    val recentVideos: List<com.example.model.VideoProject> = emptyList(),
    val recentSocialPosts: List<com.example.model.SocialPost> = emptyList(),
    val leadNamesSummary: String = "",
    val recentInbox: List<com.example.model.CapturedInboxItem> = emptyList()
)
