package com.example.employee

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.ai.UnifiedAiEngine
import com.example.model.AgendaItem
import com.example.model.ApprovalRiskCategory
import com.example.model.AutonomousStep
import com.example.model.AutonomousTask
import com.example.model.AutonomousTaskStatus
import com.example.model.CapturedInboxItem
import com.example.model.DeviceCalendarEvent
import com.example.model.MarkCompanyLead
import com.example.model.MarkDealOffer
import com.example.model.PendingApproval
import com.example.model.ProactiveCategory
import com.example.model.ProactiveSuggestion
import com.example.model.SocialGrowthAnalysis
import com.example.model.SocialPlatform
import com.example.model.SocialPost
import com.example.model.SocialPostStatus
import com.example.model.SocialScreenSnapshot
import com.example.model.VideoProject
import com.example.model.WorkDocument
import com.example.model.WorkDocumentType
import com.example.model.WorkOverviewReport
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

private const val TAG = "AutonomousEmployee"

class AutonomousEmployeeEngine(
    private val unifiedAi: UnifiedAiEngine
) {
    suspend fun planGoal(
        userId: String,
        goal: String,
        contextSummary: String
    ): Result<AutonomousTask> {
        return try {
            val prompt = """
                L'utente ha affidato ad AURIEL questo obiettivo autonomo:
                "$goal"

                Contesto attuale:
                $contextSummary

                Scomponi l'obiettivo in 3-5 passaggi concreti.
                REGOLE DI SICUREZZA OBBLIGATORIE:
                - Passaggi reversibili e di preparazione (ricerca, bozza email, itinerario, organizzazione agenda, analisi costi, preparazione video/social) -> `requiresApproval = false`, `riskCategory = "NONE"`.
                - Passaggi sensibili (pagamenti/prenotazioni a pagamento, contratti, invio email/proposte commerciali vincolanti, eliminazioni definitive, condivisione dati riservati, pubblicazione ufficiale) -> `requiresApproval = true` con `riskCategory` appropriata.
            """.trimIndent()

            val res = unifiedAi.generateStructuredJson(
                systemPrompt = "Sei il Decision & Planning Agent autonomo di AURIEL. Pianifica con precisione pratica e rispetto assoluto dell'approvazione umana per azioni critiche.",
                userPrompt = prompt,
                maxOutputTokens = 3072,
                jsonExampleHint = """{"category":"LAVORO","initialSummary":"...","steps":[{"title":"...","detail":"...","requiresApproval":false,"riskCategory":"NONE"}]}"""
            ).getOrElse { return Result.failure(it) }

            val obj = JSONObject(res)
            val arr = obj.optJSONArray("steps")
            val parsedSteps = if (arr != null) {
                (0 until arr.length()).mapNotNull { idx ->
                    val item = arr.optJSONObject(idx) ?: return@mapNotNull null
                    val rawRisk = item.optString("riskCategory", "NONE").trim()
                    val risk = if (rawRisk.equals("NONE", ignoreCase = true) || rawRisk.isBlank()) {
                        null
                    } else {
                        ApprovalRiskCategory.fromRaw(rawRisk)
                    }
                    AutonomousStep(
                        index = idx,
                        title = item.optString("title").ifBlank { "Passaggio ${idx + 1}" },
                        detail = item.optString("detail").ifBlank { goal },
                        requiresApproval = item.optBoolean("requiresApproval", risk != null) || risk != null,
                        riskCategory = risk,
                        completed = false
                    )
                }
            } else emptyList()
            val steps = parsedSteps.ifEmpty {
                listOf(
                    AutonomousStep(
                        index = 0,
                        title = "Esecuzione obiettivo",
                        detail = obj.optString("initialSummary").ifBlank { goal },
                        requiresApproval = false,
                        riskCategory = null,
                        completed = false
                    )
                )
            }

            Result.success(
                AutonomousTask(
                    id = UUID.randomUUID().toString(),
                    userId = userId,
                    goal = goal,
                    category = obj.optString("category", "LAVORO"),
                    status = AutonomousTaskStatus.RUNNING.name,
                    steps = steps,
                    currentStepIndex = 0,
                    isReversible = steps.none { it.requiresApproval },
                    resultSummary = obj.optString("initialSummary", ""),
                    createdAtEpochMs = System.currentTimeMillis(),
                    updatedAtEpochMs = System.currentTimeMillis()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Goal planning failed", e)
            Result.failure(e)
        }
    }

    suspend fun generateStepDeliverable(
        goal: String,
        step: AutonomousStep,
        contextSummary: String
    ): String {
        val prompt = """
            Obiettivo generale: $goal
            Passaggio da preparare ora: ${step.title} — ${step.detail}
            Contesto reale:
            $contextSummary

            Produci il contenuto operativo pronto (bozza, schema, piano, preventivo o riepilogo) in italiano chiaro e concreto.
        """.trimIndent()
        val res = unifiedAi.generateStructuredJson(
            systemPrompt = "Sei il modulo operativo di AURIEL. Produci output pratici, concreti e pronti all'uso.",
            userPrompt = prompt,
            maxOutputTokens = 2048,
            jsonExampleHint = """{"deliverable":"..."}"""
        )
        return res.getOrNull()?.let { raw ->
            runCatching { JSONObject(raw).optString("deliverable") }.getOrNull()
        }?.takeIf { it.isNotBlank() } ?: "Preparato passaggio: ${step.title}. ${step.detail}"
    }

    suspend fun generateSocialPost(
        userId: String,
        platform: SocialPlatform,
        topic: String,
        videoProject: VideoProject?,
        unifiedContext: String
    ): Result<SocialPost> {
        return try {
            val videoNote = videoProject?.let {
                "Video collegato: ${it.title} (${it.durationMs / 1000}s). Hook: ${it.hookSuggestion}. Copertina: ${it.coverTitle}."
            } ?: "Nessun video collegato: post testuale o carosello."
            val prompt = """
                Genera un contenuto social pronto per ${platform.labelIt}.
                Tema: $topic
                $videoNote
                Contesto progetto/brand:
                $unifiedContext
            """.trimIndent()

            val raw = unifiedAi.generateStructuredJson(
                systemPrompt = "Sei il Social Media Manager di AURIEL. Scrivi copy autentici, mai banali o ripetitivi.",
                userPrompt = prompt,
                maxOutputTokens = 2048,
                jsonExampleHint = """{"title":"...","caption":"...","hashtags":"#ai #business","scheduledLabel":"Domani 18:30"}"""
            ).getOrElse { return Result.failure(it) }

            val obj = JSONObject(raw)
            Result.success(
                SocialPost(
                    id = UUID.randomUUID().toString(),
                    userId = userId,
                    platform = platform.name,
                    title = obj.optString("title", topic),
                    caption = obj.optString("caption"),
                    hashtags = obj.optString("hashtags"),
                    videoProjectId = videoProject?.id,
                    scheduledLabel = obj.optString("scheduledLabel", "Prossimo slot ottimale"),
                    status = SocialPostStatus.AWAITING_APPROVAL.name,
                    performanceNotes = "Richiede ok umano prima della condivisione o pubblicazione",
                    createdAtEpochMs = System.currentTimeMillis()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun shareSocialPostViaIntent(context: Context, post: SocialPost): Boolean {
        return try {
            val fullText = buildString {
                append(post.caption.trim())
                if (post.hashtags.isNotBlank()) {
                    append("\n\n")
                    append(post.hashtags.trim())
                }
            }
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, post.title)
                putExtra(Intent.EXTRA_TEXT, fullText)
            }
            val chooser = Intent.createChooser(intent, "Pubblica su ${SocialPlatform.fromRaw(post.platform).labelIt}").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun analyzeSocialSituation(
        platformFilter: SocialPlatform? = null,
        socialSnapshots: List<SocialScreenSnapshot>,
        socialInboxItems: List<CapturedInboxItem>,
        socialPosts: List<SocialPost>,
        unifiedContext: String
    ): Result<SocialGrowthAnalysis> {
        val targetSnapshots = if (platformFilter != null) {
            socialSnapshots.filter {
                it.platformLabel.contains(platformFilter.labelIt, ignoreCase = true) ||
                    it.platformLabel.contains(platformFilter.name, ignoreCase = true)
            }.ifEmpty { socialSnapshots }
        } else {
            socialSnapshots
        }

        val targetInbox = if (platformFilter != null) {
            socialInboxItems.filter {
                it.sourceApp.contains(platformFilter.labelIt, ignoreCase = true) ||
                    it.packageName.contains(platformFilter.name, ignoreCase = true)
            }.ifEmpty { socialInboxItems }
        } else {
            socialInboxItems
        }

        val targetPosts = if (platformFilter != null) {
            socialPosts.filter { it.platform.equals(platformFilter.name, ignoreCase = true) }.ifEmpty { socialPosts }
        } else {
            socialPosts
        }

        if (targetSnapshots.isEmpty() && targetInbox.isEmpty() && targetPosts.isEmpty()) {
            return Result.failure(
                IllegalStateException(
                    "Nessun dato social acquisito finora: attivi Accessibilità e apra Instagram, TikTok, Facebook, LinkedIn o YouTube per analizzare il profilo reale."
                )
            )
        }

        return try {
            val realDataSummary = buildString {
                if (targetSnapshots.isNotEmpty()) {
                    appendLine("SCHERMATE SOCIAL REALI LETTE SUL DISPOSITIVO (${targetSnapshots.size}):")
                    targetSnapshots.take(6).forEach { snap ->
                        appendLine("- Piattaforma: ${snap.platformLabel}")
                        if (snap.detectedMetricsHint.isNotBlank()) {
                            appendLine("  Metriche rilevate: ${snap.detectedMetricsHint}")
                        }
                        appendLine("  Contenuto letto: ${snap.summaryText.take(1200)}")
                    }
                }
                if (targetInbox.isNotEmpty()) {
                    appendLine("\nNOTIFICHE & INTERAZIONI SOCIAL REALI (${targetInbox.size}):")
                    targetInbox.take(10).forEach { msg ->
                        appendLine("- [${msg.sourceApp}] ${msg.sender}: ${msg.title} — ${msg.bodyPreview.take(120)}")
                    }
                }
                if (targetPosts.isNotEmpty()) {
                    appendLine("\nBOZZE E POST IN PIANO EDITORIALE (${targetPosts.size}):")
                    targetPosts.take(6).forEach { p ->
                        appendLine("- [${SocialPlatform.fromRaw(p.platform).labelIt} | ${p.status}] ${p.title}: ${p.caption.take(140)}")
                    }
                }
            }.trimIndent()

            val targetLabel = platformFilter?.labelIt
                ?: targetSnapshots.firstOrNull()?.platformLabel
                ?: "Account Social"

            val userPrompt = """
                Analizza la situazione reale di crescita dell'account social "$targetLabel" dell'utente e fornisci miglioramenti pratici e subito attuabili.
                IMPORTANTE: basati SOLO sui dati reali acquisiti qui sotto; se una metrica non è presente sullo schermo acquisito, NON inventarla e suggerisci quale schermata aprire (es. Insights o Profilo) per completare il quadro.

                $realDataSummary

                CONTESTO ATTIVITÀ / BRAND:
                $unifiedContext
            """.trimIndent()

            val raw = unifiedAi.generateStructuredJson(
                systemPrompt = "Sei il Direttore Strategia Social di AUREL. Analizzi dati reali acquisiti dal telefono senza mai inventare statistiche finte e produci strategie concrete di crescita.",
                userPrompt = userPrompt,
                maxOutputTokens = 2048,
                jsonExampleHint = """{"platformLabel":"Instagram","healthScore":74,"situationSummary":"...","strengths":["..."],"weaknesses":["..."],"actionableImprovements":["...","...","..."],"nextContentIdea":"..."}"""
            ).getOrElse { return Result.failure(it) }

            val obj = JSONObject(raw)
            fun parseStringArray(key: String): List<String> {
                val arr: JSONArray = obj.optJSONArray(key) ?: return emptyList()
                return (0 until arr.length()).mapNotNull { idx ->
                    arr.optString(idx)?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
                }
            }

            Result.success(
                SocialGrowthAnalysis(
                    platformLabel = obj.optString("platformLabel").takeIf { it.isNotBlank() && it != "null" } ?: targetLabel,
                    healthScore = obj.optInt("healthScore", 65).coerceIn(0, 100),
                    situationSummary = obj.optString("situationSummary").takeIf { it.isNotBlank() && it != "null" }
                        ?: "Analisi completata sui dati reali acquisiti per $targetLabel.",
                    strengths = parseStringArray("strengths"),
                    weaknesses = parseStringArray("weaknesses"),
                    actionableImprovements = parseStringArray("actionableImprovements"),
                    nextContentIdea = obj.optString("nextContentIdea").takeIf { it.isNotBlank() && it != "null" } ?: "",
                    analyzedAtEpochMs = System.currentTimeMillis()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Social situation analysis failed", e)
            Result.failure(e)
        }
    }

    /**
     * Deterministic, zero-spam proactive scan inspecting real user data across agenda, calendar,
     * pending approvals, documents, deals, and drafts.
     */
    fun scanForProactiveSuggestions(
        userId: String,
        agendaItems: List<AgendaItem>,
        deviceEvents: List<DeviceCalendarEvent>,
        pendingApprovals: List<PendingApproval>,
        documents: List<WorkDocument>,
        leads: List<MarkCompanyLead>,
        deals: List<MarkDealOffer>,
        socialPosts: List<SocialPost>,
        existingActiveSuggestions: List<ProactiveSuggestion>
    ): List<ProactiveSuggestion> {
        val now = System.currentTimeMillis()
        val in24Hours = now + 24L * 60L * 60L * 1000L
        val existingTitles = existingActiveSuggestions.map { it.title }.toSet()
        val results = mutableListOf<ProactiveSuggestion>()

        fun addIfNew(title: String, message: String, category: ProactiveCategory, prompt: String) {
            if (title !in existingTitles && results.none { it.title == title } && results.size < 4) {
                results.add(
                    ProactiveSuggestion(
                        id = UUID.randomUUID().toString(),
                        userId = userId,
                        title = title,
                        message = message,
                        category = category.name,
                        actionPrompt = prompt,
                        dismissed = false,
                        createdAtEpochMs = now
                    )
                )
            }
        }

        if (pendingApprovals.isNotEmpty()) {
            val first = pendingApprovals.first()
            addIfNew(
                title = "${pendingApprovals.size} azioni attendono la sua conferma",
                message = "Prima richiesta in coda: ${first.title}. Può approvarla o rifiutarla nella scheda Approvazioni.",
                category = ProactiveCategory.ADMIN,
                prompt = "Mostrami le azioni in attesa di conferma"
            )
        }

        val soonAgenda = agendaItems.filter { !it.completed && it.scheduledAtEpochMs in now..in24Hours }
        if (soonAgenda.isNotEmpty()) {
            val next = soonAgenda.first()
            addIfNew(
                title = "Impegno imminente: ${next.title}",
                message = "Ha ${soonAgenda.size} impegni nelle prossime 24 ore. Posso prepararle una scaletta o un promemoria vocale.",
                category = ProactiveCategory.DEADLINE,
                prompt = "Prepara la scaletta per ${next.title}"
            )
        } else if (deviceEvents.isNotEmpty()) {
            val nextEv = deviceEvents.first()
            if (nextEv.startEpochMs in now..in24Hours) {
                addIfNew(
                    title = "Riunione in calendario: ${nextEv.title}",
                    message = "Evento rilevato dal calendario di sistema nelle prossime 24 ore.",
                    category = ProactiveCategory.MEETING,
                    prompt = "Prepara un briefing per la riunione ${nextEv.title}"
                )
            }
        }

        val approvalDocs = documents.filter { it.needsApproval }
        if (approvalDocs.isNotEmpty()) {
            val doc = approvalDocs.first()
            addIfNew(
                title = "Verifica documento: ${doc.title}",
                message = "${WorkDocumentType.fromRaw(doc.docType).labelIt} importato (${doc.dueHint}). Controlli l'analisi prima di procedere.",
                category = ProactiveCategory.ADMIN,
                prompt = "Riassumi il documento ${doc.title}"
            )
        }

        val hotLeads = leads.filter { it.opportunityScore >= 75 }
        val activeDeals = deals.filter { it.stage != "WON" && it.stage != "LOST" }
        if (activeDeals.isNotEmpty()) {
            val deal = activeDeals.first()
            addIfNew(
                title = "Follow-up commerciale: ${deal.companyName}",
                message = "Trattativa \"${deal.title}\" (€${deal.estimatedValueEur}) in fase ${deal.stage}. Vuole che prepari un aggiornamento?",
                category = ProactiveCategory.CLIENT,
                prompt = "Prepara un follow-up commerciale per ${deal.companyName}"
            )
        } else if (hotLeads.isNotEmpty()) {
            val lead = hotLeads.first()
            addIfNew(
                title = "Opportunità prioritaria: ${lead.companyName}",
                message = "Punteggio opportunità ${lead.opportunityScore}/100. Posso generare un'offerta personalizzata.",
                category = ProactiveCategory.OPPORTUNITY,
                prompt = "Prepara un'offerta commerciale per ${lead.companyName}"
            )
        }

        val waitingSocial = socialPosts.filter { it.status == SocialPostStatus.DRAFT.name || it.status == SocialPostStatus.AWAITING_APPROVAL.name }
        if (waitingSocial.isNotEmpty()) {
            val post = waitingSocial.first()
            addIfNew(
                title = "Contenuto pronto per ${SocialPlatform.fromRaw(post.platform).labelIt}",
                message = "La bozza \"${post.title}\" è pronta per la revisione e condivisione.",
                category = ProactiveCategory.CONTENT,
                prompt = "Migliora la bozza social ${post.title}"
            )
        }

        return results
    }

    fun buildOverviewReport(
        tasks: List<AutonomousTask>,
        approvals: List<PendingApproval>,
        leads: List<MarkCompanyLead>,
        deals: List<MarkDealOffer>,
        documents: List<WorkDocument>,
        videos: List<VideoProject>,
        socialPosts: List<SocialPost>
    ): WorkOverviewReport {
        val running = tasks.count { it.status == AutonomousTaskStatus.RUNNING.name || it.status == AutonomousTaskStatus.PLANNING.name }
        val completed = tasks.count { it.status == AutonomousTaskStatus.COMPLETED.name }
        val pendingApp = approvals.count { it.status == "PENDING" }
        val hotOpps = leads.count { it.opportunityScore >= 70 } + deals.count { it.stage != "LOST" }
        val invoicesSum = documents.mapNotNull { it.amountEur }.sum()

        val summary = buildString {
            append("Attività autonome completate: $completed")
            if (running > 0) append(", in corso: $running")
            if (pendingApp > 0) append(". $pendingApp azioni attendono conferma")
            append(". Clienti/lead in archivio: ${leads.size}, documenti analizzati: ${documents.size}")
            if (invoicesSum > 0.0) {
                append(" (€${String.format(Locale.ITALIAN, "%.2f", invoicesSum)} rilevati)")
            }
            append(", progetti video: ${videos.size}, contenuti social: ${socialPosts.size}.")
        }

        return WorkOverviewReport(
            runningTasksCount = running,
            completedTasksCount = completed,
            pendingApprovalsCount = pendingApp,
            managedClientsCount = leads.size,
            hotOpportunitiesCount = hotOpps,
            documentsCount = documents.size,
            invoicesTotalEur = invoicesSum,
            videosEditedCount = videos.size,
            socialDraftsCount = socialPosts.size,
            executiveSummaryIt = summary
        )
    }
}
