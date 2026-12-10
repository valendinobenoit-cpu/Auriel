package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.IntegrationsPreferencesStore
import com.example.ai.UnifiedAiEngine
import com.example.background.AurelNotificationListenerService
import com.example.data.ButlerRepository
import com.example.data.EmployeeRepository
import com.example.data.MarkCrmRepository
import com.example.data.local.AppDatabase
import com.example.employee.AutopilotEngine
import com.example.employee.PresentationStudioEngine
import com.example.employee.SafFolderOrganizer
import com.example.model.CapturedInboxItem
import com.example.model.InboxChannel
import com.example.model.MarkCompanyLead
import com.example.network.LiveIntelRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class InboxStudioAndAutopilotTest {

    @Test
    fun `notification package classifier identifies email and messaging apps accurately`() {
        assertEquals(
            InboxChannel.EMAIL,
            AurelNotificationListenerService.classifyPackageChannel("com.google.android.gm", "Marco", "Preventivo allegato")
        )
        assertEquals(
            InboxChannel.MESSAGE,
            AurelNotificationListenerService.classifyPackageChannel("com.whatsapp", "Giulia", "Ci vediamo alle 16")
        )
        assertEquals(
            InboxChannel.MESSAGE,
            AurelNotificationListenerService.classifyPackageChannel("org.telegram.messenger", "Luca", "Ok perfetto")
        )
        assertEquals(
            InboxChannel.WORK_ALERT,
            AurelNotificationListenerService.classifyPackageChannel("com.custom.erp", "Avviso", "Nuova fattura scadenza oggi")
        )
    }

    @Test
    fun `saf folder organizer classifies file names and mime types into dedicated subfolders`() {
        assertEquals("01_Fatture_Ricevute", SafFolderOrganizer.classifyFolderForFile("Fattura_2026_01.pdf", "application/pdf"))
        assertEquals("02_Contratti_Accordi", SafFolderOrganizer.classifyFolderForFile("Contratto_Collaborazione.pdf", "application/pdf"))
        assertEquals("03_Presentazioni_Preventivi", SafFolderOrganizer.classifyFolderForFile("Deck_Lancio.pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation"))
        assertEquals("05_Media_Video", SafFolderOrganizer.classifyFolderForFile("clip_promo.mp4", "video/mp4"))
        assertEquals("04_Testi_Email", SafFolderOrganizer.classifyFolderForFile("note_riunione.txt", "text/plain"))
    }

    @Test
    fun `presentation studio writes valid openxml pptx zip and pdf deck`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val slides = listOf(
            PresentationStudioEngine.SlideSpec(
                title = "Strategia Q3 AUREL",
                bullets = listOf("Crescita organica +22%", "Automazione flussi posta", "Analisi clienti prioritari"),
                speakerNote = "Introduzione serena"
            ),
            PresentationStudioEngine.SlideSpec(
                title = "Piano Operativo",
                bullets = listOf("Riordino documentale settimanale", "Briefing mattutino correlato"),
                speakerNote = "Chiusura"
            )
        )

        val pptxFile = File(context.cacheDir, "test_deck.pptx")
        val pdfFile = File(context.cacheDir, "test_deck.pdf")
        pptxFile.delete()
        pdfFile.delete()

        PresentationStudioEngine.writeValidPptxFile(pptxFile, slides)
        PresentationStudioEngine.writeWidescreenPdfDeck(pdfFile, slides)

        assertTrue(pptxFile.exists() && pptxFile.length() > 300)
        assertTrue(pdfFile.exists() && pdfFile.length() > 300)

        ZipFile(pptxFile).use { zip ->
            val names = zip.entries().toList().map { it.name }.toSet()
            assertTrue("[Content_Types].xml" in names)
            assertTrue("ppt/presentation.xml" in names)
            assertTrue("ppt/slides/slide1.xml" in names)
            assertTrue("ppt/slides/slide2.xml" in names)
        }
        val header = pdfFile.inputStream().use { ins ->
            val buf = ByteArray(4)
            ins.read(buf)
            String(buf, Charsets.US_ASCII)
        }
        assertEquals("%PDF", header)
    }

    @Test
    fun `room v3 persists captured inbox items and correlated autopilot links them to crm leads`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val uid = "local_user"
            val butlerRepo = ButlerRepository(db)
            val empRepo = EmployeeRepository(db)
            val markRepo = MarkCrmRepository(db)
            butlerRepo.ensureDefaultsInitialized(uid, "Marco")

            markRepo.saveLead(
                uid,
                MarkCompanyLead(
                    userId = uid,
                    companyName = "Novatech",
                    domain = "novatech.it",
                    category = "CLIENT",
                    opportunityScore = 88
                )
            )

            empRepo.saveInboxItem(
                CapturedInboxItem(
                    id = "msg_1",
                    userId = uid,
                    sourceApp = "WhatsApp",
                    packageName = "com.whatsapp",
                    channel = InboxChannel.MESSAGE.name,
                    sender = "Novatech Luca",
                    title = "Novatech Luca",
                    bodyPreview = "Quando ci vediamo per la fattura e la presentazione?",
                    receivedAtEpochMs = System.currentTimeMillis()
                )
            )
            empRepo.saveInboxItem(
                CapturedInboxItem(
                    id = "mail_1",
                    userId = uid,
                    sourceApp = "Gmail",
                    packageName = "com.google.android.gm",
                    channel = InboxChannel.EMAIL.name,
                    sender = "amministrazione@studio.it",
                    title = "Contratto da verificare",
                    bodyPreview = "In allegato il contratto aggiornato.",
                    receivedAtEpochMs = System.currentTimeMillis()
                )
            )

            val saved = empRepo.observeInboxItems(uid).first()
            assertEquals(2, saved.size)

            val report = AutopilotEngine.runCorrelatedCycle(
                context = context,
                userId = uid,
                butlerRepo = butlerRepo,
                employeeRepo = empRepo,
                markRepo = markRepo,
                liveIntel = LiveIntelRepository(),
                prefsStore = IntegrationsPreferencesStore(context),
                unifiedAi = UnifiedAiEngine(),
                forceFolderOrganization = false
            ).getOrThrow()

            assertEquals(2, report.unreadInboxCount)
            assertTrue(report.correlatedActionsCount > 0)
            val suggestions = empRepo.observeProactiveSuggestions(uid).first()
            assertTrue(suggestions.any { it.title.contains("Novatech") || it.title.contains("Email") })

            empRepo.markAllInboxRead(uid)
            val afterRead = empRepo.observeInboxItems(uid).first()
            assertTrue(afterRead.all { it.readByAurel })
        } finally {
            db.close()
        }
    }
}
