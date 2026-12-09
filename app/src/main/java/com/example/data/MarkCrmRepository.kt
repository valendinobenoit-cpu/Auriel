package com.example.data

import android.content.Context
import com.example.data.local.AppDatabase
import com.example.data.local.MarkAgentTaskLogEntity
import com.example.data.local.MarkCompanyLeadEntity
import com.example.data.local.MarkContactEntity
import com.example.data.local.MarkDealOfferEntity
import com.example.data.local.MarkLocalDao
import com.example.data.local.MarkOutreachCampaignEntity
import com.example.data.local.MarkStrategyInsightEntity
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import kotlin.math.roundToInt

class MarkCrmRepository(
    private val dao: MarkLocalDao
) {
    constructor(db: AppDatabase) : this(db.markDao())
    constructor(context: Context) : this(AppDatabase.getInstance(context))

    fun observeLeads(userId: String): Flow<List<MarkCompanyLead>> =
        dao.observeLeads(userId).map { list -> list.map { it.toDomain() } }

    fun observeContacts(userId: String): Flow<List<MarkContact>> =
        dao.observeContacts(userId).map { list -> list.map { it.toDomain() } }

    fun observeDeals(userId: String): Flow<List<MarkDealOffer>> =
        dao.observeDeals(userId).map { list -> list.map { it.toDomain() } }

    fun observeCampaigns(userId: String): Flow<List<MarkOutreachCampaign>> =
        dao.observeCampaigns(userId).map { list -> list.map { it.toDomain() } }

    fun observeLogs(userId: String): Flow<List<MarkAgentTaskLog>> =
        dao.observeLogs(userId).map { list -> list.map { it.toDomain() } }

    fun observeInsights(userId: String): Flow<List<MarkStrategyInsight>> =
        dao.observeInsights(userId).map { list -> list.map { it.toDomain() } }

    suspend fun saveLead(userId: String, lead: MarkCompanyLead): Result<String> {
        return try {
            val id = lead.id.ifBlank { UUID.randomUUID().toString() }
            val now = System.currentTimeMillis()
            dao.insertLead(
                MarkCompanyLeadEntity(
                    id = id,
                    userId = userId,
                    companyName = lead.companyName.trim().ifBlank { "Azienda" }.take(160),
                    domain = lead.domain.trim().lowercase().take(160),
                    websiteUrl = lead.websiteUrl.trim().take(400),
                    category = LeadCategory.fromRaw(lead.category).name,
                    industry = lead.industry.trim().take(120),
                    opportunityScore = lead.opportunityScore.coerceIn(1, 100),
                    compatibilityScore = lead.compatibilityScore.coerceIn(1, 100),
                    estimatedValueEur = lead.estimatedValueEur.coerceIn(0, 10_000_000),
                    summary = lead.summary.trim().take(1500),
                    socialLinks = lead.socialLinks.take(10),
                    dataSourceUrl = lead.dataSourceUrl.trim().take(400),
                    verified = lead.verified,
                    status = lead.status.ifBlank { "DISCOVERED" },
                    createdAtEpochMs = if (lead.createdAtEpochMs > 0L) lead.createdAtEpochMs else now,
                    updatedAtEpochMs = now
                )
            )
            Result.success(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateLeadStatus(userId: String, leadId: String, status: String): Result<Unit> {
        return try {
            dao.updateLeadStatus(userId, leadId, status, System.currentTimeMillis())
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteLead(userId: String, leadId: String): Result<Unit> {
        return try {
            dao.deleteLead(userId, leadId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveContact(userId: String, contact: MarkContact): Result<String> {
        return try {
            val id = contact.id.ifBlank { UUID.randomUUID().toString() }
            val now = System.currentTimeMillis()
            dao.insertContact(
                MarkContactEntity(
                    id = id,
                    userId = userId,
                    leadId = contact.leadId.take(128),
                    companyName = contact.companyName.trim().ifBlank { "Azienda" }.take(160),
                    fullName = contact.fullName.trim().ifBlank { "Contatto Pubblico" }.take(140),
                    roleTitle = contact.roleTitle.trim().take(120),
                    email = contact.email.trim().take(200),
                    sourceUrl = contact.sourceUrl.trim().take(400),
                    classification = ContactClassification.fromRaw(contact.classification).name,
                    gdprBasis = contact.gdprBasis.ifBlank { "PUBLIC_PRESS_CONTACT" },
                    verified = contact.verified,
                    createdAtEpochMs = if (contact.createdAtEpochMs > 0L) contact.createdAtEpochMs else now,
                    updatedAtEpochMs = now
                )
            )
            Result.success(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateContactClassification(
        userId: String,
        contactId: String,
        classification: ContactClassification
    ): Result<Unit> {
        return try {
            dao.updateContactClassification(userId, contactId, classification.name, System.currentTimeMillis())
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveDeal(userId: String, deal: MarkDealOffer): Result<String> {
        return try {
            val id = deal.id.ifBlank { UUID.randomUUID().toString() }
            val now = System.currentTimeMillis()
            dao.insertDeal(
                MarkDealOfferEntity(
                    id = id,
                    userId = userId,
                    leadId = deal.leadId.take(128),
                    companyName = deal.companyName.trim().ifBlank { "Azienda" }.take(160),
                    title = deal.title.trim().ifBlank { "Proposta Commerciale" }.take(200),
                    stage = DealStage.fromRaw(deal.stage).name,
                    estimatedValueEur = deal.estimatedValueEur.coerceIn(0, 10_000_000),
                    realizedValueEur = deal.realizedValueEur.coerceIn(0, 10_000_000),
                    sponsorTier = deal.sponsorTier.trim().take(80),
                    proposalSummary = deal.proposalSummary.trim().take(3000),
                    emailSubject = deal.emailSubject.trim().take(300),
                    emailDraft = deal.emailDraft.trim().take(6000),
                    pricingStrategy = deal.pricingStrategy.trim().take(2000),
                    humanApproved = deal.humanApproved,
                    nextFollowUpEpochMs = deal.nextFollowUpEpochMs.coerceAtLeast(0L),
                    createdAtEpochMs = if (deal.createdAtEpochMs > 0L) deal.createdAtEpochMs else now,
                    updatedAtEpochMs = now
                )
            )
            Result.success(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateDealStage(
        userId: String,
        dealId: String,
        stage: DealStage,
        humanApproved: Boolean? = null,
        realizedValueEur: Int? = null
    ): Result<Unit> {
        return try {
            val existing = dao.getDealOnce(userId, dealId)
            val resolvedApproved = humanApproved ?: existing?.humanApproved ?: false
            val resolvedRealized = realizedValueEur?.coerceIn(0, 10_000_000)
                ?: existing?.realizedValueEur
                ?: 0
            dao.updateDealStage(
                userId = userId,
                id = dealId,
                stage = stage.name,
                humanApproved = resolvedApproved,
                realizedValueEur = resolvedRealized,
                updatedAt = System.currentTimeMillis()
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveCampaign(userId: String, campaign: MarkOutreachCampaign): Result<String> {
        return try {
            val id = campaign.id.ifBlank { UUID.randomUUID().toString() }
            val now = System.currentTimeMillis()
            dao.insertCampaign(
                MarkOutreachCampaignEntity(
                    id = id,
                    userId = userId,
                    dealId = campaign.dealId.take(128),
                    companyName = campaign.companyName.trim().ifBlank { "Azienda" }.take(160),
                    recipientEmail = campaign.recipientEmail.trim().take(200),
                    channel = campaign.channel.ifBlank { "EMAIL_INTENT" },
                    status = CampaignStatus.fromRaw(campaign.status).name,
                    gdprCompliant = campaign.gdprCompliant,
                    humanApproved = campaign.humanApproved,
                    sentCount = campaign.sentCount.coerceIn(0, 1000),
                    replyCount = campaign.replyCount.coerceIn(0, 1000),
                    followUpDays = campaign.followUpDays.coerceIn(1, 90),
                    notes = campaign.notes.trim().take(1000),
                    createdAtEpochMs = if (campaign.createdAtEpochMs > 0L) campaign.createdAtEpochMs else now,
                    updatedAtEpochMs = now
                )
            )
            Result.success(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateCampaignProgress(
        userId: String,
        campaignId: String,
        status: CampaignStatus,
        humanApproved: Boolean,
        sentCount: Int,
        replyCount: Int
    ): Result<Unit> {
        return try {
            dao.updateCampaignProgress(
                userId = userId,
                id = campaignId,
                status = status.name,
                humanApproved = humanApproved,
                sentCount = sentCount.coerceIn(0, 1000),
                replyCount = replyCount.coerceIn(0, 1000),
                updatedAt = System.currentTimeMillis()
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun logAgentAction(
        userId: String,
        agentRole: MarkAgentRole,
        actionTitle: String,
        outcomeSummary: String,
        targetCompany: String,
        estimatedTokens: Int = 0,
        status: String = "SUCCESS"
    ): Result<Unit> {
        return try {
            dao.insertLog(
                MarkAgentTaskLogEntity(
                    id = UUID.randomUUID().toString(),
                    userId = userId,
                    agentRole = agentRole.name,
                    actionTitle = actionTitle.trim().ifBlank { "Operazione" }.take(200),
                    outcomeSummary = outcomeSummary.trim().take(1500),
                    targetCompany = targetCompany.trim().take(160),
                    estimatedTokens = estimatedTokens.coerceIn(0, 500_000),
                    status = if (status in listOf("SUCCESS", "AWAITING_APPROVAL", "SKIPPED", "ERROR")) status else "SUCCESS",
                    createdAtEpochMs = System.currentTimeMillis()
                )
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveInsight(userId: String, insight: MarkStrategyInsight): Result<Unit> {
        return try {
            val id = insight.id.ifBlank { UUID.randomUUID().toString() }
            dao.insertInsight(
                MarkStrategyInsightEntity(
                    id = id,
                    userId = userId,
                    title = insight.title.trim().ifBlank { "Analisi Strategica" }.take(200),
                    metricBasis = insight.metricBasis.trim().take(500),
                    recommendation = insight.recommendation.trim().take(1500),
                    conversionRatePercent = insight.conversionRatePercent.coerceIn(0, 100),
                    createdAtEpochMs = if (insight.createdAtEpochMs > 0L) insight.createdAtEpochMs else System.currentTimeMillis()
                )
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    companion object {
        fun isDuplicateLead(
            existingLeads: List<MarkCompanyLead>,
            domain: String,
            companyName: String
        ): Boolean {
            val cleanDomain = domain.trim().lowercase().removePrefix("www.")
            val cleanName = companyName.trim().lowercase()
            return existingLeads.any {
                (cleanDomain.isNotEmpty() && it.domain.lowercase().removePrefix("www.") == cleanDomain) ||
                    (cleanName.isNotEmpty() && it.companyName.trim().lowercase() == cleanName)
            }
        }

        fun computeReportSummary(
            leads: List<MarkCompanyLead>,
            contacts: List<MarkContact>,
            deals: List<MarkDealOffer>,
            campaigns: List<MarkOutreachCampaign>
        ): MarkReportSummary {
            val avgScore = if (leads.isEmpty()) 0 else leads.map { it.opportunityScore }.average().roundToInt()
            val closedWon = deals.filter { it.stage == DealStage.WON.name }
            val openDeals = deals.filter {
                it.stage in listOf(
                    DealStage.QUALIFIED.name,
                    DealStage.PROPOSAL_DRAFT.name,
                    DealStage.AWAITING_APPROVAL.name,
                    DealStage.SENT.name,
                    DealStage.NEGOTIATING.name
                )
            }
            val realizedEur = closedWon.sumOf {
                if (it.realizedValueEur > 0) it.realizedValueEur else it.estimatedValueEur
            }
            val potentialEur = openDeals.sumOf { it.estimatedValueEur }
            val sponsors = leads.count {
                it.category == LeadCategory.SPONSOR.name || it.category == LeadCategory.BRAND.name
            }
            val verifiedCnts = contacts.count { it.verified }
            val activeCamps = campaigns.count {
                it.status in listOf(
                    CampaignStatus.AWAITING_APPROVAL.name,
                    CampaignStatus.DISPATCHED.name,
                    CampaignStatus.REPLIED.name,
                    CampaignStatus.FOLLOW_UP_DUE.name
                )
            }
            return MarkReportSummary(
                totalOpportunities = leads.size,
                potentialSponsors = sponsors,
                verifiedContacts = verifiedCnts,
                activeCampaigns = activeCamps,
                emailsSent = campaigns.sumOf { it.sentCount },
                repliesReceived = campaigns.sumOf { it.replyCount },
                openNegotiations = openDeals.size,
                closedDeals = closedWon.size,
                realizedRevenueEur = realizedEur,
                potentialRevenueEur = potentialEur,
                averageOpportunityScore = avgScore
            )
        }
    }
}
