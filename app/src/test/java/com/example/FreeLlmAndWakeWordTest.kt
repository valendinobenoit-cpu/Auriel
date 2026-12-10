package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ai.FreeLlmApiClient
import com.example.ai.FreeLlmConfig
import com.example.ai.IntegrationsPreferencesStore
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
    fun `unified ai precompiles all 49 FreeLLMAPI providers by default with zero Firebase`() = runTest {
        val defaultCfg = FreeLlmConfig()
        assertEquals(49, defaultCfg.inAppProviders.size)
        assertTrue(defaultCfg.isFreeLlmConfigured)
        assertTrue(defaultCfg.readyInAppProviders.isNotEmpty())

        val engine = com.example.ai.UnifiedAiEngine()
        assertTrue(engine.telemetry.value.lastProviderLabel.contains("FreeLLMAPI"))

        // When all providers are explicitly cleared and offline, returns clean Italian FreeLLMAPI error without Firebase
        engine.updateConfig(FreeLlmConfig(baseUrl = "", apiKey = "", inAppProviders = emptyList()))
        val res = engine.generateStructuredJson(
            systemPrompt = "Test",
            userPrompt = "Ciao"
        )
        assertTrue(res.isFailure)
        val msg = res.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected Italian FreeLLMAPI message, got: $msg", msg.contains("FreeLLMAPI"))
        assertTrue("Must never reference Firebase, got: $msg", !msg.contains("Firebase", ignoreCase = true))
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
}
