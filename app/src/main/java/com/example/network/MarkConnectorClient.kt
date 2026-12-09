package com.example.network

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.ai.MarkConnectorConfig
import com.example.model.MarkCompanyLead
import com.example.model.MarkDealOffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class ConnectorSyncResult(
    val connectorName: String,
    val succeeded: Boolean,
    val detail: String
)

/**
 * Real external integrations for MARK AI:
 * - n8n Webhook
 * - Google Sheets Webhook (Apps Script / Webhook bridge)
 * - Airtable REST API
 * - External CRM Webhook
 * - Android System Email Client (`ACTION_SENDTO`) with GDPR notice
 */
class MarkConnectorClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
) {
    suspend fun dispatchToN8n(
        webhookUrl: String,
        eventType: String,
        lead: MarkCompanyLead?,
        deal: MarkDealOffer?
    ): ConnectorSyncResult = postWebhookJson(
        name = "n8n Webhook",
        url = webhookUrl,
        payload = buildSyncPayload(eventType, lead, deal)
    )

    suspend fun dispatchToGoogleSheets(
        webhookUrl: String,
        lead: MarkCompanyLead?,
        deal: MarkDealOffer?
    ): ConnectorSyncResult = postWebhookJson(
        name = "Google Sheets Webhook",
        url = webhookUrl,
        payload = buildSyncPayload("MARK_SHEETS_ROW", lead, deal)
    )

    suspend fun dispatchToExternalCrm(
        webhookUrl: String,
        lead: MarkCompanyLead?,
        deal: MarkDealOffer?
    ): ConnectorSyncResult = postWebhookJson(
        name = "CRM Esterno Webhook",
        url = webhookUrl,
        payload = buildSyncPayload("MARK_CRM_SYNC", lead, deal)
    )

    suspend fun pushToAirtable(
        config: MarkConnectorConfig,
        lead: MarkCompanyLead?,
        deal: MarkDealOffer?
    ): ConnectorSyncResult = withContext(Dispatchers.IO) {
        if (config.airtableBaseId.isBlank() || config.airtableTableName.isBlank() || config.airtableApiKey.isBlank()) {
            return@withContext ConnectorSyncResult(
                connectorName = "Airtable",
                succeeded = false,
                detail = "Configura Base ID, Tabella e Personal Access Token Airtable."
            )
        }
        try {
            val encodedTable = URLEncoder.encode(config.airtableTableName.trim(), "UTF-8").replace("+", "%20")
            val url = "https://api.airtable.com/v0/${config.airtableBaseId.trim()}/$encodedTable"
            val fields = JSONObject().apply {
                put("Company", lead?.companyName ?: deal?.companyName ?: "Azienda")
                put("Website", lead?.websiteUrl.orEmpty())
                put("Score", lead?.opportunityScore ?: 0)
                put("EstimatedValueEUR", deal?.estimatedValueEur ?: lead?.estimatedValueEur ?: 0)
                put("Stage", deal?.stage ?: lead?.status ?: "DISCOVERED")
                put("Summary", (deal?.proposalSummary ?: lead?.summary.orEmpty()).take(1000))
            }
            val bodyJson = JSONObject().put(
                "records",
                JSONArray().put(JSONObject().put("fields", fields))
            )
            val req = Request.Builder()
                .url(url)
                .post(bodyJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("Authorization", "Bearer ${config.airtableApiKey.trim()}")
                .header("Accept", "application/json")
                .build()

            http.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    ConnectorSyncResult("Airtable", true, "Record sincronizzato su Airtable.")
                } else {
                    ConnectorSyncResult("Airtable", false, "Airtable HTTP ${resp.code}")
                }
            }
        } catch (e: Exception) {
            ConnectorSyncResult("Airtable", false, e.localizedMessage ?: "Errore rete Airtable")
        }
    }

    fun launchHumanApprovedEmailIntent(
        context: Context,
        recipientEmail: String,
        subject: String,
        body: String,
        senderName: String
    ): Result<Unit> {
        return try {
            val cleanRecipient = recipientEmail.trim()
            val fullBody = buildString {
                append(body.trim())
                if (senderName.isNotBlank()) {
                    append("\n\nCordiali saluti,\n")
                    append(senderName.trim())
                }
                append("\n\n---\nComunicazione B2B inviata ai sensi del GDPR (art. 6.1.f) tramite recapiti pubblici aziendali. Risponda 'OPT-OUT' se non desidera ricevere ulteriori messaggi.")
            }
            val uri = Uri.parse(
                "mailto:${Uri.encode(cleanRecipient)}?subject=${Uri.encode(subject)}&body=${Uri.encode(fullBody)}"
            )
            val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun postWebhookJson(
        name: String,
        url: String,
        payload: JSONObject
    ): ConnectorSyncResult = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
            return@withContext ConnectorSyncResult(name, false, "URL webhook $name non configurato.")
        }
        try {
            val req = Request.Builder()
                .url(cleanUrl)
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("Accept", "application/json")
                .build()
            http.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    ConnectorSyncResult(name, true, "$name sincronizzato (HTTP ${resp.code}).")
                } else {
                    ConnectorSyncResult(name, false, "$name HTTP ${resp.code}")
                }
            }
        } catch (e: Exception) {
            ConnectorSyncResult(name, false, e.localizedMessage ?: "Errore connessione $name")
        }
    }

    private fun buildSyncPayload(
        eventType: String,
        lead: MarkCompanyLead?,
        deal: MarkDealOffer?
    ): JSONObject = JSONObject().apply {
        put("event", eventType)
        put("source", "MARK_AI_PLATFORM")
        put("timestampEpochMs", System.currentTimeMillis())
        if (lead != null) {
            put(
                "lead",
                JSONObject()
                    .put("companyName", lead.companyName)
                    .put("domain", lead.domain)
                    .put("websiteUrl", lead.websiteUrl)
                    .put("category", lead.category)
                    .put("industry", lead.industry)
                    .put("opportunityScore", lead.opportunityScore)
                    .put("compatibilityScore", lead.compatibilityScore)
                    .put("estimatedValueEur", lead.estimatedValueEur)
                    .put("dataSourceUrl", lead.dataSourceUrl)
            )
        }
        if (deal != null) {
            put(
                "deal",
                JSONObject()
                    .put("title", deal.title)
                    .put("companyName", deal.companyName)
                    .put("stage", deal.stage)
                    .put("estimatedValueEur", deal.estimatedValueEur)
                    .put("realizedValueEur", deal.realizedValueEur)
                    .put("sponsorTier", deal.sponsorTier)
                    .put("humanApproved", deal.humanApproved)
            )
        }
    }
}
