package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiTelemetrySnapshot
import com.example.ai.FreeLlmConfig
import com.example.ai.MarkConnectorConfig
import com.example.control.DeviceControlManager
import com.example.data.ButlerRepository
import com.example.data.MarkCrmRepository
import com.example.data.local.AppDatabase
import com.example.model.ButlerActionType
import com.example.model.ButlerAiReply
import com.example.model.ButlerCoreState
import com.example.model.ButlerProfile
import com.example.model.ButlerVisualStage
import com.example.model.DealStage
import com.example.model.LeadCategory
import com.example.model.MarkCompanyLead
import com.example.model.MarkDealOffer
import com.example.model.MarkReportSummary
import com.example.model.MemoryCategory
import com.example.model.VisualCardType
import com.example.ui.screens.AurelCoreScreen
import com.example.ui.screens.MarkAiScreen
import com.example.ui.screens.MemoryAndIdentityScreen
import com.example.ui.theme.AurelTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExampleRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `read app name string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("AI Butler", appName)
    }

    @Test
    fun `aurel core screen renders VisionOS core branding and dynamic island`() {
        composeRule.setContent {
            AurelTheme {
                AurelCoreScreen(
                    profile = ButlerProfile(userId = "u1", butlerId = "AUR-101-2020-IT", userHonorific = "signore"),
                    coreState = ButlerCoreState.IDLE,
                    audioLevel = 0f,
                    partialTranscript = "",
                    voiceError = null,
                    weather = null,
                    news = emptyList(),
                    markets = null,
                    agendaItems = emptyList(),
                    conversations = emptyList(),
                    visualStage = ButlerVisualStage(),
                    morningBriefing = null,
                    isOnline = true,
                    canReplaySpeech = false,
                    activeAiProvider = "FreeLLMAPI (49 AI)",
                    markAgentActivity = null,
                    onMicClick = {},
                    onInterruptClick = {},
                    onReplayClick = {},
                    onToggleWakeWord = { _, _ -> },
                    onSubmitTextQuery = {},
                    onGenerateBriefing = {},
                    onDismissVisualStage = {},
                    onOpenBriefingTab = {},
                    onOpenIdentitySettings = {},
                    onSyncWeatherLocation = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("aurel_dynamic_island").assertIsDisplayed()
        composeRule.onNodeWithTag("aurel_core_orb").assertIsDisplayed()
        composeRule.onNodeWithTag("always_on_quick_pill").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("power_assistant_quick_pill").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("AUREL").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Il tuo maggiordomo personale").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("\"Al tuo servizio\"").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `aurel core screen renders EXECUTING state on particle orb and dynamic island`() {
        composeRule.setContent {
            AurelTheme {
                AurelCoreScreen(
                    profile = ButlerProfile(userId = "u1", butlerId = "AUR-101-2020-IT", userHonorific = "signore"),
                    coreState = ButlerCoreState.EXECUTING,
                    audioLevel = 0.65f,
                    partialTranscript = "",
                    voiceError = null,
                    weather = null,
                    news = emptyList(),
                    markets = null,
                    agendaItems = emptyList(),
                    conversations = emptyList(),
                    visualStage = ButlerVisualStage(),
                    morningBriefing = null,
                    isOnline = true,
                    canReplaySpeech = false,
                    activeAiProvider = "FreeLLMAPI (49 AI)",
                    markAgentActivity = "Sales Agent",
                    onMicClick = {},
                    onInterruptClick = {},
                    onReplayClick = {},
                    onToggleWakeWord = { _, _ -> },
                    onSubmitTextQuery = {},
                    onGenerateBriefing = {},
                    onDismissVisualStage = {},
                    onOpenBriefingTab = {},
                    onOpenIdentitySettings = {},
                    onSyncWeatherLocation = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("aurel_dynamic_island").assertIsDisplayed()
        composeRule.onNodeWithTag("aurel_core_orb").assertIsDisplayed()
        composeRule.onNodeWithText("MARK AI • Sales Agent").assertIsDisplayed()
        composeRule.onNodeWithText("Esecuzione autonoma in corso...").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `mark ai screen renders mission control KPIs and 7-agent controls`() {
        composeRule.setContent {
            AurelTheme {
                MarkAiScreen(
                    leads = listOf(
                        MarkCompanyLead(
                            id = "l1",
                            userId = "u1",
                            companyName = "Azienda Test S.r.l.",
                            domain = "aziendatest.it",
                            websiteUrl = "https://aziendatest.it",
                            category = "SPONSOR",
                            industry = "Tech",
                            opportunityScore = 85,
                            compatibilityScore = 82,
                            estimatedValueEur = 5000,
                            summary = "Dati reali verificati."
                        )
                    ),
                    contacts = emptyList(),
                    deals = emptyList(),
                    campaigns = emptyList(),
                    logs = emptyList(),
                    insights = emptyList(),
                    reportSummary = MarkReportSummary(
                        totalOpportunities = 1,
                        potentialSponsors = 1,
                        potentialRevenueEur = 5000,
                        averageOpportunityScore = 85
                    ),
                    freeLlmConfig = FreeLlmConfig(),
                    connectorConfig = MarkConnectorConfig(),
                    aiTelemetry = AiTelemetrySnapshot(),
                    activeAgentActivity = null,
                    isRunningPipeline = false,
                    freeLlmTestStatus = null,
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
                    onSaveConnectors = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("MARK AI • Sales & CRM").assertIsDisplayed()
        composeRule.onNodeWithTag("launch_mark_mission_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Azienda Test S.r.l.").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `identity screen shows local storage status without google sign out button`() {
        composeRule.setContent {
            AurelTheme {
                MemoryAndIdentityScreen(
                    profile = ButlerProfile(userId = "local_user", butlerId = "AUR-101-2020-IT"),
                    memories = emptyList(),
                    isOnline = true,
                    speechSupported = true,
                    onUpdateProfile = { _, _, _, _, _, _, _, _, _, _ -> },
                    onAddMemory = { _, _ -> },
                    onUpdateMemory = { _, _, _ -> },
                    onDeleteMemory = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("identity_lazy_column")
            .performScrollToNode(hasText("Sempre Attivo & Controllo Dispositivo"))
        composeRule.onNodeWithText("Sempre Attivo & Controllo Dispositivo").assertIsDisplayed()
        composeRule.onNodeWithTag("toggle_always_on_switch").assertIsDisplayed()
        composeRule.onNodeWithTag("enable_accessibility_button").assertIsDisplayed()
        composeRule.onNodeWithTag("identity_lazy_column")
            .performScrollToNode(hasText("Locale sul dispositivo (nessun accesso Google richiesto)"))
        composeRule.onNodeWithText("Locale sul dispositivo (nessun accesso Google richiesto)")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("sign_out_button").assertDoesNotExist()
    }

    @Test
    fun `device control manager executes audio actions and flags missing accessibility cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val volResult = DeviceControlManager.executeAction(
            context,
            ButlerAiReply(
                spokenReply = "Alzo il volume.",
                visualCardType = VisualCardType.NONE,
                visualTopic = null,
                wikipediaQuery = null,
                actionType = ButlerActionType.VOLUME_UP,
                actionTitle = null,
                actionNotes = null,
                actionCategory = null,
                delayMinutes = null
            )
        )
        assertTrue(volResult.handled)
        assertTrue(volResult.succeeded)

        val navResult = DeviceControlManager.executeAction(
            context,
            ButlerAiReply(
                spokenReply = "Torno alla home.",
                visualCardType = VisualCardType.NONE,
                visualTopic = null,
                wikipediaQuery = null,
                actionType = ButlerActionType.GLOBAL_NAV,
                actionTitle = "HOME",
                actionNotes = null,
                actionCategory = null,
                delayMinutes = null
            )
        )
        assertTrue(navResult.handled)
        assertEquals(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS, navResult.needsSettingsAction)
    }

    @Test
    fun `room repositories persist aurel defaults and mark crm records locally`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val butlerRepo = ButlerRepository(db)
            val markRepo = MarkCrmRepository(db)
            val uid = "local_user"

            assertTrue(butlerRepo.ensureDefaultsInitialized(uid, "Marco").isSuccess)
            val profile = butlerRepo.observeProfile(uid).first()
            assertNotNull(profile)
            assertEquals("Marco", profile?.userHonorific)
            assertTrue(profile?.butlerId?.startsWith("AUR-") == true)

            assertTrue(butlerRepo.addMemory(uid, MemoryCategory.PREFERENCE, "Briefing alle 7:30").isSuccess)
            val memories = butlerRepo.observeMemories(uid).first()
            assertEquals(1, memories.size)
            assertEquals("Briefing alle 7:30", memories.first().content)

            val leadId = markRepo.saveLead(
                uid,
                MarkCompanyLead(
                    userId = uid,
                    companyName = "Alpha Tech S.r.l.",
                    domain = "alphatech.it",
                    category = LeadCategory.SPONSOR.name,
                    opportunityScore = 88,
                    estimatedValueEur = 12000
                )
            ).getOrThrow()
            val dealId = markRepo.saveDeal(
                uid,
                MarkDealOffer(
                    userId = uid,
                    leadId = leadId,
                    companyName = "Alpha Tech S.r.l.",
                    title = "Sponsor Gold",
                    estimatedValueEur = 12000
                )
            ).getOrThrow()
            assertTrue(markRepo.updateDealStage(uid, dealId, DealStage.WON, humanApproved = true, realizedValueEur = 12000).isSuccess)

            val leads = markRepo.observeLeads(uid).first()
            val deals = markRepo.observeDeals(uid).first()
            assertEquals(1, leads.size)
            assertEquals(DealStage.WON.name, deals.first().stage)
            assertEquals(12000, deals.first().realizedValueEur)
        } finally {
            db.close()
        }
    }

    @Test
    fun `power assist overlay renders strict voice-only UI without text input field`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val voiceEngine = com.example.voice.AurelVoiceEngine(context)
        try {
            composeRule.setContent {
                AurelTheme {
                    com.example.background.AurelFloatingAssistantSheet(
                        voiceEngine = voiceEngine,
                        assistTriggerNonce = 0,
                        fromPowerAssist = true,
                        onOpenFullApp = {},
                        onDismiss = {}
                    )
                }
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("AUREL • Solo Voce").assertIsDisplayed()
            composeRule.onNodeWithText("Tasto Spegnimento • Risposte solo a voce").assertIsDisplayed()
            composeRule.onNodeWithText("Premi per parlare • Risposte solo a voce").assertIsDisplayed()
            composeRule.onNodeWithTag("power_assist_voice_status", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithTag("power_assist_voice_button").assertIsDisplayed()
            composeRule.onNodeWithText("Scriva un comando o domanda...").assertDoesNotExist()
        } finally {
            voiceEngine.release()
        }
    }
}
