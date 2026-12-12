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
        assertEquals(51, loadedAi.inAppProviders.size)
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
        assertEquals(51, defaultCfg.inAppProviders.size)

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
        assertEquals(
            "https://api.kilo.ai/api/gateway",
            FreeLlmApiClient.normalizeBaseV1Url("https://api.kilo.ai/api/gateway/chat/completions")
        )
        assertEquals(
            "https://text.pollinations.ai/openai",
            FreeLlmApiClient.normalizeBaseV1Url("https://text.pollinations.ai/openai")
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
    fun `in-app catalog contains all 51 FreeLLMAPI presets with unique ids and valid urls`() {
        val presets = com.example.ai.FreeLlmProviderCatalog.presets
        assertEquals(51, presets.size)
        assertEquals(51, presets.map { it.id }.distinct().size)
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

    @Test
    fun `uninitialized firebase never exposes raw Default FirebaseApp is not initialized error`() = runTest {
        val client = com.example.ai.FirebaseAiClient(firebaseInitializedCheck = { false })
        val directRes = client.generateStructuredJson(
            systemPrompt = "Test",
            userPrompt = "Ciao"
        )
        assertTrue(directRes.isFailure)
        val msg = directRes.exceptionOrNull()?.message.orEmpty()
        assertTrue(
            "Expected friendly Italian message without raw FirebaseApp error, got: $msg",
            !msg.contains("Default FirebaseApp is not initialized") && msg.contains("google-services.json")
        )

        val engine = com.example.ai.UnifiedAiEngine(
            firebaseAiClient = client,
            firebaseAvailableOverride = { false }
        )
        engine.updateConfig(FreeLlmConfig(engineMode = AiEngineMode.GEMINI_ONLY))
        val engineRes = engine.generateStructuredJson(
            systemPrompt = "Test",
            userPrompt = "Ciao"
        )
        assertTrue(engineRes.isFailure)
        val engineMsg = engineRes.exceptionOrNull()?.message.orEmpty()
        assertTrue(
            "Expected friendly Italian engine message without raw FirebaseApp error, got: $engineMsg",
            !engineMsg.contains("Default FirebaseApp is not initialized")
        )
    }

    @Test
    fun `default freellmapi router activates only the 4 anonymous plan providers and disables unkeyed providers`() {
        val defaults = com.example.ai.FreeLlmProviderCatalog.defaultInAppProviders()
        val expectedAnonymousIds = listOf("kilo", "pollinations", "ovh", "aihorde")
        assertEquals(expectedAnonymousIds, defaults.take(4).map { it.presetId })

        expectedAnonymousIds.forEach { id ->
            val provider = defaults.first { it.presetId == id }
            assertTrue("Anonymous provider $id must be enabled by default", provider.enabled)
            assertTrue(com.example.ai.FreeLlmProviderCatalog.allowsKeyless(id))
        }

        val unkeyedRequired = defaults.filterNot {
            com.example.ai.FreeLlmProviderCatalog.allowsKeyless(it.presetId) || it.apiKey.isNotBlank()
        }
        assertTrue(unkeyedRequired.isNotEmpty())
        assertTrue(
            "Key-required providers without API keys must stay disabled by default",
            unkeyedRequired.all { !it.enabled && !it.lastConnectionOk }
        )

        assertEquals("anonymous", com.example.ai.FreeLlmProviderCatalog.defaultAnonymousKey("kilo"))
        assertEquals("0000000000", com.example.ai.FreeLlmProviderCatalog.defaultAnonymousKey("aihorde"))
        assertEquals("", com.example.ai.FreeLlmProviderCatalog.defaultAnonymousKey("ovh"))
    }

    @Test
    fun `auto and freellmapi modes execute the 4 anonymous providers in order when Firebase is missing`() = runTest {
        val hitUrls = mutableListOf<String>()
        val authHeaders = mutableMapOf<String, String?>()

        val mockHttp = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                hitUrls.add(url)
                authHeaders[url] = req.header("Authorization")

                val (code, json) = when {
                    url.startsWith("https://api.kilo.ai/") ->
                        429 to """{"error":"kilo rate limited"}"""
                    url == "https://text.pollinations.ai/openai/chat/completions" ->
                        404 to """{"error":"try /openai directly"}"""
                    url == "https://text.pollinations.ai/openai" ->
                        503 to """{"error":"pollinations busy"}"""
                    url.startsWith("https://oai.endpoints.kepler.ai.cloud.ovh.net/") ->
                        429 to """{"error":"ovh 2 rpm limit"}"""
                    url == "https://oai.aihorde.net/v1/models" ->
                        200 to """{"data":[{"id":"aphrodite/llama-3.3-70b"}]}"""
                    url == "https://oai.aihorde.net/v1/chat/completions" ->
                        200 to """{"model":"aphrodite/llama-3.3-70b","choices":[{"message":{"content":"{\"spokenReply\":\"Risposta dal piano anonimo AI Horde.\"}"}}],"usage":{"total_tokens":21}}"""
                    else ->
                        500 to """{"error":"unexpected $url"}"""
                }
                okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(code)
                    .message("Mock")
                    .body(
                        with(okhttp3.ResponseBody.Companion) {
                            with(okhttp3.MediaType.Companion) {
                                json.toResponseBody("application/json".toMediaType())
                            }
                        }
                    )
                    .build()
            }
            .build()

        val engine = UnifiedAiEngine(
            freeLlmClient = FreeLlmApiClient(http = mockHttp),
            firebaseAvailableOverride = { false }
        )
        assertEquals("Auto • FreeLLMAPI Anonimo (4 AI)", engine.telemetry.value.lastProviderLabel)

        val res = engine.generateStructuredJson(
            systemPrompt = "Test",
            userPrompt = "Ciao Auriel"
        )
        assertTrue("Expected anonymous fallback chain to succeed, got: ${res.exceptionOrNull()}", res.isSuccess)
        assertTrue(res.getOrThrow().contains("AI Horde"))
        assertTrue(engine.telemetry.value.lastProviderLabel.contains("AI Horde"))

        assertEquals("Bearer anonymous", authHeaders["https://api.kilo.ai/api/gateway/chat/completions"])
        assertTrue(hitUrls.contains("https://text.pollinations.ai/openai/chat/completions"))
        assertTrue(hitUrls.contains("https://text.pollinations.ai/openai"))
        assertEquals(null, authHeaders["https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions"])
        assertEquals("Bearer 0000000000", authHeaders["https://oai.aihorde.net/v1/models"])
        assertEquals("Bearer 0000000000", authHeaders["https://oai.aihorde.net/v1/chat/completions"])
    }

    @Test
    fun `elevenlabs request uses flash v2_5 low-latency pcm streaming and respects tone prosody`() {
        val cfg = com.example.voice.ElevenLabsVoiceConfig(
            enabled = true,
            apiKey = "el_test_key",
            maleVoiceId = "male_id_123",
            femaleVoiceId = "female_id_456"
        )
        val url = com.example.voice.ElevenLabsTtsClient.buildStreamUrl(
            voiceId = cfg.voiceIdFor(com.example.model.VoiceGender.MALE),
            outputFormat = "pcm_24000",
            optimizeStreamingLatency = cfg.optimizeLatencyLevel
        )
        assertTrue(url.contains("/v1/text-to-speech/male_id_123/stream"))
        assertTrue(url.contains("output_format=pcm_24000"))
        assertTrue(url.contains("optimize_streaming_latency=4"))

        val jsonStr = com.example.voice.ElevenLabsTtsClient.buildRequestPayloadJson(
            text = "Buongiorno, signore.",
            config = cfg,
            toneStyle = com.example.model.VoiceToneStyle.WARM_CALM
        )
        val obj = org.json.JSONObject(jsonStr)
        assertEquals("eleven_flash_v2_5", obj.getString("model_id"))
        assertEquals("it", obj.getString("language_code"))
        val settings = obj.getJSONObject("voice_settings")
        assertTrue(settings.getBoolean("use_speaker_boost"))
        val speed = settings.getDouble("speed")
        assertTrue("Speed must be within 0.7..1.2, got $speed", speed in 0.7..1.2)
    }

    @Test
    fun `elevenlabs client streams pcm for male and female voices and discovers native italian pair`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val requestedPaths = mutableListOf<String>()
        val apiKeysSeen = mutableListOf<String?>()

        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/voices") { exchange ->
            apiKeysSeen.add(exchange.requestHeaders.getFirst("xi-api-key"))
            val body = """
                {
                  "voices": [
                    {
                      "voice_id": "en_male_1",
                      "name": "John",
                      "category": "premade",
                      "labels": {"gender": "male", "accent": "american", "use_case": "narration"}
                    },
                    {
                      "voice_id": "it_male_marco",
                      "name": "Marco",
                      "category": "professional",
                      "labels": {"gender": "male", "accent": "italian", "use_case": "conversational"},
                      "verified_languages": [{"language": "it", "locale": "it-IT"}]
                    },
                    {
                      "voice_id": "en_female_1",
                      "name": "Sarah",
                      "category": "premade",
                      "labels": {"gender": "female", "accent": "american"}
                    },
                    {
                      "voice_id": "it_female_chiara",
                      "name": "Chiara",
                      "category": "professional",
                      "labels": {"gender": "female", "accent": "italian", "use_case": "conversational"},
                      "verified_languages": [{"language": "it", "locale": "it-IT"}]
                    }
                  ]
                }
            """.trimIndent().toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.createContext("/v1/text-to-speech/") { exchange ->
            requestedPaths.add(exchange.requestURI.toString())
            apiKeysSeen.add(exchange.requestHeaders.getFirst("xi-api-key"))
            val pcm = ByteArray(4096) { idx -> if (idx % 2 == 0) 0x20 else 0x10 }
            exchange.responseHeaders.add("Content-Type", "audio/pcm")
            exchange.sendResponseHeaders(200, pcm.size.toLong())
            exchange.responseBody.use { it.write(pcm) }
        }
        server.start()
        try {
            var writtenBytes = 0
            val client = com.example.voice.ElevenLabsTtsClient(
                appContext = context,
                baseUrl = "http://127.0.0.1:${server.address.port}",
                sinkFactory = { _, _ ->
                    object : com.example.voice.PcmAudioSink {
                        override fun write(buffer: ByteArray, length: Int) {
                            writtenBytes += length
                        }
                        override fun stopAndRelease() {}
                    }
                }
            )

            val discovered = client.discoverBestItalianPair("el_real_key").getOrThrow()
            assertEquals("it_male_marco", discovered.maleVoiceId)
            assertEquals("it_female_chiara", discovered.femaleVoiceId)
            assertEquals(2, discovered.nativeItalianCount)

            val cfg = com.example.voice.ElevenLabsVoiceConfig(
                enabled = true,
                apiKey = "el_real_key",
                maleVoiceId = discovered.maleVoiceId,
                femaleVoiceId = discovered.femaleVoiceId
            )

            var started = false
            var maxLevel = 0f
            val maleRes = client.streamSpeak(
                text = "Buongiorno signore.",
                gender = com.example.model.VoiceGender.MALE,
                toneStyle = com.example.model.VoiceToneStyle.WARM_CALM,
                config = cfg,
                volume = 0.9f,
                onFirstAudioStarted = { started = true },
                onAudioLevel = { lvl -> if (lvl > maxLevel) maxLevel = lvl }
            )
            assertTrue(maleRes.isSuccess)
            assertTrue(started)
            assertTrue(writtenBytes == 4096)
            assertTrue(requestedPaths.any { it.contains("it_male_marco") && it.contains("output_format=pcm_24000") })

            val femaleRes = client.streamSpeak(
                text = "Tutto pronto.",
                gender = com.example.model.VoiceGender.FEMALE,
                toneStyle = com.example.model.VoiceToneStyle.WARM_CALM,
                config = cfg,
                volume = 0.9f,
                onFirstAudioStarted = {},
                onAudioLevel = {}
            )
            assertTrue(femaleRes.isSuccess)
            assertTrue(requestedPaths.any { it.contains("it_female_chiara") && it.contains("output_format=pcm_24000") })
            assertTrue(apiKeysSeen.all { it == "el_real_key" })
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `integrations store persists ElevenLabs voice configuration cleanly`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = IntegrationsPreferencesStore(context)

        store.saveElevenLabsConfig(
            com.example.voice.ElevenLabsVoiceConfig(
                enabled = true,
                apiKey = "xi_test_secret",
                maleVoiceId = "custom_male",
                maleVoiceName = "Marco IT",
                femaleVoiceId = "custom_female",
                femaleVoiceName = "Chiara IT",
                optimizeLatencyLevel = 4,
                autoDiscoveredAccountVoices = true
            )
        )

        val loaded = store.elevenLabsConfig.first()
        assertTrue(loaded.isConfigured)
        assertEquals("xi_test_secret", loaded.apiKey)
        assertEquals("custom_male", loaded.maleVoiceId)
        assertEquals("Marco IT", loaded.maleVoiceName)
        assertEquals("custom_female", loaded.femaleVoiceId)
        assertEquals("Chiara IT", loaded.femaleVoiceName)
        assertEquals(4, loaded.optimizeLatencyLevel)
        assertTrue(loaded.autoDiscoveredAccountVoices)
    }

    @Test
    fun `auto mode surfaces fallback notice when Gemini fails and anonymous FreeLLMAPI rescues`() = runTest {
        val mockHttp = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val bodyJson = """
                    {
                      "model": "kilo/auto-free",
                      "choices": [
                        {"message": {"content": "{\"status\":\"OK\",\"message\":\"Risposta di riserva Kilo attiva.\"}"}}
                      ],
                      "usage": {"total_tokens": 19}
                    }
                """.trimIndent()
                okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        with(okhttp3.ResponseBody.Companion) {
                            with(okhttp3.MediaType.Companion) {
                                bodyJson.toResponseBody("application/json".toMediaType())
                            }
                        }
                    )
                    .build()
            }
            .build()

        val engine = UnifiedAiEngine(
            freeLlmClient = FreeLlmApiClient(http = mockHttp),
            firebaseGeneratorOverride = { _, _, _, _ ->
                Result.failure(IllegalStateException("HTTP 403 App attestation failed"))
            }
        )

        val diag = engine.runLiveDiagnosticCheck()
        assertTrue("Expected fallback rescue to succeed: ${diag.exceptionOrNull()}", diag.isSuccess)
        val diagText = diag.getOrThrow()
        assertTrue("Expected Kilo label in diagnostic, got: $diagText", diagText.contains("Kilo"))
        assertTrue("Expected fallback notice in diagnostic, got: $diagText", diagText.contains("Fallback da Gemini AI"))
        assertTrue(
            "Expected telemetry.lastFallbackNotice to retain Gemini reason",
            engine.telemetry.value.lastFallbackNotice?.contains("403") == true
        )
    }

    @Test
    fun `freellmapi parses reasoning_content and legacy text choice fallbacks`() {
        val reasoningOnly = """
            {
              "model": "deepseek-reasoner",
              "choices": [
                {"message": {"content": "", "reasoning_content": "{\"spokenReply\":\"Ok da reasoning\"}"}}
              ]
            }
        """.trimIndent()
        val parsedReasoning = FreeLlmApiClient.parseChatCompletionResponse(reasoningOnly, "auto")
        assertEquals("""{"spokenReply":"Ok da reasoning"}""", parsedReasoning.content)

        val legacyChoice = """
            {
              "model": "text-model",
              "choices": [
                {"text": "{\"spokenReply\":\"Ok legacy\"}"}
              ]
            }
        """.trimIndent()
        val parsedLegacy = FreeLlmApiClient.parseChatCompletionResponse(legacyChoice, "auto")
        assertEquals("""{"spokenReply":"Ok legacy"}""", parsedLegacy.content)
    }

    @Test
    fun `github apk resources include valid recaptcha_site_key for downloaded builds`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val resId = context.resources.getIdentifier("recaptcha_site_key", "string", context.packageName)
        assertTrue("Expected recaptcha_site_key string resource in APK", resId != 0)
        val siteKey = context.getString(resId)
        assertTrue("Expected non-blank recaptcha_site_key", siteKey.isNotBlank())
    }

    @Test
    fun `power assist intent detection recognizes power button and system assist triggers`() {
        val powerIntent = android.content.Intent().putExtra(
            com.example.background.AurelOverlayActivity.EXTRA_FROM_POWER_ASSIST,
            true
        )
        assertTrue(com.example.background.AurelOverlayActivity.isPowerAssistIntent(powerIntent))
        assertTrue(
            com.example.background.AurelOverlayActivity.isPowerAssistIntent(
                android.content.Intent(android.content.Intent.ACTION_ASSIST)
            )
        )
        assertTrue(
            com.example.background.AurelOverlayActivity.isPowerAssistIntent(
                android.content.Intent(android.content.Intent.ACTION_VOICE_COMMAND)
            )
        )
        assertTrue(
            com.example.background.AurelOverlayActivity.isPowerAssistIntent(
                android.content.Intent("android.speech.action.VOICE_COMMAND")
            )
        )
        assertTrue(
            !com.example.background.AurelOverlayActivity.isPowerAssistIntent(
                android.content.Intent()
            )
        )
        assertTrue(!com.example.background.AurelOverlayActivity.isPowerAssistIntent(null))
    }

    @Test
    fun `butler ai repository enforces voice-only directive when voiceOnlyMode is true`() = runTest {
        var capturedPrompt = ""
        val engine = UnifiedAiEngine(
            firebaseGeneratorOverride = { _, userPrompt, _, _ ->
                capturedPrompt = userPrompt
                Result.success(
                    FirebaseAiJsonResult(
                        jsonText = """{"spokenReply":"Sono le dieci e mezza.","actionType":"NONE"}""",
                        modelUsed = "gemini-4-hydrogen",
                        estimatedTokens = 16
                    )
                )
            }
        )
        val repo = com.example.ai.ButlerAiRepository(engine)
        val res = repo.askAurel(
            userMessage = "Che ore sono?",
            profile = null,
            memories = emptyList(),
            agendaItems = emptyList(),
            deviceEvents = emptyList(),
            recentMessages = emptyList(),
            weather = null,
            news = emptyList(),
            markets = null,
            voiceOnlyMode = true
        )
        assertTrue(res.isSuccess)
        assertTrue(capturedPrompt.contains("MODALITÀ SOLO VOCE (TASTO SPEGNIMENTO)"))
        assertEquals("Sono le dieci e mezza.", res.getOrThrow().spokenReply)
    }

    @Test
    fun `mistral build-time api key promotes Mistral AI to #1 and routes ahead of Gemini`() = runTest {
        val promoted = com.example.ai.FreeLlmProviderCatalog.defaultInAppProviders { presetId ->
            if (presetId == "mistral") "mistral-live-secret-key" else ""
        }
        assertEquals("mistral", promoted.first().presetId)
        assertTrue(promoted.first().enabled)
        assertEquals("mistral-small-latest", promoted.first().modelId)

        val hydratedFromExisting = com.example.ai.FreeLlmProviderCatalog.mergeWithBuildSecrets(
            stored = listOf(
                com.example.ai.FreeLlmProviderCatalog.defaultInAppProviders { "" }.first { it.presetId == "kilo" },
                com.example.ai.FreeLlmProviderCatalog.defaultInAppProviders { "" }.first { it.presetId == "mistral" }
            ),
            keyProvider = { presetId -> if (presetId == "mistral") "mistral-secret-upgrade" else "" }
        )
        assertEquals("mistral", hydratedFromExisting.first().presetId)
        assertEquals("mistral-secret-upgrade", hydratedFromExisting.first().apiKey)
        assertTrue(hydratedFromExisting.first().enabled)

        var seenAuthHeader: String? = null
        var seenModel = ""
        var firebaseCalled = false
        val mockHttp = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                seenAuthHeader = req.header("Authorization")
                val reqBodyBuffer = okio.Buffer()
                req.body?.writeTo(reqBodyBuffer)
                seenModel = org.json.JSONObject(reqBodyBuffer.readUtf8()).optString("model")
                val bodyJson = """
                    {
                      "model": "mistral-small-latest",
                      "choices": [
                        {"message": {"content": "{\"spokenReply\":\"Risposta lampo da Mistral AI.\",\"actionType\":\"NONE\"}"}}
                      ],
                      "usage": {"total_tokens": 14}
                    }
                """.trimIndent()
                okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        with(okhttp3.ResponseBody.Companion) {
                            with(okhttp3.MediaType.Companion) {
                                bodyJson.toResponseBody("application/json".toMediaType())
                            }
                        }
                    )
                    .build()
            }
            .build()

        val engine = UnifiedAiEngine(
            freeLlmClient = FreeLlmApiClient(http = mockHttp),
            firebaseGeneratorOverride = { _, _, _, _ ->
                firebaseCalled = true
                Result.success(FirebaseAiJsonResult("""{"spokenReply":"Gemini"}""", "gemini", 10))
            }
        )
        engine.updateConfig(FreeLlmConfig(inAppProviders = promoted))
        assertEquals("Auto • Mistral AI + Gemini", engine.telemetry.value.lastProviderLabel)

        val res = engine.generateStructuredJson(
            systemPrompt = "Sei Aurel",
            userPrompt = "Dammi una risposta veloce",
            maxOutputTokens = 1024
        )
        assertTrue("Expected Mistral fast response to succeed: ${res.exceptionOrNull()}", res.isSuccess)
        assertTrue(!firebaseCalled)
        assertEquals("Bearer mistral-live-secret-key", seenAuthHeader)
        assertEquals("mistral-small-latest", seenModel)
        assertTrue(engine.telemetry.value.lastProviderLabel.contains("Mistral AI"))
    }

    @Test
    fun `staggered hedged failover switches to fast backup within seconds when primary hangs`() = runTest {
        val mockHttp = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                if (url.contains("slow.example")) {
                    repeat(80) {
                        if (chain.call().isCanceled()) throw java.io.IOException("Canceled")
                        Thread.sleep(50L)
                    }
                }
                val bodyJson = """
                    {
                      "model": "fast-backup-model",
                      "choices": [
                        {"message": {"content": "{\"spokenReply\":\"Risposta immediata dal backup AI.\"}"}}
                      ],
                      "usage": {"total_tokens": 12}
                    }
                """.trimIndent()
                okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        with(okhttp3.ResponseBody.Companion) {
                            with(okhttp3.MediaType.Companion) {
                                bodyJson.toResponseBody("application/json".toMediaType())
                            }
                        }
                    )
                    .build()
            }
            .build()

        val engine = UnifiedAiEngine(
            freeLlmClient = FreeLlmApiClient(http = mockHttp),
            firebaseAvailableOverride = { false }
        )
        engine.updateConfig(
            FreeLlmConfig(
                engineMode = AiEngineMode.FREELMMAPI_ONLY,
                inAppProviders = listOf(
                    InAppFreeLlmProvider(
                        id = "slow_primary",
                        presetId = "kilo",
                        name = "Slow Primary",
                        baseUrl = "https://slow.example/v1",
                        apiKey = "k1",
                        modelId = "m1",
                        enabled = true
                    ),
                    InAppFreeLlmProvider(
                        id = "fast_backup",
                        presetId = "cerebras",
                        name = "Fast Backup",
                        baseUrl = "https://fast.example/v1",
                        apiKey = "k2",
                        modelId = "m2",
                        enabled = true
                    )
                )
            )
        )

        val startMs = System.currentTimeMillis()
        val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            engine.generateStructuredJson(systemPrompt = "Test", userPrompt = "Ciao")
        }
        val elapsedMs = System.currentTimeMillis() - startMs

        assertTrue("Expected fast hedged backup to succeed: ${res.exceptionOrNull()}", res.isSuccess)
        assertTrue(res.getOrThrow().contains("Risposta immediata dal backup AI."))
        assertTrue("Expected hedged switch under 3200ms, took ${elapsedMs}ms", elapsedMs < 3200L)
        assertEquals(1, engine.telemetry.value.totalRequests)
        assertTrue(engine.telemetry.value.lastProviderLabel.contains("Fast Backup"))
    }

    @Test
    fun `auto mode hedges to anonymous FreeLLMAPI when Gemini stalls beyond 1800ms`() = runTest {
        val mockHttp = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val bodyJson = """
                    {
                      "model": "kilo-auto/free",
                      "choices": [
                        {"message": {"content": "{\"spokenReply\":\"Risposta rapida hedge Kilo.\"}"}}
                      ],
                      "usage": {"total_tokens": 11}
                    }
                """.trimIndent()
                okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        with(okhttp3.ResponseBody.Companion) {
                            with(okhttp3.MediaType.Companion) {
                                bodyJson.toResponseBody("application/json".toMediaType())
                            }
                        }
                    )
                    .build()
            }
            .build()

        val engine = UnifiedAiEngine(
            freeLlmClient = FreeLlmApiClient(http = mockHttp),
            firebaseGeneratorOverride = { _, _, _, _ ->
                kotlinx.coroutines.delay(4_500L)
                Result.success(FirebaseAiJsonResult("""{"spokenReply":"Late Gemini"}""", "gemini", 10))
            }
        )

        val startMs = System.currentTimeMillis()
        val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            engine.generateStructuredJson(systemPrompt = "Test", userPrompt = "Ciao")
        }
        val elapsedMs = System.currentTimeMillis() - startMs

        assertTrue("Expected AUTO hedge to succeed: ${res.exceptionOrNull()}", res.isSuccess)
        assertTrue(res.getOrThrow().contains("Risposta rapida hedge Kilo."))
        assertTrue("Expected AUTO hedge under 3400ms, took ${elapsedMs}ms", elapsedMs < 3400L)
        assertEquals(1, engine.telemetry.value.totalRequests)
    }

    @Test
    fun `offline fallback reply and local briefing provide error-free responses without network`() {
        val repo = com.example.ai.ButlerAiRepository(UnifiedAiEngine(firebaseAvailableOverride = { false }))
        val timeReply = repo.buildOfflineFallbackReply(
            userMessage = "Che ore sono adesso?",
            profile = null,
            agendaItems = emptyList(),
            deviceEvents = emptyList(),
            weather = null,
            news = emptyList(),
            markets = null
        )
        assertTrue(timeReply.spokenReply.contains("Sono le "))

        val generalReply = repo.buildOfflineFallbackReply(
            userMessage = "Raccontami qualcosa",
            profile = null,
            agendaItems = emptyList(),
            deviceEvents = emptyList(),
            weather = null,
            news = emptyList(),
            markets = null
        )
        assertTrue(!generalReply.spokenReply.contains("Errore", ignoreCase = true))

        val briefing = repo.buildLocalMorningBriefing(
            profile = null,
            agendaItems = emptyList(),
            deviceEvents = emptyList(),
            weather = null,
            news = emptyList(),
            markets = null
        )
        assertTrue(briefing.sections.isNotEmpty())
        assertTrue(briefing.spokenScript.isNotBlank())
    }

    @Test
    fun `social accessibility extraction and notification classification handle real social apps`() {
        assertEquals(
            com.example.model.InboxChannel.WORK_ALERT,
            com.example.background.AurelNotificationListenerService.classifyPackageChannel(
                "com.zhiliaoapp.musically",
                "Nuovo commento al tuo video",
                "@luca ha commentato: Fantastico!"
            )
        )
        assertEquals(
            com.example.model.InboxChannel.MESSAGE,
            com.example.background.AurelNotificationListenerService.classifyPackageChannel(
                "com.instagram.android",
                "Direct Instagram",
                "Marco ti ha inviato un messaggio diretto"
            )
        )
        assertEquals(
            com.example.model.InboxChannel.WORK_ALERT,
            com.example.background.AurelNotificationListenerService.classifyPackageChannel(
                "com.facebook.katana",
                "Nuove reazioni",
                "12 persone hanno reagito al tuo post"
            )
        )
        assertEquals(
            com.example.model.InboxChannel.WORK_ALERT,
            com.example.background.AurelNotificationListenerService.classifyPackageChannel(
                "com.linkedin.android",
                "Visualizzazioni profilo",
                "45 persone hanno visitato il tuo profilo"
            )
        )

        val rawLines = listOf("@studio_aurel", "12.4K follower", "340 seguiti", "89 mi piace", "Reel strategia AI")
        val metricsHint = com.example.control.AurelAccessibilityService.extractSocialMetricsHint(rawLines)
        assertTrue(metricsHint.contains("12.4K follower"))
        assertTrue(metricsHint.contains("340 seguiti"))

        val snap = com.example.control.AurelAccessibilityService.buildSocialSnapshotFromLines(
            packageName = "com.instagram.android",
            lines = rawLines,
            capturedAtEpochMs = 123456L
        )
        assertEquals("Instagram", snap.platformLabel)
        assertTrue(snap.summaryText.contains("@studio_aurel"))
        assertTrue(snap.detectedMetricsHint.contains("12.4K follower"))
    }

    @Test
    fun `social analysis refuses to invent data when nothing was captured and analyzes real snapshot via AI`() = runTest {
        com.example.control.AurelAccessibilityService.clearSocialSnapshots()

        val mockHttp = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val bodyJson = """
                    {
                      "model": "mistral-small-latest",
                      "choices": [
                        {"message": {"content": "{\"platformLabel\":\"Instagram\",\"healthScore\":78,\"situationSummary\":\"Profilo @studio_aurel con 12.4K follower e focus su Reels AI.\",\"strengths\":[\"Buona base follower\"],\"weaknesses\":[\"Call to action assente in bio\"],\"actionableImprovements\":[\"Aggiungere link CTA in bio\",\"Rispondere ai commenti entro 15 minuti\"],\"nextContentIdea\":\"Pubblicare 3 Reel settimanali con gancio entro 2 secondi.\"}"}}
                      ],
                      "usage": {"total_tokens": 42}
                    }
                """.trimIndent()
                okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        with(okhttp3.ResponseBody.Companion) {
                            with(okhttp3.MediaType.Companion) {
                                bodyJson.toResponseBody("application/json".toMediaType())
                            }
                        }
                    )
                    .build()
            }
            .build()

        val ai = UnifiedAiEngine(
            freeLlmClient = FreeLlmApiClient(http = mockHttp),
            firebaseAvailableOverride = { false }
        )
        ai.updateConfig(
            FreeLlmConfig(
                engineMode = AiEngineMode.FREELMMAPI_ONLY,
                inAppProviders = listOf(
                    InAppFreeLlmProvider(
                        id = "mistral",
                        presetId = "mistral",
                        name = "Mistral AI",
                        baseUrl = "https://api.mistral.ai/v1",
                        apiKey = "test-key",
                        modelId = "mistral-small-latest",
                        enabled = true
                    )
                )
            )
        )

        val empEngine = com.example.employee.AutonomousEmployeeEngine(ai)
        val emptyRes = empEngine.analyzeSocialSituation(
            socialSnapshots = emptyList(),
            socialInboxItems = emptyList(),
            socialPosts = emptyList(),
            unifiedContext = "Migliora il mio Instagram"
        )
        assertTrue("Expected empty real data refusal without fabrication", emptyRes.isFailure)

        val realSnap = com.example.model.SocialScreenSnapshot(
            packageName = "com.instagram.android",
            platformLabel = "Instagram",
            summaryText = "@studio_aurel • 12.4K follower • 340 seguiti",
            extractedLines = listOf("@studio_aurel", "12.4K follower", "340 seguiti"),
            detectedMetricsHint = "12.4K follower • 340 seguiti",
            capturedAtEpochMs = System.currentTimeMillis()
        )
        val realRes = empEngine.analyzeSocialSituation(
            socialSnapshots = listOf(realSnap),
            socialInboxItems = emptyList(),
            socialPosts = emptyList(),
            unifiedContext = "Analizza e migliora il profilo"
        )
        assertTrue("Expected real social analysis success: ${realRes.exceptionOrNull()}", realRes.isSuccess)
        assertEquals(78, realRes.getOrThrow().healthScore)
        assertTrue(realRes.getOrThrow().actionableImprovements.isNotEmpty())
    }

    @Test
    fun `silent wake word VAD helpers reject ambient silence and detect speech spikes`() {
        val silence = ShortArray(512) { 40 }
        val quietRms = com.example.voice.AurelVoiceEngine.computePcm16Rms(silence, silence.size)
        assertTrue(quietRms < 100f)
        assertTrue(!com.example.voice.AurelVoiceEngine.isVoiceTriggerFrame(quietRms, noiseFloorRms = 120f))

        val speech = ShortArray(512) { idx -> if (idx % 2 == 0) 2400 else -2400 }
        val speechRms = com.example.voice.AurelVoiceEngine.computePcm16Rms(speech, speech.size)
        assertTrue(speechRms > 2000f)
        assertTrue(com.example.voice.AurelVoiceEngine.isVoiceTriggerFrame(speechRms, noiseFloorRms = 150f))
    }

    @Test
    fun `quick assistant instant local command resolves immediately without network and non-transient Gemini 403 triggers fast cooldown`() = runTest {
        val repo = com.example.ai.ButlerAiRepository(UnifiedAiEngine(firebaseAvailableOverride = { false }))
        val timeQuick = repo.tryResolveInstantLocalCommand("Che ore sono?", profile = null)
        assertNotNull(timeQuick)
        assertTrue(timeQuick!!.spokenReply.contains("Sono le "))

        val torchQuick = repo.tryResolveInstantLocalCommand("Accendi la torcia", profile = null)
        assertNotNull(torchQuick)
        assertEquals(com.example.model.ButlerActionType.TORCH_ON, torchQuick!!.actionType)

        var geminiCalls = 0
        val mockHttp = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val bodyJson = """
                    {
                      "model": "kilo-auto/free",
                      "choices": [
                        {"message": {"content": "{\"spokenReply\":\"Risposta rapida AI.\"}"}}
                      ],
                      "usage": {"total_tokens": 10}
                    }
                """.trimIndent()
                okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        with(okhttp3.ResponseBody.Companion) {
                            with(okhttp3.MediaType.Companion) {
                                bodyJson.toResponseBody("application/json".toMediaType())
                            }
                        }
                    )
                    .build()
            }
            .build()

        val engine = UnifiedAiEngine(
            freeLlmClient = FreeLlmApiClient(http = mockHttp),
            firebaseGeneratorOverride = { _, _, _, _ ->
                geminiCalls++
                Result.failure(IllegalStateException("HTTP 403 AppCheck attestation failed"))
            }
        )

        val first = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            engine.generateStructuredJson(systemPrompt = "Test", userPrompt = "Ciao 1", fastLane = true)
        }
        assertTrue(first.isSuccess)
        assertEquals(1, geminiCalls)

        val t0 = System.currentTimeMillis()
        val second = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            engine.generateStructuredJson(systemPrompt = "Test", userPrompt = "Ciao 2", fastLane = true)
        }
        val secondElapsed = System.currentTimeMillis() - t0
        assertTrue(second.isSuccess)
        assertEquals(1, geminiCalls) // Skipped Gemini completely due to 5-min non-transient cooldown!
        assertTrue("Expected instant cooldown bypass under 1500ms, took ${secondElapsed}ms", secondElapsed < 1500L)
    }

    @Test
    fun `exact local commands execute requested action directly and offline fallback never reports connection errors`() {
        val repo = com.example.ai.ButlerAiRepository(UnifiedAiEngine(firebaseAvailableOverride = { false }))

        val callReply = repo.tryResolveInstantLocalCommand("Chiama Marco", profile = null)
        assertNotNull(callReply)
        assertEquals(com.example.model.ButlerActionType.CALL_CONTACT, callReply!!.actionType)
        assertEquals("Marco", callReply.actionTitle)

        val waReply = repo.tryResolveInstantLocalCommand("Scrivi su WhatsApp a Giulia dicendo arrivo tra 5 minuti", profile = null)
        assertNotNull(waReply)
        assertEquals(com.example.model.ButlerActionType.SEND_WHATSAPP, waReply!!.actionType)
        assertEquals("Giulia", waReply.actionTitle)
        assertEquals("arrivo tra 5 minuti", waReply.actionNotes)

        val alarmReply = repo.tryResolveInstantLocalCommand("Imposta sveglia alle 7:30", profile = null)
        assertNotNull(alarmReply)
        assertEquals(com.example.model.ButlerActionType.SET_SYSTEM_ALARM, alarmReply!!.actionType)
        assertEquals("07:30", alarmReply.actionTitle)

        val appReply = repo.tryResolveInstantLocalCommand("Apri Spotify", profile = null)
        assertNotNull(appReply)
        assertEquals(com.example.model.ButlerActionType.OPEN_APP, appReply!!.actionType)
        assertEquals("Spotify", appReply.actionTitle)

        val remReply = repo.tryResolveInstantLocalCommand("Ricordami di inviare fattura", profile = null)
        assertNotNull(remReply)
        assertEquals(com.example.model.ButlerActionType.ADD_REMINDER, remReply!!.actionType)
        assertEquals("inviare fattura", remReply.actionTitle)

        val fallback = repo.buildOfflineFallbackReply(
            userMessage = "Parliamone un momento",
            profile = null,
            agendaItems = emptyList(),
            deviceEvents = emptyList(),
            weather = null,
            news = emptyList(),
            markets = null
        )
        assertTrue(!fallback.spokenReply.contains("connessione", ignoreCase = true))
        assertTrue(!fallback.spokenReply.contains("assente", ignoreCase = true))
        assertTrue(!fallback.spokenReply.contains("errore", ignoreCase = true))
    }

    @Test
    fun `concurrent failover switches seamlessly between slow Mistral and FreeLLMAPI within seconds`() = runTest {
        val mockHttp = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                if (url.contains("mistral.example")) {
                    // Simulate slow Mistral exceeding 950ms head-start
                    repeat(70) {
                        if (chain.call().isCanceled()) throw java.io.IOException("Canceled")
                        Thread.sleep(50L)
                    }
                }
                val bodyJson = """
                    {
                      "model": "kilo-auto/free",
                      "choices": [
                        {"message": {"content": "{\"spokenReply\":\"Switch immediato FreeLLMAPI completato.\",\"actionType\":\"NONE\"}"}}
                      ],
                      "usage": {"total_tokens": 10}
                    }
                """.trimIndent()
                okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        with(okhttp3.ResponseBody.Companion) {
                            with(okhttp3.MediaType.Companion) {
                                bodyJson.toResponseBody("application/json".toMediaType())
                            }
                        }
                    )
                    .build()
            }
            .build()

        val engine = UnifiedAiEngine(
            freeLlmClient = FreeLlmApiClient(http = mockHttp),
            firebaseAvailableOverride = { false }
        )
        engine.updateConfig(
            FreeLlmConfig(
                engineMode = AiEngineMode.AUTO,
                inAppProviders = listOf(
                    InAppFreeLlmProvider(
                        id = "mistral",
                        presetId = "mistral",
                        name = "Mistral AI",
                        baseUrl = "https://mistral.example/v1",
                        apiKey = "test-mistral-key",
                        modelId = "mistral-small-latest",
                        enabled = true
                    ),
                    InAppFreeLlmProvider(
                        id = "builtin_kilo",
                        presetId = "kilo",
                        name = "Kilo Gateway (Gratuito Anonimo)",
                        baseUrl = "https://api.kilo.ai/api/gateway",
                        apiKey = "",
                        modelId = "kilo-auto/free",
                        enabled = true
                    )
                )
            )
        )

        val t0 = System.currentTimeMillis()
        val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            engine.generateStructuredJson(systemPrompt = "Test", userPrompt = "Ciao", fastLane = true)
        }
        val elapsedMs = System.currentTimeMillis() - t0

        assertTrue("Expected concurrent Mistral->FreeLLMAPI failover success: ${res.exceptionOrNull()}", res.isSuccess)
        assertTrue(res.getOrThrow().contains("Switch immediato FreeLLMAPI completato."))
        assertTrue("Expected failover under 2600ms, took ${elapsedMs}ms", elapsedMs < 2600L)
        assertEquals(1, engine.telemetry.value.totalRequests)
    }
}
