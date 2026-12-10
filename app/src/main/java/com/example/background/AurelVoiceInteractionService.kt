package com.example.background

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

private const val TAG = "AurelAssistantService"

/**
 * Registers AUREL as an official Android Digital Assistant app so holding the Power button
 * (Android 12+) or triggering the system Assist gesture opens AUREL directly from any screen.
 */
class AurelVoiceInteractionService : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
        Log.d(TAG, "AUREL VoiceInteractionService ready for Power-button / Assist triggers.")
    }
}

class AurelVoiceInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession {
        return AurelVoiceInteractionSession(this)
    }
}

class AurelVoiceInteractionSession(context: Context) : VoiceInteractionSession(context) {

    @Suppress("DEPRECATION")
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        val overlayIntent = Intent(context, AurelOverlayActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            putExtra(AurelOverlayActivity.EXTRA_FROM_POWER_ASSIST, true)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                startAssistantActivity(overlayIntent)
            } else {
                context.startActivity(overlayIntent)
            }
        } catch (e: Exception) {
            Log.w(TAG, "startAssistantActivity fallback to startActivity", e)
            runCatching { context.startActivity(overlayIntent) }
        }
        finish()
    }
}

/**
 * Lightweight system RecognitionService entry required by Android's VoiceInteractionServiceInfo
 * across Android 7-11 compatibility checks so AUREL remains selectable as Default Digital Assistant.
 */
class AurelAssistantRecognitionService : RecognitionService() {

    private var delegateRecognizer: SpeechRecognizer? = null

    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        val delegate = runCatching {
            SpeechRecognizer.createSpeechRecognizer(applicationContext)
        }.getOrNull()
        if (delegate == null) {
            runCatching { listener?.error(SpeechRecognizer.ERROR_CLIENT) }
            return
        }
        delegateRecognizer = delegate
        delegate.setRecognitionListener(object : android.speech.RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                runCatching { listener?.readyForSpeech(params ?: Bundle.EMPTY) }
            }

            override fun onBeginningOfSpeech() {
                runCatching { listener?.beginningOfSpeech() }
            }

            override fun onRmsChanged(rmsdB: Float) {
                runCatching { listener?.rmsChanged(rmsdB) }
            }

            override fun onBufferReceived(buffer: ByteArray?) {
                if (buffer != null) runCatching { listener?.bufferReceived(buffer) }
            }

            override fun onEndOfSpeech() {
                runCatching { listener?.endOfSpeech() }
            }

            override fun onError(error: Int) {
                runCatching { listener?.error(error) }
            }

            override fun onResults(results: Bundle?) {
                runCatching { listener?.results(results ?: Bundle.EMPTY) }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                runCatching { listener?.partialResults(partialResults ?: Bundle.EMPTY) }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = recognizerIntent ?: Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        runCatching { delegate.startListening(intent) }
            .onFailure { runCatching { listener?.error(SpeechRecognizer.ERROR_CLIENT) } }
    }

    override fun onCancel(listener: Callback?) {
        runCatching { delegateRecognizer?.cancel() }
    }

    override fun onStopListening(listener: Callback?) {
        runCatching { delegateRecognizer?.stopListening() }
    }

    override fun onDestroy() {
        runCatching { delegateRecognizer?.destroy() }
        delegateRecognizer = null
        super.onDestroy()
    }
}
