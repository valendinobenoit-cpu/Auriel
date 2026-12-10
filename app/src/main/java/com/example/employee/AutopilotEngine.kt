package com.example.employee

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.ai.IntegrationsPreferencesStore
import com.example.ai.UnifiedAiEngine
import com.example.data.ButlerRepository
import com.example.data.DeviceCalendarReader
import com.example.data.EmployeeRepository
import com.example.data.MarkCrmRepository
import com.example.model.ApprovalDecisionStatus
import com.example.model.CapturedInboxItem
import com.example.model.FolderOrganizationSummary
import com.example.model.InboxChannel
import com.example.model.ProactiveCategory
import com.example.model.ProactiveSuggestion
import com.example.network.LiveIntelRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import java.util.Locale
import java.util.UUID

private const val TAG = "AutopilotEngine"

data class AutopilotCycleReport(
    val unreadInboxCount: Int,
    val correlatedActionsCount: Int,
    val folderSummary: FolderOrganizationSummary? = null,
    val spokenDigestIt: String
)

/**
 * Calm, correlated background autopilot.
 * Connects unread emails/messages, agenda/calendar events, authorized SAF folder files,
 * MARK CRM leads/deals, and pending human approvals without interrupting or spamming the user.
 */
object AutopilotEngine {

    suspend fun runCorrelatedCycle(
        context: Context,
        userId: String,
        butlerRepo: ButlerRepository,
        employeeRepo: EmployeeRepository,
        markRepo: MarkCrmRepository,
        liveIntel: LiveIntelRepository,
        prefsStore: IntegrationsPreferencesStore,
        unifiedAi: UnifiedAiEngine,
        forceFolderOrganization: Boolean = false
    ): Result<AutopilotCycleReport> {
        return try {
            unifiedAi.updateConfig(prefsStore.freeLlmConfig.first())
            val bgConfig = prefsStore.backgroundControlConfig.first()

            val inboxItems = employeeRepo.observeInboxItems(userId).firstOrNull().orEmpty()
            val unreadInbox = inboxItems.filter { !it.readByAurel && !it.replied }
            val agenda = butlerRepo.observeAgendaItems(userId).firstOrNull().orEmpty()
            val deviceEvents = DeviceCalendarReader.readUpcomingEvents(context)
            val pendingApprovals = employeeRepo.observeApprovals(userId).firstOrNull().orEmpty()
                .filter { it.status == ApprovalDecisionStatus.PENDING.name }
            val documents = employeeRepo.observeDocuments(userId).firstOrNull().orEmpty()
            val leads = markRepo.observeLeads(userId).firstOrNull().orEmpty()
            val deals = markRepo.observeDeals(userId).firstOrNull().orEmpty()
            val socialPosts = employeeRepo.observeSocialPosts(userId).firstOrNull().orEmpty()
            val existingSuggestions = employeeRepo.observeProactiveSuggestions(userId).firstOrNull().orEmpty()

            var folderSummary: FolderOrganizationSummary? = null
            if ((forceFolderOrganization || bgConfig.autoOrganizeFolder) && bgConfig.authorizedFolderUri.isNotBlank()) {
                val treeUri = Uri.parse(bgConfig.authorizedFolderUri)
                SafFolderOrganizer.analyzeAndOrganizeFolder(
                    context = context,
                    userId = userId,
                    treeUri = treeUri,
                    unifiedAi = unifiedAi,
                    maxFilesPerRun = 8
                ).onSuccess { summary ->
                    folderSummary = summary
                    summary.analyzedDocuments.forEach { doc ->
                        employeeRepo.saveDocument(doc)
                    }
                    if (summary.organizedCount > 0 || summary.analyzedDocuments.isNotEmpty()) {
                        employeeRepo.logAudit(
                            userId = userId,
                            actor = "AURIEL Autopilot",
                            actionName = "Riordino cartella automatico",
                            detail = summary.summaryIt,
                            reversible = true
                        )
                    }
                }.onFailure { err ->
                    Log.w(TAG, "Folder organization skipped in autopilot cycle", err)
                }
            }

            // Deterministic base proactive scan across calendar, CRM, approvals, docs
            val empEngine = AutonomousEmployeeEngine(unifiedAi)
            val baseSuggestions = empEngine.scanForProactiveSuggestions(
                userId = userId,
                agendaItems = agenda,
                deviceEvents = deviceEvents,
                pendingApprovals = pendingApprovals,
                documents = documents,
                leads = leads,
                deals = deals,
                socialPosts = socialPosts,
                existingActiveSuggestions = existingSuggestions
            )

            // Correlate unread Inbox emails & messages with CRM leads and agenda
            val inboxSuggestions = buildInboxCorrelations(
                userId = userId,
                unreadInbox = unreadInbox,
                leadNames = leads.map { it.companyName },
                existingTitles = (existingSuggestions + baseSuggestions).map { it.title }.toSet()
            )

            val allNew = (baseSuggestions + inboxSuggestions).take(4)
            allNew.forEach { employeeRepo.saveProactiveSuggestion(it) }

            // Refresh silent background intel if network is up (best-effort)
            val profile = butlerRepo.observeProfile(userId).firstOrNull()
            runCatching {
                liveIntel.fetchWeather(
                    profile?.cityName ?: "Milano",
                    profile?.latitude ?: 45.4642,
                    profile?.longitude ?: 9.1900
                )
            }

            val digest = buildCalmDigest(
                unreadInbox = unreadInbox,
                upcomingAgendaCount = agenda.count { !it.completed } + deviceEvents.size,
                pendingApprovalsCount = pendingApprovals.size,
                folderSummary = folderSummary,
                newSuggestionsCount = allNew.size
            )

            employeeRepo.logAudit(
                userId = userId,
                actor = "AURIEL Autopilot",
                actionName = "Ciclo correlato silenzioso",
                detail = digest,
                reversible = true
            )

            Result.success(
                AutopilotCycleReport(
                    unreadInboxCount = unreadInbox.size,
                    correlatedActionsCount = allNew.size + (folderSummary?.organizedCount ?: 0),
                    folderSummary = folderSummary,
                    spokenDigestIt = digest
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Autopilot correlated cycle failed", e)
            Result.failure(e)
        }
    }

    internal fun buildInboxCorrelations(
        userId: String,
        unreadInbox: List<CapturedInboxItem>,
        leadNames: List<String>,
        existingTitles: Set<String>
    ): List<ProactiveSuggestion> {
        if (unreadInbox.isEmpty()) return emptyList()
        val now = System.currentTimeMillis()
        val out = mutableListOf<ProactiveSuggestion>()

        val emails = unreadInbox.filter { it.channel == InboxChannel.EMAIL.name }
        val messages = unreadInbox.filter { it.channel == InboxChannel.MESSAGE.name }

        if (emails.isNotEmpty()) {
            val latest = emails.first()
            val title = "Email da ${latest.sender}"
            if (title !in existingTitles) {
                out.add(
                    ProactiveSuggestion(
                        id = UUID.randomUUID().toString(),
                        userId = userId,
                        title = title,
                        message = "${latest.sourceApp}: ${latest.bodyPreview.take(120)}",
                        category = ProactiveCategory.ADMIN.name,
                        actionPrompt = "Prepara una risposta calma e professionale all'email di ${latest.sender} riguardo: ${latest.title}",
                        dismissed = false,
                        createdAtEpochMs = now
                    )
                )
            }
        }

        if (messages.isNotEmpty()) {
            val latest = messages.first()
            val matchedLead = leadNames.firstOrNull { lead ->
                lead.isNotBlank() && (
                    latest.sender.contains(lead, ignoreCase = true) ||
                        latest.bodyPreview.contains(lead, ignoreCase = true)
                    )
            }
            val title = if (matchedLead != null) {
                "Messaggio collegato al cliente $matchedLead"
            } else {
                "Messaggio su ${latest.sourceApp} da ${latest.sender}"
            }
            if (title !in existingTitles) {
                out.add(
                    ProactiveSuggestion(
                        id = UUID.randomUUID().toString(),
                        userId = userId,
                        title = title,
                        message = latest.bodyPreview.take(140),
                        category = if (matchedLead != null) ProactiveCategory.CLIENT.name else ProactiveCategory.DEADLINE.name,
                        actionPrompt = "Rispondi a ${latest.sender} su ${latest.sourceApp} confermando che me ne sto occupando con calma",
                        dismissed = false,
                        createdAtEpochMs = now
                    )
                )
            }
        }

        val docMention = unreadInbox.firstOrNull { item ->
            val lower = "${item.title} ${item.bodyPreview}".lowercase(Locale.ITALIAN)
            "fattur" in lower || "contratt" in lower || "riunion" in lower || "presentaz" in lower
        }
        if (docMention != null) {
            val title = "Azione correlata da ${docMention.sender}"
            if (title !in existingTitles && out.none { it.title == title }) {
                out.add(
                    ProactiveSuggestion(
                        id = UUID.randomUUID().toString(),
                        userId = userId,
                        title = title,
                        message = "Ho notato un riferimento operativo nel messaggio di ${docMention.sender}. Posso preparare testo o presentazione dedicata.",
                        category = ProactiveCategory.OPPORTUNITY.name,
                        actionPrompt = "Prepara una presentazione o bozza operativa per la richiesta di ${docMention.sender}: ${docMention.bodyPreview.take(100)}",
                        dismissed = false,
                        createdAtEpochMs = now
                    )
                )
            }
        }

        return out
    }

    private fun buildCalmDigest(
        unreadInbox: List<CapturedInboxItem>,
        upcomingAgendaCount: Int,
        pendingApprovalsCount: Int,
        folderSummary: FolderOrganizationSummary?,
        newSuggestionsCount: Int
    ): String {
        val parts = mutableListOf<String>()
        if (unreadInbox.isNotEmpty()) {
            val emails = unreadInbox.count { it.channel == InboxChannel.EMAIL.name }
            val msgs = unreadInbox.count { it.channel == InboxChannel.MESSAGE.name }
            parts.add("Ho raccolto $emails email e $msgs messaggi recenti pronti da riassumere.")
        } else {
            parts.add("La posta e i messaggi acquisiti sono in ordine.")
        }
        if (folderSummary != null && folderSummary.organizedCount > 0) {
            parts.add(folderSummary.summaryIt)
        }
        if (upcomingAgendaCount > 0) {
            parts.add("Ci sono $upcomingAgendaCount impegni attivi in agenda.")
        }
        if (pendingApprovalsCount > 0) {
            parts.add("$pendingApprovalsCount azioni delicate attendono una sua parola di conferma.")
        }
        if (newSuggestionsCount > 0) {
            parts.add("Ho preparato $newSuggestionsCount nuove proposte correlate in dashboard.")
        }
        return parts.joinToString(" ")
    }
}
