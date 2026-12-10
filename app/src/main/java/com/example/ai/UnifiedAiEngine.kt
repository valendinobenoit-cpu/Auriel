package com.example.ai

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "UnifiedAiEngine"

data class AiTelemetrySnapshot(
    val totalRequests: Int = 0,
    val totalEstimatedTokens: Int = 0,
    val freeLlmRequests: Int = 0,
    val lastProviderLabel: String = "Auto • Gemini AI Integrato",
    val lastFallbackNotice: String? = null
)

class UnifiedAiEngine(
    private val freeLlmClient: FreeLlmApiClient = FreeLlmApiClient(),
    private val firebaseAiClient: FirebaseAiClient = FirebaseAiClient(),
    private val firebaseGeneratorOverride: (
        suspend (
            systemPrompt: String,
            userPrompt: String,
            historyPairs: List<Pair<String, String>>,
            maxOutputTokens: Int
        ) -> Result<FirebaseAiJsonResult>
    )? = null
) {
    private var onAutoConfigured: ((FreeLlmConfig) -> Unit)? = null

    fun setOnAutoConfigured(callback: (FreeLlmConfig) -> Unit) {
        onAutoConfigured = callback
    }

    private val providerCooldownUntilMs = ConcurrentHashMap<String, Long>()

    private fun resolveProviderLabel(cfg: FreeLlmConfig): String {
        val readyKeyed = cfg.activeInAppProviders.filter { it.apiKey.isNotBlank() }
        return when (cfg.engineMode) {
            AiEngineMode.GEMINI_ONLY -> "Gemini AI Integrato"
            AiEngineMode.FREELMMAPI_ONLY -> when {
                cfg.hasExternalServerConfigured -> "FreeLLMAPI (${cfg.modelId})"
                readyKeyed.isNotEmpty() -> "FreeLLMAPI (${readyKeyed.first().name})"
                else -> "FreeLLMAPI (49 AI)"
            }
            AiEngineMode.AUTO -> when {
                cfg.hasExternalServerConfigured -> "Auto • FreeLLMAPI (${cfg.modelId})"
                readyKeyed.isNotEmpty() -> "Auto • ${readyKeyed.first().name} + Gemini"
                else -> "Auto • Gemini AI Integrato"
            }
        }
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

    suspend fun testInAppProvider(provider: InAppFreeLlmProvider): Result<List<String>> {
        return freeLlmClient.testProviderEndpoint(provider)
    }

    suspend fun discoverFreeLlmServer(apiKey: String = ""): Result<Pair<String, List<String>>> {
        return freeLlmClient.discoverLocalServer(apiKey = apiKey)
    }

    suspend fun runLiveDiagnosticCheck(): Result<String> {
        val start = System.currentTimeMillis()
        val res = generateStructuredJson(
            systemPrompt = "Sei AUREL. Rispondi in italiano in modo breve e chiaro.",
            userPrompt = "Conferma operatività del motore AI in una breve frase.",
            maxOutputTokens = 1024,
            jsonExampleHint = """{"status":"OK","message":"Motore AI operativo."}"""
        )
        val elapsedMs = System.currentTimeMillis() - start
        return res.map { json ->
            val obj = runCatching { JSONObject(json) }.getOrNull()
            val msg = obj?.optString("message")?.takeIf { it.isNotBlank() }
                ?: obj?.optString("spokenReply")?.takeIf { it.isNotBlank() }
                ?: json.take(120)
            "${_telemetry.value.lastProviderLabel} (${elapsedMs}ms): $msg"
        }
    }

    suspend fun generateStructuredJson(
        systemPrompt: String,
        userPrompt: String,
        historyPairs: List<Pair<String, String>> = emptyList(),
        maxOutputTokens: Int = 4096,
        jsonExampleHint: String = ""
    ): Result<String> {
        val currentCfg = _config.value

        val enrichedSystem = buildString {
            append(systemPrompt)
            append("\n\nRISPONDI ESCLUSIVAMENTE CON UN OGGETTO JSON VALIDO (nessun testo extra, nessun blocco markdown).")
            if (jsonExampleHint.isNotBlank()) {
                append("\nSTRUTTURA JSON ATTESA:\n$jsonExampleHint")
            }
        }

        // In GEMINI_ONLY mode, execute directly through integrated Firebase AI Logic.
        if (currentCfg.engineMode == AiEngineMode.GEMINI_ONLY) {
            return executeFirebaseAi(enrichedSystem, userPrompt, historyPairs, maxOutputTokens)
        }

        var lastFreeLlmFailure: String? = null

        // 1. Try explicit external FreeLLMAPI gateway URL if configured.
        if (currentCfg.hasExternalServerConfigured) {
            val freeRes = freeLlmClient.chatCompletion(
                config = currentCfg,
                systemPrompt = enrichedSystem,
                userPrompt = userPrompt,
                historyPairs = historyPairs,
                expectJsonObject = true,
                maxTokens = maxOutputTokens.coerceAtMost(4096)
            )
            val resolved = handleFreeLlmAttempt(
                attempt = freeRes,
                repairCall = { rawBad ->
                    freeLlmClient.chatCompletion(
                        config = currentCfg,
                        systemPrompt = "Sei un convertitore JSON rigoroso. Restituisci SOLO un oggetto JSON valido senza testo aggiuntivo.",
                        userPrompt = buildRepairPrompt(rawBad, jsonExampleHint),
                        expectJsonObject = true,
                        maxTokens = maxOutputTokens.coerceAtMost(4096)
                    )
                },
                labelForTelemetry = { res -> "FreeLLMAPI (${res.modelUsed})" }
            )
            if (resolved.result != null) {
                return Result.success(resolved.result)
            }
            lastFreeLlmFailure = resolved.errorReason ?: lastFreeLlmFailure
            Log.w(TAG, "External FreeLLMAPI gateway failed (${resolved.errorReason})")
        }

        // 2. Try in-app FreeLLMAPI router across keyed/ready providers (never scanning localhost).
        val now = System.currentTimeMillis()
        val candidateProviders = currentCfg.activeInAppProviders
            .filter { p -> p.apiKey.isNotBlank() || FreeLlmProviderCatalog.allowsKeyless(p.presetId) }
            .sortedBy { if ((providerCooldownUntilMs[it.id] ?: 0L) > now) 1 else 0 }

        for (provider in candidateProviders) {
            val attempt = freeLlmClient.chatCompletionForProvider(
                provider = provider,
                systemPrompt = enrichedSystem,
                userPrompt = userPrompt,
                historyPairs = historyPairs,
                expectJsonObject = true,
                maxTokens = maxOutputTokens.coerceAtMost(4096)
            )
            val resolved = handleFreeLlmAttempt(
                attempt = attempt,
                repairCall = { rawBad ->
                    freeLlmClient.chatCompletionForProvider(
                        provider = provider,
                        systemPrompt = "Sei un convertitore JSON rigoroso. Restituisci SOLO un oggetto JSON valido senza testo aggiuntivo.",
                        userPrompt = buildRepairPrompt(rawBad, jsonExampleHint),
                        expectJsonObject = true,
                        maxTokens = maxOutputTokens.coerceAtMost(4096)
                    )
                },
                labelForTelemetry = { res -> "FreeLLMAPI (${provider.name} • ${res.modelUsed})" }
            )
            if (resolved.result != null) {
                providerCooldownUntilMs.remove(provider.id)
                return Result.success(resolved.result)
            }
            val reason = resolved.errorReason.orEmpty()
            val cooldownMs = if ("401" in reason || "403" in reason || "402" in reason) 300_000L else 60_000L
            providerCooldownUntilMs[provider.id] = System.currentTimeMillis() + cooldownMs
            lastFreeLlmFailure = resolved.errorReason ?: lastFreeLlmFailure
            Log.w(TAG, "FreeLLMAPI provider ${provider.name} failed ($reason); rotating")
        }

        if (currentCfg.engineMode == AiEngineMode.FREELMMAPI_ONLY) {
            val detail = if (lastFreeLlmFailure != null) {
                "FreeLLMAPI non ha completato la richiesta ($lastFreeLlmFailure). Configura una chiave gratuita nei Secrets di AI Studio oppure seleziona Auto / Gemini AI."
            } else {
                "Nessun provider FreeLLMAPI dispone di una chiave API nei Secrets di AI Studio. Seleziona Auto o Gemini AI per usare subito l'AI integrata senza chiavi."
            }
            return Result.failure(IllegalStateException(detail))
        }

        // 3. In AUTO mode, seamlessly execute with integrated Firebase AI Logic (zero API keys needed).
        return executeFirebaseAi(enrichedSystem, userPrompt, historyPairs, maxOutputTokens)
    }

    private suspend fun executeFirebaseAi(
        enrichedSystem: String,
        userPrompt: String,
        historyPairs: List<Pair<String, String>>,
        maxOutputTokens: Int
    ): Result<String> {
        val geminiResult = try {
            if (firebaseGeneratorOverride != null) {
                firebaseGeneratorOverride.invoke(enrichedSystem, userPrompt, historyPairs, maxOutputTokens)
            } else {
                firebaseAiClient.generateStructuredJson(
                    systemPrompt = enrichedSystem,
                    userPrompt = userPrompt,
                    historyPairs = historyPairs,
                    maxOutputTokens = maxOutputTokens
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

        if (geminiResult.isSuccess) {
            val res = geminiResult.getOrThrow()
            val cleanJson = FreeLlmApiClient.extractJsonObject(
                FreeLlmApiClient.stripMarkdownCodeFence(res.jsonText)
            )
            val valid = runCatching { JSONObject(cleanJson) }.isSuccess
            if (valid) {
                _telemetry.update {
                    it.copy(
                        totalRequests = it.totalRequests + 1,
                        totalEstimatedTokens = it.totalEstimatedTokens + res.estimatedTokens,
                        lastProviderLabel = "Gemini AI (${res.modelUsed})",
                        lastFallbackNotice = null
                    )
                }
                return Result.success(cleanJson)
            }
            return Result.failure(IllegalStateException("La risposta AI non contiene un JSON valido."))
        }

        val err = geminiResult.exceptionOrNull()
        val message = err?.localizedMessage?.takeIf { it.isNotBlank() }
            ?: "Servizio AI temporaneamente non disponibile. Verifica la connessione Internet e riprova."
        return Result.failure(IllegalStateException(message, err))
    }

    private data class FreeLlmAttemptResolution(
        val result: String? = null,
        val nonJson: Boolean = false,
        val errorReason: String? = null
    )

    private fun buildRepairPrompt(rawContent: String, jsonExampleHint: String): String = buildString {
        append("Converti questa risposta in un oggetto JSON valido")
        if (jsonExampleHint.isNotBlank()) append(" seguendo questa struttura: $jsonExampleHint")
        append(":\n\n")
        append(rawContent.take(3000))
    }

    private suspend fun handleFreeLlmAttempt(
        attempt: Result<FreeLlmChatResult>,
        repairCall: suspend (String) -> Result<FreeLlmChatResult>,
        labelForTelemetry: (FreeLlmChatResult) -> String
    ): FreeLlmAttemptResolution {
        if (attempt.isFailure) {
            val reason = attempt.exceptionOrNull()?.localizedMessage ?: "Connessione non riuscita"
            return FreeLlmAttemptResolution(errorReason = reason)
        }
        var res = attempt.getOrThrow()
        var isValidJson = runCatching { JSONObject(res.content) }.isSuccess
        if (!isValidJson) {
            val repairRes = repairCall(res.content)
            if (repairRes.isSuccess) {
                val candidate = repairRes.getOrThrow()
                if (runCatching { JSONObject(candidate.content) }.isSuccess) {
                    res = candidate.copy(totalTokens = res.totalTokens + candidate.totalTokens)
                    isValidJson = true
                }
            }
        }
        if (!isValidJson) {
            return FreeLlmAttemptResolution(nonJson = true, errorReason = "risposta non JSON")
        }
        _telemetry.update {
            it.copy(
                totalRequests = it.totalRequests + 1,
                totalEstimatedTokens = it.totalEstimatedTokens + res.totalTokens,
                freeLlmRequests = it.freeLlmRequests + 1,
                lastProviderLabel = labelForTelemetry(res),
                lastFallbackNotice = null
            )
        }
        return FreeLlmAttemptResolution(result = res.content)
    }
}
