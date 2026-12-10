package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiRoutingMode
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
    fun `wake word parser activates on standalone Aurel and phonetic variants`() {
        val pureAurel = WakeWordParser.extractCommandAfterWakeWord("Aurel")
        assertNotNull(pureAurel)
        assertNull(pureAurel?.inlineCommand)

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
                routingMode = AiRoutingMode.FREELMMAPI_ONLY,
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
        assertEquals(AiRoutingMode.FREELMMAPI_ONLY, loadedAi.routingMode)
        assertTrue(loadedAi.isFreeLlmConfigured)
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
    fun `unified ai returns clear italian FreeLLMAPI guidance when FirebaseApp is uninitialized`() = runTest {
        com.google.firebase.FirebaseApp.clearInstancesForTest()
        val engine = com.example.ai.UnifiedAiEngine()
        assertEquals("FreeLLMAPI da configurare", engine.telemetry.value.lastProviderLabel)

        val res = engine.generateStructuredJson(
            systemPrompt = "Test",
            userPrompt = "Ciao",
            firebaseSchema = com.google.firebase.ai.type.Schema.obj(
                properties = mapOf("spokenReply" to com.google.firebase.ai.type.Schema.string())
            )
        )
        assertTrue(res.isFailure)
        val msg = res.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected Italian FreeLLMAPI prompt, got: $msg", msg.contains("FreeLLMAPI"))
        assertTrue("Must never leak raw FirebaseApp error, got: $msg", !msg.contains("FirebaseApp"))
    }
}
