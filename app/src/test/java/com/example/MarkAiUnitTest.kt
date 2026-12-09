package com.example

import com.example.ai.FreeLlmApiClient
import com.example.ai.MarkMultiAgentEngine
import com.example.ai.UnifiedAiEngine
import com.example.data.MarkCrmRepository
import com.example.model.CampaignStatus
import com.example.model.ContactClassification
import com.example.model.DealStage
import com.example.model.DiscoveredWebCompany
import com.example.model.LeadCategory
import com.example.model.MarkCompanyLead
import com.example.model.MarkContact
import com.example.model.MarkDealOffer
import com.example.model.MarkOutreachCampaign
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MarkAiUnitTest {

    @Test
    fun `freellmapi parses models and cleans markdown json fences`() {
        val modelsJson = """{"object":"list","data":[{"id":"llama-3.3-70b"},{"id":"qwen-2.5-72b"}]}"""
        val models = FreeLlmApiClient.parseModelsResponse(modelsJson)
        assertEquals(listOf("llama-3.3-70b", "qwen-2.5-72b"), models)

        val chatJson = """
            {
              "model": "llama-3.3-70b",
              "choices": [{"message": {"content": "```json\n{\"opportunityScore\": 84}\n```"}}],
              "usage": {"total_tokens": 312}
            }
        """.trimIndent()
        val parsed = FreeLlmApiClient.parseChatCompletionResponse(chatJson, "auto")
        assertEquals("""{"opportunityScore": 84}""", parsed.content)
        assertEquals("llama-3.3-70b", parsed.modelUsed)
        assertEquals(312, parsed.totalTokens)

        val client = FreeLlmApiClient()
        assertEquals("http://10.0.2.2:8080/v1", client.normalizeBaseV1Url("http://10.0.2.2:8080/"))
        assertEquals("https://api.example.org/v1", client.normalizeBaseV1Url("https://api.example.org/v1/"))
    }

    @Test
    fun `crm repository deduplicates companies and aggregates real pipeline KPIs`() {
        val leads = listOf(
            MarkCompanyLead(
                id = "1",
                companyName = "Ferrari S.p.A.",
                domain = "ferrari.com",
                category = LeadCategory.BRAND.name,
                opportunityScore = 90
            ),
            MarkCompanyLead(
                id = "2",
                companyName = "TechSponsor",
                domain = "techsponsor.io",
                category = LeadCategory.SPONSOR.name,
                opportunityScore = 70
            )
        )
        assertTrue(MarkCrmRepository.isDuplicateLead(leads, "www.ferrari.com", "Ferrari"))
        assertFalse(MarkCrmRepository.isDuplicateLead(leads, "barilla.com", "Barilla"))

        val contacts = listOf(
            MarkContact(id = "c1", verified = true),
            MarkContact(id = "c2", verified = false)
        )
        val deals = listOf(
            MarkDealOffer(id = "d1", stage = DealStage.WON.name, estimatedValueEur = 10000, realizedValueEur = 9500),
            MarkDealOffer(id = "d2", stage = DealStage.NEGOTIATING.name, estimatedValueEur = 4000, realizedValueEur = 0)
        )
        val campaigns = listOf(
            MarkOutreachCampaign(id = "cmp1", status = CampaignStatus.DISPATCHED.name, sentCount = 3, replyCount = 1)
        )

        val report = MarkCrmRepository.computeReportSummary(leads, contacts, deals, campaigns)
        assertEquals(2, report.totalOpportunities)
        assertEquals(2, report.potentialSponsors)
        assertEquals(1, report.verifiedContacts)
        assertEquals(3, report.emailsSent)
        assertEquals(1, report.repliesReceived)
        assertEquals(1, report.openNegotiations)
        assertEquals(1, report.closedDeals)
        assertEquals(9500, report.realizedRevenueEur)
        assertEquals(4000, report.potentialRevenueEur)
        assertEquals(80, report.averageOpportunityScore)
    }

    @Test
    fun `contact agent never invents emails when homepage exposes none`() {
        val engine = MarkMultiAgentEngine(UnifiedAiEngine())
        val noEmailCompany = DiscoveredWebCompany(
            companyName = "NoEmailBrand",
            domain = "noemail.it",
            websiteUrl = "https://noemail.it",
            pageTitle = "NoEmailBrand",
            metaDescription = "Official site",
            publicEmails = emptyList(),
            socialLinks = emptyList(),
            dataSourceUrl = "https://noemail.it"
        )
        val contacts = engine.buildVerifiedContacts("u1", "l1", noEmailCompany, 88)
        assertEquals(1, contacts.size)
        assertEquals("", contacts.first().email)
        assertFalse(contacts.first().verified)
        assertEquals(ContactClassification.HOT.name, contacts.first().classification)
    }
}
