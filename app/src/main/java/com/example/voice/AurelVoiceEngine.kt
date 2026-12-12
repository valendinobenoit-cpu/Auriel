package com.example.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.model.VoiceGender
import com.example.model.VoiceToneStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

private const val TAG = "AurelVoiceEngine"

/**
 * Coordinates microphone ownership across foreground UI and [com.example.background.AurelBackgroundService]
 * inside the app process so two SpeechRecognizers never collide on the device microphone.
 */
object AurelMicCoordinator {
    private var foregroundRef: WeakReference<AurelVoiceEngine>? = null
    private var backgroundRef: WeakReference<AurelVoiceEngine>? = null
    @Volatile
    private var foregroundHoldingMic: Boolean = false

    fun register(engine: AurelVoiceEngine, isBackgroundEngine: Boolean) {
        if (isBackgroundEngine) {
            backgroundRef = WeakReference(engine)
        } else {
            foregroundRef = WeakReference(engine)
        }
    }

    fun unregister(engine: AurelVoiceEngine, isBackgroundEngine: Boolean) {
        if (isBackgroundEngine) {
            if (backgroundRef?.get() === engine) backgroundRef = null
        } else {
            if (foregroundRef?.get() === engine) {
                foregroundRef = null
                foregroundHoldingMic = false
                backgroundRef?.get()?.resumeWakeWordIfPaused()
            }
        }
    }

    fun onForegroundMicAcquired() {
        foregroundHoldingMic = true
        backgroundRef?.get()?.pauseWakeWordTemporarily()
    }

    fun onForegroundMicReleased() {
        foregroundHoldingMic = false
        backgroundRef?.get()?.resumeWakeWordIfPaused()
    }

    fun isForegroundBusy(): Boolean {
        val fg = foregroundRef?.get() ?: return false
        return foregroundHoldingMic || fg.isListening.value || fg.isSpeaking.value
    }
}

class AurelVoiceEngine(
    context: Context,
    private val isBackgroundEngine: Boolean = false
) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val elevenLabsClient = ElevenLabsTtsClient(appContext = appContext)
    private var elevenLabsConfig = ElevenLabsVoiceConfig()
    private var activeElevenLabsJob: Job? = null
    private var ttsPulseJob: Job? = null

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsInitFailed = false
    private var pendingAndroidTtsUtterance: Pair<String, VoiceToneStyle>? = null
    private var pendingTtsWatchdogJob: Job? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var cachedItalianVoice: Voice? = null
    private var cachedVoiceGender: VoiceGender? = null
    private var cachedVoiceOnline: Boolean? = null
    private var speechRecognizer: SpeechRecognizer? = null

    private var currentGender = VoiceGender.MALE
    private var currentVolume = 0.85f
    private var currentToneStyle = VoiceToneStyle.WARM_CALM
    private var lastSpokenText: String? = null
    private var lastToneStyle = VoiceToneStyle.WARM_CALM
    private var finalUtteranceId: String? = null
    private val warmupUtteranceId = "aurel_tts_warmup"

    private var wakeWordModeActive = false
    private var wakePausedByCoordinator = false
    private var wakeWordText = "aurel"
    private var consecutiveWakeErrors = 0
    private var foregroundBusyRetries = 0
    private var networkRetryCount = 0
    @Volatile
    private var isSelfRecognizerActive = false
    @Volatile
    private var isSelfVadActive = false
    private var externalRecordingBusy = false
    private var micSessionGen = 0
    private var pendingRestartRunnable: Runnable? = null
    private var audioRecordingCallback: AudioManager.AudioRecordingCallback? = null
    private var wakeVadJob: Job? = null
    private val wakeEarconsMuted = AtomicBoolean(false)
    private var mutedStreamPreviousStates: Map<Int, Boolean> = emptyMap()
    private var earconRestoreRunnable: Runnable? = null
    private var lastListenFastEndpoint = false

    private var suppressSilenceErrors = false
    private var onFinalTranscript: ((String) -> Unit)? = null
    private var onListeningNoSpeech: (() -> Unit)? = null
    private var onWakeWordCommandHeard: ((String?) -> Unit)? = null
    private var onWakeAutoPausedCallback: ((String) -> Unit)? = null
    private var onSpeechFinishedCallback: (() -> Unit)? = null

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _isWakeWordListening = MutableStateFlow(false)
    val isWakeWordListening: StateFlow<Boolean> = _isWakeWordListening.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private val _audioLevel = MutableStateFlow(0f)
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    private val _voiceError = MutableStateFlow<String?>(null)
    val voiceError: StateFlow<String?> = _voiceError.asStateFlow()

    val isSpeechRecognitionSupported: Boolean
        get() = SpeechRecognizer.isRecognitionAvailable(appContext)

    init {
        AurelMicCoordinator.register(this, isBackgroundEngine)
        initTts()
    }

    private fun initTts() {
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsInitFailed = false
                tts?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                var res = tts?.setLanguage(Locale.forLanguageTag("it-IT"))
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    res = tts?.setLanguage(Locale.ITALIAN)
                }
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    res = tts?.setLanguage(Locale.getDefault())
                }
                ttsReady = res != null && res != TextToSpeech.ERROR
                refreshCachedVoice(force = true)
                applyVoiceProfile(currentGender)
                // Warm up the TTS binder silently so the very first spoken reply launches immediately
                tts?.playSilentUtterance(1L, TextToSpeech.QUEUE_FLUSH, warmupUtteranceId)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        if (utteranceId == warmupUtteranceId) return
                        _isSpeaking.value = true
                        startTtsOrganicPulse()
                    }

                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == warmupUtteranceId) return
                        if (utteranceId == null || utteranceId == finalUtteranceId) {
                            stopTtsOrganicPulse()
                            abandonAssistantAudioFocus()
                            _isSpeaking.value = false
                            _audioLevel.value = 0f
                            mainHandler.post {
                                val cb = onSpeechFinishedCallback
                                onSpeechFinishedCallback = null
                                if (!isBackgroundEngine && !_isListening.value && !wakeWordModeActive) {
                                    AurelMicCoordinator.onForegroundMicReleased()
                                }
                                cb?.invoke()
                            }
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        if (utteranceId == warmupUtteranceId) return
                        if (utteranceId == null || utteranceId == finalUtteranceId) {
                            stopTtsOrganicPulse()
                            abandonAssistantAudioFocus()
                            _isSpeaking.value = false
                            _audioLevel.value = 0f
                            mainHandler.post {
                                val cb = onSpeechFinishedCallback
                                onSpeechFinishedCallback = null
                                if (!isBackgroundEngine && !_isListening.value && !wakeWordModeActive) {
                                    AurelMicCoordinator.onForegroundMicReleased()
                                }
                                cb?.invoke()
                            }
                        }
                    }
                })
                pendingTtsWatchdogJob?.cancel()
                pendingTtsWatchdogJob = null
                val pending = pendingAndroidTtsUtterance
                pendingAndroidTtsUtterance = null
                if (pending != null && ttsReady) {
                    mainHandler.post {
                        speakWithAndroidTts(pending.first, pending.second)
                    }
                }
            } else {
                Log.e(TAG, "TextToSpeech init failed with status $status")
                ttsInitFailed = true
                pendingTtsWatchdogJob?.cancel()
                pendingTtsWatchdogJob = null
                val hadPending = pendingAndroidTtsUtterance != null
                pendingAndroidTtsUtterance = null
                if (hadPending) {
                    stopTtsOrganicPulse()
                    abandonAssistantAudioFocus()
                    _isSpeaking.value = false
                    _audioLevel.value = 0f
                    mainHandler.post {
                        val cb = onSpeechFinishedCallback
                        onSpeechFinishedCallback = null
                        if (!isBackgroundEngine && !_isListening.value && !wakeWordModeActive) {
                            AurelMicCoordinator.onForegroundMicReleased()
                        }
                        cb?.invoke()
                    }
                }
            }
        }
    }

    private fun startTtsOrganicPulse() {
        if (ttsPulseJob?.isActive == true) return
        ttsPulseJob = engineScope.launch(Dispatchers.Default) {
            var phase = 0.0
            while (isActive && _isSpeaking.value) {
                phase += 0.36
                _audioLevel.value = (0.36f + 0.32f * abs(sin(phase)).toFloat()).coerceIn(0.18f, 0.88f)
                delay(45L)
            }
        }
    }

    private fun stopTtsOrganicPulse() {
        ttsPulseJob?.cancel()
        ttsPulseJob = null
    }

    fun setVoiceGender(gender: VoiceGender) {
        val changed = currentGender != gender
        currentGender = gender
        if (ttsReady) {
            if (changed) refreshCachedVoice(force = true)
            applyVoiceProfile(gender)
        }
    }

    fun setVolumePercent(volumePercent: Int) {
        currentVolume = (volumePercent.coerceIn(10, 100) / 100f)
    }

    fun setElevenLabsConfig(config: ElevenLabsVoiceConfig) {
        elevenLabsConfig = config
    }

    fun activeVoiceSummary(): String =
        if (elevenLabsConfig.isConfigured) {
            "ElevenLabs Flash v2.5 (~0,5s) • ${elevenLabsConfig.voiceNameFor(currentGender)}"
        } else {
            val cachedName = cachedItalianVoice?.name
            if (!cachedName.isNullOrBlank()) "Voce Neurale ($cachedName)" else "Voce Neurale IT (Ultra-Rapida)"
        }

    suspend fun testElevenLabsVoice(
        gender: VoiceGender,
        sampleText: String,
        configOverride: ElevenLabsVoiceConfig? = null
    ): Result<String> {
        val cfg = configOverride ?: elevenLabsConfig
        if (!cfg.isConfigured) {
            return Result.failure(IllegalStateException("Inserisca prima una chiave API ElevenLabs valida."))
        }
        interruptSpeech()
        if (!isBackgroundEngine) {
            AurelMicCoordinator.onForegroundMicAcquired()
        }
        cancelPendingWakeRestart()
        stopListeningInternal(destroyRecognizer = false)

        _isSpeaking.value = true
        val t0 = System.currentTimeMillis()
        var firstAudioMs: Long? = null
        val res = elevenLabsClient.streamSpeak(
            text = sampleText,
            gender = gender,
            toneStyle = VoiceToneStyle.WARM_CALM,
            config = cfg,
            volume = currentVolume,
            onFirstAudioStarted = {
                if (firstAudioMs == null) firstAudioMs = System.currentTimeMillis() - t0
                _isSpeaking.value = true
            },
            onAudioLevel = { rms -> _audioLevel.value = rms }
        )
        _isSpeaking.value = false
        _audioLevel.value = 0f
        if (!isBackgroundEngine && !_isListening.value && !wakeWordModeActive) {
            AurelMicCoordinator.onForegroundMicReleased()
        }
        return res.map { mode ->
            val lat = firstAudioMs ?: (System.currentTimeMillis() - t0)
            val label = cfg.voiceNameFor(gender)
            "$label riprodotta in ${lat}ms ($mode)"
        }
    }

    private fun isDeviceOnline(): Boolean {
        val cm = connectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun refreshCachedVoice(force: Boolean = false) {
        val engine = tts ?: return
        val online = isDeviceOnline()
        if (!force && cachedVoiceGender == currentGender && cachedVoiceOnline == online && cachedItalianVoice != null) {
            return
        }
        runCatching {
            val allVoices = engine.voices.orEmpty().toList()
            val selected = selectBestItalianVoice(
                voices = allVoices,
                gender = currentGender,
                allowNetworkVoices = online
            )
            if (selected != null) {
                cachedItalianVoice = selected
                cachedVoiceGender = currentGender
                cachedVoiceOnline = online
                engine.voice = selected
            }
        }
    }

    private fun applyVoiceProfile(gender: VoiceGender, pitchDelta: Float = 0f, rateDelta: Float = 0f) {
        val engine = tts ?: return
        try {
            refreshCachedVoice(force = false)
            cachedItalianVoice?.let {
                if (engine.voice?.name != it.name) {
                    engine.voice = it
                }
            }

            // Super-human Italian cadence: warm natural baritone/soprano without robotic sluggishness
            val basePitch = if (gender == VoiceGender.MALE) 0.94f else 1.03f
            val baseRate = if (gender == VoiceGender.MALE) 1.04f else 1.05f
            engine.setPitch((basePitch * currentToneStyle.pitchMultiplier + pitchDelta).coerceIn(0.82f, 1.24f))
            engine.setSpeechRate((baseRate * currentToneStyle.rateMultiplier + rateDelta).coerceIn(0.88f, 1.24f))
        } catch (e: Exception) {
            Log.w(TAG, "Unable to apply custom TTS voice profile", e)
        }
    }

    fun speak(
        text: String,
        onFinished: (() -> Unit)? = null
    ) {
        speak(text = text, toneStyle = VoiceToneStyle.WARM_CALM, onFinished = onFinished)
    }

    fun speak(
        text: String,
        toneStyle: VoiceToneStyle,
        onFinished: (() -> Unit)? = null
    ) {
        val clean = prepareTextForNaturalSpeech(text)
        if (clean.isEmpty()) {
            onFinished?.invoke()
            return
        }

        // Stop any previous ElevenLabs stream or TTS utterance before starting the new turn
        activeElevenLabsJob?.cancel()
        activeElevenLabsJob = null
        elevenLabsClient.stopPlayback()
        stopTtsOrganicPulse()
        tts?.stop()

        lastSpokenText = clean
        lastToneStyle = toneStyle
        currentToneStyle = toneStyle
        onSpeechFinishedCallback = onFinished

        if (!isBackgroundEngine) {
            AurelMicCoordinator.onForegroundMicAcquired()
        }
        cancelPendingWakeRestart()
        // Stop active mic before speaking so Aurel doesn't listen to itself
        stopListeningInternal(destroyRecognizer = false)

        val cfg = elevenLabsConfig
        if (cfg.isConfigured && isDeviceOnline()) {
            _isSpeaking.value = true
            _audioLevel.value = 0.28f
            activeElevenLabsJob = engineScope.launch {
                val res = elevenLabsClient.streamSpeak(
                    text = clean,
                    gender = currentGender,
                    toneStyle = toneStyle,
                    config = cfg,
                    volume = currentVolume,
                    onFirstAudioStarted = { _isSpeaking.value = true },
                    onAudioLevel = { rms -> _audioLevel.value = rms }
                )
                if (res.isSuccess) {
                    _isSpeaking.value = false
                    _audioLevel.value = 0f
                    val cb = onSpeechFinishedCallback
                    onSpeechFinishedCallback = null
                    if (!isBackgroundEngine && !_isListening.value && !wakeWordModeActive) {
                        AurelMicCoordinator.onForegroundMicReleased()
                    }
                    cb?.invoke()
                } else {
                    val err = res.exceptionOrNull()
                    if (err is CancellationException) {
                        return@launch
                    }
                    Log.w(TAG, "ElevenLabs stream failed (${err?.message}); falling back to neural local TTS")
                    _isSpeaking.value = false
                    _audioLevel.value = 0f
                    speakWithAndroidTts(clean, toneStyle)
                }
            }
            return
        }

        speakWithAndroidTts(clean, toneStyle)
    }

    private fun requestAssistantAudioFocus() {
        val am = audioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = audioFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setWillPauseWhenDucked(false)
                    .build()
                    .also { audioFocusRequest = it }
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            }
        }
    }

    private fun abandonAssistantAudioFocus() {
        val am = audioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        }
    }

    private fun speakWithAndroidTts(clean: String, toneStyle: VoiceToneStyle) {
        if (!ttsReady) {
            if (!ttsInitFailed && tts != null) {
                pendingAndroidTtsUtterance = clean to toneStyle
                _isSpeaking.value = true
                startTtsOrganicPulse()
                pendingTtsWatchdogJob?.cancel()
                pendingTtsWatchdogJob = engineScope.launch {
                    delay(4500L)
                    if (!ttsReady && pendingAndroidTtsUtterance != null) {
                        pendingAndroidTtsUtterance = null
                        stopTtsOrganicPulse()
                        abandonAssistantAudioFocus()
                        _isSpeaking.value = false
                        _audioLevel.value = 0f
                        val cb = onSpeechFinishedCallback
                        onSpeechFinishedCallback = null
                        if (!isBackgroundEngine && !_isListening.value && !wakeWordModeActive) {
                            AurelMicCoordinator.onForegroundMicReleased()
                        }
                        cb?.invoke()
                    }
                }
                return
            }
            stopTtsOrganicPulse()
            abandonAssistantAudioFocus()
            _isSpeaking.value = false
            _audioLevel.value = 0f
            val cb = onSpeechFinishedCallback
            onSpeechFinishedCallback = null
            if (!isBackgroundEngine && !_isListening.value && !wakeWordModeActive) {
                AurelMicCoordinator.onForegroundMicReleased()
            }
            cb?.invoke()
            return
        }

        requestAssistantAudioFocus()
        refreshCachedVoice(force = false)
        val segments = splitIntoNaturalSegments(clean)
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, currentVolume)
        }
        val lastId = UUID.randomUUID().toString()
        finalUtteranceId = lastId

        var queuedAny = false
        segments.forEachIndexed { index, segment ->
            val isFirst = index == 0
            val isLast = index == segments.lastIndex
            val trimmed = segment.trim()
            val pitchInflection = when {
                trimmed.endsWith("?") -> 0.035f
                trimmed.endsWith("!") -> 0.018f
                else -> 0f
            }
            val rateInflection = if (trimmed.endsWith("?")) 0.015f else 0f
            applyVoiceProfile(currentGender, pitchDelta = pitchInflection, rateDelta = rateInflection)

            val queueMode = if (isFirst) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val uttId = if (isLast) lastId else UUID.randomUUID().toString()
            val speakStatus = tts?.speak(trimmed, queueMode, params, uttId) ?: TextToSpeech.ERROR
            if (speakStatus == TextToSpeech.SUCCESS) {
                queuedAny = true
            }
            if (!isLast && speakStatus == TextToSpeech.SUCCESS) {
                val pauseDuration = when {
                    trimmed.endsWith("?") || trimmed.endsWith("!") || trimmed.endsWith(".") ->
                        toneStyle.pauseMs.coerceAtMost(240L)
                    else -> (toneStyle.pauseMs * 0.45f).toLong().coerceIn(95L, 160L)
                }
                tts?.playSilentUtterance(pauseDuration, TextToSpeech.QUEUE_ADD, UUID.randomUUID().toString())
            }
        }

        if (!queuedAny) {
            stopTtsOrganicPulse()
            abandonAssistantAudioFocus()
            _isSpeaking.value = false
            _audioLevel.value = 0f
            val cb = onSpeechFinishedCallback
            onSpeechFinishedCallback = null
            if (!isBackgroundEngine && !_isListening.value && !wakeWordModeActive) {
                AurelMicCoordinator.onForegroundMicReleased()
            }
            cb?.invoke()
        }
    }

    fun interruptSpeech() {
        onSpeechFinishedCallback = null
        finalUtteranceId = null
        pendingAndroidTtsUtterance = null
        pendingTtsWatchdogJob?.cancel()
        pendingTtsWatchdogJob = null
        activeElevenLabsJob?.cancel()
        activeElevenLabsJob = null
        elevenLabsClient.stopPlayback()
        stopTtsOrganicPulse()
        abandonAssistantAudioFocus()
        if (_isSpeaking.value) {
            tts?.stop()
            _isSpeaking.value = false
            _audioLevel.value = 0f
        }
        if (!isBackgroundEngine && !_isListening.value && !wakeWordModeActive) {
            AurelMicCoordinator.onForegroundMicReleased()
        }
    }

    fun canResumeLastSpeech(): Boolean = !lastSpokenText.isNullOrBlank()

    fun replayLastSpeech(onFinished: (() -> Unit)? = null) {
        lastSpokenText?.let { speak(it, lastToneStyle, onFinished) }
    }

    fun startListening(
        onTranscript: (String) -> Unit
    ) {
        startListening(
            suppressSilenceError = false,
            onNoSpeech = null,
            fastEndpoint = false,
            onTranscript = onTranscript
        )
    }

    fun startListening(
        suppressSilenceError: Boolean = false,
        onNoSpeech: (() -> Unit)? = null,
        fastEndpoint: Boolean = false,
        onTranscript: (String) -> Unit
    ) {
        _voiceError.value = null
        interruptSpeech()
        foregroundBusyRetries = 0
        networkRetryCount = 0
        wakeWordModeActive = false
        wakePausedByCoordinator = false
        _isWakeWordListening.value = false
        lastListenFastEndpoint = fastEndpoint
        stopSilentVadMonitor()
        cancelPendingWakeRestart()
        restoreRecognitionEarcons()
        suppressSilenceErrors = suppressSilenceError
        onFinalTranscript = onTranscript
        onListeningNoSpeech = onNoSpeech

        if (!isSpeechRecognitionSupported) {
            _voiceError.value = "Riconoscimento vocale di sistema non disponibile su questo dispositivo."
            onNoSpeech?.invoke()
            return
        }
        if (!hasRecordAudioPermission()) {
            _voiceError.value = "Permesso microfono necessario."
            onNoSpeech?.invoke()
            return
        }

        if (!isBackgroundEngine) {
            AurelMicCoordinator.onForegroundMicAcquired()
        }
        mainHandler.post {
            startRecognizerInternal(
                isWakeLoop = false,
                forceFreshRecognizer = true,
                fastEndpoint = fastEndpoint
            )
        }
    }

    fun startWakeWordListening(
        wakeWord: String,
        onDetected: () -> Unit
    ) {
        startWakeWordListening(wakeWord = wakeWord, onAutoPaused = null) { _ -> onDetected() }
    }

    fun startWakeWordListening(
        wakeWord: String = "Aurel",
        onAutoPaused: ((String) -> Unit)? = null,
        onWakeDetected: (inlineCommand: String?) -> Unit
    ) {
        wakeWordText = wakeWord.trim().lowercase(Locale.ITALIAN).ifBlank { "aurel" }
        onWakeWordCommandHeard = onWakeDetected
        onWakeAutoPausedCallback = onAutoPaused
        if (!isSpeechRecognitionSupported) {
            _voiceError.value = "Parola di risveglio non supportata su questo dispositivo."
            return
        }
        if (!hasRecordAudioPermission()) {
            _voiceError.value = "Permesso microfono necessario per la parola di risveglio."
            return
        }
        if (_isListening.value || _isSpeaking.value) return

        if (isBackgroundEngine && AurelMicCoordinator.isForegroundBusy()) {
            wakeWordModeActive = true
            wakePausedByCoordinator = true
            _isWakeWordListening.value = false
            return
        }

        if (!isBackgroundEngine) {
            AurelMicCoordinator.onForegroundMicAcquired()
        }
        wakeWordModeActive = true
        wakePausedByCoordinator = false
        consecutiveWakeErrors = 0
        _isWakeWordListening.value = true
        registerRecordingMonitorIfNeeded()
        // Always-on stays 100% silent in idle using AudioRecord VAD gating; SpeechRecognizer starts only when speech begins.
        startSilentVadMonitor(initialDelayMs = 200L)
    }

    fun pauseWakeWordTemporarily() {
        if (!wakeWordModeActive) return
        wakePausedByCoordinator = true
        _isWakeWordListening.value = false
        stopSilentVadMonitor()
        mainHandler.post {
            cancelPendingWakeRestart()
            stopListeningInternal(destroyRecognizer = true)
            restoreRecognitionEarcons()
        }
    }

    fun resumeWakeWordIfPaused() {
        if (!wakeWordModeActive || !wakePausedByCoordinator) return
        if (isBackgroundEngine && AurelMicCoordinator.isForegroundBusy()) return
        if (_isListening.value || _isSpeaking.value || !hasRecordAudioPermission()) return
        wakePausedByCoordinator = false
        _isWakeWordListening.value = true
        startSilentVadMonitor(initialDelayMs = 550L)
    }

    fun stopWakeWordListening() {
        wakeWordModeActive = false
        wakePausedByCoordinator = false
        _isWakeWordListening.value = false
        stopSilentVadMonitor()
        unregisterRecordingMonitor()
        mainHandler.post {
            cancelPendingWakeRestart()
            stopListeningInternal(destroyRecognizer = true)
            restoreRecognitionEarcons()
            if (!isBackgroundEngine && !_isListening.value && !_isSpeaking.value) {
                AurelMicCoordinator.onForegroundMicReleased()
            }
        }
    }

    fun stopListening() {
        wakeWordModeActive = false
        wakePausedByCoordinator = false
        _isWakeWordListening.value = false
        onListeningNoSpeech = null
        suppressSilenceErrors = false
        stopSilentVadMonitor()
        unregisterRecordingMonitor()
        mainHandler.post {
            cancelPendingWakeRestart()
            stopListeningInternal(destroyRecognizer = true)
            restoreRecognitionEarcons()
            if (!isBackgroundEngine && !_isSpeaking.value) {
                AurelMicCoordinator.onForegroundMicReleased()
            }
        }
    }

    private fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun isAudioSubsystemBusyForWakeLoop(): Boolean {
        val mode = audioManager?.mode ?: AudioManager.MODE_NORMAL
        if (mode == AudioManager.MODE_IN_CALL ||
            mode == AudioManager.MODE_IN_COMMUNICATION ||
            mode == AudioManager.MODE_RINGTONE
        ) {
            return true
        }
        if (externalRecordingBusy) {
            return true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val activeConfigs = runCatching { audioManager?.activeRecordingConfigurations.orEmpty() }.getOrDefault(emptyList())
            val selfActive = isSelfRecognizerActive || isSelfVadActive
            if ((!selfActive && activeConfigs.isNotEmpty()) || activeConfigs.size > 1) {
                return true
            }
        }
        return false
    }

    private fun registerRecordingMonitorIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || audioRecordingCallback != null) return
        val am = audioManager ?: return
        val callback = object : AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
                val count = configs?.size ?: 0
                val selfActive = isSelfRecognizerActive || isSelfVadActive
                if ((!selfActive && count > 0) || count > 1) {
                    externalRecordingBusy = true
                } else if (count == 0 || (selfActive && count <= 1)) {
                    externalRecordingBusy = false
                }
            }
        }
        runCatching {
            am.registerAudioRecordingCallback(callback, mainHandler)
            audioRecordingCallback = callback
        }
    }

    private fun unregisterRecordingMonitor() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            audioRecordingCallback?.let { cb ->
                runCatching { audioManager?.unregisterAudioRecordingCallback(cb) }
            }
        }
        audioRecordingCallback = null
        externalRecordingBusy = false
    }

    private fun muteRecognitionEarconsTemporarily(durationMs: Long = 520L) {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        earconRestoreRunnable?.let { mainHandler.removeCallbacks(it) }
        if (wakeEarconsMuted.compareAndSet(false, true)) {
            val streams = buildList {
                add(AudioManager.STREAM_NOTIFICATION)
                add(AudioManager.STREAM_SYSTEM)
                if (!am.isMusicActive) {
                    add(AudioManager.STREAM_MUSIC)
                }
            }
            val prevMap = mutableMapOf<Int, Boolean>()
            streams.forEach { stream ->
                val wasMuted = runCatching { am.isStreamMute(stream) }.getOrDefault(false)
                prevMap[stream] = wasMuted
                if (!wasMuted) {
                    runCatching { am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, 0) }
                }
            }
            mutedStreamPreviousStates = prevMap
        }
        val restore = Runnable {
            earconRestoreRunnable = null
            restoreRecognitionEarcons()
        }
        earconRestoreRunnable = restore
        mainHandler.postDelayed(restore, durationMs.coerceIn(250L, 1200L))
    }

    private fun restoreRecognitionEarcons() {
        earconRestoreRunnable?.let { mainHandler.removeCallbacks(it) }
        earconRestoreRunnable = null
        if (!wakeEarconsMuted.compareAndSet(true, false)) return
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            mutedStreamPreviousStates.forEach { (stream, wasMutedBefore) ->
                if (!wasMutedBefore) {
                    runCatching { am.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0) }
                }
            }
        }
        mutedStreamPreviousStates = emptyMap()
    }

    private fun cancelPendingWakeRestart() {
        pendingRestartRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRestartRunnable = null
    }

    private fun stopSilentVadMonitor() {
        wakeVadJob?.cancel()
        wakeVadJob = null
        isSelfVadActive = false
    }

    private fun startSilentVadMonitor(initialDelayMs: Long = 200L) {
        stopSilentVadMonitor()
        cancelPendingWakeRestart()
        if (!wakeWordModeActive || wakePausedByCoordinator || _isSpeaking.value || _isListening.value) return
        if (!hasRecordAudioPermission()) {
            wakeWordModeActive = false
            _isWakeWordListening.value = false
            return
        }

        wakeVadJob = engineScope.launch(Dispatchers.IO) {
            if (initialDelayMs > 0L) delay(initialDelayMs)
            val sampleRate = 16_000
            val minBuf = runCatching {
                AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
            }.getOrDefault(-1)

            if (minBuf <= 0) {
                if (isActive && wakeWordModeActive && !wakePausedByCoordinator) {
                    mainHandler.post { scheduleWakeRestart(delayMs = 1500L, forceFreshRecognizer = true) }
                }
                return@launch
            }

            val bufferSize = max(minBuf, 4096)
            var recorder = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
            }.getOrNull()

            if (recorder?.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { recorder?.release() }
                recorder = runCatching {
                    AudioRecord(
                        MediaRecorder.AudioSource.MIC,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufferSize
                    )
                }.getOrNull()
            }

            if (recorder?.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { recorder?.release() }
                // AudioRecord unavailable on this hardware/emulator; yield calmly to throttled wake check
                if (isActive && wakeWordModeActive && !wakePausedByCoordinator) {
                    mainHandler.post { scheduleWakeRestart(delayMs = 1800L, forceFreshRecognizer = true) }
                }
                return@launch
            }

            try {
                isSelfVadActive = true
                recorder.startRecording()
                if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    delay(1500L)
                    if (isActive && wakeWordModeActive && !wakePausedByCoordinator) {
                        mainHandler.post { startSilentVadMonitor(initialDelayMs = 400L) }
                    }
                    return@launch
                }

                val chunk = ShortArray(512)
                var noiseFloorRms = 140f
                var warmupFrames = 0
                var consecutiveVoiceFrames = 0

                while (isActive && wakeWordModeActive && !wakePausedByCoordinator && !_isSpeaking.value && !_isListening.value) {
                    if (isBackgroundEngine && AurelMicCoordinator.isForegroundBusy()) {
                        delay(300L)
                        continue
                    }
                    if (isAudioSubsystemBusyForWakeLoop()) {
                        delay(1500L)
                        continue
                    }
                    val read = runCatching { recorder.read(chunk, 0, chunk.size) }.getOrDefault(-1)
                    if (read <= 0) {
                        delay(40L)
                        continue
                    }
                    val rms = computePcm16Rms(chunk, read)
                    if (warmupFrames < 10) {
                        noiseFloorRms = if (warmupFrames == 0) {
                            rms.coerceAtLeast(80f)
                        } else {
                            (noiseFloorRms * 0.80f + rms * 0.20f).coerceIn(60f, 1200f)
                        }
                        warmupFrames++
                        continue
                    }

                    if (isVoiceTriggerFrame(rms, noiseFloorRms)) {
                        consecutiveVoiceFrames++
                        if (consecutiveVoiceFrames >= 3) {
                            break
                        }
                    } else {
                        consecutiveVoiceFrames = (consecutiveVoiceFrames - 1).coerceAtLeast(0)
                        noiseFloorRms = (noiseFloorRms * 0.92f + rms * 0.08f).coerceIn(60f, 1200f)
                    }
                }

                val triggeredByVoice = isActive &&
                    wakeWordModeActive &&
                    !wakePausedByCoordinator &&
                    !_isSpeaking.value &&
                    !_isListening.value &&
                    consecutiveVoiceFrames >= 3

                // Always tear down AudioRecord BEFORE starting SpeechRecognizer so the mic is free
                isSelfVadActive = false
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
                recorder = null

                if (triggeredByVoice) {
                    mainHandler.post {
                        if (wakeWordModeActive && !wakePausedByCoordinator && !_isSpeaking.value && !_isListening.value) {
                            muteRecognitionEarconsTemporarily(550L)
                            startRecognizerInternal(isWakeLoop = true, forceFreshRecognizer = false)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Silent VAD loop error", e)
            } finally {
                isSelfVadActive = false
                runCatching { recorder?.stop() }
                runCatching { recorder?.release() }
            }
        }
    }

    private fun scheduleWakeRestart(delayMs: Long, forceFreshRecognizer: Boolean) {
        cancelPendingWakeRestart()
        val runnable = Runnable {
            pendingRestartRunnable = null
            if (!wakeWordModeActive || wakePausedByCoordinator || _isSpeaking.value || _isListening.value) {
                return@Runnable
            }
            if (isBackgroundEngine && AurelMicCoordinator.isForegroundBusy()) {
                return@Runnable
            }
            if (!hasRecordAudioPermission()) {
                wakeWordModeActive = false
                _isWakeWordListening.value = false
                return@Runnable
            }
            if (isAudioSubsystemBusyForWakeLoop()) {
                // Mic in use by a phone call or external app (e.g. WhatsApp/Camera): yield gracefully!
                startSilentVadMonitor(initialDelayMs = 3500L)
                return@Runnable
            }
            if (forceFreshRecognizer) {
                startSilentVadMonitor(initialDelayMs = 150L)
            } else {
                muteRecognitionEarconsTemporarily(520L)
                startRecognizerInternal(isWakeLoop = true, forceFreshRecognizer = false)
            }
        }
        pendingRestartRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs.coerceAtLeast(180L))
    }

    private fun stopListeningInternal(destroyRecognizer: Boolean) {
        micSessionGen++
        isSelfRecognizerActive = false
        try {
            speechRecognizer?.cancel()
            if (destroyRecognizer) {
                speechRecognizer?.destroy()
                speechRecognizer = null
            }
        } catch (_: Exception) {
            if (destroyRecognizer) speechRecognizer = null
        } finally {
            _isListening.value = false
            _audioLevel.value = 0f
        }
    }

    private fun startRecognizerInternal(
        isWakeLoop: Boolean,
        forceFreshRecognizer: Boolean,
        fastEndpoint: Boolean = lastListenFastEndpoint,
        preferOfflineFallback: Boolean = false
    ) {
        if (!hasRecordAudioPermission()) {
            _voiceError.value = "Permesso microfono necessario."
            wakeWordModeActive = false
            _isWakeWordListening.value = false
            return
        }

        if (forceFreshRecognizer && speechRecognizer != null) {
            stopListeningInternal(destroyRecognizer = true)
            val expectedGen = micSessionGen
            // Never destroy() and createSpeechRecognizer() in the exact same frame on Android binder
            mainHandler.postDelayed({
                if (micSessionGen != expectedGen) return@postDelayed
                if (isWakeLoop && (!wakeWordModeActive || wakePausedByCoordinator || _isSpeaking.value)) return@postDelayed
                startRecognizerInternal(
                    isWakeLoop = isWakeLoop,
                    forceFreshRecognizer = false,
                    fastEndpoint = fastEndpoint,
                    preferOfflineFallback = preferOfflineFallback
                )
            }, 180L)
            return
        }

        val recognizer = speechRecognizer ?: try {
            SpeechRecognizer.createSpeechRecognizer(appContext).also { created ->
                attachListener(created, isWakeLoop)
            }
        } catch (_: Exception) {
            _voiceError.value = "Microfono momentaneamente occupato, riprovi tra un attimo."
            if (isWakeLoop && wakeWordModeActive) {
                consecutiveWakeErrors++
                startSilentVadMonitor(initialDelayMs = 3500L)
            }
            return
        }

        if (speechRecognizer === recognizer) {
            attachListener(recognizer, isWakeLoop)
        }
        speechRecognizer = recognizer

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "it-IT")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "it-IT")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, !isWakeLoop)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, if (isWakeLoop) 5 else 1)
            if (isWakeLoop || preferOfflineFallback) {
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
            if (isWakeLoop) {
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 650L)
            } else if (fastEndpoint) {
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 650L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 500L)
            } else {
                // Snappy natural endpoint detection without clipping conversational pauses
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1100L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 800L)
            }
        }

        isSelfRecognizerActive = true
        if (isWakeLoop) {
            muteRecognitionEarconsTemporarily(550L)
        }
        try {
            recognizer.startListening(intent)
        } catch (e: Exception) {
            isSelfRecognizerActive = false
            Log.w(TAG, "SpeechRecognizer startListening failed", e)
            stopListeningInternal(destroyRecognizer = true)
            restoreRecognitionEarcons()
            if (isWakeLoop && wakeWordModeActive && !wakePausedByCoordinator) {
                consecutiveWakeErrors++
                startSilentVadMonitor(initialDelayMs = 3500L)
            } else if (!isWakeLoop) {
                _voiceError.value = "Microfono occupato da un'altra app. Riprovi tra un attimo."
                if (!isBackgroundEngine) AurelMicCoordinator.onForegroundMicReleased()
            }
        }
    }

    private fun attachListener(recognizer: SpeechRecognizer, isWakeLoop: Boolean) {
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (!isWakeLoop) {
                    foregroundBusyRetries = 0
                    _isListening.value = true
                    _partialTranscript.value = ""
                } else {
                    _isWakeWordListening.value = true
                }
            }

            override fun onBeginningOfSpeech() {}

            override fun onRmsChanged(rmsdB: Float) {
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                if (!isWakeLoop) {
                    _audioLevel.value = normalized
                }
            }

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                if (!isWakeLoop) {
                    _isListening.value = false
                    _audioLevel.value = 0f
                }
            }

            override fun onError(error: Int) {
                isSelfRecognizerActive = false
                _isListening.value = false
                _audioLevel.value = 0f

                if (isWakeLoop) {
                    if (!wakeWordModeActive || wakePausedByCoordinator || _isSpeaking.value) {
                        stopListeningInternal(destroyRecognizer = true)
                        restoreRecognitionEarcons()
                        return
                    }
                    when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
                        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> {
                            wakeWordModeActive = false
                            _isWakeWordListening.value = false
                            stopListeningInternal(destroyRecognizer = true)
                            restoreRecognitionEarcons()
                            onWakeAutoPausedCallback?.invoke("Permesso microfono o lingua it-IT non disponibile.")
                        }
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                            consecutiveWakeErrors = 0
                            muteRecognitionEarconsTemporarily(320L)
                            stopListeningInternal(destroyRecognizer = true)
                            // Return immediately to 100%-silent AudioRecord VAD (zero recognizer chime loop)
                            startSilentVadMonitor(initialDelayMs = 260L)
                        }
                        else -> {
                            // Hard/busy error: tear down recognizer cleanly & return to silent VAD with calm backoff
                            muteRecognitionEarconsTemporarily(320L)
                            stopListeningInternal(destroyRecognizer = true)
                            consecutiveWakeErrors++
                            if (consecutiveWakeErrors >= 5) {
                                wakeWordModeActive = false
                                _isWakeWordListening.value = false
                                restoreRecognitionEarcons()
                                onWakeAutoPausedCallback?.invoke("Microfono occupato o servizio vocale in pausa per proteggere il telefono.")
                            } else {
                                val backoffMs = (2_000L shl (consecutiveWakeErrors - 1)).coerceAtMost(15_000L)
                                startSilentVadMonitor(initialDelayMs = backoffMs)
                            }
                        }
                    }
                } else {
                    stopListeningInternal(destroyRecognizer = true)
                    if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY && foregroundBusyRetries < 2) {
                        foregroundBusyRetries++
                        val retryGen = micSessionGen
                        mainHandler.postDelayed({
                            if (micSessionGen == retryGen && !wakeWordModeActive && !_isSpeaking.value) {
                                startRecognizerInternal(
                                    isWakeLoop = false,
                                    forceFreshRecognizer = true,
                                    fastEndpoint = lastListenFastEndpoint
                                )
                            }
                        }, 380L)
                        return
                    }
                    val isSpeechNetworkError = error == SpeechRecognizer.ERROR_NETWORK ||
                        error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
                        error == 12 ||
                        error == 13
                    if (isSpeechNetworkError && networkRetryCount < 1) {
                        networkRetryCount++
                        val retryGen = micSessionGen
                        mainHandler.postDelayed({
                            if (micSessionGen == retryGen && !wakeWordModeActive && !_isSpeaking.value) {
                                startRecognizerInternal(
                                    isWakeLoop = false,
                                    forceFreshRecognizer = true,
                                    fastEndpoint = lastListenFastEndpoint,
                                    preferOfflineFallback = true
                                )
                            }
                        }, 180L)
                        return
                    }
                    if (!isBackgroundEngine && !_isSpeaking.value) {
                        AurelMicCoordinator.onForegroundMicReleased()
                    }
                    val isSilenceOrNoMatch = error == SpeechRecognizer.ERROR_NO_MATCH ||
                        error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    if (isSilenceOrNoMatch && suppressSilenceErrors) {
                        val noSpeechCb = onListeningNoSpeech
                        onListeningNoSpeech = null
                        suppressSilenceErrors = false
                        noSpeechCb?.invoke()
                        return
                    }
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "Microfono momentaneamente occupato, riprovi tra un attimo."
                        SpeechRecognizer.ERROR_NO_MATCH -> "Non ho sentito chiaramente. Può ripetere o scrivere il comando?"
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> null
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Permesso microfono necessario."
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Microfono momentaneamente occupato, riprovi tra un secondo."
                        else -> null
                    }
                    if (msg != null) _voiceError.value = msg
                    val noSpeechCb = onListeningNoSpeech
                    onListeningNoSpeech = null
                    suppressSilenceErrors = false
                    if (isSilenceOrNoMatch || isSpeechNetworkError) {
                        noSpeechCb?.invoke()
                    }
                }
            }

            override fun onResults(results: Bundle?) {
                isSelfRecognizerActive = false
                _isListening.value = false
                _audioLevel.value = 0f
                consecutiveWakeErrors = 0
                foregroundBusyRetries = 0
                networkRetryCount = 0

                val matches = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    .orEmpty()
                val text = matches.firstOrNull()?.trim().orEmpty()

                if (isWakeLoop) {
                    val wakeMatch = WakeWordParser.pickBestWakeMatch(matches, wakeWordText)
                    if (wakeMatch != null) {
                        wakeWordModeActive = false
                        _isWakeWordListening.value = false
                        stopSilentVadMonitor()
                        stopListeningInternal(destroyRecognizer = true)
                        restoreRecognitionEarcons()
                        onWakeWordCommandHeard?.invoke(wakeMatch.inlineCommand)
                    } else if (wakeWordModeActive && !wakePausedByCoordinator && !_isSpeaking.value) {
                        muteRecognitionEarconsTemporarily(320L)
                        stopListeningInternal(destroyRecognizer = true)
                        startSilentVadMonitor(initialDelayMs = 260L)
                    }
                } else {
                    _partialTranscript.value = text
                    stopListeningInternal(destroyRecognizer = true)
                    val noSpeechCb = onListeningNoSpeech
                    onListeningNoSpeech = null
                    suppressSilenceErrors = false
                    if (text.isNotBlank()) {
                        onFinalTranscript?.invoke(text)
                    } else {
                        if (!isBackgroundEngine && !_isSpeaking.value) {
                            AurelMicCoordinator.onForegroundMicReleased()
                        }
                        noSpeechCb?.invoke()
                    }
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (!isWakeLoop) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    if (partial.isNotBlank()) {
                        _partialTranscript.value = partial
                    }
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
    }

    fun release() {
        stopSilentVadMonitor()
        unregisterRecordingMonitor()
        cancelPendingWakeRestart()
        restoreRecognitionEarcons()
        interruptSpeech()
        stopListening()
        AurelMicCoordinator.unregister(this, isBackgroundEngine)
        engineScope.cancel()
        tts?.stop()
        tts?.shutdown()
        tts = null
    }

    companion object {
        fun computePcm16Rms(samples: ShortArray, readCount: Int): Float {
            val count = readCount.coerceAtMost(samples.size)
            if (count <= 0) return 0f
            var sumSq = 0.0
            for (i in 0 until count) {
                val s = samples[i].toDouble()
                sumSq += s * s
            }
            return sqrt(sumSq / count).toFloat()
        }

        fun isVoiceTriggerFrame(rms: Float, noiseFloorRms: Float): Boolean =
            rms >= max(noiseFloorRms * 2.6f, 650f)

        fun prepareTextForNaturalSpeech(raw: String): String {
            var text = raw.trim()
            if (text.isEmpty()) return ""
            // Strip markdown formatting that TTS reads awkwardly
            text = text
                .replace(Regex("```[\\s\\S]*?```"), " ")
                .replace(Regex("[*_`~#>]"), "")
                .replace(Regex("(?m)^\\s*[-•+]\\s+"), "")
                .replace(Regex("https?://\\S+"), "link")
            // Normalize currencies and percentages for natural Italian speech
            text = text
                .replace(Regex("€\\s*(\\d+(?:[.,]\\d+)?)"), "$1 euro")
                .replace(Regex("\\$\\s*(\\d+(?:[.,]\\d+)?)"), "$1 dollari")
                .replace(Regex("(\\d+(?:[.,]\\d+)?)\\s*%"), "$1 per cento")
            // Expand common Italian abbreviations
            text = text
                .replace(Regex("\\bes\\.\\s*", RegexOption.IGNORE_CASE), "ad esempio ")
                .replace(Regex("\\becc\\.?", RegexOption.IGNORE_CASE), "eccetera")
                .replace(Regex("\\bS\\.r\\.l\\.?", RegexOption.IGNORE_CASE), "S R L")
                .replace(Regex("\\bS\\.p\\.A\\.?", RegexOption.IGNORE_CASE), "S P A")
                .replace(Regex("\\s{2,}"), " ")
                .trim()
            return text
        }

        fun splitIntoNaturalSegments(text: String): List<String> {
            val clean = text.trim()
            if (clean.isEmpty()) return emptyList()
            val sentences = clean.split(Regex("(?<=[.!?])\\s+"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (sentences.isEmpty()) return listOf(clean)

            val segments = mutableListOf<String>()
            for (sentence in sentences) {
                if (sentence.length > 95 && (sentence.contains(",") || sentence.contains(";") || sentence.contains(":"))) {
                    val clauses = sentence.split(Regex("(?<=[,;:])\\s+"))
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                    var buffer = StringBuilder()
                    for (clause in clauses) {
                        if (buffer.isEmpty()) {
                            buffer.append(clause)
                        } else if (buffer.length + clause.length + 1 <= 85) {
                            buffer.append(' ').append(clause)
                        } else {
                            segments.add(buffer.toString())
                            buffer = StringBuilder(clause)
                        }
                    }
                    if (buffer.isNotEmpty()) {
                        segments.add(buffer.toString())
                    }
                } else if (segments.isNotEmpty() && segments.last().length < 22 && sentence.length < 24 && !segments.last().endsWith("?")) {
                    segments[segments.lastIndex] = "${segments.last()} $sentence"
                } else {
                    segments.add(sentence)
                }
            }
            return segments.take(12)
        }

        fun selectBestItalianVoice(
            voices: List<Voice>,
            gender: VoiceGender,
            allowNetworkVoices: Boolean
        ): Voice? {
            val italian = voices.filter { voice ->
                voice.locale.language.equals("it", ignoreCase = true) &&
                    (allowNetworkVoices || !voice.isNetworkConnectionRequired)
            }
            if (italian.isEmpty()) return null
            return italian.maxByOrNull { voice ->
                scoreVoiceForNaturalness(voice, gender, allowNetworkVoices)
            }
        }

        private fun scoreVoiceForNaturalness(
            voice: Voice,
            gender: VoiceGender,
            allowNetworkVoices: Boolean
        ): Int {
            val n = voice.name.lowercase(Locale.ROOT)
            var score = voice.quality
            if ("chirp" in n || "studio" in n || "journey" in n || "neural" in n || "wavenet" in n || "hd" in n) {
                score += 520
            }
            if ("natural" in n || "enhanced" in n || "v2" in n || "kda" in n) {
                score += 240
            }
            if ("network" in n && allowNetworkVoices) {
                score += 180
            }
            if ("local" in n && !allowNetworkVoices) {
                score += 180
            }
            if ("espeak" in n || "pico" in n || "-low" in n || "_low" in n) {
                score -= 600
            }
            val maleHints = listOf(
                "male", "masc", "itm", "uomo", "luca", "diego", "marco", "giorgio",
                "cosimo", "roberto", "alessandro", "it-it-x-itd", "it-it-x-itc", "gmn",
                "francesco", "matteo"
            )
            val femaleHints = listOf(
                "female", "fem", "itf", "donna", "elsa", "alice", "chiara", "giulia",
                "sofia", "federica", "paola", "silvia", "it-it-x-ita", "it-it-x-itb",
                "it-it-x-kda"
            )
            val matchesGender = when (gender) {
                VoiceGender.MALE -> maleHints.any { it in n }
                VoiceGender.FEMALE -> femaleHints.any { it in n }
            }
            val oppositeGender = when (gender) {
                VoiceGender.MALE -> femaleHints.any { it in n }
                VoiceGender.FEMALE -> maleHints.any { it in n }
            }
            if (matchesGender) score += 650
            if (oppositeGender) score -= 600
            return score
        }
    }
}
