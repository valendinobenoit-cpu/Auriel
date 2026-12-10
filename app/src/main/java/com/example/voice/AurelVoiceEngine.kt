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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.UUID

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

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var speechRecognizer: SpeechRecognizer? = null

    private var currentGender = VoiceGender.MALE
    private var currentVolume = 0.85f
    private var currentToneStyle = VoiceToneStyle.WARM_CALM
    private var lastSpokenText: String? = null
    private var lastToneStyle = VoiceToneStyle.WARM_CALM
    private var finalUtteranceId: String? = null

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
                applyVoiceProfile(currentGender)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _isSpeaking.value = true
                        _audioLevel.value = 0.65f
                    }

                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == null || utteranceId == finalUtteranceId) {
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
                        if (utteranceId == null || utteranceId == finalUtteranceId) {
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

    fun setVoiceGender(gender: VoiceGender) {
        currentGender = gender
        if (ttsReady) {
            applyVoiceProfile(gender)
        }
    }

    fun setVolumePercent(volumePercent: Int) {
        currentVolume = (volumePercent.coerceIn(10, 100) / 100f)
    }

    private fun isDeviceOnline(): Boolean {
        val cm = connectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun applyVoiceProfile(gender: VoiceGender, pitchDelta: Float = 0f, rateDelta: Float = 0f) {
        val engine = tts ?: return
        try {
            val allVoices = engine.voices.orEmpty().toList()
            val targetVoice = selectBestItalianVoice(
                voices = allVoices,
                gender = gender,
                allowNetworkVoices = isDeviceOnline()
            )
            if (targetVoice != null) {
                engine.voice = targetVoice
            }

            // Natural human pitch & cadence (avoid unnaturally deep or fast robotic values)
            val basePitch = if (gender == VoiceGender.MALE) 0.96f else 1.04f
            val baseRate = if (gender == VoiceGender.MALE) 1.00f else 1.01f
            engine.setPitch((basePitch * currentToneStyle.pitchMultiplier + pitchDelta).coerceIn(0.80f, 1.25f))
            engine.setSpeechRate((baseRate * currentToneStyle.rateMultiplier + rateDelta).coerceIn(0.82f, 1.22f))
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
        lastSpokenText = clean
        lastToneStyle = toneStyle
        currentToneStyle = toneStyle
        onSpeechFinishedCallback = onFinished

        if (!ttsReady) {
            onSpeechFinishedCallback = null
            onFinished?.invoke()
            return
        }

        if (!isBackgroundEngine) {
            AurelMicCoordinator.onForegroundMicAcquired()
        }
        cancelPendingWakeRestart()
        // Stop active mic before speaking so Aurel doesn't listen to itself
        stopListeningInternal(destroyRecognizer = false)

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
                trimmed.endsWith("?") -> 0.03f
                trimmed.endsWith("!") -> 0.015f
                else -> 0f
            }
            val rateInflection = if (trimmed.endsWith("?")) 0.01f else 0f
            applyVoiceProfile(currentGender, pitchDelta = pitchInflection, rateDelta = rateInflection)

            val queueMode = if (isFirst) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val uttId = if (isLast) lastId else UUID.randomUUID().toString()
            tts?.speak(trimmed, queueMode, params, uttId)
            if (!isLast) {
                val pauseDuration = when {
                    trimmed.endsWith("?") || trimmed.endsWith("!") || trimmed.endsWith(".") -> toneStyle.pauseMs
                    else -> (toneStyle.pauseMs * 0.55f).toLong().coerceAtLeast(120L)
                }
                tts?.playSilentUtterance(pauseDuration, TextToSpeech.QUEUE_ADD, UUID.randomUUID().toString())
            }
        }
    }

    fun interruptSpeech() {
        onSpeechFinishedCallback = null
        finalUtteranceId = null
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
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
            } else {
                // Give conversational speech a natural human breathing room before closing
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1750L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1250L)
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
        stopListening()
        AurelMicCoordinator.unregister(this, isBackgroundEngine)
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
            if ("wavenet" in n || "neural" in n || "studio" in n || "chirp" in n || "journey" in n) {
                score += 450
            }
            if ("network" in n && allowNetworkVoices) {
                score += 220
            }
            if ("local" in n && !allowNetworkVoices) {
                score += 180
            }
            if ("espeak" in n || "pico" in n || "low" in n) {
                score -= 500
            }
            val maleHints = listOf("male", "itm", "uomo", "luca", "diego", "it-it-x-itd", "it-it-x-itc", "gmn", "francesco", "matteo")
            val femaleHints = listOf("female", "itf", "donna", "elsa", "alice", "it-it-x-ita", "it-it-x-itb", "chiara", "giulia", "sofia")
            val matchesGender = when (gender) {
                VoiceGender.MALE -> maleHints.any { it in n }
                VoiceGender.FEMALE -> femaleHints.any { it in n }
            }
            val oppositeGender = when (gender) {
                VoiceGender.MALE -> femaleHints.any { it in n }
                VoiceGender.FEMALE -> maleHints.any { it in n }
            }
            if (matchesGender) score += 300
            if (oppositeGender) score -= 250
            return score
        }
    }
}
