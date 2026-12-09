package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.UnifiedAiEngine
import com.example.data.ButlerRepository
import com.example.data.EmployeeRepository
import com.example.data.local.AppDatabase
import com.example.employee.AutonomousEmployeeEngine
import com.example.model.AgendaItem
import com.example.model.AgendaItemType
import com.example.model.ApprovalDecisionStatus
import com.example.model.ApprovalRiskCategory
import com.example.model.AutonomousStep
import com.example.model.AutonomousTask
import com.example.model.AutonomousTaskStatus
import com.example.model.MarkCompanyLead
import com.example.model.MarkDealOffer
import com.example.model.MemoryCategory
import com.example.model.PendingApproval
import com.example.model.SocialPlatform
import com.example.model.SocialPost
import com.example.model.UserEmotion
import com.example.model.VideoProject
import com.example.model.VideoTargetFormat
import com.example.model.VoiceToneStyle
import com.example.model.WorkDocument
import com.example.model.WorkDocumentType
import com.example.model.WorkOverviewReport
import com.example.ui.screens.DashboardScreen
import com.example.ui.theme.AurelTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class AutonomousEmployeeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `room v2 persists autonomous tasks, approvals, kill switch, docs, videos, social and searchable memories`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val uid = "local_user"
            val empRepo = EmployeeRepository(db)
            val butlerRepo = ButlerRepository(db)

            // Searchable central memory with extended work categories
            butlerRepo.addMemory(uid, MemoryCategory.PROJECT, "Lancio campagna autunno con Alpha Tech").getOrThrow()
            butlerRepo.addMemory(uid, MemoryCategory.CLIENT_HISTORY, "Alpha Tech preferisce proposte concise").getOrThrow()
            val hits = butlerRepo.searchMemories(uid, "Alpha Tech")
            assertEquals(2, hits.size)

            // Autonomous task + approval + kill switch
            val taskId = empRepo.saveTask(
                AutonomousTask(
                    userId = uid,
                    goal = "Organizza trasferta Milano",
                    category = "VIAGGI",
                    status = AutonomousTaskStatus.RUNNING.name,
                    steps = listOf(
                        AutonomousStep(0, "Cerca orari treni", "Verifica tratte mattina", requiresApproval = false),
                        AutonomousStep(1, "Acquista biglietto", "Pagamento carta aziendale", requiresApproval = true, riskCategory = ApprovalRiskCategory.PAYMENT)
                    )
                )
            )
            val approvalId = empRepo.enqueueApproval(
                PendingApproval(
                    userId = uid,
                    taskId = taskId,
                    title = "Acquista biglietto",
                    description = "Conferma spesa €98",
                    riskCategory = ApprovalRiskCategory.PAYMENT.name
                )
            )
            empRepo.stopAllActiveTasks(uid)
            val stoppedTask = empRepo.getTaskOnce(uid, taskId)
            assertEquals(AutonomousTaskStatus.STOPPED.name, stoppedTask?.status)

            empRepo.decideApproval(uid, approvalId, approved = true)
            val approvals = empRepo.observeApprovals(uid).first()
            assertEquals(ApprovalDecisionStatus.APPROVED.name, approvals.first().status)

            // Document, Video Project, Social Post
            empRepo.saveDocument(
                WorkDocument(
                    userId = uid,
                    title = "Fattura_2026_09.pdf",
                    docType = WorkDocumentType.INVOICE.name,
                    summary = "Fornitura software",
                    amountEur = 1250.0,
                    needsApproval = true
                )
            )
            empRepo.saveVideoProject(
                VideoProject(
                    userId = uid,
                    title = "clip_demo.mp4",
                    durationMs = 24_000L,
                    targetFormat = VideoTargetFormat.REEL_9_16.name,
                    trimStartMs = 1_000L,
                    trimEndMs = 15_000L,
                    coverTitle = "3 segreti AI"
                )
            )
            empRepo.saveSocialPost(
                SocialPost(
                    userId = uid,
                    platform = SocialPlatform.INSTAGRAM.name,
                    title = "Reel lancio",
                    caption = "Ecco come automatizzare il lavoro.",
                    hashtags = "#ai #produttivita"
                )
            )

            assertEquals(1, empRepo.observeDocuments(uid).first().size)
            assertEquals(1, empRepo.observeVideoProjects(uid).first().size)
            assertEquals(1, empRepo.observeSocialPosts(uid).first().size)
            assertTrue(empRepo.observeAuditLogs(uid).first().isNotEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun `proactive scanner surfaces real pending approvals, imminent agenda, deals and builds report`() {
        val engine = AutonomousEmployeeEngine(UnifiedAiEngine())
        val uid = "local_user"
        val now = System.currentTimeMillis()
        val suggestions = engine.scanForProactiveSuggestions(
            userId = uid,
            agendaItems = listOf(
                AgendaItem(
                    id = "a1",
                    userId = uid,
                    title = "Call con cliente strategico",
                    itemType = AgendaItemType.APPOINTMENT.name,
                    scheduledAtEpochMs = now + 3_600_000L,
                    completed = false
                )
            ),
            deviceEvents = emptyList(),
            pendingApprovals = listOf(
                PendingApproval(id = "p1", userId = uid, title = "Invio contratto partnership")
            ),
            documents = emptyList(),
            leads = listOf(MarkCompanyLead(id = "l1", companyName = "Beta S.r.l.", opportunityScore = 85)),
            deals = listOf(MarkDealOffer(id = "d1", companyName = "Beta S.r.l.", title = "Sponsor Q3", estimatedValueEur = 6000, stage = "PROPOSAL_READY")),
            socialPosts = emptyList(),
            existingActiveSuggestions = emptyList()
        )
        assertTrue(suggestions.size >= 3)
        assertTrue(suggestions.any { it.title.contains("azioni attendono la sua conferma") })
        assertTrue(suggestions.any { it.title.contains("Call con cliente strategico") })
        assertTrue(suggestions.any { it.title.contains("Beta S.r.l.") })

        // Verify emotional tone mapping enums
        assertEquals(VoiceToneStyle.CRISP_EXECUTIVE.name, VoiceToneStyle.fromRaw("CRISP_EXECUTIVE").name)
        assertEquals(UserEmotion.HURRIED.name, UserEmotion.fromRaw("HURRIED").name)

        val report = engine.buildOverviewReport(
            tasks = listOf(AutonomousTask(id = "t1", status = AutonomousTaskStatus.COMPLETED.name)),
            approvals = listOf(PendingApproval(id = "p1", status = ApprovalDecisionStatus.PENDING.name)),
            leads = listOf(MarkCompanyLead(id = "l1", opportunityScore = 88)),
            deals = emptyList(),
            documents = listOf(WorkDocument(id = "doc1", amountEur = 500.0)),
            videos = emptyList(),
            socialPosts = emptyList()
        )
        assertEquals(1, report.completedTasksCount)
        assertEquals(1, report.pendingApprovalsCount)
        assertEquals(500.0, report.invoicesTotalEur, 0.01)
    }

    @Test
    fun `dashboard screen renders autonomous work, approvals, documents and video studio tabs`() {
        composeRule.setContent {
            AurelTheme {
                DashboardScreen(
                    morningBriefing = null,
                    savedBriefings = emptyList(),
                    isGeneratingBriefing = false,
                    isRefreshingIntel = false,
                    agendaItems = emptyList(),
                    deviceEvents = emptyList(),
                    news = emptyList(),
                    weather = null,
                    markets = null,
                    conversations = emptyList(),
                    onGenerateBriefing = {},
                    onSpeakBriefing = {},
                    onRefreshIntel = {},
                    onRefreshDeviceCalendar = {},
                    onAddAgendaItem = { _, _, _, _, _ -> },
                    onToggleAgendaCompleted = { _, _ -> },
                    onDeleteAgendaItem = {},
                    onClearConversations = {},
                    onRunVoiceCommandPrompt = {},
                    workOverview = WorkOverviewReport(completedTasksCount = 2, pendingApprovalsCount = 1),
                    pendingApprovals = listOf(
                        PendingApproval(
                            id = "app1",
                            title = "Invia offerta sponsor Beta S.r.l.",
                            description = "Email commerciale pronta per la spedizione.",
                            riskCategory = ApprovalRiskCategory.BINDING_EMAIL.name,
                            status = ApprovalDecisionStatus.PENDING.name
                        )
                    )
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("dash_tab_autonomous_work").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("start_autonomous_goal_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Invia offerta sponsor Beta S.r.l.").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("dash_tab_documents").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pick_document_button").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("dash_tab_video_social").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pick_video_button").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("dash_tab_audit").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("audit_kill_switch_button").performScrollTo().assertIsDisplayed()
    }
}
