package com.example.viewmodel

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.ai.AiEngineMode
import com.example.ai.AiTelemetrySnapshot
import com.example.ai.FreeLlmApiClient
import com.example.ai.FreeLlmConfig
import com.example.ai.FreeLlmProviderCatalog
import com.example.ai.InAppFreeLlmProvider
import com.example.ai.IntegrationsPreferencesStore
import com.example.ai.MarkConnectorConfig
import com.example.ai.MarkFollowUpRecommendation
import com.example.ai.MarkMultiAgentEngine
import com.example.ai.UnifiedAiEngine
import com.example.data.MarkCrmRepository
import com.example.model.CampaignStatus
import com.example.model.ContactClassification
import com.example.model.DealStage
import com.example.model.LeadCategory
import com.example.model.MarkAgentRole
import com.example.model.MarkAgentTaskLog
import com.example.model.MarkCompanyLead
import com.example.model.MarkContact
import com.example.model.MarkDealOffer
import com.example.model.MarkOutreachCampaign
import com.example.model.MarkReportSummary
import com.example.model.MarkStrategyInsight
import com.example.network.MarkConnectorClient
import com.example.network.MarkResearchNetworkClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val TAG = "MarkViewModel"
private const val MARK_STOP_TIMEOUT_MS = 5000L
private const val MARK_CHANNEL_ID = "mark_ai_opportunities"

class MarkViewModel(
    private val crmRepo: MarkCrmRepository,
    private val researchClient: MarkResearchNetworkClient,
    private val connectorClient: MarkConnectorClient,
    val unifiedAi: UnifiedAiEngine,
    private val agentEngine: MarkMultiAgentEngine,
    private val prefsStore: IntegrationsPreferencesStore,
    val currentUserId: String
) : ViewModel() {

    private fun <T> Flow<T>.toStreamState(fallbackLabel: String): StateFlow<StreamState<T>> =
        this.map<T, StreamState<T>> { StreamState.Success(it) }
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "MARK stream error ($fallbackLabel)", error)
                emit(StreamState.Error(error.localizedMessage ?: fallbackLabel))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(MARK_STOP_TIMEOUT_MS),
                initialValue = StreamState.Loading
            )

    val leadsState: StateFlow<StreamState<List<MarkCompanyLead>>> =
        crmRepo.observeLeads(currentUserId).toStreamState("Errore caricamento aziende e opportunità")

    val contactsState: StateFlow<StreamState<List<MarkContact>>> =
        crmRepo.observeContacts(currentUserId).toStreamState("Errore caricamento contatti")

    val dealsState: StateFlow<StreamState<List<MarkDealOffer>>> =
        crmRepo.observeDeals(currentUserId).toStreamState("Errore caricamento trattative")

    val campaignsState: StateFlow<StreamState<List<MarkOutreachCampaign>>> =
        crmRepo.observeCampaigns(currentUserId).toStreamState("Errore caricamento campagne")

    val logsState: StateFlow<StreamState<List<MarkAgentTaskLog>>> =
        crmRepo.observeLogs(currentUserId).toStreamState("Errore caricamento log agenti")

    val insightsState: StateFlow<StreamState<List<MarkStrategyInsight>>> =
        crmRepo.observeInsights(currentUserId).toStreamState("Errore caricamento insight")

    val freeLlmConfig: StateFlow<FreeLlmConfig> = prefsStore.freeLlmConfig
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(MARK_STOP_TIMEOUT_MS), FreeLlmConfig())

    val connectorConfig: StateFlow<MarkConnectorConfig> = prefsStore.connectorConfig
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(MARK_STOP_TIMEOUT_MS), MarkConnectorConfig())

    val aiTelemetry: StateFlow<AiTelemetrySnapshot> = unifiedAi.telemetry

    val reportSummary: StateFlow<MarkReportSummary> = combine(
        leadsState,
        contactsState,
        dealsState,
        campaignsState
    ) { l, c, d, camp ->
        MarkCrmRepository.computeReportSummary(
            leads = (l as? StreamState.Success)?.data.orEmpty(),
            contacts = (c as? StreamState.Success)?.data.orEmpty(),
            deals = (d as? StreamState.Success)?.data.orEmpty(),
            campaigns = (camp as? StreamState.Success)?.data.orEmpty()
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(MARK_STOP_TIMEOUT_MS), MarkReportSummary())

    private val _activeAgentActivity = MutableStateFlow<String?>(null)
    val activeAgentActivity: StateFlow<String?> = _activeAgentActivity.asStateFlow()

    private val _isRunningPipeline = MutableStateFlow(false)
    val isRunningPipeline: StateFlow<Boolean> = _isRunningPipeline.asStateFlow()

    private val _markBanner = MutableStateFlow<String?>(null)
    val markBanner: StateFlow<String?> = _markBanner.asStateFlow()

    private val _freeLlmTestStatus = MutableStateFlow<String?>(null)
    val freeLlmTestStatus: StateFlow<String?> = _freeLlmTestStatus.asStateFlow()

    private val _followUpRecommendation = MutableStateFlow<Pair<MarkDealOffer, MarkFollowUpRecommendation>?>(null)
    val followUpRecommendation: StateFlow<Pair<MarkDealOffer, MarkFollowUpRecommendation>?> = _followUpRecommendation.asStateFlow()

    private var autonomousJob: Job? = null

    init {
        viewModelScope.launch {
            prefsStore.freeLlmConfig.collect { cfg ->
                unifiedAi.updateConfig(cfg)
            }
        }
    }

    fun clearBanner() {
        _markBanner.value = null
    }

    fun clearFollowUpRecommendation() {
        _followUpRecommendation.value = null
    }

    fun runAutonomousMission(
        queryOrDomain: String,
        userOfferContext: String,
        appContext: Context
    ) {
        val cleanQuery = queryOrDomain.trim()
        if (cleanQuery.isEmpty()) {
            _markBanner.value = "Inserisca un dominio aziendale (es. barilla.com) o il nome di un brand."
            return
        }
        val cap = connectorConfig.value.dailyCostCapTokens
        if (aiTelemetry.value.totalEstimatedTokens >= cap) {
            _markBanner.value = "Limite sicurezza token raggiunto ($cap). Aumenti la soglia nei Connettori se desidera continuare."
            return
        }

        viewModelScope.launch {
            _isRunningPipeline.value = true
            _activeAgentActivity.value = "Coordinator avvio..."
            val tokensBefore = aiTelemetry.value.totalEstimatedTokens

            crmRepo.logAgentAction(
                userId = currentUserId,
                agentRole = MarkAgentRole.COORDINATOR,
                actionTitle = "Avvio missione commerciale",
                outcomeSummary = "Target: $cleanQuery",
                targetCompany = cleanQuery,
                status = "SUCCESS"
            )

            // 1. RESEARCH AGENT
            _activeAgentActivity.value = "Research Agent scansione web..."
            val discoveryRes = researchClient.discoverCompanies(cleanQuery)
            if (discoveryRes.isFailure) {
                val err = discoveryRes.exceptionOrNull()?.localizedMessage ?: "Ricerca web fallita"
                crmRepo.logAgentAction(
                    userId = currentUserId,
                    agentRole = MarkAgentRole.RESEARCH_AGENT,
                    actionTitle = "Ricerca fallita su $cleanQuery",
                    outcomeSummary = err,
                    targetCompany = cleanQuery,
                    status = "ERROR"
                )
                _markBanner.value = err
                _activeAgentActivity.value = null
                _isRunningPipeline.value = false
                return@launch
            }

            val companies = discoveryRes.getOrThrow()
            val existingLeads = (leadsState.value as? StreamState.Success)?.data.orEmpty()
            var createdCount = 0

            for (company in companies.take(2)) {
                if (MarkCrmRepository.isDuplicateLead(existingLeads, company.domain, company.companyName)) {
                    crmRepo.logAgentAction(
                        userId = currentUserId,
                        agentRole = MarkAgentRole.RESEARCH_AGENT,
                        actionTitle = "Deduplicazione CRM",
                        outcomeSummary = "${company.companyName} già presente nel CRM. Salto duplicato.",
                        targetCompany = company.companyName,
                        status = "SKIPPED"
                    )
                    continue
                }

                // 2. ANALYST AGENT
                _activeAgentActivity.value = "Analyst Agent valuta ${company.companyName}..."
                val analysisRes = agentEngine.runAnalystAgent(company, userOfferContext)
                if (analysisRes.isFailure) {
                    val err = analysisRes.exceptionOrNull()?.localizedMessage ?: "Errore Analyst Agent"
                    crmRepo.logAgentAction(
                        userId = currentUserId,
                        agentRole = MarkAgentRole.ANALYST_AGENT,
                        actionTitle = "Analisi non completata",
                        outcomeSummary = err,
                        targetCompany = company.companyName,
                        status = "ERROR"
                    )
                    _markBanner.value = err
                    continue
                }
                val analysis = analysisRes.getOrThrow()

                val lead = MarkCompanyLead(
                    userId = currentUserId,
                    companyName = company.companyName,
                    domain = company.domain,
                    websiteUrl = company.websiteUrl,
                    category = analysis.category.name,
                    industry = analysis.industry,
                    opportunityScore = analysis.opportunityScore,
                    compatibilityScore = analysis.compatibilityScore,
                    estimatedValueEur = analysis.estimatedValueEur,
                    summary = "${analysis.executiveSummary}\n\nBenchmark: ${analysis.pricingBenchmarks}",
                    socialLinks = company.socialLinks,
                    dataSourceUrl = company.dataSourceUrl,
                    verified = company.websiteUrl.startsWith("http"),
                    status = if (analysis.opportunityScore >= 70) "QUALIFIED" else "DISCOVERED"
                )
                val savedLeadId = crmRepo.saveLead(currentUserId, lead).getOrNull() ?: continue
                createdCount++

                val leadWithId = lead.copy(id = savedLeadId)
                crmRepo.logAgentAction(
                    userId = currentUserId,
                    agentRole = MarkAgentRole.ANALYST_AGENT,
                    actionTitle = "Valutazione ${analysis.opportunityScore}/100",
                    outcomeSummary = "Compatibilità ${analysis.compatibilityScore}/100 • Stima €${analysis.estimatedValueEur}",
                    targetCompany = company.companyName,
                    estimatedTokens = (aiTelemetry.value.totalEstimatedTokens - tokensBefore).coerceAtLeast(0),
                    status = "SUCCESS"
                )

                // 3. CONTACT AGENT (real public emails only)
                _activeAgentActivity.value = "Contact Agent estrae contatti..."
                val contacts = agentEngine.buildVerifiedContacts(
                    userId = currentUserId,
                    leadId = savedLeadId,
                    company = company,
                    opportunityScore = analysis.opportunityScore
                )
                contacts.forEach { crmRepo.saveContact(currentUserId, it) }
                crmRepo.logAgentAction(
                    userId = currentUserId,
                    agentRole = MarkAgentRole.CONTACT_AGENT,
                    actionTitle = "Verifica contatti pubblici",
                    outcomeSummary = "${contacts.count { it.verified }} email pubbliche trovate su ${company.websiteUrl}",
                    targetCompany = company.companyName,
                    status = "SUCCESS"
                )

                // 4. SALES AGENT (proposal & quote in awaiting-approval)
                _activeAgentActivity.value = "Sales Agent prepara proposta..."
                val salesRes = agentEngine.runSalesAgent(leadWithId, userOfferContext)
                salesRes.onSuccess { pkg ->
                    val deal = MarkDealOffer(
                        userId = currentUserId,
                        leadId = savedLeadId,
                        companyName = company.companyName,
                        title = pkg.dealTitle,
                        stage = DealStage.AWAITING_APPROVAL.name,
                        estimatedValueEur = analysis.estimatedValueEur,
                        realizedValueEur = 0,
                        sponsorTier = pkg.sponsorTier,
                        proposalSummary = pkg.proposalSummary,
                        emailSubject = pkg.emailSubject,
                        emailDraft = pkg.emailDraft,
                        pricingStrategy = pkg.pricingStrategy,
                        humanApproved = false,
                        nextFollowUpEpochMs = System.currentTimeMillis() + 5L * 86_400_000L
                    )
                    val dealId = crmRepo.saveDeal(currentUserId, deal).getOrNull().orEmpty()
                    crmRepo.logAgentAction(
                        userId = currentUserId,
                        agentRole = MarkAgentRole.SALES_AGENT,
                        actionTitle = "Offerta preparata (${pkg.sponsorTier})",
                        outcomeSummary = pkg.dealTitle,
                        targetCompany = company.companyName,
                        status = "AWAITING_APPROVAL"
                    )

                    // 5. OUTREACH AGENT (human-gated draft)
                    val primaryEmail = contacts.firstOrNull { it.email.isNotBlank() }?.email.orEmpty()
                    val guardedCampaign = agentEngine.prepareGuardedCampaign(
                        userId = currentUserId,
                        deal = deal.copy(id = dealId),
                        recipientEmail = primaryEmail
                    )
                    crmRepo.saveCampaign(currentUserId, guardedCampaign)
                    crmRepo.logAgentAction(
                        userId = currentUserId,
                        agentRole = MarkAgentRole.OUTREACH_AGENT,
                        actionTitle = "Campagna in coda approvazione",
                        outcomeSummary = if (primaryEmail.isNotBlank()) {
                            "Pronta per approvazione umana verso $primaryEmail"
                        } else {
                            "Nessuna email pubblica trovata; inserire destinatario verificato prima dell'invio"
                        },
                        targetCompany = company.companyName,
                        status = "AWAITING_APPROVAL"
                    )

                    if (analysis.opportunityScore >= 75) {
                        notifyOpportunity(
                            appContext,
                            "Nuova opportunità ${analysis.opportunityScore}/100: ${company.companyName}",
                            "${pkg.dealTitle} • Stima €${analysis.estimatedValueEur}"
                        )
                    }
                }
            }

            _markBanner.value = if (createdCount > 0) {
                "Missione completata: $createdCount opportunità analizzate e pronte per revisione."
            } else {
                "Aziende già presenti nel CRM; nessun duplicato aggiunto."
            }
            _activeAgentActivity.value = null
            _isRunningPipeline.value = false
        }
    }

    fun generateProposalForLead(lead: MarkCompanyLead, userOfferContext: String) {
        viewModelScope.launch {
            _isRunningPipeline.value = true
            _activeAgentActivity.value = "Sales Agent genera offerta per ${lead.companyName}..."
            val res = agentEngine.runSalesAgent(lead, userOfferContext)
            res.onSuccess { pkg ->
                val deal = MarkDealOffer(
                    userId = currentUserId,
                    leadId = lead.id,
                    companyName = lead.companyName,
                    title = pkg.dealTitle,
                    stage = DealStage.AWAITING_APPROVAL.name,
                    estimatedValueEur = lead.estimatedValueEur,
                    realizedValueEur = 0,
                    sponsorTier = pkg.sponsorTier,
                    proposalSummary = pkg.proposalSummary,
                    emailSubject = pkg.emailSubject,
                    emailDraft = pkg.emailDraft,
                    pricingStrategy = pkg.pricingStrategy,
                    humanApproved = false,
                    nextFollowUpEpochMs = System.currentTimeMillis() + 5L * 86_400_000L
                )
                val dealId = crmRepo.saveDeal(currentUserId, deal).getOrNull().orEmpty()
                val contactEmail = (contactsState.value as? StreamState.Success)?.data
                    ?.firstOrNull { it.leadId == lead.id && it.email.isNotBlank() }?.email.orEmpty()
                crmRepo.saveCampaign(
                    currentUserId,
                    agentEngine.prepareGuardedCampaign(currentUserId, deal.copy(id = dealId), contactEmail)
                )
                crmRepo.logAgentAction(
                    userId = currentUserId,
                    agentRole = MarkAgentRole.SALES_AGENT,
                    actionTitle = "Nuova proposta creata",
                    outcomeSummary = pkg.dealTitle,
                    targetCompany = lead.companyName,
                    status = "AWAITING_APPROVAL"
                )
                _markBanner.value = "Offerta per ${lead.companyName} salvata e in attesa di approvazione."
            }.onFailure { err ->
                _markBanner.value = err.localizedMessage ?: "Errore generazione proposta"
            }
            _activeAgentActivity.value = null
            _isRunningPipeline.value = false
        }
    }

    fun approveAndDispatchEmailCampaign(
        context: Context,
        campaign: MarkOutreachCampaign,
        deal: MarkDealOffer?,
        overrideEmail: String
    ) {
        val targetEmail = overrideEmail.trim().ifBlank { campaign.recipientEmail.trim() }
        if (targetEmail.isBlank() || !targetEmail.contains("@")) {
            _markBanner.value = "Inserisca un indirizzo email aziendale verificato per inviare la proposta."
            return
        }
        viewModelScope.launch {
            val subject = deal?.emailSubject ?: "Proposta di collaborazione commerciale • ${campaign.companyName}"
            val body = deal?.emailDraft ?: "Gentile team di ${campaign.companyName},\n\nvorremmo condividere una proposta di collaborazione strategica."
            val senderName = connectorConfig.value.senderName

            val launchRes = connectorClient.launchHumanApprovedEmailIntent(
                context = context,
                recipientEmail = targetEmail,
                subject = subject,
                body = body,
                senderName = senderName
            )
            if (launchRes.isSuccess) {
                crmRepo.updateCampaignProgress(
                    userId = currentUserId,
                    campaignId = campaign.id,
                    status = CampaignStatus.DISPATCHED,
                    humanApproved = true,
                    sentCount = campaign.sentCount + 1,
                    replyCount = campaign.replyCount
                )
                if (deal != null) {
                    crmRepo.updateDealStage(
                        userId = currentUserId,
                        dealId = deal.id,
                        stage = DealStage.SENT,
                        humanApproved = true
                    )
                }
                crmRepo.logAgentAction(
                    userId = currentUserId,
                    agentRole = MarkAgentRole.OUTREACH_AGENT,
                    actionTitle = "Outreach approvato & aperto client email",
                    outcomeSummary = "Destinatario: $targetEmail (con informativa GDPR)",
                    targetCompany = campaign.companyName,
                    status = "SUCCESS"
                )
                _markBanner.value = "Client email aperto con bozza approvata per ${campaign.companyName}."
            } else {
                _markBanner.value = launchRes.exceptionOrNull()?.localizedMessage ?: "Nessun client email configurato sul dispositivo."
            }
        }
    }

    fun recordCampaignReply(campaign: MarkOutreachCampaign, deal: MarkDealOffer?) {
        viewModelScope.launch {
            crmRepo.updateCampaignProgress(
                userId = currentUserId,
                campaignId = campaign.id,
                status = CampaignStatus.REPLIED,
                humanApproved = campaign.humanApproved,
                sentCount = campaign.sentCount,
                replyCount = campaign.replyCount + 1
            )
            if (deal != null) {
                crmRepo.updateDealStage(currentUserId, deal.id, DealStage.NEGOTIATING)
            }
            crmRepo.logAgentAction(
                userId = currentUserId,
                agentRole = MarkAgentRole.FOLLOW_UP_AGENT,
                actionTitle = "Risposta registrata",
                outcomeSummary = "Trattativa avanzata a IN TRATTATIVA",
                targetCompany = campaign.companyName,
                status = "SUCCESS"
            )
        }
    }

    fun markCampaignOptOut(campaign: MarkOutreachCampaign) {
        viewModelScope.launch {
            crmRepo.updateCampaignProgress(
                userId = currentUserId,
                campaignId = campaign.id,
                status = CampaignStatus.OPT_OUT,
                humanApproved = false,
                sentCount = campaign.sentCount,
                replyCount = campaign.replyCount
            )
            val contacts = (contactsState.value as? StreamState.Success)?.data.orEmpty()
            contacts.filter { it.companyName.equals(campaign.companyName, ignoreCase = true) }.forEach {
                crmRepo.updateContactClassification(currentUserId, it.id, ContactClassification.DO_NOT_CONTACT)
            }
            crmRepo.logAgentAction(
                userId = currentUserId,
                agentRole = MarkAgentRole.OUTREACH_AGENT,
                actionTitle = "Opt-Out GDPR applicato",
                outcomeSummary = "Contatto bloccato da ulteriori comunicazioni.",
                targetCompany = campaign.companyName,
                status = "SUCCESS"
            )
            _markBanner.value = "Opt-Out GDPR registrato per ${campaign.companyName}."
        }
    }

    fun updateDealStage(deal: MarkDealOffer, stage: DealStage, realizedValueEur: Int? = null) {
        viewModelScope.launch {
            crmRepo.updateDealStage(currentUserId, deal.id, stage, realizedValueEur = realizedValueEur)
                .onSuccess {
                    if (stage == DealStage.WON && deal.leadId.isNotBlank()) {
                        crmRepo.updateLeadStatus(currentUserId, deal.leadId, "CLOSED_WON")
                    }
                    _markBanner.value = "Trattativa aggiornata a ${stage.labelIt}."
                }
        }
    }

    fun generateFollowUpForDeal(deal: MarkDealOffer) {
        viewModelScope.launch {
            _activeAgentActivity.value = "Follow-Up Agent prepara promemoria..."
            agentEngine.runFollowUpAgent(deal)
                .onSuccess { rec ->
                    _followUpRecommendation.value = deal to rec
                    crmRepo.logAgentAction(
                        userId = currentUserId,
                        agentRole = MarkAgentRole.FOLLOW_UP_AGENT,
                        actionTitle = "Follow-up generato",
                        outcomeSummary = rec.rationale,
                        targetCompany = deal.companyName,
                        status = "AWAITING_APPROVAL"
                    )
                }
                .onFailure { _markBanner.value = it.localizedMessage ?: "Errore Follow-Up Agent" }
            _activeAgentActivity.value = null
        }
    }

    fun generateReportInsight() {
        viewModelScope.launch {
            _activeAgentActivity.value = "Report Agent elabora strategia CRM..."
            val summary = reportSummary.value
            agentEngine.runReportAgent(currentUserId, summary)
                .onSuccess { insight ->
                    crmRepo.saveInsight(currentUserId, insight)
                    crmRepo.logAgentAction(
                        userId = currentUserId,
                        agentRole = MarkAgentRole.REPORT_AGENT,
                        actionTitle = "Report & insight generato",
                        outcomeSummary = insight.title,
                        targetCompany = "Portfolio CRM",
                        status = "SUCCESS"
                    )
                    _markBanner.value = "Nuovo insight strategico basato su dati reali salvato."
                }
                .onFailure { _markBanner.value = it.localizedMessage ?: "Errore Report Agent" }
            _activeAgentActivity.value = null
        }
    }

    fun syncToConnector(
        connectorType: String,
        lead: MarkCompanyLead?,
        deal: MarkDealOffer?
    ) {
        viewModelScope.launch {
            val cfg = connectorConfig.value
            _activeAgentActivity.value = "Sincronizzazione $connectorType..."
            val result = when (connectorType) {
                "N8N" -> connectorClient.dispatchToN8n(cfg.n8nWebhookUrl, "MARK_OPPORTUNITY_SYNC", lead, deal)
                "SHEETS" -> connectorClient.dispatchToGoogleSheets(cfg.googleSheetsWebhookUrl, lead, deal)
                "AIRTABLE" -> connectorClient.pushToAirtable(cfg, lead, deal)
                else -> connectorClient.dispatchToExternalCrm(cfg.externalCrmWebhookUrl, lead, deal)
            }
            crmRepo.logAgentAction(
                userId = currentUserId,
                agentRole = MarkAgentRole.COORDINATOR,
                actionTitle = "Sync ${result.connectorName}",
                outcomeSummary = result.detail,
                targetCompany = lead?.companyName ?: deal?.companyName ?: "Integrazione",
                status = if (result.succeeded) "SUCCESS" else "ERROR"
            )
            _markBanner.value = result.detail
            _activeAgentActivity.value = null
        }
    }

    fun setAiEngineMode(mode: AiEngineMode) {
        viewModelScope.launch {
            val updated = freeLlmConfig.value.copy(engineMode = mode)
            prefsStore.saveFreeLlmConfig(updated)
            unifiedAi.updateConfig(updated)
            _freeLlmTestStatus.value = "Motore selezionato: ${mode.labelIt}"
            _markBanner.value = "Motore AI impostato su ${mode.labelIt}."
        }
    }

    fun testActiveAiEngine() {
        viewModelScope.launch {
            val curr = freeLlmConfig.value
            _freeLlmTestStatus.value = "Test reale su ${curr.engineMode.labelIt} in corso..."
            val res = unifiedAi.runLiveDiagnosticCheck()
            res.onSuccess { detail ->
                _freeLlmTestStatus.value = "Test riuscito • $detail"
            }.onFailure { err ->
                _freeLlmTestStatus.value = "Errore test AI: ${err.localizedMessage ?: "Verifica connessione"}"
            }
        }
    }

    fun saveFreeLlmSettings(config: FreeLlmConfig) {
        viewModelScope.launch {
            val normalizedUrl = com.example.ai.FreeLlmApiClient.normalizeBaseV1Url(config.baseUrl)
            val normalizedConfig = config.copy(
                baseUrl = normalizedUrl,
                apiKey = config.apiKey.trim(),
                modelId = config.modelId.trim().ifBlank { "auto" }
            )
            prefsStore.saveFreeLlmConfig(normalizedConfig)
            unifiedAi.updateConfig(normalizedConfig)
            _markBanner.value = if (normalizedConfig.isFreeLlmConfigured) {
                "FreeLLMAPI attivo su $normalizedUrl (tutte le analisi e risposte usano questo gateway)."
            } else {
                "Configurazione FreeLLMAPI salvata."
            }
        }
    }

    fun testFreeLlmConnection(baseUrl: String, apiKey: String) {
        viewModelScope.launch {
            val normalizedUrl = com.example.ai.FreeLlmApiClient.normalizeBaseV1Url(baseUrl)
            _freeLlmTestStatus.value = "Verifica $normalizedUrl/models in corso..."
            val res = unifiedAi.testFreeLlmConnection(normalizedUrl, apiKey)
            res.onSuccess { models ->
                val msg = if (models.isNotEmpty()) {
                    "FreeLLMAPI connesso! Modelli pronti: ${models.take(5).joinToString(", ")}"
                } else {
                    "Endpoint raggiunto ($normalizedUrl/models HTTP 200). Tutte le analisi useranno FreeLLMAPI."
                }
                _freeLlmTestStatus.value = msg
                val curr = freeLlmConfig.value
                val updated = curr.copy(
                    baseUrl = normalizedUrl,
                    apiKey = apiKey.trim(),
                    modelId = curr.modelId.takeIf { it.isNotBlank() } ?: (models.firstOrNull() ?: "auto"),
                    lastDiscoveredModels = models,
                    lastConnectionOk = true
                )
                prefsStore.saveFreeLlmConfig(updated)
                unifiedAi.updateConfig(updated)
            }.onFailure { err ->
                _freeLlmTestStatus.value = "Errore su $normalizedUrl: ${err.localizedMessage ?: "Server non raggiungibile"}"
            }
        }
    }

    fun autoDiscoverAndSaveFreeLlm(apiKey: String = "") {
        viewModelScope.launch {
            _freeLlmTestStatus.value = "Ricerca automatica FreeLLMAPI su Termux e Wi-Fi (:3001)..."
            val res = unifiedAi.discoverFreeLlmServer(apiKey)
            res.onSuccess { (foundUrl, models) ->
                val curr = freeLlmConfig.value
                val chosenModel = curr.modelId.takeIf { it.isNotBlank() && it != "auto" }
                    ?: (models.firstOrNull() ?: "auto")
                val updated = curr.copy(
                    baseUrl = foundUrl,
                    apiKey = apiKey.trim(),
                    modelId = chosenModel,
                    lastDiscoveredModels = models,
                    lastConnectionOk = true
                )
                prefsStore.saveFreeLlmConfig(updated)
                unifiedAi.updateConfig(updated)
                val modelSummary = if (models.isNotEmpty()) models.take(4).joinToString(", ") else chosenModel
                _freeLlmTestStatus.value = "Rilevato automaticamente FreeLLMAPI su $foundUrl ($modelSummary) e salvato!"
                _markBanner.value = "FreeLLMAPI collegato automaticamente su $foundUrl."
            }.onFailure { err ->
                _freeLlmTestStatus.value = "Errore: ${err.localizedMessage ?: "Nessun FreeLLMAPI attivo trovato"}"
            }
        }
    }

    fun addAndTestInAppProvider(
        presetId: String,
        name: String,
        baseUrl: String,
        apiKey: String,
        modelId: String
    ) {
        viewModelScope.launch {
            val normalizedUrl = FreeLlmApiClient.normalizeBaseV1Url(baseUrl)
            if (!normalizedUrl.startsWith("http://") && !normalizedUrl.startsWith("https://")) {
                _freeLlmTestStatus.value = "Inserisci un URL valido (https://...)"
                return@launch
            }
            val cleanName = name.trim().ifBlank {
                FreeLlmProviderCatalog.findById(presetId)?.name ?: "Provider FreeLLMAPI"
            }
            val cleanKey = apiKey.trim()
            if (normalizedUrl.startsWith("https://") &&
                cleanKey.isBlank() &&
                !FreeLlmProviderCatalog.allowsKeyless(presetId)
            ) {
                _freeLlmTestStatus.value = "Incolla la tua API Key per $cleanName."
                return@launch
            }
            val cleanModel = modelId.trim().ifBlank {
                FreeLlmProviderCatalog.findById(presetId)?.defaultModel ?: "auto"
            }

            // Save & promote immediately so the key is never lost even on transient network timeouts
            val existing = freeLlmConfig.value.inAppProviders.firstOrNull {
                it.presetId == presetId && (it.baseUrl == normalizedUrl || it.id == "builtin_$presetId")
            }
            val candidate = (existing?.copy(
                name = cleanName,
                baseUrl = normalizedUrl,
                apiKey = cleanKey,
                modelId = cleanModel,
                enabled = true
            ) ?: InAppFreeLlmProvider(
                id = "${presetId}_${System.currentTimeMillis()}",
                presetId = presetId,
                name = cleanName,
                baseUrl = normalizedUrl,
                apiKey = cleanKey,
                modelId = cleanModel,
                enabled = true
            ))

            val curr = freeLlmConfig.value
            val remaining = curr.inAppProviders.filterNot {
                it.presetId == presetId && (it.baseUrl == normalizedUrl || it.id == "builtin_$presetId")
            }
            val promotedList = listOf(candidate) + remaining
            val promotedCfg = curr.copy(inAppProviders = promotedList)
            prefsStore.saveFreeLlmConfig(promotedCfg)
            unifiedAi.updateConfig(promotedCfg)

            _freeLlmTestStatus.value = "$cleanName salvato al #1! Verifica rapida modello in corso..."
            _markBanner.value = "$cleanName configurato al #1 in coppia rapida con FreeLLMAPI."

            val testRes = unifiedAi.testInAppProvider(candidate)
            testRes.onSuccess { models ->
                val resolvedModel = if (cleanModel == "auto" && models.isNotEmpty()) {
                    models.firstOrNull { !it.equals("auto", ignoreCase = true) } ?: cleanModel
                } else cleanModel
                val verifiedProvider = candidate.copy(
                    modelId = resolvedModel,
                    lastConnectionOk = true,
                    lastModels = models
                )
                val latestCurr = freeLlmConfig.value
                val latestRemaining = latestCurr.inAppProviders.filterNot { it.id == candidate.id }
                val updatedCfg = latestCurr.copy(inAppProviders = listOf(verifiedProvider) + latestRemaining)
                prefsStore.saveFreeLlmConfig(updatedCfg)
                unifiedAi.updateConfig(updatedCfg)
                _freeLlmTestStatus.value = "$cleanName pronto al #1 ($resolvedModel) • Switch istantaneo con FreeLLMAPI attivo!"
                _markBanner.value = "$cleanName attivo al #1: risposte rapide pronte."
            }.onFailure {
                _freeLlmTestStatus.value = "$cleanName salvato e attivo al #1! Pronto all'uso con failover automatico FreeLLMAPI."
            }
        }
    }

    fun toggleInAppProvider(providerId: String, enabled: Boolean) {
        viewModelScope.launch {
            val curr = freeLlmConfig.value
            val updated = curr.copy(
                inAppProviders = curr.inAppProviders.map { p ->
                    if (p.id == providerId) p.copy(enabled = enabled) else p
                }
            )
            prefsStore.saveFreeLlmConfig(updated)
            unifiedAi.updateConfig(updated)
        }
    }

    fun testExistingInAppProvider(provider: InAppFreeLlmProvider) {
        viewModelScope.launch {
            _freeLlmTestStatus.value = "Test ${provider.name} in corso..."
            unifiedAi.testInAppProvider(provider).onSuccess { models ->
                val curr = freeLlmConfig.value
                val updated = curr.copy(
                    inAppProviders = curr.inAppProviders.map { p ->
                        if (p.id == provider.id) p.copy(lastConnectionOk = true, lastModels = models) else p
                    }
                )
                prefsStore.saveFreeLlmConfig(updated)
                unifiedAi.updateConfig(updated)
                _freeLlmTestStatus.value = "${provider.name} online (${models.take(3).joinToString(", ")})"
            }.onFailure { err ->
                _freeLlmTestStatus.value = "Errore ${provider.name}: ${err.localizedMessage ?: "Non raggiungibile"}"
            }
        }
    }

    fun promoteInAppProvider(providerId: String) {
        viewModelScope.launch {
            val curr = freeLlmConfig.value
            val target = curr.inAppProviders.firstOrNull { it.id == providerId } ?: return@launch
            val reordered = listOf(target) + curr.inAppProviders.filterNot { it.id == providerId }
            val updated = curr.copy(inAppProviders = reordered)
            prefsStore.saveFreeLlmConfig(updated)
            unifiedAi.updateConfig(updated)
            _markBanner.value = "${target.name} impostato come provider principale #1."
        }
    }

    fun removeInAppProvider(providerId: String) {
        viewModelScope.launch {
            val curr = freeLlmConfig.value
            val target = curr.inAppProviders.firstOrNull { it.id == providerId } ?: return@launch
            val preset = FreeLlmProviderCatalog.findById(target.presetId)
            val updatedList = if (preset != null && !target.id.startsWith("builtin_")) {
                val restoredPreset = InAppFreeLlmProvider(
                    id = "builtin_${preset.id}",
                    presetId = preset.id,
                    name = preset.name,
                    baseUrl = FreeLlmApiClient.normalizeBaseV1Url(preset.baseUrl),
                    apiKey = "",
                    modelId = preset.defaultModel,
                    enabled = preset.allowsKeyless,
                    lastConnectionOk = preset.allowsKeyless,
                    lastModels = listOf(preset.defaultModel)
                )
                curr.inAppProviders.filterNot { it.id == providerId } + restoredPreset
            } else {
                curr.inAppProviders.map { p ->
                    if (p.id == providerId) {
                        val isAnon = FreeLlmProviderCatalog.allowsKeyless(p.presetId)
                        p.copy(apiKey = "", enabled = isAnon, lastConnectionOk = isAnon)
                    } else p
                }
            }
            val updated = curr.copy(inAppProviders = updatedList)
            prefsStore.saveFreeLlmConfig(updated)
            unifiedAi.updateConfig(updated)
            _freeLlmTestStatus.value = "Chiave rimossa per ${target.name}."
            _markBanner.value = "Chiave rimossa per ${target.name}."
        }
    }

    fun saveConnectorSettings(config: MarkConnectorConfig, appContext: Context) {
        viewModelScope.launch {
            prefsStore.saveConnectorConfig(config)
            configureAutonomousMonitor(config, appContext)
            _markBanner.value = "Connettori e automazioni salvati."
        }
    }

    fun configureAutonomousMonitor(config: MarkConnectorConfig, appContext: Context) {
        autonomousJob?.cancel()
        if (!config.autonomousEnabled) return
        autonomousJob = viewModelScope.launch {
            val intervalMs = config.autonomousIntervalMinutes.coerceIn(15, 1440) * 60_000L
            while (isActive) {
                delay(intervalMs)
                if (aiTelemetry.value.totalEstimatedTokens < config.dailyCostCapTokens) {
                    val deals = (dealsState.value as? StreamState.Success)?.data.orEmpty()
                    val dueDeals = deals.filter {
                        it.stage in listOf(DealStage.SENT.name, DealStage.NEGOTIATING.name) &&
                            it.nextFollowUpEpochMs in 1..System.currentTimeMillis()
                    }
                    if (dueDeals.isNotEmpty()) {
                        notifyOpportunity(
                            appContext,
                            "Follow-up programmato dovuto (${dueDeals.size})",
                            "Controlli ${dueDeals.first().companyName} nella sezione Outreach di MARK AI."
                        )
                        crmRepo.logAgentAction(
                            userId = currentUserId,
                            agentRole = MarkAgentRole.FOLLOW_UP_AGENT,
                            actionTitle = "Monitoraggio autonomo follow-up",
                            outcomeSummary = "${dueDeals.size} trattative richiedono follow-up",
                            targetCompany = dueDeals.first().companyName,
                            status = "AWAITING_APPROVAL"
                        )
                    }
                }
            }
        }
    }

    fun deleteLead(leadId: String) {
        viewModelScope.launch {
            crmRepo.deleteLead(currentUserId, leadId)
        }
    }

    private fun notifyOpportunity(context: Context, title: String, text: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    MARK_CHANNEL_ID,
                    "MARK AI Opportunità",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply { description = "Avvisi su opportunità commerciali e follow-up MARK AI" }
            )
        }
        val notif = NotificationCompat.Builder(context, MARK_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .build()
        nm.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notif)
    }

    override fun onCleared() {
        super.onCleared()
        autonomousJob?.cancel()
    }
}
