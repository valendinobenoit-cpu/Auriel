package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiEngineMode
import com.example.ai.FirebaseAiJsonResult
import com.example.ai.FreeLlmApiClient
import com.example.ai.FreeLlmConfig
import com.example.ai.InAppFreeLlmProvider
import com.example.ai.IntegrationsPreferencesStore
import com.example.ai.UnifiedAiEngine
import com.example.voice.WakeWordParser
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FreeLlmAndWakeWordTest {

    @Test
    fun `wake word parser activates on standalone Aurel Jarvis and phonetic variants`() {
        val pureAurel = WakeWordParser.extractCommandAfterWakeWord("Aurel")
        assertNotNull(pureAurel)
        assertNull(pureAurel?.inlineCommand)

        val pureJarvis = WakeWordParser.extractCommandAfterWakeWord("Jarvis")
        assertNotNull(pureJarvis)
        assertNull(pureJarvis?.inlineCommand)

        val jarvisCmd = WakeWordParser.extractCommandAfterWakeWord("Ehi Jarvis accendi la torcia")
        assertNotNull(jarvisCmd)
        assertEquals("accendi la torcia", jarvisCmd?.inlineCommand)

        val ariel = WakeWordParser.extractCommandAfterWakeWord("Ariel")
        assertNotNull(ariel)
        assertNull(ariel?.inlineCommand)

        val auriel = WakeWordParser.extractCommandAfterWakeWord("Ehi Auriel")
        assertNotNull(auriel)
        assertNull(auriel?.inlineCommand)

        val aurelio = WakeWordParser.extractCommandAfterWakeWord("Aurelio")
        assertNotNull(aurelio)
        assertNull(aurelio?.inlineCommand)

        assertNull(WakeWordParser.extractCommandAfterWakeWord("Ciao Marco come stai oggi"))
    }

    @Test
    fun `wake word parser extracts inline command in a single utterance`() {
        val direct = WakeWordParser.extractCommandAfterWakeWord("Aurel accendi la torcia")
        assertNotNull(direct)
        assertEquals("accendi la torcia", direct?.inlineCommand)

        val prefixed = WakeWordParser.extractCommandAfterWakeWord("Ehi Auriel, che ore sono adesso?")
        assertNotNull(prefixed)
        assertEquals("che ore sono adesso?", prefixed?.inlineCommand)

        val multi = WakeWordParser.pickBestWakeMatch(
            listOf("aurelio", "Aurel apri calendario")
        )
        assertNotNull(multi)
        assertEquals("apri calendario", multi?.inlineCommand)

        val sttVariant = WakeWordParser.extractCommandAfterWakeWord(
            "aureliano dimmi il brafing di cosa è successo oggi"
        )
        assertNotNull(sttVariant)
        assertEquals("dimmi il brafing di cosa è successo oggi", sttVariant?.inlineCommand)
    }

    @Test
    fun `freellmapi extracts clean json from markdown or wrapped prose`() {
        val raw = """
            Certamente, ecco il risultato richiesto:
            ```json
            {"spokenReply":"Tutto pronto.","actionType":"NONE"}
            ```
        """.trimIndent()
        val stripped = FreeLlmApiClient.stripMarkdownCodeFence(raw)
        val extracted = FreeLlmApiClient.extractJsonObject(stripped)
        assertEquals("""{"spokenReply":"Tutto pronto.","actionType":"NONE"}""", extracted)

        val responseJson = """
            {
              "model": "llama-3.3-70b-versatile",
              "choices": [
                {"message": {"content": "Ecco: {\"spokenReply\":\"Ok\",\"actionType\":\"TORCH_ON\"}"}}
              ],
              "usage": {"total_tokens": 42}
            }
        """.trimIndent()
        val parsed = FreeLlmApiClient.parseChatCompletionResponse(responseJson, "auto")
        assertEquals("""{"spokenReply":"Ok","actionType":"TORCH_ON"}""", parsed.content)
        assertEquals("llama-3.3-70b-versatile", parsed.modelUsed)
        assertEquals(42, parsed.totalTokens)
    }

    @Test
    fun `integrations store persists FreeLLMAPI and Always-On background settings`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = IntegrationsPreferencesStore(context)

        store.saveFreeLlmConfig(
            FreeLlmConfig(
                baseUrl = "https://example.freellm.local/v1",
                apiKey = "test-token",
                modelId = "auto",
                lastDiscoveredModels = listOf("auto", "llama-3.3-70b-versatile"),
                lastConnectionOk = true
            )
        )
        store.saveBackgroundControlConfig(
            alwaysOnEnabled = true,
            wakeWordEnabled = true
        )

        val loadedAi = store.freeLlmConfig.first()
        val loadedBg = store.backgroundControlConfig.first()

        assertEquals("https://example.freellm.local/v1", loadedAi.baseUrl)
        assertTrue(loadedAi.isFreeLlmConfigured)
        assertEquals(49, loadedAi.inAppProviders.size)
        assertTrue(loadedBg.alwaysOnEnabled)
        assertTrue(loadedBg.wakeWordEnabled)
    }

    @Test
    fun `freellmapi normalizes lan urls tunnels and chat completion paths`() {
        assertEquals(
            "http://192.168.1.45:3001/v1",
            FreeLlmApiClient.normalizeBaseV1Url("192.168.1.45:3001")
        )
        assertEquals(
            "http://127.0.0.1:3001/v1",
            FreeLlmApiClient.normalizeBaseV1Url("http://127.0.0.1:3001/v1/chat/completions")
        )
        assertEquals(
            "https://my-aurel.trycloudflare.com/v1",
            FreeLlmApiClient.normalizeBaseV1Url("my-aurel.trycloudflare.com/v1/models")
        )
    }

    @Test
    fun `freellmapi strips think tags handles array content and parses models variants`() {
        val reasoningResponse = """
            {
              "model": "deepseek-r1-distill",
              "choices": [
                {
                  "message": {
                    "content": [
                      {"type": "text", "text": "<think>analizzo {test} prima</think>\n```json\n{\"spokenReply\":\"Pronto\",\"actionType\":\"NONE\"}\n```"}
                    ]
                  }
                }
              ],
              "usage": {"total_tokens": 88}
            }
        """.trimIndent()
        val parsed = FreeLlmApiClient.parseChatCompletionResponse(reasoningResponse, "auto")
        assertEquals("""{"spokenReply":"Pronto","actionType":"NONE"}""", parsed.content)
        assertEquals("deepseek-r1-distill", parsed.modelUsed)
        assertEquals(88, parsed.totalTokens)

        val rootArrayModels = """[{"id":"auto"},{"id":"groq/llama-3.3-70b"}]"""
        assertEquals(listOf("auto", "groq/llama-3.3-70b"), FreeLlmApiClient.parseModelsResponse(rootArrayModels))
    }

    @Test
    fun `freellmapi discovery builds localhost and active wifi subnet candidates skipping own ip`() {
        val candidates = FreeLlmApiClient.buildCandidateDiscoveryUrls(
            localIpv4s = listOf("192.168.1.42"),
            port = 3001
        )
        assertEquals("http://127.0.0.1:3001/v1", candidates[0])
        assertEquals("http://localhost:3001/v1", candidates[1])
        assertEquals("http://10.0.2.2:3001/v1", candidates[2])
        assertTrue(candidates.contains("http://192.168.1.1:3001/v1"))
        assertTrue(candidates.contains("http://192.168.1.25:3001/v1"))
        assertTrue(!candidates.contains("http://192.168.1.42:3001/v1"))
    }

    @Test
    fun `unified ai defaults to integrated Gemini AI and routes zero-config requests without localhost`() = runTest {
        val defaultCfg = FreeLlmConfig()
        assertEquals(49, defaultCfg.inAppProviders.size)

        var capturedUserPrompt = ""
        val engine = com.example.ai.UnifiedAiEngine(
            firebaseGeneratorOverride = { _, userPrompt, _, _ ->
                capturedUserPrompt = userPrompt
                Result.success(
                    com.example.ai.FirebaseAiJsonResult(
                        jsonText = """{"spokenReply":"Pronto subito, signore.","actionType":"NONE"}""",
                        modelUsed = "gemini-4-hydrogen",
                        estimatedTokens = 24
                    )
                )
            }
        )
        assertEquals("Auto • Gemini AI Integrato", engine.telemetry.value.lastProviderLabel)

        val res = engine.generateStructuredJson(
            systemPrompt = "Test",
            userPrompt = "Ciao Aurel"
        )
        assertTrue("Expected zero-config Gemini AI success, got: ${res.exceptionOrNull()}", res.isSuccess)
        assertEquals("Ciao Aurel", capturedUserPrompt)
        assertTrue(res.getOrThrow().contains("Pronto subito, signore."))
        assertEquals("Gemini AI (gemini-4-hydrogen)", engine.telemetry.value.lastProviderLabel)
        assertEquals(1, engine.telemetry.value.totalRequests)
    }

    @Test
    fun `unified ai automatically falls back to integrated Gemini AI when a keyed provider returns 402`() = runTest {
        val failingServer = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        failingServer.createContext("/v1/chat/completions") { exchange ->
            val body = """{"object":"error","message":"billing_no_api_budget_configured"}""".toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(402, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        failingServer.start()
        try {
            val engine = com.example.ai.UnifiedAiEngine(
                firebaseGeneratorOverride = { _, _, _, _ ->
                    Result.success(
                        com.example.ai.FirebaseAiJsonResult(
                            jsonText = """{"spokenReply":"Risposta garantita da Gemini integrato."}""",
                            modelUsed = "gemini-3.5-flash-lite",
                            estimatedTokens = 18
                        )
                    )
                }
            )
            engine.updateConfig(
                FreeLlmConfig(
                    inAppProviders = listOf(
                        com.example.ai.InAppFreeLlmProvider(
                            id = "mistral_test",
                            presetId = "mistral",
                            name = "Mistral AI",
                            baseUrl = "http://127.0.0.1:${failingServer.address.port}/v1",
                            apiKey = "expired-key",
                            modelId = "mistral-small-latest",
                            enabled = true
                        )
                    )
                )
            )

            val res = engine.generateStructuredJson(
                systemPrompt = "Rispondi in JSON",
                userPrompt = "Buonasera"
            )
            assertTrue("Expected fallback to Gemini AI to succeed", res.isSuccess)
            assertTrue(res.getOrThrow().contains("Risposta garantita da Gemini integrato."))
            assertEquals("Gemini AI (gemini-3.5-flash-lite)", engine.telemetry.value.lastProviderLabel)
        } finally {
            failingServer.stop(0)
        }
    }

    @Test
    fun `integrations store persists inAppProviders round-trip in priority order`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = IntegrationsPreferencesStore(context)
        val providers = listOf(
            com.example.ai.InAppFreeLlmProvider(
                id = "p1",
                presetId = "groq",
                name = "Groq",
                baseUrl = "https://api.groq.com/openai/v1",
                apiKey = "gsk_test_123",
                modelId = "llama-3.3-70b-versatile",
                enabled = true,
                lastConnectionOk = true,
                lastModels = listOf("llama-3.3-70b-versatile", "mixtral-8x7b")
            ),
            com.example.ai.InAppFreeLlmProvider(
                id = "p2",
                presetId = "openrouter",
                name = "OpenRouter",
                baseUrl = "https://openrouter.ai/api/v1",
                apiKey = "sk-or-test-456",
                modelId = "meta-llama/llama-3.3-70b-instruct:free",
                enabled = false,
                lastConnectionOk = false,
                lastModels = emptyList()
            )
        )
        store.saveFreeLlmConfig(
            FreeLlmConfig(
                inAppProviders = providers
            )
        )

        val loaded = store.freeLlmConfig.first()
        assertTrue(loaded.isFreeLlmConfigured)
        assertEquals(2, loaded.inAppProviders.size)
        assertEquals(1, loaded.activeInAppProviders.size)
        assertEquals("p1", loaded.inAppProviders[0].id)
        assertEquals("gsk_test_123", loaded.inAppProviders[0].apiKey)
        assertEquals(listOf("llama-3.3-70b-versatile", "mixtral-8x7b"), loaded.inAppProviders[0].lastModels)
        assertEquals("p2", loaded.inAppProviders[1].id)
        assertEquals(false, loaded.inAppProviders[1].enabled)
    }

    @Test
    fun `freellmapi normalizes Google AI Studio openai and GitHub Models URLs without adding v1`() {
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai",
            FreeLlmApiClient.normalizeBaseV1Url("https://generativelanguage.googleapis.com/v1beta/openai/")
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai",
            FreeLlmApiClient.normalizeBaseV1Url("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions")
        )
        assertEquals(
            "https://models.inference.ai.azure.com",
            FreeLlmApiClient.normalizeBaseV1Url("https://models.inference.ai.azure.com/chat/completions")
        )
    }

    @Test
    fun `unified ai in-app router automatically rotates from HTTP 429 provider to backup provider`() = runTest {
        val primaryServer = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        val backupServer = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        var primaryHits = 0
        var backupHits = 0

        primaryServer.createContext("/v1/chat/completions") { exchange ->
            primaryHits++
            val body = """{"error":{"message":"rate limit exceeded"}}""".toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(429, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        backupServer.createContext("/v1/chat/completions") { exchange ->
            backupHits++
            val body = """
                {
                  "model": "llama-3.3-70b",
                  "choices": [{"message": {"content": "{\"spokenReply\":\"Risposta dal provider di backup in app.\"}"}}],
                  "usage": {"total_tokens": 25}
                }
            """.trimIndent().toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }

        primaryServer.start()
        backupServer.start()
        try {
            val engine = com.example.ai.UnifiedAiEngine()
            engine.updateConfig(
                FreeLlmConfig(
                    inAppProviders = listOf(
                        com.example.ai.InAppFreeLlmProvider(
                            id = "groq_1",
                            presetId = "groq",
                            name = "Groq",
                            baseUrl = "http://127.0.0.1:${primaryServer.address.port}/v1",
                            apiKey = "key1",
                            modelId = "llama-3.3-70b-versatile",
                            enabled = true,
                            lastConnectionOk = true
                        ),
                        com.example.ai.InAppFreeLlmProvider(
                            id = "cerebras_2",
                            presetId = "cerebras",
                            name = "Cerebras",
                            baseUrl = "http://127.0.0.1:${backupServer.address.port}/v1",
                            apiKey = "key2",
                            modelId = "llama-3.3-70b",
                            enabled = true,
                            lastConnectionOk = true
                        )
                    )
                )
            )

            val res = engine.generateStructuredJson(
                systemPrompt = "Rispondi in JSON",
                userPrompt = "Ciao",
                jsonExampleHint = """{"spokenReply":"..."}"""
            )
            assertTrue("Expected rotation to succeed, got: ${res.exceptionOrNull()}", res.isSuccess)
            assertTrue(res.getOrThrow().contains("Risposta dal provider di backup in app."))
            assertEquals(1, primaryHits)
            assertEquals(1, backupHits)
            assertEquals(1, engine.telemetry.value.freeLlmRequests)
            assertTrue(engine.telemetry.value.lastProviderLabel.contains("Cerebras"))
        } finally {
            primaryServer.stop(0)
            backupServer.stop(0)
        }
    }

    @Test
    fun `in-app catalog contains all 49 FreeLLMAPI presets with unique ids and valid urls`() {
        val presets = com.example.ai.FreeLlmProviderCatalog.presets
        assertEquals(49, presets.size)
        assertEquals(49, presets.map { it.id }.distinct().size)
        presets.forEach { preset ->
            val normalized = FreeLlmApiClient.normalizeBaseV1Url(preset.baseUrl)
            assertTrue(
                "Invalid normalized URL for ${preset.id}: $normalized",
                normalized.startsWith("https://") || normalized.startsWith("http://")
            )
            assertTrue("Missing model for ${preset.id}", preset.defaultModel.isNotBlank())
        }
        assertEquals(
            "https://api.perplexity.ai",
            FreeLlmApiClient.normalizeBaseV1Url("https://api.perplexity.ai/")
        )
        assertEquals(
            "https://open.bigmodel.cn/api/paas/v4",
            FreeLlmApiClient.normalizeBaseV1Url("https://open.bigmodel.cn/api/paas/v4")
        )
    }

    @Test
    fun `gemini only mode routes directly to Firebase AI without touching FreeLLMAPI endpoints`() = runTest {
        var freeLlmHits = 0
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/chat/completions") { exchange ->
            freeLlmHits++
            val body = """{"choices":[{"message":{"content":"{\"spokenReply\":\"FreeLLM\"}"}}]}""".toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val engine = UnifiedAiEngine(
                firebaseGeneratorOverride = { _, _, _, _ ->
                    Result.success(
                        FirebaseAiJsonResult(
                            jsonText = """{"spokenReply":"Risposta diretta Gemini AI."}""",
                            modelUsed = "gemini-4-hydrogen",
                            estimatedTokens = 15
                        )
                    )
                }
            )
            engine.updateConfig(
                FreeLlmConfig(
                    engineMode = AiEngineMode.GEMINI_ONLY,
                    baseUrl = "http://127.0.0.1:${server.address.port}/v1",
                    inAppProviders = listOf(
                        InAppFreeLlmProvider(
                            id = "p_groq",
                            presetId = "groq",
                            name = "Groq",
                            baseUrl = "http://127.0.0.1:${server.address.port}/v1",
                            apiKey = "test-key",
                            modelId = "llama-3.3-70b-versatile",
                            enabled = true
                        )
                    )
                )
            )
            assertEquals("Gemini AI Integrato", engine.telemetry.value.lastProviderLabel)
            val res = engine.generateStructuredJson("System", "Ciao")
            assertTrue(res.isSuccess)
            assertTrue(res.getOrThrow().contains("Risposta diretta Gemini AI."))
            assertEquals(0, freeLlmHits)
            assertEquals(0, engine.telemetry.value.freeLlmRequests)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `freellmapi only mode returns clear message when unkeyed and never calls Firebase`() = runTest {
        var firebaseCalled = false
        val engine = UnifiedAiEngine(
            firebaseGeneratorOverride = { _, _, _, _ ->
                firebaseCalled = true
                Result.success(FirebaseAiJsonResult("""{"ok":true}""", "gemini-4-hydrogen", 5))
            }
        )
        engine.updateConfig(
            FreeLlmConfig(
                engineMode = AiEngineMode.FREELMMAPI_ONLY,
                baseUrl = "",
                inAppProviders = listOf(
                    InAppFreeLlmProvider(
                        id = "p_unkeyed",
                        presetId = "groq",
                        name = "Groq",
                        baseUrl = "https://api.groq.com/openai/v1",
                        apiKey = "",
                        modelId = "llama-3.3-70b-versatile",
                        enabled = true
                    )
                )
            )
        )
        assertEquals("FreeLLMAPI (49 AI)", engine.telemetry.value.lastProviderLabel)
        val res = engine.generateStructuredJson("System", "Ciao")
        assertTrue(res.isFailure)
        assertTrue(!firebaseCalled)
        val msg = res.exceptionOrNull()?.message.orEmpty()
        assertTrue("Unexpected error message: $msg", msg.contains("Nessun provider FreeLLMAPI dispone di una chiave API"))
    }

    @Test
    fun `freellmapi only mode and live diagnostic check work against active keyed provider`() = runTest {
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/chat/completions") { exchange ->
            val body = """
                {
                  "model": "llama-3.3-70b-versatile",
                  "choices": [{"message": {"content": "{\"status\":\"OK\",\"message\":\"Router FreeLLMAPI operativo al 100%.\"}"}}],
                  "usage": {"total_tokens": 31}
                }
            """.trimIndent().toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val engine = UnifiedAiEngine()
            engine.updateConfig(
                FreeLlmConfig(
                    engineMode = AiEngineMode.FREELMMAPI_ONLY,
                    inAppProviders = listOf(
                        InAppFreeLlmProvider(
                            id = "groq_live",
                            presetId = "groq",
                            name = "Groq",
                            baseUrl = "http://127.0.0.1:${server.address.port}/v1",
                            apiKey = "live-test-key",
                            modelId = "llama-3.3-70b-versatile",
                            enabled = true
                        )
                    )
                )
            )

            val diag = engine.runLiveDiagnosticCheck()
            assertTrue("Expected diagnostic check to pass: ${diag.exceptionOrNull()}", diag.isSuccess)
            val summary = diag.getOrThrow()
            assertTrue("Summary should include FreeLLMAPI provider: $summary", summary.contains("FreeLLMAPI (Groq"))
            assertTrue("Summary should include latency: $summary", summary.contains("ms):"))
            assertTrue("Summary should include model message: $summary", summary.contains("Router FreeLLMAPI operativo al 100%."))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `integrations store persists selected AiEngineMode across saves`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = IntegrationsPreferencesStore(context)

        store.saveAiEngineMode(AiEngineMode.FREELMMAPI_ONLY)
        assertEquals(AiEngineMode.FREELMMAPI_ONLY, store.freeLlmConfig.first().engineMode)

        store.saveAiEngineMode(AiEngineMode.GEMINI_ONLY)
        assertEquals(AiEngineMode.GEMINI_ONLY, store.freeLlmConfig.first().engineMode)

        store.saveAiEngineMode(AiEngineMode.AUTO)
        assertEquals(AiEngineMode.AUTO, store.freeLlmConfig.first().engineMode)
    }

    @Test
    fun `power button digital assistant service and overlay resolve system assist intents`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager

        val assistHandlers = pm.queryIntentActivities(
            android.content.Intent(android.content.Intent.ACTION_ASSIST),
            0
        )
        assertTrue(
            "Expected AurelOverlayActivity to handle ACTION_ASSIST",
            assistHandlers.any { it.activityInfo.name.contains("AurelOverlayActivity") }
        )

        val voiceCmdHandlers = pm.queryIntentActivities(
            android.content.Intent(android.speech.RecognizerIntent.ACTION_WEB_SEARCH).apply {
                action = "android.speech.action.VOICE_COMMAND"
            },
            0
        )
        assertTrue(
            "Expected AurelOverlayActivity to handle VOICE_COMMAND",
            voiceCmdHandlers.any { it.activityInfo.name.contains("AurelOverlayActivity") }
        )

        val voiceInteractionServices = pm.queryIntentServices(
            android.content.Intent("android.service.voice.VoiceInteractionService"),
            android.content.pm.PackageManager.GET_META_DATA
        )
        assertTrue(
            "Expected AurelVoiceInteractionService to be registered",
            voiceInteractionServices.any { it.serviceInfo.name.contains("AurelVoiceInteractionService") }
        )
        assertTrue(context.resources.getIdentifier("aurel_voice_interaction", "xml", context.packageName) != 0)

        val setupIntent = com.example.control.DeviceControlManager.createDigitalAssistantSetupIntent(context)
        assertNotNull(setupIntent)
    }

    @Test
    fun `always on background defaults enabled and auriel standalone wake variants parse cleanly`() {
        val bgDefault = com.example.ai.BackgroundControlConfig()
        assertTrue(bgDefault.alwaysOnEnabled)
        assertTrue(bgDefault.wakeWordEnabled)

        val aurielOnly = WakeWordParser.extractCommandAfterWakeWord("Auriel")
        assertNotNull(aurielOnly)
        assertNull(aurielOnly?.inlineCommand)

        val aurielInline = WakeWordParser.extractCommandAfterWakeWord("Auriel che ore sono")
        assertNotNull(aurielInline)
        assertEquals("che ore sono", aurielInline?.inlineCommand)
    }

    @Test
    fun `voice engine normalizes markdown currency percent and splits natural italian clauses`() {
        val raw = "- **Riepilogo:** Oggi fatturato a €1.250 con +12,5%, es. ottimo risultato! Come vuoi procedere?"
        val prepared = com.example.voice.AurelVoiceEngine.prepareTextForNaturalSpeech(raw)
        assertTrue(!prepared.contains("**"))
        assertTrue(prepared.contains("1.250 euro"))
        assertTrue(prepared.contains("12,5 per cento"))
        assertTrue(prepared.contains("ad esempio"))

        val segments = com.example.voice.AurelVoiceEngine.splitIntoNaturalSegments(
            "Ciao! Ho controllato tutta la posta di stamattina, ho sistemato le priorità nella cartella documenti, e ti ho preparato la bozza della presentazione. Vuoi che te la legga adesso?"
        )
        assertTrue(segments.size >= 2)
        assertTrue(segments.last().endsWith("?"))
    }

    @Test
    fun `butler profile defaults enable continuous conversation and wake word out of the box`() {
        val defaultProfile = com.example.model.ButlerProfile(userId = "u1")
        assertTrue(defaultProfile.continuousListening)
        assertTrue(defaultProfile.wakeWordEnabled)
        assertEquals("Aurel", defaultProfile.wakeWord)
    }
}
