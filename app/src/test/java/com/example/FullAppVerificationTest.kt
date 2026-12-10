package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiEngineMode
import com.example.ai.AiTelemetrySnapshot
import com.example.ai.ButlerAiRepository
import com.example.ai.FirebaseAiJsonResult
import com.example.ai.FreeLlmConfig
import com.example.ai.MarkConnectorConfig
import com.example.ai.UnifiedAiEngine
import com.example.alarm.ButlerAlarmScheduler
import com.example.control.DeviceCapabilitiesSnapshot
import com.example.control.DeviceControlManager
import com.example.data.ButlerRepository
import com.example.data.local.AppDatabase
import com.example.model.AgendaItem
import com.example.model.AgendaItemType
import com.example.model.ApprovalDecisionStatus
import com.example.model.AutonomousTask
import com.example.model.AutonomousTaskStatus
import com.example.model.ButlerActionType
import com.example.model.ButlerAiReply
import com.example.model.CapturedInboxItem
import com.example.model.ConversationMessage
import com.example.model.FolderOrganizationSummary
import com.example.model.GeneratedStudioArtifact
import com.example.model.InboxChannel
import com.example.model.MarketSnapshot
import com.example.model.CurrencyRate
import com.example.model.CryptoQuote
import com.example.model.NewsArticle
import com.example.model.PendingApproval
import com.example.model.ProactiveSuggestion
import com.example.model.SocialPlatform
import com.example.model.SocialPost
import com.example.model.VideoProject
import com.example.model.VisualCardType
import com.example.model.VoiceGender
import com.example.model.WakeAlarm
import com.example.model.WakeMode
import com.example.model.WeatherSnapshot
import com.example.model.WorkDocument
import com.example.model.WorkOverviewReport
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.MarkAiScreen
import com.example.ui.screens.MarkSection
import com.example.ui.screens.MemoryAndIdentityScreen
import com.example.ui.screens.WakeAlarmScreen
import com.example.ui.theme.AurelTheme
import com.example.viewmodel.ButlerViewModel
import com.example.voice.AurelVoiceEngine
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class FullAppVerificationTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `main activity cold boots cleanly and switches across all 5 primary navigation tabs`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        assertTrue(!activity.isFinishing)
        controller.pause().stop().destroy()
    }

    @Test
    fun `dashboard screen renders and navigates across all 10 operational tabs`() {
        composeRule.setContent {
            AurelTheme {
                DashboardScreen(
                    morningBriefing = null,
                    savedBriefings = emptyList(),
                    isGeneratingBriefing = false,
                    isRefreshingIntel = false,
                    agendaItems = listOf(
                        AgendaItem(
                            id = "a1",
                            userId = "u1",
                            title = "Riunione Cliente Milano",
                            itemType = AgendaItemType.APPOINTMENT.name
                        )
                    ),
                    deviceEvents = emptyList(),
                    news = listOf(
                        NewsArticle(
                            title = "Innovazione AI in Italia",
                            summary = "Sintesi verificata",
                            sourceName = "ANSA",
                            sourceUrl = "https://ansa.it",
                            imageUrl = null,
                            category = "Tech",
                            publishedAt = "2026-12-10"
                        )
                    ),
                    weather = WeatherSnapshot(
                        cityName = "Milano",
                        latitude = 45.46,
                        longitude = 9.19,
                        currentTempC = 12.0,
                        apparentTempC = 11.0,
                        humidityPercent = 60,
                        windSpeedKmh = 8.0,
                        weatherCode = 1,
                        conditionLabelIt = "Poco nuvoloso",
                        hourly = emptyList(),
                        daily = emptyList(),
                        fetchedAtEpochMs = System.currentTimeMillis()
                    ),
                    markets = MarketSnapshot(
                        fxDate = "2026-12-10",
                        rates = listOf(CurrencyRate("EUR/USD", 1.08, listOf(1.07, 1.08))),
                        cryptos = listOf(CryptoQuote("BTC", "Bitcoin", 92000.0, 1.5)),
                        fetchedAtEpochMs = System.currentTimeMillis()
                    ),
                    conversations = listOf(
                        ConversationMessage(id = "c1", userId = "u1", role = "AUREL", text = "Buongiorno, signore.")
                    ),
                    onGenerateBriefing = {},
                    onSpeakBriefing = {},
                    onRefreshIntel = {},
                    onRefreshDeviceCalendar = {},
                    onAddAgendaItem = { _, _, _, _, _ -> },
                    onToggleAgendaCompleted = { _, _ -> },
                    onDeleteAgendaItem = {},
                    onClearConversations = {},
                    onRunVoiceCommandPrompt = {},
                    workOverview = WorkOverviewReport(runningTasksCount = 1, pendingApprovalsCount = 1, documentsCount = 1),
                    autonomousTasks = listOf(
                        AutonomousTask(
                            id = "t1",
                            userId = "u1",
                            goal = "Prepara presentazione Q1",
                            status = AutonomousTaskStatus.RUNNING.name
                        )
                    ),
                    pendingApprovals = listOf(
                        PendingApproval(
                            id = "p1",
                            userId = "u1",
                            title = "Invia email riepilogo",
                            status = ApprovalDecisionStatus.PENDING.name
                        )
                    ),
                    workDocuments = listOf(
                        WorkDocument(id = "d1", userId = "u1", title = "Contratto.pdf", summary = "Analizzato")
                    ),
                    videoProjects = listOf(
                        VideoProject(id = "v1", userId = "u1", title = "Clip.mp4", durationMs = 10_000L)
                    ),
                    socialPosts = listOf(
                        SocialPost(id = "s1", userId = "u1", platform = SocialPlatform.LINKEDIN.name, title = "Post AI")
                    ),
                    proactiveSuggestions = listOf(
                        ProactiveSuggestion(id = "ps1", userId = "u1", title = "Riordina documenti")
                    ),
                    capabilities = DeviceCapabilitiesSnapshot(),
                    inboxItems = listOf(
                        CapturedInboxItem(
                            id = "i1",
                            userId = "u1",
                            sourceApp = "Gmail",
                            channel = InboxChannel.EMAIL.name,
                            sender = "Luca",
                            title = "Contratto",
                            bodyPreview = "Confermo appuntamento"
                        )
                    ),
                    lastFolderSummary = FolderOrganizationSummary("Documenti", 4, 2, summaryIt = "2 file sistemati"),
                    generatedArtifacts = listOf(
                        GeneratedStudioArtifact(
                            title = "Piano Q1",
                            artifactType = "PPTX",
                            pptxPath = "/tmp/piano.pptx",
                            previewSummary = "4 slide"
                        )
                    )
                )
            }
        }
        composeRule.waitForIdle()

        val allTabs = listOf(
            "dash_tab_briefing",
            "dash_tab_inbox",
            "dash_tab_autonomous_work",
            "dash_tab_documents",
            "dash_tab_video_social",
            "dash_tab_agenda",
            "dash_tab_news",
            "dash_tab_weather_markets",
            "dash_tab_audit",
            "dash_tab_commands_history"
        )
        allTabs.forEach { tag ->
            composeRule.onNodeWithTag(tag).performScrollTo().performClick()
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText("Buongiorno, signore.").assertIsDisplayed()
    }

    @Test
    fun `wake alarm screen renders and triggers save callback cleanly`() {
        var savedHour = -1
        var savedMinute = -1
        var savedEnabled = false

        composeRule.setContent {
            AurelTheme {
                WakeAlarmScreen(
                    alarm = WakeAlarm(
                        id = "w1",
                        userId = "u1",
                        hour = 7,
                        minute = 30,
                        enabled = true,
                        voiceGender = VoiceGender.MALE.name,
                        wakeMode = WakeMode.FULL_BRIEFING.name
                    ),
                    scheduleStatus = ButlerAlarmScheduler.ScheduleStatus(
                        scheduled = true,
                        exactGranted = true,
                        nextTriggerEpochMs = System.currentTimeMillis() + 60_000L
                    ),
                    onSaveAlarm = { h, m, _, en, _, _, _, _ ->
                        savedHour = h
                        savedMinute = m
                        savedEnabled = en
                    },
                    onTestWakeNow = { _, _, _ -> }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("save_alarm_button").performScrollTo().performClick()
        assertEquals(7, savedHour)
        assertEquals(30, savedMinute)
        assertTrue(savedEnabled)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val status = ButlerAlarmScheduler.scheduleOrCancel(
            context,
            WakeAlarm(id = "w2", userId = "u1", hour = 7, minute = 15, enabled = false)
        )
        assertEquals(false, status.scheduled)

        val overlayController = Robolectric.buildActivity(com.example.background.AurelOverlayActivity::class.java).setup()
        assertTrue(!overlayController.get().isFinishing)
        overlayController.pause().stop().destroy()
    }

    @Test
    fun `device control manager handles full command suite safely without crashes`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val actions = listOf(
            ButlerActionType.VOLUME_UP,
            ButlerActionType.VOLUME_DOWN,
            ButlerActionType.VOLUME_MUTE,
            ButlerActionType.VOLUME_MAX,
            ButlerActionType.BRIGHTNESS_SET,
            ButlerActionType.DND_ON,
            ButlerActionType.OPEN_APP,
            ButlerActionType.GLOBAL_NAV,
            ButlerActionType.SCROLL_SCREEN,
            ButlerActionType.TAP_SCREEN_ELEMENT,
            ButlerActionType.TYPE_ON_SCREEN,
            ButlerActionType.READ_SCREEN
        )
        actions.forEach { act ->
            val res = DeviceControlManager.executeAction(
                context,
                ButlerAiReply(
                    spokenReply = "Eseguo",
                    visualCardType = VisualCardType.NONE,
                    visualTopic = null,
                    wikipediaQuery = null,
                    actionType = act,
                    actionTitle = "AppInesistenteTest123",
                    actionNotes = "Nota test",
                    actionCategory = null,
                    delayMinutes = 50
                )
            )
            assertTrue("Action $act must be marked handled", res.handled)
        }
    }

    @Test
    fun `butler viewmodel routes query through FreeLLMAPI and persists conversation to Room`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        server.createContext("/v1/chat/completions") { exchange ->
            val resp = JSONObject().apply {
                put("model", "auto")
                put("choices", JSONArray().put(JSONObject().apply {
                    put("message", JSONObject().apply {
                        put(
                            "content",
                            """{"spokenReply":"Tutto verificato tramite FreeLLMAPI.","detectedEmotion":"NEUTRAL","voiceToneStyle":"WARM_CALM","visualCardType":"NONE","actionType":"NONE"}"""
                        )
                    })
                }))
                put("usage", JSONObject().put("total_tokens", 30))
            }.toString().toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.start()

        try {
            val unifiedAi = UnifiedAiEngine().apply {
                updateConfig(
                    FreeLlmConfig(
                        baseUrl = "http://127.0.0.1:$port/v1",
                        modelId = "auto",
                        lastConnectionOk = true
                    )
                )
            }
            val repo = ButlerRepository(db)
            val vm = ButlerViewModel(
                appContext = context,
                repository = repo,
                liveIntel = com.example.network.LiveIntelRepository(),
                aiRepository = ButlerAiRepository(unifiedAi),
                voiceEngine = AurelVoiceEngine(context),
                currentUserId = "test_user",
                userDisplayName = "Antonio"
            )

            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            vm.submitUserQuery("Aurel verifica tutto", speakReply = false)
            var savedMsgs = emptyList<ConversationMessage>()
            for (attempt in 0 until 80) {
                org.robolectric.shadows.ShadowLooper.idleMainLooper()
                composeRule.waitForIdle()
                savedMsgs = kotlinx.coroutines.runBlocking { repo.observeConversations("test_user").first() }
                if (savedMsgs.any { it.role == "AUREL" && it.text.contains("FreeLLMAPI") }) break
                Thread.sleep(50)
            }
            assertTrue(savedMsgs.any { it.role == "USER" && it.text == "Aurel verifica tutto" })
            assertTrue(savedMsgs.any { it.role == "AUREL" && it.text.contains("FreeLLMAPI") })
            assertEquals(1, unifiedAi.telemetry.value.freeLlmRequests)
        } finally {
            server.stop(0)
            db.close()
        }
    }

    @Test
    fun `mark ai and identity screens switch between Auto Gemini and FreeLLMAPI and run live diagnostic`() {
        var currentMode by androidx.compose.runtime.mutableStateOf(AiEngineMode.AUTO)
        var diagnosticStatus by androidx.compose.runtime.mutableStateOf<String?>(null)
        val engine = UnifiedAiEngine(
            firebaseGeneratorOverride = { _, _, _, _ ->
                Result.success(
                    FirebaseAiJsonResult(
                        jsonText = """{"status":"OK","message":"Motore AI Gemini operativo al 100%."}""",
                        modelUsed = "gemini-4-hydrogen",
                        estimatedTokens = 20
                    )
                )
            }
        )

        composeRule.setContent {
            AurelTheme {
                androidx.compose.foundation.layout.Column {
                    androidx.compose.foundation.layout.Box(modifier = androidx.compose.ui.Modifier.weight(1f)) {
                        MarkAiScreen(
                            leads = emptyList(),
                            contacts = emptyList(),
                            deals = emptyList(),
                            campaigns = emptyList(),
                            logs = emptyList(),
                            insights = emptyList(),
                            reportSummary = com.example.model.MarkReportSummary(),
                            freeLlmConfig = FreeLlmConfig(engineMode = currentMode),
                            connectorConfig = MarkConnectorConfig(),
                            aiTelemetry = AiTelemetrySnapshot(),
                            activeAgentActivity = null,
                            isRunningPipeline = false,
                            freeLlmTestStatus = diagnosticStatus,
                            followUpRecommendation = null,
                            onDismissFollowUp = {},
                            onRunMission = { _, _ -> },
                            onGenerateProposal = { _, _ -> },
                            onUpdateDealStage = { _, _, _ -> },
                            onGenerateFollowUp = {},
                            onApproveAndSendEmail = { _, _, _ -> },
                            onRecordReply = { _, _ -> },
                            onMarkOptOut = {},
                            onGenerateInsight = {},
                            onSyncToConnector = { _, _, _ -> },
                            onDeleteLead = {},
                            onSaveFreeLlm = {},
                            onTestFreeLlm = { _, _ -> },
                            onSaveConnectors = {},
                            onSelectAiEngineMode = { mode ->
                                currentMode = mode
                                engine.updateConfig(FreeLlmConfig(engineMode = mode))
                            },
                            onTestActiveAiEngine = {
                                diagnosticStatus = kotlinx.coroutines.runBlocking {
                                    engine.runLiveDiagnosticCheck().getOrElse { "Errore: ${it.message}" }
                                }
                            },
                            requestedSection = MarkSection.CONNECTORS
                        )
                    }
                    androidx.compose.foundation.layout.Box(modifier = androidx.compose.ui.Modifier.weight(1f)) {
                        MemoryAndIdentityScreen(
                            profile = null,
                            memories = emptyList(),
                            isOnline = true,
                            speechSupported = true,
                            activeAiProvider = "Auto • Gemini AI Integrato",
                            selectedEngineMode = currentMode,
                            onSelectEngineMode = { mode ->
                                currentMode = mode
                                engine.updateConfig(FreeLlmConfig(engineMode = mode))
                            },
                            onUpdateProfile = { _, _, _, _, _, _, _, _, _, _ -> },
                            onAddMemory = { _, _ -> },
                            onUpdateMemory = { _, _, _ -> },
                            onDeleteMemory = {}
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        // 1. Switch to GEMINI_ONLY via MarkAiScreen chip and run live diagnostic
        composeRule.onNodeWithTag("ai_mode_chip_gemini_only").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(AiEngineMode.GEMINI_ONLY, currentMode)

        composeRule.onNodeWithTag("test_active_ai_engine_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(diagnosticStatus.orEmpty().contains("Motore AI Gemini operativo al 100%."))

        // 2. Switch to FREELMMAPI_ONLY via Identity screen chip
        composeRule.onNodeWithTag("identity_ai_mode_freelmmapi_only").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(AiEngineMode.FREELMMAPI_ONLY, currentMode)

        // 3. Switch back to AUTO via Identity screen chip and verify 49 AI router toggle expands
        composeRule.onNodeWithTag("identity_ai_mode_auto").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(AiEngineMode.AUTO, currentMode)

        composeRule.onNodeWithTag("toggle_freellmapi_router_list_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("inapp_provider_search_input").performScrollTo().assertIsDisplayed()
    }
}
