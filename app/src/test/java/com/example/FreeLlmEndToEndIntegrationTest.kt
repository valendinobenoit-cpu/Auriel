package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiRoutingMode
import com.example.ai.ButlerAiRepository
import com.example.ai.FreeLlmApiClient
import com.example.ai.FreeLlmConfig
import com.example.ai.MarkMultiAgentEngine
import com.example.ai.UnifiedAiEngine
import com.example.model.DiscoveredWebCompany
import com.example.employee.AutonomousEmployeeEngine
import com.example.employee.PresentationStudioEngine
import com.example.model.ButlerActionType
import com.example.model.DealStage
import com.example.model.LeadCategory
import com.example.model.MarkCompanyLead
import com.example.model.MarkDealOffer
import com.example.model.MarkReportSummary
import com.example.model.SocialPlatform
import com.example.model.VoiceToneStyle
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FreeLlmEndToEndIntegrationTest {

    private lateinit var server: HttpServer
    private var port: Int = 0
    private val capturedRequests = CopyOnWriteArrayList<String>()
    private var returnMalformedOnce = false

    @Before
    fun startMockFreeLlmServer() {
        capturedRequests.clear()
        returnMalformedOnce = false
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        port = server.address.port

        server.createContext("/v1/models") { exchange ->
            val body = """{"object":"list","data":[{"id":"auto"},{"id":"groq/llama-3.3-70b"},{"id":"mistral-large"}]}"""
            val bytes = body.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }

        server.createContext("/v1/chat/completions") { exchange ->
            val reqBody = exchange.requestBody.bufferedReader(Charsets.UTF_8).readText()
            capturedRequests.add(reqBody)

            val reqJson = JSONObject(reqBody)
            val msgs = reqJson.optJSONArray("messages") ?: JSONArray()
            val systemText = msgs.optJSONObject(0)?.optString("content").orEmpty()
            val userText = msgs.optJSONObject(msgs.length() - 1)?.optString("content").orEmpty()

            val assistantContent = when {
                returnMalformedOnce -> {
                    returnMalformedOnce = false
                    "Ecco la risposta senza parentesi graffe solo testo."
                }
                systemText.contains("convertitore JSON") -> {
                    """{"spokenReply":"Risposta riparata in JSON valido.","detectedEmotion":"NEUTRAL","voiceToneStyle":"WARM_CALM","visualCardType":"NONE","actionType":"NONE"}"""
                }
                userText.contains("BRIEFING INTELLIGENTE") -> {
                    """{"greeting":"Buongiorno sereno, signore.","spokenScript":"Ecco il riepilogo della giornata con calma.","sections":[{"number":1,"title":"Data e ora","content":"Oggi 10 Dicembre","epistemicType":"verified_fact"}]}"""
                }
                systemText.contains("Decision & Planning Agent") -> {
                    """{"category":"LAVORO","initialSummary":"Piano pronto","steps":[{"title":"Prepara bozza","detail":"Scrivi testo","requiresApproval":false,"riskCategory":"none"}]}"""
                }
                systemText.contains("Social Media Manager") -> {
                    """{"title":"Lancio AI","caption":"Scopri AUREL su FreeLLMAPI","hashtags":"#ai #aurel","scheduledLabel":"Domani 18:30"}"""
                }
                systemText.contains("designer di presentazioni executive") -> {
                    """{"title":"Piano Strategico","subtitle":"Generato via FreeLLMAPI","slides":[{"heading":"Obiettivi","bullets":["Efficienza","Automazione"],"speakerNote":"Slide 1"}]}"""
                }
                systemText.contains("redattore executive di AUREL") -> {
                    """{"title":"Verbale Operativo","body":"Testo completo preparato via FreeLLMAPI.","summary":"Documento pronto."}"""
                }
                systemText.contains("ANALYST AGENT") -> {
                    """{"industry":"Software AI","category":"SPONSOR","opportunityScore":88,"compatibilityScore":84,"estimatedValueEur":5000,"executiveSummary":"Azienda solida e compatibile.","pricingBenchmarks":"Fascia €4.000-€6.000"}"""
                }
                systemText.contains("SALES AGENT") -> {
                    """{"dealTitle":"Partnership AI 2026","sponsorTier":"Partner Strategico","proposalSummary":"Proposta su misura.","pricingStrategy":"€5.000 una tantum","emailSubject":"Collaborazione 2026","emailDraft":"Gentile team, ecco la nostra proposta."}"""
                }
                systemText.contains("FOLLOW-UP AGENT") -> {
                    """{"followUpSubject":"Re: Collaborazione 2026","followUpDraft":"Un cordiale promemoria.","rationale":"Check gentile dopo 5 giorni."}"""
                }
                systemText.contains("REPORT AGENT") -> {
                    """{"title":"Focus Lead Caldi","recommendation":"Dare priorità ai lead con score > 80."}"""
                }
                else -> {
                    "<think>ragionamento {interno}</think>\n```json\n" +
                        """{"spokenReply":"Certamente, signore. Ho controllato posta e messaggi tramite FreeLLMAPI.","detectedEmotion":"neutral","voiceToneStyle":"warm_calm","visualCardType":"agenda","actionType":"read_inbox","actionTitle":"Posta","actionNotes":null}""" +
                        "\n```"
                }
            }

            val respJson = JSONObject().apply {
                put("id", "chatcmpl-test")
                put("model", "groq/llama-3.3-70b")
                put("choices", JSONArray().put(JSONObject().apply {
                    put("index", 0)
                    put("message", JSONObject().apply {
                        put("role", "assistant")
                        put("content", assistantContent)
                    })
                }))
                put("usage", JSONObject().put("total_tokens", 120))
            }.toString()

            val bytes = respJson.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }

        server.start()
    }

    @After
    fun stopMockFreeLlmServer() {
        server.stop(0)
    }

    @Test
    fun `every AI module routes end-to-end through FreeLLMAPI server without calling Firebase`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val unifiedAi = UnifiedAiEngine()
        val baseUrl = "http://127.0.0.1:$port"

        // 1. Auto-discovery & /v1/models test against live HTTP server
        val discovery = FreeLlmApiClient().discoverLocalServer(port = port)
        assertTrue(discovery.isSuccess)
        val discoveredUrl = discovery.getOrThrow().first
        assertTrue(
            "Expected loopback URL, got $discoveredUrl",
            discoveredUrl in setOf("http://127.0.0.1:$port/v1", "http://localhost:$port/v1")
        )
        assertEquals(listOf("auto", "groq/llama-3.3-70b", "mistral-large"), discovery.getOrThrow().second)

        unifiedAi.updateConfig(
            FreeLlmConfig(
                baseUrl = baseUrl,
                modelId = "auto",
                routingMode = AiRoutingMode.FREELMMAPI_ONLY,
                lastDiscoveredModels = discovery.getOrThrow().second,
                lastConnectionOk = true
            )
        )

        // 2. ButlerAiRepository voice query + briefing
        val butlerAi = ButlerAiRepository(unifiedAi)
        val askRes = butlerAi.askAurel(
            userMessage = "Aurel leggi i miei messaggi",
            profile = null,
            memories = emptyList(),
            agendaItems = emptyList(),
            deviceEvents = emptyList(),
            recentMessages = emptyList(),
            weather = null,
            news = emptyList(),
            markets = null
        )
        assertTrue(askRes.isSuccess)
        val reply = askRes.getOrThrow()
        assertEquals(ButlerActionType.READ_INBOX, reply.actionType)
        assertEquals(VoiceToneStyle.WARM_CALM, reply.voiceToneStyle)

        val briefingRes = butlerAi.generateMorningBriefing(
            profile = null,
            memories = emptyList(),
            agendaItems = emptyList(),
            deviceEvents = emptyList(),
            weather = null,
            news = emptyList(),
            markets = null
        )
        assertTrue(briefingRes.isSuccess)
        assertEquals("Buongiorno sereno, signore.", briefingRes.getOrThrow().greeting)

        // 3. AutonomousEmployeeEngine planGoal & social draft
        val empEngine = AutonomousEmployeeEngine(unifiedAi)
        val planRes = empEngine.planGoal("u1", "Prepara report settimanale", "Contesto test")
        assertTrue(planRes.isSuccess)
        assertEquals(1, planRes.getOrThrow().steps.size)

        val socialRes = empEngine.generateSocialPost("u1", SocialPlatform.LINKEDIN, "AUREL AI", null, "Contesto")
        assertTrue(socialRes.isSuccess)
        assertEquals("Lancio AI", socialRes.getOrThrow().title)

        // 4. PresentationStudioEngine (.pptx + .pdf + .txt)
        val pptxRes = PresentationStudioEngine.createPresentation(context, "Piano Q1", "Contesto", unifiedAi)
        assertTrue(pptxRes.isSuccess)
        val pptxArtifact = pptxRes.getOrThrow()
        val pptxFile = File(requireNotNull(pptxArtifact.pptxPath))
        assertTrue(pptxFile.exists())
        ZipFile(pptxFile).use { zip ->
            assertTrue(zip.getEntry("ppt/presentation.xml") != null)
        }
        pptxArtifact.pdfPath?.let { assertTrue(File(it).exists()) }

        val docRes = PresentationStudioEngine.createWrittenDocument(context, "Verbale Riunione", "Dettagli", unifiedAi)
        assertTrue(docRes.isSuccess)
        val docArtifact = docRes.getOrThrow()
        assertTrue(File(requireNotNull(docArtifact.textPath)).exists())
        docArtifact.pdfPath?.let { assertTrue(File(it).exists()) }

        // 5. All MARK AI agents (Analyst, Sales, Follow-Up, Report)
        val markEngine = MarkMultiAgentEngine(unifiedAi)
        val company = DiscoveredWebCompany(
            companyName = "Acme Srl",
            domain = "acme.it",
            websiteUrl = "https://acme.it",
            pageTitle = "Acme AI",
            metaDescription = "Soluzioni digitali",
            wikiSummary = null,
            publicEmails = listOf("info@acme.it"),
            socialLinks = emptyList(),
            dataSourceUrl = "https://acme.it"
        )
        val analyst = markEngine.runAnalystAgent(company, "Partnership")
        assertTrue(analyst.isSuccess)
        assertEquals(88, analyst.getOrThrow().opportunityScore)

        val lead = MarkCompanyLead(
            userId = "u1",
            companyName = "Acme Srl",
            domain = "acme.it",
            industry = "Software AI",
            category = LeadCategory.SPONSOR.name,
            opportunityScore = 88,
            compatibilityScore = 84,
            estimatedValueEur = 5000,
            summary = "Ottimo match",
            websiteUrl = "https://acme.it"
        )
        val sales = markEngine.runSalesAgent(lead, "AI Sponsorship")
        assertTrue(sales.isSuccess)
        assertEquals("Partnership AI 2026", sales.getOrThrow().dealTitle)

        val deal = MarkDealOffer(
            userId = "u1",
            leadId = lead.id,
            companyName = "Acme Srl",
            title = "Partnership AI 2026",
            sponsorTier = "Partner Strategico",
            estimatedValueEur = 5000,
            stage = DealStage.SENT.name,
            proposalSummary = "Proposta",
            emailSubject = "Collaborazione 2026",
            emailDraft = "Testo"
        )
        assertTrue(markEngine.runFollowUpAgent(deal).isSuccess)
        assertTrue(markEngine.runReportAgent("u1", MarkReportSummary(totalOpportunities = 1)).isSuccess)

        // 6. Automatic JSON repair retry if FreeLLMAPI returns prose once
        returnMalformedOnce = true
        val repairedAsk = butlerAi.askAurel(
            userMessage = "Ciao Aurel",
            profile = null,
            memories = emptyList(),
            agendaItems = emptyList(),
            deviceEvents = emptyList(),
            recentMessages = emptyList(),
            weather = null,
            news = emptyList(),
            markets = null
        )
        assertTrue(repairedAsk.isSuccess)
        assertEquals("Risposta riparata in JSON valido.", repairedAsk.getOrThrow().spokenReply)

        // Verify ALL requests went exclusively to FreeLLMAPI (zero Firebase AI calls)
        val telemetry = unifiedAi.telemetry.value
        assertEquals(0, telemetry.firebaseAiRequests)
        assertEquals(11, telemetry.freeLlmRequests)
        assertTrue(telemetry.lastProviderLabel.contains("FreeLLMAPI"))
        assertTrue(capturedRequests.size >= 12)
    }
}
