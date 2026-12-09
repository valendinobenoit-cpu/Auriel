package com.example.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.example.model.MarkAgentTaskLog
import com.example.model.MarkCompanyLead
import com.example.model.MarkContact
import com.example.model.MarkDealOffer
import com.example.model.MarkOutreachCampaign
import com.example.model.MarkStrategyInsight
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "mark_leads")
data class MarkCompanyLeadEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val companyName: String,
    val domain: String,
    val websiteUrl: String,
    val category: String,
    val industry: String,
    val opportunityScore: Int,
    val compatibilityScore: Int,
    val estimatedValueEur: Int,
    val summary: String,
    val socialLinks: List<String>,
    val dataSourceUrl: String,
    val verified: Boolean,
    val status: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
) {
    fun toDomain(): MarkCompanyLead = MarkCompanyLead(
        id = id,
        userId = userId,
        companyName = companyName,
        domain = domain,
        websiteUrl = websiteUrl,
        category = category,
        industry = industry,
        opportunityScore = opportunityScore,
        compatibilityScore = compatibilityScore,
        estimatedValueEur = estimatedValueEur,
        summary = summary,
        socialLinks = socialLinks,
        dataSourceUrl = dataSourceUrl,
        verified = verified,
        status = status,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs
    )
}

@Entity(tableName = "mark_contacts")
data class MarkContactEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val leadId: String,
    val companyName: String,
    val fullName: String,
    val roleTitle: String,
    val email: String,
    val sourceUrl: String,
    val classification: String,
    val gdprBasis: String,
    val verified: Boolean,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
) {
    fun toDomain(): MarkContact = MarkContact(
        id = id,
        userId = userId,
        leadId = leadId,
        companyName = companyName,
        fullName = fullName,
        roleTitle = roleTitle,
        email = email,
        sourceUrl = sourceUrl,
        classification = classification,
        gdprBasis = gdprBasis,
        verified = verified,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs
    )
}

@Entity(tableName = "mark_deals")
data class MarkDealOfferEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val leadId: String,
    val companyName: String,
    val title: String,
    val stage: String,
    val estimatedValueEur: Int,
    val realizedValueEur: Int,
    val sponsorTier: String,
    val proposalSummary: String,
    val emailSubject: String,
    val emailDraft: String,
    val pricingStrategy: String,
    val humanApproved: Boolean,
    val nextFollowUpEpochMs: Long,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
) {
    fun toDomain(): MarkDealOffer = MarkDealOffer(
        id = id,
        userId = userId,
        leadId = leadId,
        companyName = companyName,
        title = title,
        stage = stage,
        estimatedValueEur = estimatedValueEur,
        realizedValueEur = realizedValueEur,
        sponsorTier = sponsorTier,
        proposalSummary = proposalSummary,
        emailSubject = emailSubject,
        emailDraft = emailDraft,
        pricingStrategy = pricingStrategy,
        humanApproved = humanApproved,
        nextFollowUpEpochMs = nextFollowUpEpochMs,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs
    )
}

@Entity(tableName = "mark_campaigns")
data class MarkOutreachCampaignEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val dealId: String,
    val companyName: String,
    val recipientEmail: String,
    val channel: String,
    val status: String,
    val gdprCompliant: Boolean,
    val humanApproved: Boolean,
    val sentCount: Int,
    val replyCount: Int,
    val followUpDays: Int,
    val notes: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
) {
    fun toDomain(): MarkOutreachCampaign = MarkOutreachCampaign(
        id = id,
        userId = userId,
        dealId = dealId,
        companyName = companyName,
        recipientEmail = recipientEmail,
        channel = channel,
        status = status,
        gdprCompliant = gdprCompliant,
        humanApproved = humanApproved,
        sentCount = sentCount,
        replyCount = replyCount,
        followUpDays = followUpDays,
        notes = notes,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs
    )
}

@Entity(tableName = "mark_logs")
data class MarkAgentTaskLogEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val agentRole: String,
    val actionTitle: String,
    val outcomeSummary: String,
    val targetCompany: String,
    val estimatedTokens: Int,
    val status: String,
    val createdAtEpochMs: Long
) {
    fun toDomain(): MarkAgentTaskLog = MarkAgentTaskLog(
        id = id,
        userId = userId,
        agentRole = agentRole,
        actionTitle = actionTitle,
        outcomeSummary = outcomeSummary,
        targetCompany = targetCompany,
        estimatedTokens = estimatedTokens,
        status = status,
        createdAtEpochMs = createdAtEpochMs
    )
}

@Entity(tableName = "mark_insights")
data class MarkStrategyInsightEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val title: String,
    val metricBasis: String,
    val recommendation: String,
    val conversionRatePercent: Int,
    val createdAtEpochMs: Long
) {
    fun toDomain(): MarkStrategyInsight = MarkStrategyInsight(
        id = id,
        userId = userId,
        title = title,
        metricBasis = metricBasis,
        recommendation = recommendation,
        conversionRatePercent = conversionRatePercent,
        createdAtEpochMs = createdAtEpochMs
    )
}

@Dao
interface MarkLocalDao {
    @Query("SELECT * FROM mark_leads WHERE userId = :userId ORDER BY opportunityScore DESC")
    fun observeLeads(userId: String): Flow<List<MarkCompanyLeadEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLead(lead: MarkCompanyLeadEntity)

    @Query("UPDATE mark_leads SET status = :status, updatedAtEpochMs = :updatedAt WHERE id = :id AND userId = :userId")
    suspend fun updateLeadStatus(userId: String, id: String, status: String, updatedAt: Long)

    @Query("DELETE FROM mark_leads WHERE id = :id AND userId = :userId")
    suspend fun deleteLead(userId: String, id: String)

    @Query("SELECT * FROM mark_contacts WHERE userId = :userId ORDER BY createdAtEpochMs DESC")
    fun observeContacts(userId: String): Flow<List<MarkContactEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertContact(contact: MarkContactEntity)

    @Query("UPDATE mark_contacts SET classification = :classification, updatedAtEpochMs = :updatedAt WHERE id = :id AND userId = :userId")
    suspend fun updateContactClassification(userId: String, id: String, classification: String, updatedAt: Long)

    @Query("SELECT * FROM mark_deals WHERE userId = :userId ORDER BY createdAtEpochMs DESC")
    fun observeDeals(userId: String): Flow<List<MarkDealOfferEntity>>

    @Query("SELECT * FROM mark_deals WHERE id = :id AND userId = :userId LIMIT 1")
    suspend fun getDealOnce(userId: String, id: String): MarkDealOfferEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeal(deal: MarkDealOfferEntity)

    @Query("UPDATE mark_deals SET stage = :stage, humanApproved = :humanApproved, realizedValueEur = :realizedValueEur, updatedAtEpochMs = :updatedAt WHERE id = :id AND userId = :userId")
    suspend fun updateDealStage(
        userId: String,
        id: String,
        stage: String,
        humanApproved: Boolean,
        realizedValueEur: Int,
        updatedAt: Long
    )

    @Query("SELECT * FROM mark_campaigns WHERE userId = :userId ORDER BY createdAtEpochMs DESC")
    fun observeCampaigns(userId: String): Flow<List<MarkOutreachCampaignEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCampaign(campaign: MarkOutreachCampaignEntity)

    @Query("UPDATE mark_campaigns SET status = :status, humanApproved = :humanApproved, sentCount = :sentCount, replyCount = :replyCount, updatedAtEpochMs = :updatedAt WHERE id = :id AND userId = :userId")
    suspend fun updateCampaignProgress(
        userId: String,
        id: String,
        status: String,
        humanApproved: Boolean,
        sentCount: Int,
        replyCount: Int,
        updatedAt: Long
    )

    @Query("SELECT * FROM mark_logs WHERE userId = :userId ORDER BY createdAtEpochMs DESC LIMIT 60")
    fun observeLogs(userId: String): Flow<List<MarkAgentTaskLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: MarkAgentTaskLogEntity)

    @Query("SELECT * FROM mark_insights WHERE userId = :userId ORDER BY createdAtEpochMs DESC LIMIT 20")
    fun observeInsights(userId: String): Flow<List<MarkStrategyInsightEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertInsight(insight: MarkStrategyInsightEntity)
}
