package com.example.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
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
import kotlin.math.abs
import kotlin.math.sin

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
    private var isSelfRecognizerActive = false
    private var externalRecordingBusy = false
    private var micSessionGen = 0
    private var pendingRestartRunnable: Runnable? = null
    private var audioRecordingCallback: AudioManager.AudioRecordingCallback? = null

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
                val res = tts?.setLanguage(Locale.forLanguageTag("it-IT"))
                ttsReady = res != TextToSpeech.LANG_MISSING_DATA &&
                    res != TextToSpeech.LANG_NOT_SUPPORTED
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
            } else {
                Log.e(TAG, "TextToSpeech init failed with status $status")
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

    private fun speakWithAndroidTts(clean: String, toneStyle: VoiceToneStyle) {
        if (!ttsReady) {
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

        refreshCachedVoice(force = false)
        val segments = splitIntoNaturalSegments(clean)
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, currentVolume)
        }
        val lastId = UUID.randomUUID().toString()
        finalUtteranceId = lastId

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
            tts?.speak(trimmed, queueMode, params, uttId)
            if (!isLast) {
                val pauseDuration = when {
                    trimmed.endsWith("?") || trimmed.endsWith("!") || trimmed.endsWith(".") ->
                        toneStyle.pauseMs.coerceAtMost(240L)
                    else -> (toneStyle.pauseMs * 0.45f).toLong().coerceIn(95L, 160L)
                }
                tts?.playSilentUtterance(pauseDuration, TextToSpeech.QUEUE_ADD, UUID.randomUUID().toString())
            }
        }
    }

    fun interruptSpeech() {
        onSpeechFinishedCallback = null
        finalUtteranceId = null
        activeElevenLabsJob?.cancel()
        activeElevenLabsJob = null
        elevenLabsClient.stopPlayback()
        stopTtsOrganicPulse()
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
            onTranscript = onTranscript
        )
    }

    fun startListening(
        suppressSilenceError: Boolean = false,
        onNoSpeech: (() -> Unit)? = null,
        onTranscript: (String) -> Unit
    ) {
        _voiceError.value = null
        interruptSpeech()
        wakeWordModeActive = false
        wakePausedByCoordinator = false
        _isWakeWordListening.value = false
        cancelPendingWakeRestart()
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
            startRecognizerInternal(isWakeLoop = false, forceFreshRecognizer = true)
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
        scheduleWakeRestart(delayMs = 250L, forceFreshRecognizer = speechRecognizer == null)
    }

    fun pauseWakeWordTemporarily() {
        if (!wakeWordModeActive) return
        wakePausedByCoordinator = true
        _isWakeWordListening.value = false
        mainHandler.post {
            cancelPendingWakeRestart()
            stopListeningInternal(destroyRecognizer = true)
        }
    }

    fun resumeWakeWordIfPaused() {
        if (!wakeWordModeActive || !wakePausedByCoordinator) return
        if (isBackgroundEngine && AurelMicCoordinator.isForegroundBusy()) return
        if (_isListening.value || _isSpeaking.value || !hasRecordAudioPermission()) return
        wakePausedByCoordinator = false
        _isWakeWordListening.value = true
        scheduleWakeRestart(delayMs = 850L, forceFreshRecognizer = true)
    }

    fun stopWakeWordListening() {
        wakeWordModeActive = false
        wakePausedByCoordinator = false
        _isWakeWordListening.value = false
        unregisterRecordingMonitor()
        mainHandler.post {
            cancelPendingWakeRestart()
            stopListeningInternal(destroyRecognizer = true)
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
        unregisterRecordingMonitor()
        mainHandler.post {
            cancelPendingWakeRestart()
            stopListeningInternal(destroyRecognizer = true)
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
            if (!isSelfRecognizerActive && activeConfigs.isNotEmpty()) {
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
                val active = !configs.isNullOrEmpty()
                if (!isSelfRecognizerActive && active) {
                    externalRecordingBusy = true
                } else if (!active) {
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

    private fun cancelPendingWakeRestart() {
        pendingRestartRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRestartRunnable = null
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
                scheduleWakeRestart(delayMs = 4500L, forceFreshRecognizer = true)
                return@Runnable
            }
            startRecognizerInternal(isWakeLoop = true, forceFreshRecognizer = forceFreshRecognizer)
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

    private fun startRecognizerInternal(isWakeLoop: Boolean, forceFreshRecognizer: Boolean) {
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
                startRecognizerInternal(isWakeLoop = isWakeLoop, forceFreshRecognizer = false)
            }, 220L)
            return
        }

        val recognizer = speechRecognizer ?: try {
            SpeechRecognizer.createSpeechRecognizer(appContext).also { created ->
                attachListener(created, isWakeLoop)
            }
        } catch (e: Exception) {
            _voiceError.value = "Impossibile avviare il microfono: ${e.localizedMessage}"
            if (isWakeLoop && wakeWordModeActive) {
                consecutiveWakeErrors++
                scheduleWakeRestart(delayMs = 4000L, forceFreshRecognizer = true)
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
            if (isWakeLoop) {
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 950L)
            } else {
                // Snappy (~0.5s feel) natural endpoint detection without clipping conversational pauses
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1100L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 800L)
            }
        }

        isSelfRecognizerActive = true
        try {
            recognizer.startListening(intent)
        } catch (e: Exception) {
            isSelfRecognizerActive = false
            Log.w(TAG, "SpeechRecognizer startListening failed", e)
            stopListeningInternal(destroyRecognizer = true)
            if (isWakeLoop && wakeWordModeActive && !wakePausedByCoordinator) {
                consecutiveWakeErrors++
                scheduleWakeRestart(delayMs = 3500L, forceFreshRecognizer = true)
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
                    if (!wakeWordModeActive || wakePausedByCoordinator || _isSpeaking.value) return
                    when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
                        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> {
                            wakeWordModeActive = false
                            _isWakeWordListening.value = false
                            stopListeningInternal(destroyRecognizer = true)
                            onWakeAutoPausedCallback?.invoke("Permesso microfono o lingua it-IT non disponibile.")
                        }
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                            consecutiveWakeErrors = 0
                            // Calm interval (1100ms) prevents CPU/audio lockups & endless chimes
                            scheduleWakeRestart(delayMs = 1100L, forceFreshRecognizer = false)
                        }
                        else -> {
                            // Hard/busy error: tear down recognizer cleanly & back off exponentially
                            stopListeningInternal(destroyRecognizer = true)
                            consecutiveWakeErrors++
                            if (consecutiveWakeErrors >= 5) {
                                wakeWordModeActive = false
                                _isWakeWordListening.value = false
                                onWakeAutoPausedCallback?.invoke("Microfono occupato o servizio vocale in pausa per proteggere il telefono.")
                            } else {
                                val backoffMs = (2_500L shl (consecutiveWakeErrors - 1)).coerceAtMost(20_000L)
                                scheduleWakeRestart(delayMs = backoffMs, forceFreshRecognizer = true)
                            }
                        }
                    }
                } else {
                    stopListeningInternal(destroyRecognizer = true)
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
                        SpeechRecognizer.ERROR_AUDIO -> "Errore acquisizione audio microfono."
                        SpeechRecognizer.ERROR_NO_MATCH -> "Non ho compreso chiaramente. Riprova, signore."
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Nessun comando vocale rilevato."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Permesso microfono necessario."
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Microfono momentaneamente occupato, riprovi tra un secondo."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                            "Connessione assente per il riconoscimento vocale."
                        else -> null
                    }
                    if (msg != null) _voiceError.value = msg
                    val noSpeechCb = onListeningNoSpeech
                    onListeningNoSpeech = null
                    suppressSilenceErrors = false
                    if (isSilenceOrNoMatch) {
                        noSpeechCb?.invoke()
                    }
                }
            }

            override fun onResults(results: Bundle?) {
                isSelfRecognizerActive = false
                _isListening.value = false
                _audioLevel.value = 0f
                consecutiveWakeErrors = 0

                val matches = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    .orEmpty()
                val text = matches.firstOrNull()?.trim().orEmpty()

                if (isWakeLoop) {
                    val wakeMatch = WakeWordParser.pickBestWakeMatch(matches, wakeWordText)
                    if (wakeMatch != null) {
                        wakeWordModeActive = false
                        _isWakeWordListening.value = false
                        stopListeningInternal(destroyRecognizer = true)
                        onWakeWordCommandHeard?.invoke(wakeMatch.inlineCommand)
                    } else if (wakeWordModeActive && !wakePausedByCoordinator && !_isSpeaking.value) {
                        scheduleWakeRestart(delayMs = 950L, forceFreshRecognizer = false)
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
        unregisterRecordingMonitor()
        cancelPendingWakeRestart()
        interruptSpeech()
        stopListening()
        AurelMicCoordinator.unregister(this, isBackgroundEngine)
        engineScope.cancel()
        tts?.stop()
        tts?.shutdown()
        tts = null
    }

    companion object {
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
