package com.example.ai

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "UnifiedAiEngine"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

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

data class AiTelemetrySnapshot(
    val totalRequests: Int = 0,
    val totalEstimatedTokens: Int = 0,
    val freeLlmRequests: Int = 0,
    val firebaseAiRequests: Int = 0,
    val lastProviderLabel: String = "Firebase AI Logic",
    val lastFallbackNotice: String? = null
)

class UnifiedAiEngine(
    private val freeLlmClient: FreeLlmApiClient = FreeLlmApiClient()
) {
    private var onAutoConfigured: ((FreeLlmConfig) -> Unit)? = null
    @Volatile
    private var triedSilentAutoDiscovery = false

    fun setOnAutoConfigured(callback: (FreeLlmConfig) -> Unit) {
        onAutoConfigured = callback
    }

    private fun isFirebaseReady(): Boolean =
        runCatching { com.google.firebase.FirebaseApp.getInstance() }.isSuccess

    private fun resolveProviderLabel(cfg: FreeLlmConfig): String = when {
        cfg.routingMode == AiRoutingMode.FIREBASE_ONLY ->
            if (isFirebaseReady()) "Firebase AI Logic" else "Firebase non disponibile (usa FreeLLMAPI)"
        cfg.isFreeLlmConfigured -> "FreeLLMAPI (${cfg.modelId})"
        isFirebaseReady() -> "Firebase AI Logic"
        else -> "FreeLLMAPI da configurare"
    }

    private val _config = MutableStateFlow(FreeLlmConfig())
    val config: StateFlow<FreeLlmConfig> = _config.asStateFlow()

    private val _telemetry = MutableStateFlow(
        AiTelemetrySnapshot(
            lastProviderLabel = resolveProviderLabel(_config.value)
        )
    )
    val telemetry: StateFlow<AiTelemetrySnapshot> = _telemetry.asStateFlow()

    fun updateConfig(newConfig: FreeLlmConfig) {
        _config.value = newConfig
        _telemetry.update {
            it.copy(lastProviderLabel = resolveProviderLabel(newConfig))
        }
    }

    suspend fun testFreeLlmConnection(baseUrl: String, apiKey: String): Result<List<String>> {
        return freeLlmClient.testModelsEndpoint(baseUrl, apiKey)
    }

    suspend fun discoverFreeLlmServer(apiKey: String = ""): Result<Pair<String, List<String>>> {
        return freeLlmClient.discoverLocalServer(apiKey = apiKey)
    }

    suspend fun generateStructuredJson(
        systemPrompt: String,
        userPrompt: String,
        firebaseSchema: Schema,
        historyPairs: List<Pair<String, String>> = emptyList(),
        maxOutputTokens: Int = 4096,
        jsonExampleHint: String = ""
    ): Result<String> {
        var currentCfg = _config.value

        // 0. If FreeLLMAPI is not configured yet, silently try auto-discovery once on local/Wi-Fi :3001
        if (currentCfg.routingMode != AiRoutingMode.FIREBASE_ONLY &&
            !currentCfg.isFreeLlmConfigured &&
            !triedSilentAutoDiscovery
        ) {
            triedSilentAutoDiscovery = true
            val discovered = freeLlmClient.discoverLocalServer(apiKey = currentCfg.apiKey)
            if (discovered.isSuccess) {
                val (discoveredUrl, models) = discovered.getOrThrow()
                val autoCfg = currentCfg.copy(
                    baseUrl = discoveredUrl,
                    modelId = currentCfg.modelId.takeIf { it.isNotBlank() && it != "auto" }
                        ?: models.firstOrNull()
                        ?: "auto",
                    lastDiscoveredModels = models,
                    lastConnectionOk = true
                )
                updateConfig(autoCfg)
                onAutoConfigured?.invoke(autoCfg)
                currentCfg = autoCfg
            }
        }

        // 1. Try FreeLLMAPI (tashfeenahmed/freellmapi) first if selected and configured
        if (currentCfg.routingMode != AiRoutingMode.FIREBASE_ONLY && currentCfg.isFreeLlmConfigured) {
            val enrichedSystem = buildString {
                append(systemPrompt)
                append("\n\nRISPONDI ESCLUSIVAMENTE CON UN OGGETTO JSON VALIDO (nessun testo extra, nessun blocco markdown).")
                if (jsonExampleHint.isNotBlank()) {
                    append("\nSTRUTTURA JSON ATTESA:\n$jsonExampleHint")
                }
            }
            val freeRes = freeLlmClient.chatCompletion(
                config = currentCfg,
                systemPrompt = enrichedSystem,
                userPrompt = userPrompt,
                historyPairs = historyPairs,
                expectJsonObject = true,
                maxTokens = maxOutputTokens.coerceAtMost(4096)
            )
            if (freeRes.isSuccess) {
                var res = freeRes.getOrThrow()
                var isValidJson = runCatching { JSONObject(res.content) }.isSuccess
                if (!isValidJson) {
                    val repairRes = freeLlmClient.chatCompletion(
                        config = currentCfg,
                        systemPrompt = "Sei un convertitore JSON rigoroso. Restituisci SOLO un oggetto JSON valido senza testo aggiuntivo.",
                        userPrompt = buildString {
                            append("Converti questa risposta in un oggetto JSON valido")
                            if (jsonExampleHint.isNotBlank()) append(" seguendo questa struttura: $jsonExampleHint")
                            append(":\n\n")
                            append(res.content.take(3000))
                        },
                        expectJsonObject = true,
                        maxTokens = maxOutputTokens.coerceAtMost(4096)
                    )
                    if (repairRes.isSuccess) {
                        val candidate = repairRes.getOrThrow()
                        if (runCatching { JSONObject(candidate.content) }.isSuccess) {
                            res = candidate.copy(totalTokens = res.totalTokens + candidate.totalTokens)
                            isValidJson = true
                        }
                    }
                }
                if (isValidJson) {
                    _telemetry.update {
                        it.copy(
                            totalRequests = it.totalRequests + 1,
                            totalEstimatedTokens = it.totalEstimatedTokens + res.totalTokens,
                            freeLlmRequests = it.freeLlmRequests + 1,
                            lastProviderLabel = "FreeLLMAPI (${res.modelUsed})",
                            lastFallbackNotice = null
                        )
                    }
                    return Result.success(res.content)
                } else if (currentCfg.routingMode == AiRoutingMode.FREELMMAPI_ONLY) {
                    return Result.failure(
                        IllegalStateException("Il modello FreeLLMAPI non ha prodotto un JSON valido. Riprova o seleziona 'auto' in FreeLLMAPI.")
                    )
                } else {
                    _telemetry.update {
                        it.copy(lastFallbackNotice = "Risposta FreeLLMAPI non JSON → failover automatico su Firebase AI Logic")
                    }
                }
            } else {
                val reason = freeRes.exceptionOrNull()?.localizedMessage ?: "Connessione non riuscita"
                Log.w(TAG, "FreeLLMAPI call failed: $reason")
                if (currentCfg.routingMode == AiRoutingMode.FREELMMAPI_ONLY) {
                    return Result.failure(
                        IllegalStateException("FreeLLMAPI non raggiungibile ($reason). Verifica l'endpoint o attiva il failover Firebase AI Logic.")
                    )
                }
                _telemetry.update {
                    it.copy(lastFallbackNotice = "FreeLLMAPI offline ($reason) → failover automatico su Firebase AI Logic")
                }
            }
        } else if (currentCfg.routingMode == AiRoutingMode.FREELMMAPI_ONLY) {
            return Result.failure(
                IllegalStateException("FreeLLMAPI selezionato come esclusivo, ma l'URL base non è configurato.")
            )
        }

        // 2. Firebase AI Logic primary + fallback (only if FirebaseApp is initialized in this APK)
        if (!isFirebaseReady()) {
            return Result.failure(
                IllegalStateException(
                    "FreeLLMAPI non è ancora collegato. Avvia freellmapi (porta 3001) sul PC o su Termux, poi apri Mark AI → Connettori e premi 'Rileva e Configura Auto'."
                )
            )
        }

        return runFirebaseWithFallback(
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            schema = firebaseSchema,
            historyPairs = historyPairs,
            maxOutputTokens = maxOutputTokens
        )
    }

    private suspend fun runFirebaseWithFallback(
        systemPrompt: String,
        userPrompt: String,
        schema: Schema,
        historyPairs: List<Pair<String, String>>,
        maxOutputTokens: Int
    ): Result<String> {
        return try {
            val primary = createFirebaseModel("gemini-4-hydrogen", ThinkingLevel.LOW, systemPrompt, schema, maxOutputTokens)
            val fallback = createFirebaseModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, systemPrompt, schema, maxOutputTokens)

            val historyContent: List<Content> = historyPairs.map { (role, text) ->
                content(if (role == "user") "user" else "model") { text(text) }
            }

            var usedModel = "gemini-4-hydrogen"
            val output = try {
                withTimeout(PRIMARY_TIMEOUT_MS) {
                    callFirebaseStream(primary, userPrompt, historyContent)
                }
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "Primary Gemini timed out; falling back", e)
                usedModel = "gemini-3.5-flash-lite"
                withTimeout(FALLBACK_TIMEOUT_MS) {
                    callFirebaseStream(fallback, userPrompt, historyContent)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isTransientAiFailure(e)) throw e
                Log.w(TAG, "Primary Gemini transient failure; falling back", e)
                usedModel = "gemini-3.5-flash-lite"
                withTimeout(FALLBACK_TIMEOUT_MS) {
                    callFirebaseStream(fallback, userPrompt, historyContent)
                }
            }

            if (output.isBlank()) {
                return Result.failure(IllegalStateException("Il modello AI ha restituito una risposta vuota."))
            }

            val estTokens = ((systemPrompt.length + userPrompt.length + output.length) / 4).coerceAtLeast(10)
            _telemetry.update {
                it.copy(
                    totalRequests = it.totalRequests + 1,
                    totalEstimatedTokens = it.totalEstimatedTokens + estTokens,
                    firebaseAiRequests = it.firebaseAiRequests + 1,
                    lastProviderLabel = "Firebase AI ($usedModel)"
                )
            }
            Result.success(output)
        } catch (e: TimeoutCancellationException) {
            Result.failure(IllegalStateException("Tempo di elaborazione AI scaduto. Riprova tra un istante."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Firebase AI Logic failure", e)
            val rawMsg = e.message.orEmpty()
            if (rawMsg.contains("FirebaseApp", ignoreCase = true) ||
                rawMsg.contains("App Check", ignoreCase = true)
            ) {
                Result.failure(
                    IllegalStateException(
                        "FreeLLMAPI non collegato e fallback Firebase non disponibile in questa build. Apri Mark AI → Connettori per collegare FreeLLMAPI."
                    )
                )
            } else {
                Result.failure(e)
            }
        }
    }

    private suspend fun callFirebaseStream(
        model: GenerativeModel,
        userPrompt: String,
        history: List<Content>
    ): String {
        val buffer = StringBuilder()
        if (history.isNotEmpty()) {
            val chat = model.startChat(history = history)
            chat.sendMessageStream(userPrompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
        } else {
            model.generateContentStream(userPrompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
        }
        return buffer.toString()
    }

    private fun createFirebaseModel(
        modelName: String,
        level: ThinkingLevel,
        systemPrompt: String,
        schema: Schema,
        maxOutputTokens: Int
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        systemInstruction = content { text(systemPrompt) },
        generationConfig = generationConfig {
            responseMimeType = "application/json"
            responseSchema = schema
            this.maxOutputTokens = maxOutputTokens
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        }
    )

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }
}
