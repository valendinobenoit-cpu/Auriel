package com.example.ai

import android.content.Context
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout

private const val TAG = "FirebaseAiClient"
private const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
private const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 6_000L
private const val FALLBACK_TIMEOUT_MS = 5_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class FirebaseAiJsonResult(
    val jsonText: String,
    val modelUsed: String,
    val estimatedTokens: Int
)

class FirebaseAiClient(
    private val appContext: Context? = null,
    private val firebaseInitializedCheck: (Context?) -> Boolean = ::isFirebaseAppInitialized
) {

    private val aiClient by lazy { Firebase.ai }

    private val defaultPrimaryModel by lazy {
        createJsonModel(
            modelName = PRIMARY_MODEL_NAME,
            level = ThinkingLevel.LOW,
            maxTokens = 4096,
            systemPrompt = null
        )
    }

    private val defaultFallbackModel by lazy {
        createJsonModel(
            modelName = FALLBACK_MODEL_NAME,
            level = ThinkingLevel.MINIMAL,
            maxTokens = 4096,
            systemPrompt = null
        )
    }

    private fun createJsonModel(
        modelName: String,
        level: ThinkingLevel,
        maxTokens: Int,
        systemPrompt: String?
    ): GenerativeModel = aiClient.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            responseMimeType = "application/json"
            maxOutputTokens = maxTokens.coerceIn(1024, 8192)
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        },
        systemInstruction = systemPrompt?.takeIf { it.isNotBlank() }?.let { sys ->
            content { text(sys) }
        }
    )

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel, String) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary, PRIMARY_MODEL_NAME) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model $PRIMARY_MODEL_NAME timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model $PRIMARY_MODEL_NAME hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback, FALLBACK_MODEL_NAME) }
    }

    private companion object {
        const val FIREBASE_MISSING_MSG =
            "Gemini AI non disponibile in questa build: manca google-services.json. " +
                "Compila l'APK da AI Studio, aggiungi GOOGLE_SERVICES_JSON nei Secrets di GitHub, " +
                "oppure inserisci una chiave gratuita FreeLLMAPI in Mark AI."
    }

    suspend fun generateStructuredJson(
        systemPrompt: String,
        userPrompt: String,
        historyPairs: List<Pair<String, String>> = emptyList(),
        maxOutputTokens: Int = 4096
    ): Result<FirebaseAiJsonResult> {
        if (!firebaseInitializedCheck(appContext)) {
            Log.w(TAG, "FirebaseApp is not initialized; skipping Gemini AI call.")
            return Result.failure(IllegalStateException(FIREBASE_MISSING_MSG))
        }
        return try {
            val useDefault = systemPrompt.isBlank() && maxOutputTokens == 4096
            val primary = if (useDefault) {
                defaultPrimaryModel
            } else {
                createJsonModel(PRIMARY_MODEL_NAME, ThinkingLevel.LOW, maxOutputTokens, systemPrompt)
            }
            val fallback = if (useDefault) {
                defaultFallbackModel
            } else {
                createJsonModel(FALLBACK_MODEL_NAME, ThinkingLevel.MINIMAL, maxOutputTokens, systemPrompt)
            }

            val normalizedHistory = buildAlternatingHistory(historyPairs)

            val result = runWithFallback(primary, fallback) { model, modelUsed ->
                val buffer = StringBuilder()
                val stream = if (normalizedHistory.isNotEmpty()) {
                    model.startChat(history = normalizedHistory).sendMessageStream(userPrompt)
                } else {
                    model.generateContentStream(userPrompt)
                }
                stream.collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                    }
                }
                val raw = buffer.toString().trim()
                if (raw.isBlank()) {
                    throw IllegalStateException("Il modello AI ha restituito una risposta vuota.")
                }
                val estimatedTokens = ((systemPrompt.length + userPrompt.length + raw.length) / 4).coerceAtLeast(1)
                FirebaseAiJsonResult(
                    jsonText = raw,
                    modelUsed = modelUsed,
                    estimatedTokens = estimatedTokens
                )
            }
            Result.success(result)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Gemini AI request timed out after fallback attempt", e)
            Result.failure(IllegalStateException("Richiesta AI scaduta. Riprova tra un istante.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Firebase AI Logic generation failed", e)
            val msg = e.message.orEmpty()
            if ("Default FirebaseApp is not initialized" in msg ||
                ("FirebaseApp" in msg && "initializeApp" in msg)
            ) {
                Result.failure(IllegalStateException(FIREBASE_MISSING_MSG, e))
            } else {
                Result.failure(e)
            }
        }
    }

    private fun buildAlternatingHistory(historyPairs: List<Pair<String, String>>): List<Content> {
        val cleaned = mutableListOf<Pair<String, String>>()
        for ((rawRole, rawText) in historyPairs) {
            val text = rawText.trim()
            if (text.isEmpty()) continue
            val role = if (rawRole == "user") "user" else "model"
            if (cleaned.isEmpty() && role == "model") continue
            if (cleaned.isNotEmpty() && cleaned.last().first == role) {
                val prev = cleaned.removeAt(cleaned.lastIndex)
                cleaned.add(role to "${prev.second}\n$text")
            } else {
                cleaned.add(role to text)
            }
        }
        if (cleaned.isNotEmpty() && cleaned.last().first == "user") {
            cleaned.removeAt(cleaned.lastIndex)
        }
        return cleaned.map { (role, text) ->
            content(role) { text(text) }
        }
    }
}
