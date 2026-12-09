package com.example.voice

import android.content.Context
import android.content.Intent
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
import com.example.model.VoiceGender
import com.example.model.VoiceToneStyle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

private const val TAG = "AurelVoiceEngine"

class AurelVoiceEngine(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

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
    private var wakeWordText = "aurel"

    private var onFinalTranscript: ((String) -> Unit)? = null
    private var onWakeWordCommandHeard: ((String?) -> Unit)? = null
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
                                cb?.invoke()
                            }
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        if (utteranceId == null || utteranceId == finalUtteranceId) {
                            _isSpeaking.value = false
                            _audioLevel.value = 0f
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

    private fun applyVoiceProfile(gender: VoiceGender) {
        val engine = tts ?: return
        try {
            val italianVoices: List<Voice> = engine.voices
                ?.filter { it.locale.language == "it" && !it.isNetworkConnectionRequired }
                .orEmpty()

            val targetVoice = when (gender) {
                VoiceGender.MALE -> italianVoices.firstOrNull { voice ->
                    val n = voice.name.lowercase(Locale.ROOT)
                    "male" in n || "itm" in n || "uomo" in n || "luca" in n || "diego" in n
                }
                VoiceGender.FEMALE -> italianVoices.firstOrNull { voice ->
                    val n = voice.name.lowercase(Locale.ROOT)
                    "female" in n || "itf" in n || "donna" in n || "elsa" in n || "alice" in n
                }
            }

            if (targetVoice != null) {
                engine.voice = targetVoice
            }

            val basePitch = if (gender == VoiceGender.MALE) 0.87f else 1.07f
            val baseRate = if (gender == VoiceGender.MALE) 0.97f else 1.01f
            engine.setPitch((basePitch * currentToneStyle.pitchMultiplier).coerceIn(0.65f, 1.35f))
            engine.setSpeechRate((baseRate * currentToneStyle.rateMultiplier).coerceIn(0.75f, 1.35f))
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
        val clean = text.trim()
        if (clean.isEmpty()) return
        lastSpokenText = clean
        lastToneStyle = toneStyle
        currentToneStyle = toneStyle
        onSpeechFinishedCallback = onFinished

        if (!ttsReady) {
            onFinished?.invoke()
            return
        }

        // Stop active mic before speaking so Aurel doesn't listen to itself unless interrupted
        stopListeningInternal()
        applyVoiceProfile(currentGender)

        val segments = splitIntoNaturalSegments(clean)
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, currentVolume)
        }
        val lastId = UUID.randomUUID().toString()
        finalUtteranceId = lastId

        segments.forEachIndexed { index, segment ->
            val isFirst = index == 0
            val isLast = index == segments.lastIndex
            val queueMode = if (isFirst) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val uttId = if (isLast) lastId else UUID.randomUUID().toString()
            tts?.speak(segment, queueMode, params, uttId)
            if (!isLast) {
                tts?.playSilentUtterance(toneStyle.pauseMs, TextToSpeech.QUEUE_ADD, UUID.randomUUID().toString())
            }
        }
    }

    private fun splitIntoNaturalSegments(text: String): List<String> {
        val raw = text.split(Regex("(?<=[.!?])\\s+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (raw.isEmpty()) return listOf(text)
        val merged = mutableListOf<String>()
        for (part in raw) {
            if (merged.isNotEmpty() && (merged.last().length < 28 || part.length < 18)) {
                merged[merged.lastIndex] = "${merged.last()} $part"
            } else {
                merged.add(part)
            }
        }
        return merged.take(8)
    }

    fun interruptSpeech() {
        onSpeechFinishedCallback = null
        finalUtteranceId = null
        if (_isSpeaking.value) {
            tts?.stop()
            _isSpeaking.value = false
            _audioLevel.value = 0f
        }
    }

    fun canResumeLastSpeech(): Boolean = !lastSpokenText.isNullOrBlank()

    fun replayLastSpeech(onFinished: (() -> Unit)? = null) {
        lastSpokenText?.let { speak(it, lastToneStyle, onFinished) }
    }

    fun startListening(
        onTranscript: (String) -> Unit
    ) {
        _voiceError.value = null
        interruptSpeech()
        wakeWordModeActive = false
        _isWakeWordListening.value = false
        onFinalTranscript = onTranscript

        if (!isSpeechRecognitionSupported) {
            _voiceError.value = "Riconoscimento vocale di sistema non disponibile su questo dispositivo."
            return
        }

        mainHandler.post {
            startRecognizerInternal(isWakeLoop = false)
        }
    }

    fun startWakeWordListening(
        wakeWord: String,
        onDetected: () -> Unit
    ) {
        startWakeWordListening(wakeWord) { _ -> onDetected() }
    }

    fun startWakeWordListening(
        wakeWord: String = "Aurel",
        onWakeDetected: (inlineCommand: String?) -> Unit
    ) {
        wakeWordText = wakeWord.trim().lowercase(Locale.ITALIAN).ifBlank { "aurel" }
        onWakeWordCommandHeard = onWakeDetected
        if (!isSpeechRecognitionSupported) {
            _voiceError.value = "Parola di risveglio non supportata su questo dispositivo."
            return
        }
        if (_isListening.value || _isSpeaking.value) return
        wakeWordModeActive = true
        _isWakeWordListening.value = true
        mainHandler.post {
            startRecognizerInternal(isWakeLoop = true)
        }
    }

    fun stopWakeWordListening() {
        wakeWordModeActive = false
        _isWakeWordListening.value = false
        mainHandler.post {
            stopListeningInternal()
        }
    }

    fun stopListening() {
        wakeWordModeActive = false
        _isWakeWordListening.value = false
        mainHandler.post {
            stopListeningInternal()
        }
    }

    private fun stopListeningInternal() {
        try {
            speechRecognizer?.stopListening()
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        } finally {
            speechRecognizer = null
            _isListening.value = false
            _audioLevel.value = 0f
        }
    }

    private fun startRecognizerInternal(isWakeLoop: Boolean) {
        stopListeningInternal()

        val recognizer = try {
            SpeechRecognizer.createSpeechRecognizer(appContext)
        } catch (e: Exception) {
            _voiceError.value = "Impossibile avviare il microfono: ${e.localizedMessage}"
            return
        }

        speechRecognizer = recognizer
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
                _isListening.value = false
                _audioLevel.value = 0f
                if (isWakeLoop && wakeWordModeActive && !_isSpeaking.value) {
                    val delayMs = if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 550L else 220L
                    mainHandler.postDelayed({
                        if (wakeWordModeActive) startRecognizerInternal(isWakeLoop = true)
                    }, delayMs)
                } else if (!isWakeLoop) {
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "Errore acquisizione audio microfono."
                        SpeechRecognizer.ERROR_NO_MATCH -> "Non ho compreso chiaramente. Riprova, signore."
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Nessun comando vocale rilevato."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Permesso microfono necessario."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                            "Connessione assente per il riconoscimento vocale."
                        else -> null
                    }
                    if (msg != null) _voiceError.value = msg
                }
            }

            override fun onResults(results: Bundle?) {
                _isListening.value = false
                _audioLevel.value = 0f
                val matches = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    .orEmpty()
                val text = matches.firstOrNull()?.trim().orEmpty()

                if (isWakeLoop) {
                    val wakeMatch = WakeWordParser.pickBestWakeMatch(matches, wakeWordText)
                    if (wakeMatch != null) {
                        wakeWordModeActive = false
                        _isWakeWordListening.value = false
                        onWakeWordCommandHeard?.invoke(wakeMatch.inlineCommand)
                    } else if (wakeWordModeActive && !_isSpeaking.value) {
                        mainHandler.postDelayed({
                            if (wakeWordModeActive) startRecognizerInternal(isWakeLoop = true)
                        }, 180L)
                    }
                } else {
                    _partialTranscript.value = text
                    if (text.isNotBlank()) {
                        onFinalTranscript?.invoke(text)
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

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "it-IT")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "it-IT")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, if (isWakeLoop) 5 else 1)
        }
        recognizer.startListening(intent)
    }

    fun release() {
        stopListening()
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}
