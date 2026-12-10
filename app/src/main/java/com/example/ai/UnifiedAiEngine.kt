package com.example.ai

import android.util.Log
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
    val lastProviderLabel: String = "FreeLLMAPI (49 AI pronte)",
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

    private val providerCooldownUntilMs = ConcurrentHashMap<String, Long>()

    private fun resolveProviderLabel(cfg: FreeLlmConfig): String {
        val ready = cfg.readyInAppProviders
        return when {
            cfg.hasExternalServerConfigured -> "FreeLLMAPI (${cfg.modelId})"
            ready.any { it.apiKey.isNotBlank() } -> {
                val primary = ready.first { it.apiKey.isNotBlank() }
                "FreeLLMAPI (${primary.name} • 49 AI)"
            }
            ready.isNotEmpty() -> "FreeLLMAPI (${ready.first().name} • 49 AI)"
            else -> "FreeLLMAPI (49 AI pronte)"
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
        triedSilentAutoDiscovery = true
        return freeLlmClient.discoverLocalServer(apiKey = apiKey)
    }

    suspend fun generateStructuredJson(
        systemPrompt: String,
        userPrompt: String,
        historyPairs: List<Pair<String, String>> = emptyList(),
        maxOutputTokens: Int = 4096,
        jsonExampleHint: String = ""
    ): Result<String> {
        var currentCfg = _config.value

        val hasDirectKeyOrServer = currentCfg.hasExternalServerConfigured ||
            currentCfg.activeInAppProviders.any {
                it.apiKey.isNotBlank() || (it.baseUrl.startsWith("http://") && !it.id.startsWith("builtin_custom"))
            }

        // 0. If neither an external server nor a keyed provider is set, silently probe local/Wi-Fi :3001 once.
        if (!hasDirectKeyOrServer && !triedSilentAutoDiscovery) {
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

        val enrichedSystem = buildString {
            append(systemPrompt)
            append("\n\nRISPONDI ESCLUSIVAMENTE CON UN OGGETTO JSON VALIDO (nessun testo extra, nessun blocco markdown).")
            if (jsonExampleHint.isNotBlank()) {
                append("\nSTRUTTURA JSON ATTESA:\n$jsonExampleHint")
            }
        }

        var lastFailureReason: String? = null
        var hadNonJsonFailure = false

        // 1. Try explicit/auto-discovered FreeLLMAPI server (:3001 or custom gateway URL) if configured.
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
            hadNonJsonFailure = hadNonJsonFailure || resolved.nonJson
            lastFailureReason = resolved.errorReason ?: lastFailureReason
        }

        // 2. Route across pre-compiled FreeLLMAPI in-app providers (keyed/local first, then keyless open endpoints).
        val now = System.currentTimeMillis()
        val runnableProviders = currentCfg.activeInAppProviders
            .filter { p ->
                val isLocalHttp = p.baseUrl.startsWith("http://") &&
                    !(p.id == "builtin_custom" && !triedSilentAutoDiscovery)
                p.apiKey.isNotBlank() ||
                    isLocalHttp ||
                    FreeLlmProviderCatalog.allowsKeyless(p.presetId)
            }
            .sortedWith(
                compareBy<InAppFreeLlmProvider>(
                    { if ((providerCooldownUntilMs[it.id] ?: 0L) > now) 1 else 0 },
                    { if (it.apiKey.isNotBlank() || it.baseUrl.startsWith("http://")) 0 else 1 }
                )
            )

        for (provider in runnableProviders) {
            // Skip builtin_custom localhost if no local server was discovered on :3001 unless explicitly non-default URL
            if (provider.id == "builtin_custom" &&
                provider.baseUrl == "http://127.0.0.1:3001/v1" &&
                !currentCfg.hasExternalServerConfigured
            ) {
                continue
            }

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
            val cooldownMs = if ("401" in reason || "403" in reason) 300_000L else 60_000L
            providerCooldownUntilMs[provider.id] = System.currentTimeMillis() + cooldownMs
            hadNonJsonFailure = hadNonJsonFailure || resolved.nonJson
            lastFailureReason = resolved.errorReason ?: lastFailureReason
            Log.w(TAG, "FreeLLMAPI provider ${provider.name} failed ($reason); rotating")
        }

        val errMsg = when {
            hadNonJsonFailure && lastFailureReason == null ->
                "Il modello FreeLLMAPI non ha restituito un JSON valido. Riprova tra un istante."
            lastFailureReason != null ->
                "Nessun provider FreeLLMAPI ha completato la richiesta ($lastFailureReason). Verifica la connessione o aggiungi una chiave gratuita nei Secrets/FreeLLMAPI."
            else ->
                "Nessun endpoint FreeLLMAPI raggiungibile al momento. Verifica Internet oppure avvia un server FreeLLMAPI su :3001."
        }
        return Result.failure(IllegalStateException(errMsg))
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
