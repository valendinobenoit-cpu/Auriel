package com.example.model

enum class MarkAgentRole(val labelIt: String, val badgeIt: String) {
    COORDINATOR("Coordinator", "ORCH"),
    RESEARCH_AGENT("Research Agent", "RES"),
    CONTACT_AGENT("Contact Agent", "CNT"),
    ANALYST_AGENT("Analyst Agent", "ANL"),
    SALES_AGENT("Sales Agent", "SLS"),
    OUTREACH_AGENT("Outreach Agent", "OUT"),
    FOLLOW_UP_AGENT("Follow-Up Agent", "FLW"),
    REPORT_AGENT("Report Agent", "RPT");

    companion object {
        fun fromRaw(raw: String?): MarkAgentRole =
            entries.firstOrNull { it.name == raw } ?: COORDINATOR
    }
}

enum class LeadCategory(val labelIt: String) {
    BRAND("Brand"),
    SPONSOR("Sponsor"),
    AGENCY("Agenzia"),
    CREATOR_PARTNER("Creator"),
    ENTERPRISE("Azienda B2B");

    companion object {
        fun fromRaw(raw: String?): LeadCategory =
            entries.firstOrNull { it.name == raw } ?: BRAND
    }
}

enum class DealStage(val labelIt: String) {
    DISCOVERED("Scoperta"),
    QUALIFIED("Qualificata"),
    PROPOSAL_DRAFT("Bozza Offerta"),
    AWAITING_APPROVAL("Attesa Approvazione"),
    SENT("Inviata"),
    NEGOTIATING("In Trattativa"),
    WON("Conclusa"),
    LOST("Chiusa / Persa");

    companion object {
        fun fromRaw(raw: String?): DealStage =
            entries.firstOrNull { it.name == raw } ?: DISCOVERED
    }
}

enum class ContactClassification(val labelIt: String) {
    HOT("Caldo"),
    WARM("Tiepido"),
    COLD("Freddo"),
    DO_NOT_CONTACT("Opt-Out / GDPR");

    companion object {
        fun fromRaw(raw: String?): ContactClassification =
            entries.firstOrNull { it.name == raw } ?: WARM
    }
}

enum class CampaignStatus(val labelIt: String) {
    DRAFT("Bozza"),
    AWAITING_APPROVAL("Richiede Approvazione"),
    DISPATCHED("Inviata"),
    REPLIED("Risposta Ricevuta"),
    FOLLOW_UP_DUE("Follow-up Dovuto"),
    CONVERTED("Convertita"),
    OPT_OUT("Disiscritto");

    companion object {
        fun fromRaw(raw: String?): CampaignStatus =
            entries.firstOrNull { it.name == raw } ?: DRAFT
    }
}

// --- Local Persisted CRM & Agent Models ---

data class MarkCompanyLead(
    val id: String = "",
    val userId: String = "",
    val companyName: String = "",
    val domain: String = "",
    val websiteUrl: String = "",
    val category: String = LeadCategory.BRAND.name,
    val industry: String = "",
    val opportunityScore: Int = 50,
    val compatibilityScore: Int = 50,
    val estimatedValueEur: Int = 0,
    val summary: String = "",
    val socialLinks: List<String> = emptyList(),
    val dataSourceUrl: String = "",
    val verified: Boolean = false,
    val status: String = "DISCOVERED",
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
)

data class MarkContact(
    val id: String = "",
    val userId: String = "",
    val leadId: String = "",
    val companyName: String = "",
    val fullName: String = "",
    val roleTitle: String = "",
    val email: String = "",
    val sourceUrl: String = "",
    val classification: String = ContactClassification.WARM.name,
    val gdprBasis: String = "PUBLIC_PRESS_CONTACT",
    val verified: Boolean = false,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
)

data class MarkDealOffer(
    val id: String = "",
    val userId: String = "",
    val leadId: String = "",
    val companyName: String = "",
    val title: String = "",
    val stage: String = DealStage.PROPOSAL_DRAFT.name,
    val estimatedValueEur: Int = 0,
    val realizedValueEur: Int = 0,
    val sponsorTier: String = "Standard",
    val proposalSummary: String = "",
    val emailSubject: String = "",
    val emailDraft: String = "",
    val pricingStrategy: String = "",
    val humanApproved: Boolean = false,
    val nextFollowUpEpochMs: Long = 0L,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
)

data class MarkOutreachCampaign(
    val id: String = "",
    val userId: String = "",
    val dealId: String = "",
    val companyName: String = "",
    val recipientEmail: String = "",
    val channel: String = "EMAIL_INTENT",
    val status: String = CampaignStatus.AWAITING_APPROVAL.name,
    val gdprCompliant: Boolean = true,
    val humanApproved: Boolean = false,
    val sentCount: Int = 0,
    val replyCount: Int = 0,
    val followUpDays: Int = 5,
    val notes: String = "",
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
)

data class MarkAgentTaskLog(
    val id: String = "",
    val userId: String = "",
    val agentRole: String = MarkAgentRole.COORDINATOR.name,
    val actionTitle: String = "",
    val outcomeSummary: String = "",
    val targetCompany: String = "",
    val estimatedTokens: Int = 0,
    val status: String = "SUCCESS",
    val createdAtEpochMs: Long = 0L
)

data class MarkStrategyInsight(
    val id: String = "",
    val userId: String = "",
    val title: String = "",
    val metricBasis: String = "",
    val recommendation: String = "",
    val conversionRatePercent: Int = 0,
    val createdAtEpochMs: Long = 0L
)

// --- Live Research & Report Aggregations ---

data class DiscoveredWebCompany(
    val companyName: String,
    val domain: String,
    val websiteUrl: String,
    val pageTitle: String,
    val metaDescription: String,
    val publicEmails: List<String>,
    val socialLinks: List<String>,
    val dataSourceUrl: String,
    val wikiSummary: String? = null
)

data class MarkReportSummary(
    val totalOpportunities: Int = 0,
    val potentialSponsors: Int = 0,
    val verifiedContacts: Int = 0,
    val activeCampaigns: Int = 0,
    val emailsSent: Int = 0,
    val repliesReceived: Int = 0,
    val openNegotiations: Int = 0,
    val closedDeals: Int = 0,
    val realizedRevenueEur: Int = 0,
    val potentialRevenueEur: Int = 0,
    val averageOpportunityScore: Int = 0
)
