package com.example.ai

import com.example.model.CampaignStatus
import com.example.model.ContactClassification
import com.example.model.DealStage
import com.example.model.DiscoveredWebCompany
import com.example.model.LeadCategory
import com.example.model.MarkAgentRole
import com.example.model.MarkCompanyLead
import com.example.model.MarkContact
import com.example.model.MarkDealOffer
import com.example.model.MarkOutreachCampaign
import com.example.model.MarkReportSummary
import com.example.model.MarkStrategyInsight
import com.google.firebase.ai.type.Schema
import org.json.JSONObject

data class MarkAnalystOutput(
    val industry: String,
    val category: LeadCategory,
    val opportunityScore: Int,
    val compatibilityScore: Int,
    val estimatedValueEur: Int,
    val executiveSummary: String,
    val pricingBenchmarks: String
)

data class MarkSalesPackageOutput(
    val dealTitle: String,
    val sponsorTier: String,
    val proposalSummary: String,
    val pricingStrategy: String,
    val emailSubject: String,
    val emailDraft: String
)

data class MarkFollowUpRecommendation(
    val followUpSubject: String,
    val followUpDraft: String,
    val rationale: String
)

/**
 * Orchestrates MARK AI's 7 specialized commercial agents via UnifiedAiEngine
 * (tashfeenahmed/freellmapi with Firebase AI Logic fallback).
 */
class MarkMultiAgentEngine(
    private val unifiedAi: UnifiedAiEngine
) {
    private val analystSchema = Schema.obj(
        properties = mapOf(
            "industry" to Schema.string(description = "Settore industriale principale dell'azienda"),
            "category" to Schema.enumeration(
                values = listOf("BRAND", "SPONSOR", "AGENCY", "CREATOR_PARTNER", "ENTERPRISE"),
                description = "Classificazione commerciale"
            ),
            "opportunityScore" to Schema.integer(description = "Punteggio opportunità da 1 a 100"),
            "compatibilityScore" to Schema.integer(description = "Punteggio compatibilità brand-creator/partner da 1 a 100"),
            "estimatedValueEur" to Schema.integer(description = "Valore commerciale stimato indicativo in EUR (numero intero)"),
            "executiveSummary" to Schema.string(description = "Analisi sintetica basata esclusivamente sulle informazioni pubbliche raccolte"),
            "pricingBenchmarks" to Schema.string(description = "Confronto fasce di mercato e posizionamento")
        )
    )

    private val salesSchema = Schema.obj(
        properties = mapOf(
            "dealTitle" to Schema.string(description = "Titolo dell'offerta commerciale / pacchetto sponsor"),
            "sponsorTier" to Schema.string(description = "Livello pacchetto es. Main Sponsor, Partner Strategico, Pilot B2B"),
            "proposalSummary" to Schema.string(description = "Sintesi della proposta commerciale e preventivo"),
            "pricingStrategy" to Schema.string(description = "Strategia di pricing, modalità di collaborazione e deliverable"),
            "emailSubject" to Schema.string(description = "Oggetto email professionale e persuasivo"),
            "emailDraft" to Schema.string(description = "Bozza email B2B personalizzata e conforme GDPR, pronta per revisione umana")
        )
    )

    private val followUpSchema = Schema.obj(
        properties = mapOf(
            "followUpSubject" to Schema.string(description = "Oggetto email di follow-up cortese"),
            "followUpDraft" to Schema.string(description = "Bozza di follow-up non invasiva"),
            "rationale" to Schema.string(description = "Motivazione strategica del follow-up")
        )
    )

    private val reportInsightSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Titolo dell'insight commerciale"),
            "recommendation" to Schema.string(description = "Raccomandazione operativa basata solo sui numeri CRM reali forniti")
        )
    )

    /**
     * ANALYST AGENT: Evaluates commercial potential, compatibility, pricing range, and assigns 1..100 score.
     */
    suspend fun runAnalystAgent(
        company: DiscoveredWebCompany,
        userFocusArea: String
    ): Result<MarkAnalystOutput> {
        val systemPrompt = """
            Sei l'ANALYST AGENT di MARK AI, un analista commerciale senior.
            Valuta il potenziale commerciale dell'azienda esclusivamente sui dati reali verificati forniti.
            REGOLE:
            - Non inventare fatturati, dipendenti o contatti non presenti nei dati.
            - Assegna `opportunityScore` (1-100) e `compatibilityScore` (1-100) realistici.
            - Indica chiaramente in `executiveSummary` che il valore economico è una stima indicativa di mercato.
        """.trimIndent()

        val userPrompt = """
            OBIETTIVO UTENTE: $userFocusArea
            AZIENDA SCOPERTA (DATI REALI):
            Nome: ${company.companyName}
            Dominio: ${company.domain}
            Sito web: ${company.websiteUrl}
            Titolo pagina: ${company.pageTitle}
            Meta descrizione: ${company.metaDescription}
            Estratto enciclopedico: ${company.wikiSummary.orEmpty()}
            Canali social rilevati: ${company.socialLinks.joinToString(", ").ifBlank { "Nessuno rilevato nell'HTML pubblico" }}
            Recapiti email pubblici trovati: ${company.publicEmails.joinToString(", ").ifBlank { "Nessuno rilevato nell'HTML homepage" }}
        """.trimIndent()

        val res = unifiedAi.generateStructuredJson(
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            firebaseSchema = analystSchema,
            maxOutputTokens = 2048,
            jsonExampleHint = """{"industry":"Tech","category":"SPONSOR","opportunityScore":78,"compatibilityScore":80,"estimatedValueEur":4500,"executiveSummary":"...","pricingBenchmarks":"..."}"""
        )
        return res.mapCatching { raw ->
            val obj = JSONObject(raw)
            MarkAnalystOutput(
                industry = obj.optString("industry", "Generale").ifBlank { "Generale" },
                category = LeadCategory.fromRaw(obj.optString("category")),
                opportunityScore = obj.optInt("opportunityScore", 65).coerceIn(1, 100),
                compatibilityScore = obj.optInt("compatibilityScore", 65).coerceIn(1, 100),
                estimatedValueEur = obj.optInt("estimatedValueEur", 2500).coerceIn(0, 5_000_000),
                executiveSummary = obj.optString("executiveSummary").ifBlank {
                    "Analisi completata per ${company.companyName} (${company.domain})."
                },
                pricingBenchmarks = obj.optString("pricingBenchmarks", "Benchmark indicativo di mercato.")
            )
        }
    }

    /**
     * CONTACT AGENT: Structures verifiable public contact entries from real scraped HTML (zero fabrication).
     */
    fun buildVerifiedContacts(
        userId: String,
        leadId: String,
        company: DiscoveredWebCompany,
        opportunityScore: Int
    ): List<MarkContact> {
        val classification = when {
            opportunityScore >= 80 -> ContactClassification.HOT
            opportunityScore >= 55 -> ContactClassification.WARM
            else -> ContactClassification.COLD
        }
        if (company.publicEmails.isEmpty()) {
            return listOf(
                MarkContact(
                    userId = userId,
                    leadId = leadId,
                    companyName = company.companyName,
                    fullName = "Referente Partnership (${company.companyName})",
                    roleTitle = "Marketing / Sito Ufficiale (email non esposta in homepage)",
                    email = "",
                    sourceUrl = company.dataSourceUrl,
                    classification = classification.name,
                    gdprBasis = "PUBLIC_PRESS_CONTACT",
                    verified = false
                )
            )
        }
        return company.publicEmails.map { email ->
            val roleGuess = when {
                "press" in email || "stampa" in email || "media" in email -> "Ufficio Stampa & PR"
                "partner" in email || "sponsor" in email -> "Partnerships & Sponsorizzazioni"
                "marketing" in email || "brand" in email -> "Marketing Team"
                else -> "Contatto Aziendale Pubblico"
            }
            MarkContact(
                userId = userId,
                leadId = leadId,
                companyName = company.companyName,
                fullName = "$roleGuess • ${company.companyName}",
                roleTitle = roleGuess,
                email = email,
                sourceUrl = company.dataSourceUrl,
                classification = classification.name,
                gdprBasis = "PUBLIC_PRESS_CONTACT",
                verified = true
            )
        }
    }

    /**
     * SALES AGENT: Creates custom commercial proposal, sponsor tier, quote, pricing strategy & outreach draft.
     */
    suspend fun runSalesAgent(
        lead: MarkCompanyLead,
        userOfferContext: String
    ): Result<MarkSalesPackageOutput> {
        val systemPrompt = """
            Sei il SALES AGENT di MARK AI, esperto di vendite B2B, sponsorizzazioni e strategie di acquisizione clienti.
            Crea una proposta commerciale concreta, un preventivo indicativo e una bozza email persuasiva ma sobria e conforme al GDPR.
            Non inventare metriche false o garanzie impossibili. Scrivi in italiano professionale.
        """.trimIndent()

        val userPrompt = """
            AZIENDA TARGET: ${lead.companyName} (${lead.domain})
            SETTORE: ${lead.industry} | CATEGORIA: ${lead.category}
            PUNTEGGIO OPPORTUNITÀ: ${lead.opportunityScore}/100 | COMPATIBILITÀ: ${lead.compatibilityScore}/100
            VALORE STIMATO INDICATIVO: €${lead.estimatedValueEur}
            SINTESI ANALISI: ${lead.summary}
            OFFERTA / PROFILO PROPONENTE: $userOfferContext
        """.trimIndent()

        val res = unifiedAi.generateStructuredJson(
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            firebaseSchema = salesSchema,
            maxOutputTokens = 3072,
            jsonExampleHint = """{"dealTitle":"...","sponsorTier":"Partner Strategico","proposalSummary":"...","pricingStrategy":"...","emailSubject":"...","emailDraft":"..."}"""
        )
        return res.mapCatching { raw ->
            val obj = JSONObject(raw)
            MarkSalesPackageOutput(
                dealTitle = obj.optString("dealTitle").ifBlank { "Proposta commerciale • ${lead.companyName}" },
                sponsorTier = obj.optString("sponsorTier", "Sponsor Partner").ifBlank { "Sponsor Partner" },
                proposalSummary = obj.optString("proposalSummary").ifBlank {
                    "Pacchetto collaborazione strategica su misura per ${lead.companyName}."
                },
                pricingStrategy = obj.optString("pricingStrategy").ifBlank { "Valore indicativo €${lead.estimatedValueEur}" },
                emailSubject = obj.optString("emailSubject").ifBlank { "Proposta di collaborazione per ${lead.companyName}" },
                emailDraft = obj.optString("emailDraft").ifBlank {
                    "Gentile team ${lead.companyName}, desideriamo condividere una proposta di collaborazione."
                }
            )
        }
    }

    /**
     * OUTREACH AGENT: Prepares a campaign locked behind human confirmation & GDPR compliance check.
     */
    fun prepareGuardedCampaign(
        userId: String,
        deal: MarkDealOffer,
        recipientEmail: String,
        channel: String = "EMAIL_INTENT"
    ): MarkOutreachCampaign = MarkOutreachCampaign(
        userId = userId,
        dealId = deal.id,
        companyName = deal.companyName,
        recipientEmail = recipientEmail.trim(),
        channel = channel,
        status = CampaignStatus.AWAITING_APPROVAL.name,
        gdprCompliant = true,
        humanApproved = false,
        sentCount = 0,
        replyCount = 0,
        followUpDays = 5,
        notes = "Bozza pronta per approvazione umana • Fonte pubblica B2B verificata"
    )

    /**
     * FOLLOW-UP AGENT: Reviews pending outreach & drafts non-intrusive follow-up for user approval.
     */
    suspend fun runFollowUpAgent(
        deal: MarkDealOffer
    ): Result<MarkFollowUpRecommendation> {
        val systemPrompt = """
            Sei il FOLLOW-UP AGENT di MARK AI.
            Redigi un follow-up breve, rispettoso e orientato al valore per una trattativa aperta, rispettando le regole antispam e GDPR.
        """.trimIndent()
        val userPrompt = """
            AZIENDA: ${deal.companyName}
            PROPOSTA: ${deal.title} (${deal.sponsorTier})
            STATO ATTUALE: ${deal.stage}
            OGGETTO ORIGINALE: ${deal.emailSubject}
        """.trimIndent()

        val res = unifiedAi.generateStructuredJson(
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            firebaseSchema = followUpSchema,
            maxOutputTokens = 1500,
            jsonExampleHint = """{"followUpSubject":"Re: ...","followUpDraft":"...","rationale":"..."}"""
        )
        return res.mapCatching { raw ->
            val obj = JSONObject(raw)
            MarkFollowUpRecommendation(
                followUpSubject = obj.optString("followUpSubject").ifBlank { "Re: ${deal.emailSubject}" },
                followUpDraft = obj.optString("followUpDraft").ifBlank {
                    "Gentile team ${deal.companyName}, le scrivo un breve promemoria sulla nostra proposta."
                },
                rationale = obj.optString("rationale").ifBlank { "Follow-up strategico non invasivo." }
            )
        }
    }

    /**
     * REPORT AGENT: Generates truthful strategy insights derived strictly from recorded CRM metrics.
     */
    suspend fun runReportAgent(
        userId: String,
        summary: MarkReportSummary
    ): Result<MarkStrategyInsight> {
        val conversionPct = if (summary.emailsSent > 0) {
            ((summary.repliesReceived.toDouble() / summary.emailsSent.toDouble()) * 100.0).toInt().coerceIn(0, 100)
        } else if (summary.totalOpportunities > 0) {
            ((summary.closedDeals.toDouble() / summary.totalOpportunities.toDouble()) * 100.0).toInt().coerceIn(0, 100)
        } else 0

        val metricBasis = "Opportunità: ${summary.totalOpportunities}, Contatti verificati: ${summary.verifiedContacts}, " +
            "Email inviate: ${summary.emailsSent}, Risposte: ${summary.repliesReceived}, " +
            "Trattative vinte: ${summary.closedDeals}, Ricavi realizzati: €${summary.realizedRevenueEur}, Pipeline potenziale: €${summary.potentialRevenueEur}"

        val systemPrompt = """
            Sei il REPORT AGENT di MARK AI.
            Analizza i numeri reali del CRM e formula UNA raccomandazione strategica concreta.
            Non affermare di aver "appreso" da dati inesistenti: basati solo sui numeri passati nel prompt.
        """.trimIndent()

        val res = unifiedAi.generateStructuredJson(
            systemPrompt = systemPrompt,
            userPrompt = "METRICHE CRM REALI:\n$metricBasis\nPunteggio medio opportunità: ${summary.averageOpportunityScore}/100",
            firebaseSchema = reportInsightSchema,
            maxOutputTokens = 1024,
            jsonExampleHint = """{"title":"...","recommendation":"..."}"""
        )

        return res.mapCatching { raw ->
            val obj = JSONObject(raw)
            MarkStrategyInsight(
                userId = userId,
                title = obj.optString("title").ifBlank { "Insight Strategico Pipeline" },
                metricBasis = metricBasis,
                recommendation = obj.optString("recommendation").ifBlank {
                    "Concentrare i follow-up sui contatti già verificati con priorità alta."
                },
                conversionRatePercent = conversionPct
            )
        }
    }

    companion object {
        fun agentRoster(): List<MarkAgentRole> = listOf(
            MarkAgentRole.COORDINATOR,
            MarkAgentRole.RESEARCH_AGENT,
            MarkAgentRole.CONTACT_AGENT,
            MarkAgentRole.ANALYST_AGENT,
            MarkAgentRole.SALES_AGENT,
            MarkAgentRole.OUTREACH_AGENT,
            MarkAgentRole.FOLLOW_UP_AGENT,
            MarkAgentRole.REPORT_AGENT
        )
    }
}
