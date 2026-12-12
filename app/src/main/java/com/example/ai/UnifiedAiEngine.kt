package com.example.ai

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

private const val TAG = "UnifiedAiEngine"
private const val KEYED_HEDGE_DELAY_MS = 1_100L
private const val ANONYMOUS_HEDGE_DELAY_MS = 600L
private const val GEMINI_HEDGE_DELAY_MS = 1_400L
private const val PROVIDER_ATTEMPT_TIMEOUT_MS = 6_000L

private const val FAST_KEYED_HEDGE_DELAY_MS = 650L
private const val FAST_ANONYMOUS_HEDGE_DELAY_MS = 350L
private const val FAST_GEMINI_HEDGE_DELAY_MS = 450L
private const val FAST_PROVIDER_ATTEMPT_TIMEOUT_MS = 4_500L
private const val GEMINI_NON_TRANSIENT_COOLDOWN_MS = 300_000L

data class AiTelemetrySnapshot(
    val totalRequests: Int = 0,
    val totalEstimatedTokens: Int = 0,
    val freeLlmRequests: Int = 0,
    val lastProviderLabel: String = "Auto • Gemini AI Integrato",
    val lastFallbackNotice: String? = null
)

class UnifiedAiEngine(
    private val freeLlmClient: FreeLlmApiClient = FreeLlmApiClient(),
    private val appContext: Context? = null,
    private val firebaseAiClient: FirebaseAiClient = FirebaseAiClient(appContext),
    private val firebaseGeneratorOverride: (
        suspend (
            systemPrompt: String,
            userPrompt: String,
            historyPairs: List<Pair<String, String>>,
            maxOutputTokens: Int
        ) -> Result<FirebaseAiJsonResult>
    )? = null,
    private val firebaseAvailableOverride: (() -> Boolean)? = null
) {
    private var onAutoConfigured: ((FreeLlmConfig) -> Unit)? = null

    fun setOnAutoConfigured(callback: (FreeLlmConfig) -> Unit) {
        onAutoConfigured = callback
    }

    private val providerCooldownUntilMs = ConcurrentHashMap<String, Long>()
    private val lastProviderLatencyMs = ConcurrentHashMap<String, Long>()
    @Volatile
    private var geminiBlockedUntilMs: Long = 0L

    private fun isGeminiAvailable(): Boolean =
        firebaseAvailableOverride?.invoke()
            ?: (firebaseGeneratorOverride != null || isFirebaseAppInitialized(appContext))

    private fun isNonTransientGeminiError(message: String): Boolean {
        val low = message.lowercase()
        return "403" in low ||
            "401" in low ||
            "400" in low ||
            "attestation" in low ||
            "appcheck" in low ||
            "app check" in low ||
            "not initialized" in low ||
            "google-services" in low ||
            "api key not valid" in low ||
            "permission_denied" in low
    }

    private fun sortProvidersForSpeed(
        providers: List<InAppFreeLlmProvider>,
        now: Long
    ): List<InAppFreeLlmProvider> = providers.sortedWith(
        compareBy<InAppFreeLlmProvider>(
            { if ((providerCooldownUntilMs[it.id] ?: 0L) > now) 1 else 0 },
            { lastProviderLatencyMs[it.id] ?: Long.MAX_VALUE }
        )
    )

    private fun resolveProviderLabel(cfg: FreeLlmConfig): String {
        val readyKeyed = cfg.activeInAppProviders.filter {
            it.apiKey.isNotBlank() || it.baseUrl.startsWith("http://")
        }
        val readyAnonymous = cfg.activeInAppProviders.filter {
            it.apiKey.isBlank() &&
                !it.baseUrl.startsWith("http://") &&
                FreeLlmProviderCatalog.allowsKeyless(it.presetId)
        }
        val geminiOk = isGeminiAvailable()
        return when (cfg.engineMode) {
            AiEngineMode.GEMINI_ONLY -> if (geminiOk) "Gemini AI Integrato" else "Gemini AI (manca google-services.json)"
            AiEngineMode.FREELMMAPI_ONLY -> when {
                cfg.hasExternalServerConfigured -> "FreeLLMAPI (${cfg.modelId})"
                readyKeyed.isNotEmpty() -> "FreeLLMAPI (${readyKeyed.first().name})"
                readyAnonymous.isNotEmpty() -> "FreeLLMAPI Anonimo (${readyAnonymous.size} AI)"
                else -> "FreeLLMAPI (49 AI)"
            }
            AiEngineMode.AUTO -> when {
                cfg.hasExternalServerConfigured -> "Auto • FreeLLMAPI (${cfg.modelId})"
                readyKeyed.isNotEmpty() && geminiOk -> "Auto • ${readyKeyed.first().name} + Gemini"
                readyKeyed.isNotEmpty() -> "Auto • FreeLLMAPI (${readyKeyed.first().name})"
                geminiOk -> "Auto • Gemini AI Integrato"
                readyAnonymous.isNotEmpty() -> "Auto • FreeLLMAPI Anonimo (${readyAnonymous.size} AI)"
                else -> "Auto • Richiede FreeLLMAPI o Firebase"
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
        geminiBlockedUntilMs = 0L
        _telemetry.update {
            it.copy(lastProviderLabel = resolveProviderLabel(newConfig))
        }
    }

    suspend fun warmupFastProviders() {
        val active = _config.value.activeInAppProviders
        if (active.isEmpty()) return
        val prioritized = active.sortedBy { if (it.apiKey.isNotBlank() || it.baseUrl.startsWith("http://")) 0 else 1 }
        freeLlmClient.warmupConnections(prioritized)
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
            val snap = _telemetry.value
            val fallbackSuffix = snap.lastFallbackNotice?.let { " [$it]" }.orEmpty()
            "${snap.lastProviderLabel} (${elapsedMs}ms): $msg$fallbackSuffix"
        }
    }

    suspend fun generateStructuredJson(
        systemPrompt: String,
        userPrompt: String,
        historyPairs: List<Pair<String, String>> = emptyList(),
        maxOutputTokens: Int = 4096,
        jsonExampleHint: String = "",
        fastLane: Boolean = false
    ): Result<String> {
        val currentCfg = _config.value
        val keyedStaggerMs = if (fastLane) FAST_KEYED_HEDGE_DELAY_MS else KEYED_HEDGE_DELAY_MS
        val anonStaggerMs = if (fastLane) FAST_ANONYMOUS_HEDGE_DELAY_MS else ANONYMOUS_HEDGE_DELAY_MS
        val geminiHedgeMs = if (fastLane) FAST_GEMINI_HEDGE_DELAY_MS else GEMINI_HEDGE_DELAY_MS
        val attemptTimeoutMs = if (fastLane) FAST_PROVIDER_ATTEMPT_TIMEOUT_MS else PROVIDER_ATTEMPT_TIMEOUT_MS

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

        // 2. Try keyed/local providers (e.g. Mistral AI) at t=0 with fast concurrent hedging to anonymous FreeLLMAPI.
        val now = System.currentTimeMillis()
        val keyedOrLocalProviders = sortProvidersForSpeed(
            currentCfg.activeInAppProviders.filter { p -> p.apiKey.isNotBlank() || p.baseUrl.startsWith("http://") },
            now = now
        )
        // Official FreeLLMAPI "Piano Gratuito Anonimo" (no-key) providers: Kilo, Pollinations, OVHcloud AI, AI Horde.
        val anonymousProviders = sortProvidersForSpeed(
            currentCfg.activeInAppProviders.filter { p ->
                p.apiKey.isBlank() &&
                    !p.baseUrl.startsWith("http://") &&
                    FreeLlmProviderCatalog.allowsKeyless(p.presetId)
            },
            now = now
        )

        if (keyedOrLocalProviders.isNotEmpty()) {
            val keyedHedgeToAnonMs = if (fastLane) 950L else 1_250L
            val raceRes = withContext(Dispatchers.IO) {
                val raceWinClaimed = CompletableDeferred<Unit>()
                val keyedDone = CompletableDeferred<Unit>()
                val keyedWinner = CompletableDeferred<String>()
                val keyedErrRef = AtomicReference<String?>(null)

                val keyedJob = launch {
                    val (resTxt, failReason) = tryInAppProviders(
                        providers = keyedOrLocalProviders,
                        enrichedSystem = enrichedSystem,
                        userPrompt = userPrompt,
                        historyPairs = historyPairs,
                        maxOutputTokens = maxOutputTokens,
                        jsonExampleHint = jsonExampleHint,
                        staggerDelayMs = keyedStaggerMs,
                        attemptTimeoutMs = attemptTimeoutMs,
                        claimWin = { !raceWinClaimed.isCompleted && raceWinClaimed.complete(Unit) }
                    )
                    if (resTxt != null) {
                        keyedWinner.complete(resTxt)
                    } else {
                        keyedErrRef.set(failReason)
                    }
                    keyedDone.complete(Unit)
                }

                if (anonymousProviders.isNotEmpty()) {
                    withTimeoutOrNull(keyedHedgeToAnonMs) { keyedDone.await() }
                } else {
                    keyedDone.await()
                }

                if (keyedWinner.isCompleted) {
                    return@withContext Result.success(keyedWinner.await())
                }

                keyedErrRef.get()?.let { lastFreeLlmFailure = it }

                if (anonymousProviders.isNotEmpty()) {
                    val anonWinner = CompletableDeferred<String>()
                    val anonFailedDone = CompletableDeferred<Unit>()
                    val anonErrRef = AtomicReference<String?>(null)
                    val anonFallbackNotice = if (keyedErrRef.get() != null) {
                        "Switch automatico su FreeLLMAPI"
                    } else {
                        "Switch rapido Mistral ↔ FreeLLMAPI"
                    }

                    val anonJob = launch {
                        try {
                            val (anonTxt, anonFail) = tryInAppProviders(
                                providers = anonymousProviders,
                                enrichedSystem = enrichedSystem,
                                userPrompt = userPrompt,
                                historyPairs = historyPairs,
                                maxOutputTokens = maxOutputTokens,
                                jsonExampleHint = jsonExampleHint,
                                fallbackNotice = anonFallbackNotice,
                                staggerDelayMs = anonStaggerMs,
                                attemptTimeoutMs = attemptTimeoutMs,
                                claimWin = { !raceWinClaimed.isCompleted && raceWinClaimed.complete(Unit) }
                            )
                            if (anonTxt != null) {
                                anonWinner.complete(anonTxt)
                            } else {
                                anonErrRef.set(anonFail)
                                anonFailedDone.complete(Unit)
                            }
                        } finally {
                            if (!anonWinner.isCompleted) {
                                anonFailedDone.complete(Unit)
                            }
                        }
                    }

                    val winnerJson = select<String?> {
                        keyedWinner.onAwait { txt ->
                            anonJob.cancel()
                            txt
                        }
                        anonWinner.onAwait { txt ->
                            keyedJob.cancel()
                            txt
                        }
                        anonFailedDone.onAwait {
                            null
                        }
                    }
                    if (winnerJson != null) {
                        return@withContext Result.success(winnerJson)
                    }
                    if (!keyedDone.isCompleted) {
                        keyedDone.await()
                        if (keyedWinner.isCompleted) {
                            return@withContext Result.success(keyedWinner.await())
                        }
                    }
                    lastFreeLlmFailure = anonErrRef.get() ?: keyedErrRef.get() ?: lastFreeLlmFailure
                }
                null
            }
            if (raceRes != null) return raceRes
        }

        if (currentCfg.engineMode == AiEngineMode.FREELMMAPI_ONLY) {
            if (keyedOrLocalProviders.isEmpty()) {
                val (anonResult, anonFailure) = tryInAppProviders(
                    providers = anonymousProviders,
                    enrichedSystem = enrichedSystem,
                    userPrompt = userPrompt,
                    historyPairs = historyPairs,
                    maxOutputTokens = maxOutputTokens,
                    jsonExampleHint = jsonExampleHint,
                    staggerDelayMs = anonStaggerMs,
                    attemptTimeoutMs = attemptTimeoutMs
                )
                if (anonResult != null) return Result.success(anonResult)
                lastFreeLlmFailure = anonFailure ?: lastFreeLlmFailure
            }

            val detail = if (lastFreeLlmFailure != null) {
                "Provider AI temporaneamente occupati ($lastFreeLlmFailure)."
            } else {
                "Nessun provider FreeLLMAPI dispone di una chiave API o di un piano anonimo attivo. Attiva i provider anonimi (Kilo, Pollinations, OVH, AI Horde) o aggiungi una chiave Mistral."
            }
            return Result.failure(IllegalStateException(detail))
        }

        // 3. In AUTO mode: launch Firebase AI first, unless recent non-transient failure put it in cooldown,
        // and race seamlessly with anonymous FreeLLMAPI providers so replies arrive fast.
        val geminiAvailable = isGeminiAvailable()
        val geminiInCooldown = now < geminiBlockedUntilMs
        if (!geminiAvailable || (geminiInCooldown && anonymousProviders.isNotEmpty())) {
            val (anonResult, anonFailure) = tryInAppProviders(
                providers = anonymousProviders,
                enrichedSystem = enrichedSystem,
                userPrompt = userPrompt,
                historyPairs = historyPairs,
                maxOutputTokens = maxOutputTokens,
                jsonExampleHint = jsonExampleHint,
                fallbackNotice = if (geminiInCooldown) "Switch rapido automatico" else null,
                staggerDelayMs = anonStaggerMs,
                attemptTimeoutMs = attemptTimeoutMs
            )
            if (anonResult != null) return Result.success(anonResult)
            lastFreeLlmFailure = anonFailure ?: lastFreeLlmFailure
            val msg = lastFreeLlmFailure?.let {
                "Nessun motore AI ha risposto ($it). Verifica la connessione Internet o attiva i provider FreeLLMAPI anonimi."
            } ?: "Nessun motore AI disponibile: attiva i provider FreeLLMAPI anonimi o aggiungi app/google-services.json per Gemini."
            return Result.failure(IllegalStateException(msg))
        }

        return withContext(Dispatchers.IO) {
            val geminiSuccessWinner = CompletableDeferred<String>()
            val geminiErrorRef = AtomicReference<Throwable?>(null)
            val geminiDone = CompletableDeferred<Unit>()
            val telemetryCommitted = CompletableDeferred<Unit>()

            val geminiJob = launch {
                val res = executeFirebaseAi(
                    enrichedSystem = enrichedSystem,
                    userPrompt = userPrompt,
                    historyPairs = historyPairs,
                    maxOutputTokens = maxOutputTokens,
                    claimWin = { !telemetryCommitted.isCompleted && telemetryCommitted.complete(Unit) }
                )
                if (res.isSuccess) {
                    geminiSuccessWinner.complete(res.getOrThrow())
                } else {
                    geminiErrorRef.set(res.exceptionOrNull())
                }
                geminiDone.complete(Unit)
            }

            // Give Gemini a short real-time head start before hedging with anonymous providers
            if (anonymousProviders.isNotEmpty()) {
                withTimeoutOrNull(geminiHedgeMs) {
                    geminiDone.await()
                }
            } else {
                geminiDone.await()
            }

            if (geminiSuccessWinner.isCompleted) {
                return@withContext Result.success(geminiSuccessWinner.await())
            }

            if (anonymousProviders.isEmpty()) {
                val geminiError = geminiErrorRef.get()
                val geminiMsg = geminiError?.localizedMessage?.takeIf { it.isNotBlank() } ?: "non disponibile"
                return@withContext Result.failure(IllegalStateException(geminiMsg, geminiError))
            }

            val fallbackNoticePrefix = geminiErrorRef.get()?.localizedMessage?.takeIf { it.isNotBlank() }?.let { reason ->
                "Fallback da Gemini AI (${reason.take(90)})"
            }

            val anonJob = async {
                tryInAppProviders(
                    providers = anonymousProviders,
                    enrichedSystem = enrichedSystem,
                    userPrompt = userPrompt,
                    historyPairs = historyPairs,
                    maxOutputTokens = maxOutputTokens,
                    jsonExampleHint = jsonExampleHint,
                    fallbackNotice = fallbackNoticePrefix ?: if (!geminiDone.isCompleted) "Switch rapido automatico" else null,
                    staggerDelayMs = anonStaggerMs,
                    attemptTimeoutMs = attemptTimeoutMs,
                    claimWin = { !telemetryCommitted.isCompleted && telemetryCommitted.complete(Unit) }
                )
            }

            // Race Gemini (if still running) against the anonymous provider race
            val raceOutcome = select<Result<String>?> {
                geminiSuccessWinner.onAwait { txt ->
                    anonJob.cancel()
                    Result.success(txt)
                }
                anonJob.onAwait { (anonTxt, anonFail) ->
                    if (anonTxt != null) {
                        geminiJob.cancel()
                        Result.success(anonTxt)
                    } else {
                        lastFreeLlmFailure = anonFail ?: lastFreeLlmFailure
                        null
                    }
                }
            }
            if (raceOutcome != null) {
                return@withContext raceOutcome
            }

            // Anonymous race finished without a winner; wait for Gemini if it's still running
            geminiDone.await()
            if (geminiSuccessWinner.isCompleted) {
                return@withContext Result.success(geminiSuccessWinner.await())
            }

            val geminiError = geminiErrorRef.get()
            if (geminiError != null) {
                val geminiMsg = geminiError.localizedMessage?.takeIf { it.isNotBlank() } ?: "non disponibile"
                val combinedMsg = if (!lastFreeLlmFailure.isNullOrBlank()) {
                    "Gemini AI ($geminiMsg) e fallback FreeLLMAPI ($lastFreeLlmFailure) non disponibili. Verifica connessione o aggiungi una chiave API in Mark AI."
                } else {
                    geminiMsg
                }
                Result.failure(IllegalStateException(combinedMsg, geminiError))
            } else {
                val msg = lastFreeLlmFailure?.let {
                    "Nessun motore AI ha risposto ($it). Verifica la connessione Internet o attiva i provider FreeLLMAPI anonimi."
                } ?: "Nessun motore AI disponibile: attiva i provider FreeLLMAPI anonimi o aggiungi app/google-services.json per Gemini."
                Result.failure(IllegalStateException(msg))
            }
        }
    }

    private suspend fun tryInAppProviders(
        providers: List<InAppFreeLlmProvider>,
        enrichedSystem: String,
        userPrompt: String,
        historyPairs: List<Pair<String, String>>,
        maxOutputTokens: Int,
        jsonExampleHint: String,
        fallbackNotice: String? = null,
        staggerDelayMs: Long = ANONYMOUS_HEDGE_DELAY_MS,
        attemptTimeoutMs: Long = PROVIDER_ATTEMPT_TIMEOUT_MS,
        claimWin: () -> Boolean = { true }
    ): Pair<String?, String?> {
        if (providers.isEmpty()) return null to null

        if (providers.size == 1) {
            val provider = providers[0]
            return withContext(Dispatchers.IO) {
                val startMs = System.currentTimeMillis()
                val attempt = withTimeoutOrNull(attemptTimeoutMs) {
                    freeLlmClient.chatCompletionForProvider(
                        provider = provider,
                        systemPrompt = enrichedSystem,
                        userPrompt = userPrompt,
                        historyPairs = historyPairs,
                        expectJsonObject = true,
                        maxTokens = maxOutputTokens.coerceAtMost(4096)
                    )
                } ?: Result.failure(IllegalStateException("${provider.name} timeout"))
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
                    labelForTelemetry = { res -> "FreeLLMAPI (${provider.name} • ${res.modelUsed})" },
                    fallbackNotice = fallbackNotice,
                    claimWin = claimWin
                )
                if (resolved.result != null) {
                    providerCooldownUntilMs.remove(provider.id)
                    lastProviderLatencyMs[provider.id] = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                    return@withContext resolved.result to null
                }
                val reason = resolved.errorReason.orEmpty()
                val cooldownMs = if ("401" in reason || "403" in reason || "402" in reason) 300_000L else 45_000L
                providerCooldownUntilMs[provider.id] = System.currentTimeMillis() + cooldownMs
                Log.w(TAG, "FreeLLMAPI provider ${provider.name} failed ($reason); rotating")
                null to resolved.errorReason
            }
        }

        return withContext(Dispatchers.IO) {
            val jobs = mutableListOf<Job>()
            val winner = CompletableDeferred<String>()
            val localWinClaimed = CompletableDeferred<Unit>()
            val failureSignal = Channel<Unit>(Channel.UNLIMITED)
            val remainingCount = AtomicInteger(providers.size)
            val allDone = CompletableDeferred<Unit>()
            val lastFailureRef = AtomicReference<String?>(null)

            try {
                for (i in providers.indices) {
                    if (winner.isCompleted) break
                    val provider = providers[i]
                    val isLastProvider = i == providers.lastIndex
                    val job = launch {
                        val startMs = System.currentTimeMillis()
                        try {
                            val attempt = withTimeoutOrNull(attemptTimeoutMs) {
                                freeLlmClient.chatCompletionForProvider(
                                    provider = provider,
                                    systemPrompt = enrichedSystem,
                                    userPrompt = userPrompt,
                                    historyPairs = historyPairs,
                                    expectJsonObject = true,
                                    maxTokens = maxOutputTokens.coerceAtMost(4096)
                                )
                            } ?: Result.failure(IllegalStateException("${provider.name} timeout"))

                            val resolved = handleFreeLlmAttempt(
                                attempt = attempt,
                                repairCall = { rawBad ->
                                    if (!isLastProvider) {
                                        Result.failure(IllegalStateException("risposta non JSON"))
                                    } else {
                                        withTimeoutOrNull(3_000L) {
                                            freeLlmClient.chatCompletionForProvider(
                                                provider = provider,
                                                systemPrompt = "Sei un convertitore JSON rigoroso. Restituisci SOLO un oggetto JSON valido senza testo aggiuntivo.",
                                                userPrompt = buildRepairPrompt(rawBad, jsonExampleHint),
                                                expectJsonObject = true,
                                                maxTokens = maxOutputTokens.coerceAtMost(4096)
                                            )
                                        } ?: Result.failure(IllegalStateException("Timeout repair JSON"))
                                    }
                                },
                                labelForTelemetry = { res -> "FreeLLMAPI (${provider.name} • ${res.modelUsed})" },
                                fallbackNotice = fallbackNotice,
                                claimWin = {
                                    !localWinClaimed.isCompleted &&
                                        localWinClaimed.complete(Unit) &&
                                        claimWin()
                                }
                            )
                            if (resolved.result != null) {
                                providerCooldownUntilMs.remove(provider.id)
                                lastProviderLatencyMs[provider.id] = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                                winner.complete(resolved.result)
                            } else {
                                val reason = resolved.errorReason.orEmpty()
                                val cooldownMs = if ("401" in reason || "403" in reason || "402" in reason) 300_000L else 45_000L
                                providerCooldownUntilMs[provider.id] = System.currentTimeMillis() + cooldownMs
                                if (!reason.isBlank()) lastFailureRef.set(reason)
                                Log.w(TAG, "FreeLLMAPI provider ${provider.name} failed ($reason); fast-switching")
                                failureSignal.trySend(Unit)
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            val reason = e.localizedMessage ?: "Connessione non riuscita"
                            providerCooldownUntilMs[provider.id] = System.currentTimeMillis() + 45_000L
                            lastFailureRef.set(reason)
                            failureSignal.trySend(Unit)
                        } finally {
                            if (remainingCount.decrementAndGet() == 0) {
                                allDone.complete(Unit)
                            }
                        }
                    }
                    jobs.add(job)

                    if (i < providers.lastIndex && !winner.isCompleted) {
                        withTimeoutOrNull(staggerDelayMs) {
                            select<Unit> {
                                winner.onAwait { }
                                failureSignal.onReceive { }
                            }
                        }
                    }
                }

                if (!winner.isCompleted && !allDone.isCompleted) {
                    select<Unit> {
                        winner.onAwait { }
                        allDone.onAwait { }
                    }
                }
            } finally {
                jobs.forEach { it.cancel() }
                failureSignal.close()
            }

            if (winner.isCompleted) {
                winner.await() to null
            } else {
                null to lastFailureRef.get()
            }
        }
    }

    private suspend fun executeFirebaseAi(
        enrichedSystem: String,
        userPrompt: String,
        historyPairs: List<Pair<String, String>>,
        maxOutputTokens: Int,
        claimWin: () -> Boolean = { true }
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
                geminiBlockedUntilMs = 0L
                if (claimWin()) {
                    _telemetry.update {
                        it.copy(
                            totalRequests = it.totalRequests + 1,
                            totalEstimatedTokens = it.totalEstimatedTokens + res.estimatedTokens,
                            lastProviderLabel = "Gemini AI (${res.modelUsed})",
                            lastFallbackNotice = null
                        )
                    }
                }
                return Result.success(cleanJson)
            }
            return Result.failure(IllegalStateException("La risposta AI non contiene un JSON valido."))
        }

        val err = geminiResult.exceptionOrNull()
        val message = err?.localizedMessage?.takeIf { it.isNotBlank() }
            ?: "Servizio AI temporaneamente non disponibile. Verifica la connessione Internet e riprova."
        if (isNonTransientGeminiError(message)) {
            geminiBlockedUntilMs = System.currentTimeMillis() + GEMINI_NON_TRANSIENT_COOLDOWN_MS
        }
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
        labelForTelemetry: (FreeLlmChatResult) -> String,
        fallbackNotice: String? = null,
        claimWin: () -> Boolean = { true }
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
        if (claimWin()) {
            _telemetry.update {
                it.copy(
                    totalRequests = it.totalRequests + 1,
                    totalEstimatedTokens = it.totalEstimatedTokens + res.totalTokens,
                    freeLlmRequests = it.freeLlmRequests + 1,
                    lastProviderLabel = labelForTelemetry(res),
                    lastFallbackNotice = fallbackNotice
                )
            }
        }
        return FreeLlmAttemptResolution(result = res.content)
    }
}
