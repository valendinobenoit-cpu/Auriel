package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BusinessCenter
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.ScheduleSend
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ai.AiEngineMode
import com.example.ai.AiTelemetrySnapshot
import com.example.ai.FreeLlmConfig
import com.example.ai.InAppFreeLlmProvider
import com.example.ai.MarkConnectorConfig
import com.example.ai.MarkFollowUpRecommendation
import com.example.ai.MarkMultiAgentEngine
import com.example.model.DealStage
import com.example.model.LeadCategory
import com.example.model.MarkAgentTaskLog
import com.example.model.MarkCompanyLead
import com.example.model.MarkContact
import com.example.model.MarkDealOffer
import com.example.model.MarkOutreachCampaign
import com.example.model.MarkReportSummary
import com.example.model.MarkStrategyInsight
import com.example.ui.components.GlassPanel
import com.example.ui.components.SectionBadge
import com.example.ui.theme.AmberForecast
import com.example.ui.theme.BrushedSilver
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.EmeraldVerified
import com.example.ui.theme.IceBlue
import com.example.ui.theme.MutedSilver
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.VioletOpinion

enum class MarkSection(val label: String) {
    OVERVIEW("Panoramica"),
    CRM("CRM & Offerte"),
    OUTREACH("Outreach GDPR"),
    LOGS("Agenti & Memoria"),
    CONNECTORS("AI & Connettori")
}

@Composable
fun MarkAiScreen(
    leads: List<MarkCompanyLead>,
    contacts: List<MarkContact>,
    deals: List<MarkDealOffer>,
    campaigns: List<MarkOutreachCampaign>,
    logs: List<MarkAgentTaskLog>,
    insights: List<MarkStrategyInsight>,
    reportSummary: MarkReportSummary,
    freeLlmConfig: FreeLlmConfig,
    connectorConfig: MarkConnectorConfig,
    aiTelemetry: AiTelemetrySnapshot,
    activeAgentActivity: String?,
    isRunningPipeline: Boolean,
    freeLlmTestStatus: String?,
    followUpRecommendation: Pair<MarkDealOffer, MarkFollowUpRecommendation>?,
    onDismissFollowUp: () -> Unit,
    onRunMission: (String, String) -> Unit,
    onGenerateProposal: (MarkCompanyLead, String) -> Unit,
    onUpdateDealStage: (MarkDealOffer, DealStage, Int?) -> Unit,
    onGenerateFollowUp: (MarkDealOffer) -> Unit,
    onApproveAndSendEmail: (MarkOutreachCampaign, MarkDealOffer?, String) -> Unit,
    onRecordReply: (MarkOutreachCampaign, MarkDealOffer?) -> Unit,
    onMarkOptOut: (MarkOutreachCampaign) -> Unit,
    onGenerateInsight: () -> Unit,
    onSyncToConnector: (String, MarkCompanyLead?, MarkDealOffer?) -> Unit,
    onDeleteLead: (String) -> Unit,
    onSaveFreeLlm: (FreeLlmConfig) -> Unit,
    onTestFreeLlm: (String, String) -> Unit,
    onSaveConnectors: (MarkConnectorConfig) -> Unit,
    onAutoDiscoverFreeLlm: (String) -> Unit = {},
    onAddAndTestInAppProvider: (presetId: String, name: String, baseUrl: String, apiKey: String, modelId: String) -> Unit = { _, _, _, _, _ -> },
    onToggleInAppProvider: (providerId: String, enabled: Boolean) -> Unit = { _, _ -> },
    onTestInAppProvider: (InAppFreeLlmProvider) -> Unit = {},
    onPromoteInAppProvider: (providerId: String) -> Unit = {},
    onRemoveInAppProvider: (providerId: String) -> Unit = {},
    onSelectAiEngineMode: (AiEngineMode) -> Unit = {},
    onTestActiveAiEngine: () -> Unit = {},
    requestedSection: MarkSection? = null,
    onConsumedRequestedSection: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var selectedSection by remember { mutableStateOf(requestedSection ?: MarkSection.OVERVIEW) }
    androidx.compose.runtime.LaunchedEffect(requestedSection) {
        if (requestedSection != null) {
            selectedSection = requestedSection
            onConsumedRequestedSection()
        }
    }
    var targetQuery by remember { mutableStateOf("") }
    var offerContext by remember {
        mutableStateOf("Sponsorizzazioni e partnership digitali AI & Tech in Italia")
    }

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 820.dp)
                .fillMaxSize()
        ) {
            // Top MARK AI Commercial Platform Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "PIATTAFORMA COMMERCIALE MULTI-AGENTE",
                        style = MaterialTheme.typography.labelMedium,
                        color = ElectricBlue
                    )
                    Text(
                        text = "MARK AI • Sales & CRM",
                        style = MaterialTheme.typography.headlineMedium,
                        color = PureWhite
                    )
                }
                SectionBadge(
                    label = if (isRunningPipeline) activeAgentActivity ?: "Esecuzione..." else aiTelemetry.lastProviderLabel,
                    accent = if (isRunningPipeline) AmberForecast else EmeraldVerified
                )
            }

            // Section Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MarkSection.entries.forEach { sec ->
                    FilterChip(
                        selected = selectedSection == sec,
                        onClick = { selectedSection = sec },
                        label = { Text(sec.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ElectricBlue,
                            selectedLabelColor = ObsidianBlack,
                            containerColor = SurfaceElevated,
                            labelColor = BrushedSilver
                        ),
                        modifier = Modifier.testTag("mark_tab_${sec.name.lowercase()}")
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when (selectedSection) {
                    MarkSection.OVERVIEW -> {
                        item {
                            GlassPanel(highlighted = true) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.RocketLaunch, contentDescription = null, tint = IceBlue)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Mission Control Multi-Agente", style = MaterialTheme.typography.titleLarge, color = PureWhite)
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "Inserisca un dominio reale (es. barilla.com) o il nome di un brand: MARK coordina Research, Contact, Analyst, Sales e Outreach nel rispetto del GDPR.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = BrushedSilver
                                )
                                Spacer(Modifier.height(10.dp))
                                OutlinedTextField(
                                    value = targetQuery,
                                    onValueChange = { targetQuery = it },
                                    label = { Text("Azienda, dominio (es. ferrari.com) o brand") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().testTag("mark_target_input")
                                )
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = offerContext,
                                    onValueChange = { offerContext = it },
                                    label = { Text("La Sua offerta / profilo commerciale") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(12.dp))
                                Button(
                                    onClick = { onRunMission(targetQuery, offerContext) },
                                    enabled = !isRunningPipeline,
                                    colors = ButtonDefaults.buttonColors(containerColor = IceBlue, contentColor = ObsidianBlack),
                                    modifier = Modifier.fillMaxWidth().height(50.dp).testTag("launch_mark_mission_button")
                                ) {
                                    if (isRunningPipeline) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = ObsidianBlack, strokeWidth = 2.dp)
                                        Spacer(Modifier.width(8.dp))
                                        Text(activeAgentActivity ?: "Agenti al lavoro...")
                                    } else {
                                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Avvia Pipeline 7 Agenti")
                                    }
                                }
                            }
                        }

                        // 7 Specialized Agents Roster
                        item {
                            GlassPanel {
                                Text("ARCHITETTURA MULTI-AGENTE (7 AGENTI + COORDINATOR)", style = MaterialTheme.typography.labelMedium, color = IceBlue)
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    MarkMultiAgentEngine.agentRoster().forEach { role ->
                                        val isCurrent = activeAgentActivity?.contains(role.labelIt, ignoreCase = true) == true
                                        SectionBadge(
                                            label = role.labelIt,
                                            accent = if (isCurrent) AmberForecast else ElectricBlue
                                        )
                                    }
                                }
                            }
                        }

                        // Executive KPIs Grid (Module 7 Dashboard)
                        item {
                            KpiOverviewPanel(reportSummary)
                        }

                        // Recent Top Opportunities Preview
                        if (leads.isNotEmpty()) {
                            item {
                                Text("MIGLIORI OPPORTUNITÀ SCOPERTE", style = MaterialTheme.typography.labelMedium, color = IceBlue)
                            }
                            items(leads.take(3), key = { "top_${it.id}" }) { lead ->
                                LeadCard(
                                    lead = lead,
                                    onGenerateProposal = { onGenerateProposal(lead, offerContext) },
                                    onSyncN8n = { onSyncToConnector("N8N", lead, null) },
                                    onSyncAirtable = { onSyncToConnector("AIRTABLE", lead, null) },
                                    onDelete = { onDeleteLead(lead.id) },
                                    onOpenWebsite = {
                                        if (lead.websiteUrl.startsWith("http")) {
                                            runCatching {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(lead.websiteUrl)))
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }

                    MarkSection.CRM -> {
                        item {
                            Text("DATABASE AZIENDE & SPONSOR (${leads.size})", style = MaterialTheme.typography.labelMedium, color = IceBlue)
                        }
                        if (leads.isEmpty()) {
                            item {
                                GlassPanel {
                                    Text("Nessun brand nel CRM. Avvii una ricerca nella Panoramica.", style = MaterialTheme.typography.bodyMedium, color = MutedSilver)
                                }
                            }
                        } else {
                            items(leads, key = { it.id }) { lead ->
                                LeadCard(
                                    lead = lead,
                                    onGenerateProposal = { onGenerateProposal(lead, offerContext) },
                                    onSyncN8n = { onSyncToConnector("N8N", lead, null) },
                                    onSyncAirtable = { onSyncToConnector("AIRTABLE", lead, null) },
                                    onDelete = { onDeleteLead(lead.id) },
                                    onOpenWebsite = {
                                        if (lead.websiteUrl.startsWith("http")) {
                                            runCatching {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(lead.websiteUrl)))
                                            }
                                        }
                                    }
                                )
                            }
                        }

                        item {
                            Text("CONTATTI VERIFICATI (${contacts.size})", style = MaterialTheme.typography.labelMedium, color = EmeraldVerified)
                        }
                        items(contacts, key = { it.id }) { contact ->
                            GlassPanel {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(contact.fullName, style = MaterialTheme.typography.titleMedium, color = PureWhite, modifier = Modifier.weight(1f))
                                    SectionBadge(
                                        label = if (contact.verified) "Verificato" else "Da Verificare",
                                        accent = if (contact.verified) EmeraldVerified else AmberForecast
                                    )
                                }
                                Text("${contact.companyName} • ${contact.roleTitle}", style = MaterialTheme.typography.bodyMedium, color = BrushedSilver)
                                if (contact.email.isNotBlank()) {
                                    Text(contact.email, style = MaterialTheme.typography.labelMedium, color = IceBlue)
                                }
                                Text("Fonte: ${contact.sourceUrl}", style = MaterialTheme.typography.labelSmall, color = MutedSilver)
                            }
                        }

                        item {
                            Text("PROPOSTE, PREVENTIVI & TRATTATIVE (${deals.size})", style = MaterialTheme.typography.labelMedium, color = VioletOpinion)
                        }
                        items(deals, key = { it.id }) { deal ->
                            DealPipelineCard(
                                deal = deal,
                                onMarkNegotiating = { onUpdateDealStage(deal, DealStage.NEGOTIATING, null) },
                                onMarkWon = { onUpdateDealStage(deal, DealStage.WON, deal.estimatedValueEur) },
                                onGenerateFollowUp = { onGenerateFollowUp(deal) },
                                onSyncSheets = { onSyncToConnector("SHEETS", null, deal) }
                            )
                        }
                    }

                    MarkSection.OUTREACH -> markOutreachSection(
                        campaigns = campaigns,
                        deals = deals,
                        onApproveAndSendEmail = onApproveAndSendEmail,
                        onRecordReply = onRecordReply,
                        onMarkOptOut = onMarkOptOut
                    )

                    MarkSection.LOGS -> markLogsAndMemorySection(
                        insights = insights,
                        logs = logs,
                        telemetry = aiTelemetry,
                        dailyCapTokens = connectorConfig.dailyCostCapTokens,
                        onGenerateInsight = onGenerateInsight
                    )

                    MarkSection.CONNECTORS -> markConnectorsSection(
                        freeLlmConfig = freeLlmConfig,
                        connectorConfig = connectorConfig,
                        freeLlmTestStatus = freeLlmTestStatus,
                        onSaveFreeLlm = onSaveFreeLlm,
                        onTestFreeLlm = onTestFreeLlm,
                        onSaveConnectors = onSaveConnectors,
                        onAutoDiscoverFreeLlm = onAutoDiscoverFreeLlm,
                        onAddAndTestInAppProvider = onAddAndTestInAppProvider,
                        onToggleInAppProvider = onToggleInAppProvider,
                        onTestInAppProvider = onTestInAppProvider,
                        onPromoteInAppProvider = onPromoteInAppProvider,
                        onRemoveInAppProvider = onRemoveInAppProvider,
                        onSelectAiEngineMode = onSelectAiEngineMode,
                        onTestActiveAiEngine = onTestActiveAiEngine
                    )
                }
            }
        }
    }

    if (followUpRecommendation != null) {
        val (deal, rec) = followUpRecommendation
        AlertDialog(
            onDismissRequest = onDismissFollowUp,
            containerColor = SurfaceElevated,
            titleContentColor = PureWhite,
            textContentColor = BrushedSilver,
            title = { Text("Follow-Up Agent • ${deal.companyName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Oggetto: ${rec.followUpSubject}", style = MaterialTheme.typography.labelMedium, color = IceBlue)
                    Text(rec.followUpDraft, style = MaterialTheme.typography.bodyMedium, color = PureWhite)
                    Text("Strategia: ${rec.rationale}", style = MaterialTheme.typography.labelSmall, color = MutedSilver)
                }
            },
            confirmButton = {
                Button(
                    onClick = onDismissFollowUp,
                    colors = ButtonDefaults.buttonColors(containerColor = IceBlue, contentColor = ObsidianBlack)
                ) {
                    Text("Chiudi")
                }
            }
        )
    }
}

@Composable
private fun KpiOverviewPanel(summary: MarkReportSummary) {
    GlassPanel {
        Text("DASHBOARD KPI COMMERCIALI", style = MaterialTheme.typography.labelMedium, color = IceBlue)
        Spacer(Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KpiStatBox("Opportunità", summary.totalOpportunities.toString(), IceBlue, Modifier.weight(1f))
            KpiStatBox("Sponsor / Brand", summary.potentialSponsors.toString(), ElectricBlue, Modifier.weight(1f))
            KpiStatBox("Contatti Verif.", summary.verifiedContacts.toString(), EmeraldVerified, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KpiStatBox("Campagne Attive", summary.activeCampaigns.toString(), AmberForecast, Modifier.weight(1f))
            KpiStatBox("Email Inviate", summary.emailsSent.toString(), PureWhite, Modifier.weight(1f))
            KpiStatBox("Risposte", summary.repliesReceived.toString(), EmeraldVerified, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KpiStatBox("Tratt. Aperte", summary.openNegotiations.toString(), VioletOpinion, Modifier.weight(1f))
            KpiStatBox("Chiuse Vinte", summary.closedDeals.toString(), EmeraldVerified, Modifier.weight(1f))
            KpiStatBox("Score Medio", "${summary.averageOpportunityScore}/100", IceBlue, Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("RICAVI POTENZIALI", style = MaterialTheme.typography.labelSmall, color = MutedSilver)
                Text("€${summary.potentialRevenueEur}", style = MaterialTheme.typography.headlineMedium, color = AmberForecast)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("RICAVI REALIZZATI", style = MaterialTheme.typography.labelSmall, color = MutedSilver)
                Text("€${summary.realizedRevenueEur}", style = MaterialTheme.typography.headlineMedium, color = EmeraldVerified)
            }
        }
    }
}

@Composable
private fun KpiStatBox(label: String, value: String, accent: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    Column(modifier = modifier.padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MutedSilver)
        Text(value, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = accent)
    }
}

@Composable
private fun LeadCard(
    lead: MarkCompanyLead,
    onGenerateProposal: () -> Unit,
    onSyncN8n: () -> Unit,
    onSyncAirtable: () -> Unit,
    onDelete: () -> Unit,
    onOpenWebsite: () -> Unit
) {
    GlassPanel {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(lead.companyName, style = MaterialTheme.typography.titleMedium, color = PureWhite)
                Text(
                    "${LeadCategory.fromRaw(lead.category).labelIt} • ${lead.industry}",
                    style = MaterialTheme.typography.labelSmall,
                    color = BrushedSilver
                )
            }
            SectionBadge(
                label = "Score ${lead.opportunityScore}/100",
                accent = if (lead.opportunityScore >= 75) EmeraldVerified else AmberForecast
            )
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Elimina azienda", tint = MutedSilver)
            }
        }
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { lead.opportunityScore / 100f },
            color = IceBlue,
            trackColor = SurfaceElevated,
            modifier = Modifier.fillMaxWidth().height(5.dp)
        )
        Spacer(Modifier.height(8.dp))
        Text(lead.summary, style = MaterialTheme.typography.bodyMedium, color = BrushedSilver, maxLines = 4)
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Compatibilità ${lead.compatibilityScore}/100 • Stima €${lead.estimatedValueEur}",
                style = MaterialTheme.typography.labelSmall,
                color = IceBlue
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable(onClick = onOpenWebsite)) {
                Text("Fonte", style = MaterialTheme.typography.labelSmall, color = EmeraldVerified)
                Spacer(Modifier.width(4.dp))
                Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Apri sito verificato", tint = EmeraldVerified, modifier = Modifier.size(14.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onGenerateProposal,
                colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = ObsidianBlack),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Outlined.BusinessCenter, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Crea Offerta")
            }
            OutlinedButton(onClick = onSyncN8n) {
                Icon(Icons.Outlined.Sync, contentDescription = "Invia a n8n", tint = IceBlue, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("n8n", color = IceBlue)
            }
            OutlinedButton(onClick = onSyncAirtable) {
                Text("Airtable", color = BrushedSilver)
            }
        }
    }
}

@Composable
private fun DealPipelineCard(
    deal: MarkDealOffer,
    onMarkNegotiating: () -> Unit,
    onMarkWon: () -> Unit,
    onGenerateFollowUp: () -> Unit,
    onSyncSheets: () -> Unit
) {
    val stageObj = DealStage.fromRaw(deal.stage)
    GlassPanel {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(deal.title, style = MaterialTheme.typography.titleMedium, color = PureWhite, modifier = Modifier.weight(1f))
            SectionBadge(
                label = stageObj.labelIt,
                accent = if (stageObj == DealStage.WON) EmeraldVerified else AmberForecast
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "${deal.companyName} • ${deal.sponsorTier} • €${deal.estimatedValueEur}",
            style = MaterialTheme.typography.labelMedium,
            color = IceBlue
        )
        Spacer(Modifier.height(6.dp))
        Text(deal.proposalSummary, style = MaterialTheme.typography.bodyMedium, color = BrushedSilver, maxLines = 4)
        Spacer(Modifier.height(4.dp))
        Text("Pricing: ${deal.pricingStrategy}", style = MaterialTheme.typography.labelSmall, color = MutedSilver)
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onClick = onGenerateFollowUp) {
                Icon(Icons.Outlined.ScheduleSend, contentDescription = null, tint = IceBlue, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Follow-up AI", color = IceBlue)
            }
            if (stageObj != DealStage.WON) {
                OutlinedButton(onClick = onMarkNegotiating) {
                    Text("Trattativa", color = AmberForecast)
                }
                Button(
                    onClick = onMarkWon,
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldVerified, contentColor = ObsidianBlack)
                ) {
                    Text("Segna Vinta (€${deal.estimatedValueEur})")
                }
            }
            OutlinedButton(onClick = onSyncSheets) {
                Text("Sheets", color = BrushedSilver)
            }
        }
    }
}
