package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.ai.AiEngineMode
import com.example.ai.AiTelemetrySnapshot
import com.example.ai.FreeLlmConfig
import com.example.ai.FreeLlmProviderCatalog
import com.example.ai.InAppFreeLlmProvider
import com.example.ai.MarkConnectorConfig
import com.example.model.CampaignStatus
import com.example.model.MarkAgentRole
import com.example.model.MarkAgentTaskLog
import com.example.model.MarkDealOffer
import com.example.model.MarkOutreachCampaign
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
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

fun LazyListScope.markOutreachSection(
    campaigns: List<MarkOutreachCampaign>,
    deals: List<MarkDealOffer>,
    onApproveAndSendEmail: (MarkOutreachCampaign, MarkDealOffer?, String) -> Unit,
    onRecordReply: (MarkOutreachCampaign, MarkDealOffer?) -> Unit,
    onMarkOptOut: (MarkOutreachCampaign) -> Unit
) {
    item {
        GlassPanel(highlighted = true) {
            Text("OUTREACH AUTOMATIZZATO & CONTROLLO GDPR", style = MaterialTheme.typography.labelMedium, color = IceBlue)
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Ogni invio richiede la Sua esplicita approvazione prima di aprire il canale email o sincronizzare CRM. Le comunicazioni includono la base legale GDPR B2B e l'opzione Opt-Out.",
                style = MaterialTheme.typography.bodyMedium,
                color = BrushedSilver
            )
        }
    }

    if (campaigns.isEmpty()) {
        item {
            GlassPanel {
                Text(
                    text = "Nessuna campagna in coda. Avvii una missione nella Panoramica per generare proposte pronte per la Sua approvazione.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedSilver
                )
            }
        }
    } else {
        items(campaigns, key = { it.id }) { camp ->
            val linkedDeal = deals.firstOrNull { it.id == camp.dealId || it.companyName == camp.companyName }
            CampaignApprovalCard(
                campaign = camp,
                deal = linkedDeal,
                onApproveAndSend = { emailOverride -> onApproveAndSendEmail(camp, linkedDeal, emailOverride) },
                onRecordReply = { onRecordReply(camp, linkedDeal) },
                onOptOut = { onMarkOptOut(camp) }
            )
        }
    }
}

@Composable
private fun CampaignApprovalCard(
    campaign: MarkOutreachCampaign,
    deal: MarkDealOffer?,
    onApproveAndSend: (String) -> Unit,
    onRecordReply: () -> Unit,
    onOptOut: () -> Unit
) {
    var emailInput by remember(campaign.id, campaign.recipientEmail) {
        mutableStateOf(campaign.recipientEmail)
    }
    val statusObj = CampaignStatus.fromRaw(campaign.status)
    val badgeColor = when (statusObj) {
        CampaignStatus.AWAITING_APPROVAL -> AmberForecast
        CampaignStatus.DISPATCHED, CampaignStatus.REPLIED, CampaignStatus.CONVERTED -> EmeraldVerified
        CampaignStatus.OPT_OUT -> CoralAlert
        else -> IceBlue
    }

    GlassPanel {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(campaign.companyName, style = MaterialTheme.typography.titleMedium, color = PureWhite, modifier = Modifier.weight(1f))
            SectionBadge(label = statusObj.labelIt, accent = badgeColor)
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionBadge(
                label = if (campaign.gdprCompliant) "GDPR Verificato" else "Verifica GDPR",
                accent = if (campaign.gdprCompliant) EmeraldVerified else CoralAlert
            )
            SectionBadge(
                label = if (campaign.humanApproved) "Approvata da Utente" else "Attesa Approvazione",
                accent = if (campaign.humanApproved) IceBlue else AmberForecast
            )
        }

        if (deal != null) {
            Spacer(Modifier.height(8.dp))
            Text("Oggetto: ${deal.emailSubject}", style = MaterialTheme.typography.labelMedium, color = IceBlue)
            Spacer(Modifier.height(4.dp))
            Text(deal.emailDraft, style = MaterialTheme.typography.bodyMedium, color = BrushedSilver, maxLines = 5)
        }

        if (statusObj != CampaignStatus.OPT_OUT) {
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = emailInput,
                onValueChange = { emailInput = it },
                label = { Text("Email destinatario aziendale verificato") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onApproveAndSend(emailInput) },
                    colors = ButtonDefaults.buttonColors(containerColor = IceBlue, contentColor = ObsidianBlack),
                    modifier = Modifier.weight(1f).testTag("approve_send_${campaign.id}")
                ) {
                    Icon(Icons.Outlined.Email, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Approva & Invia")
                }
                OutlinedButton(
                    onClick = onRecordReply,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.MarkEmailRead, contentDescription = null, tint = EmeraldVerified, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Risposta (${campaign.replyCount})", color = EmeraldVerified)
                }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = onOptOut, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.Block, contentDescription = null, tint = CoralAlert, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Registra Opt-Out GDPR", color = CoralAlert)
            }
        }
    }
}

fun LazyListScope.markLogsAndMemorySection(
    insights: List<MarkStrategyInsight>,
    logs: List<MarkAgentTaskLog>,
    telemetry: AiTelemetrySnapshot,
    dailyCapTokens: Int,
    onGenerateInsight: () -> Unit
) {
    item {
        GlassPanel(highlighted = true) {
            Text("CONTROLLO COSTI API & TELEMETRIA MULTI-AGENTE", style = MaterialTheme.typography.labelMedium, color = IceBlue)
            Spacer(Modifier.height(8.dp))
            Text("Motore attivo: ${telemetry.lastProviderLabel}", style = MaterialTheme.typography.titleMedium, color = PureWhite)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Richieste AI sessione: ${telemetry.totalRequests}",
                style = MaterialTheme.typography.bodyMedium,
                color = BrushedSilver
            )
            Text(
                text = "Token stimati: ${telemetry.totalEstimatedTokens} / $dailyCapTokens",
                style = MaterialTheme.typography.bodyMedium,
                color = if (telemetry.totalEstimatedTokens > dailyCapTokens * 0.85) AmberForecast else EmeraldVerified
            )
            if (telemetry.lastFallbackNotice != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Switch AI automatico attivo • Risposta garantita",
                    style = MaterialTheme.typography.labelSmall,
                    color = IceBlue
                )
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onGenerateInsight,
                colors = ButtonDefaults.buttonColors(containerColor = IceBlue, contentColor = ObsidianBlack),
                modifier = Modifier.testTag("generate_report_insight_button")
            ) {
                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Report Agent • Genera Insight Reali")
            }
        }
    }

    if (insights.isNotEmpty()) {
        item {
            Text("INSIGHT STRATEGICI BASATI SU DATI REALI", style = MaterialTheme.typography.labelMedium, color = VioletOpinion)
        }
        items(insights, key = { it.id }) { ins ->
            GlassPanel {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(ins.title, style = MaterialTheme.typography.titleMedium, color = PureWhite, modifier = Modifier.weight(1f))
                    SectionBadge(label = "Conv. ${ins.conversionRatePercent}%", accent = EmeraldVerified)
                }
                Spacer(Modifier.height(4.dp))
                Text(ins.metricBasis, style = MaterialTheme.typography.labelSmall, color = IceBlue)
                Spacer(Modifier.height(6.dp))
                Text(ins.recommendation, style = MaterialTheme.typography.bodyMedium, color = BrushedSilver)
            }
        }
    }

    item {
        Text("AUDIT LOG MULTI-AGENTE (7 AGENTI SPECIALIZZATI)", style = MaterialTheme.typography.labelMedium, color = IceBlue)
    }

    if (logs.isEmpty()) {
        item {
            GlassPanel {
                Text("Nessuna operazione registrata finora.", style = MaterialTheme.typography.bodyMedium, color = MutedSilver)
            }
        }
    } else {
        items(logs, key = { it.id }) { log ->
            val role = MarkAgentRole.fromRaw(log.agentRole)
            val fmt = DateTimeFormatter.ofPattern("dd/MM HH:mm:ss", Locale.ITALIAN)
            val ts = if (log.createdAtEpochMs > 0) {
                Instant.ofEpochMilli(log.createdAtEpochMs).atZone(ZoneId.systemDefault()).format(fmt)
            } else ""
            GlassPanel {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionBadge(label = role.labelIt, accent = ElectricBlue)
                    Text(ts, style = MaterialTheme.typography.labelSmall, color = MutedSilver)
                }
                Spacer(Modifier.height(6.dp))
                Text(log.actionTitle, style = MaterialTheme.typography.titleMedium, color = PureWhite)
                if (log.outcomeSummary.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(log.outcomeSummary, style = MaterialTheme.typography.bodyMedium, color = BrushedSilver)
                }
            }
        }
    }
}

fun LazyListScope.markConnectorsSection(
    freeLlmConfig: FreeLlmConfig,
    connectorConfig: MarkConnectorConfig,
    freeLlmTestStatus: String?,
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
    onTestActiveAiEngine: () -> Unit = {}
) {
    item {
        IntegratedAiRouterPanel(
            initial = freeLlmConfig,
            testStatus = freeLlmTestStatus,
            onSelectEngineMode = onSelectAiEngineMode,
            onTestActiveEngine = onTestActiveAiEngine,
            onToggleInAppProvider = onToggleInAppProvider,
            onTestInAppProvider = onTestInAppProvider,
            onPromoteInAppProvider = onPromoteInAppProvider,
            onAddAndTestInAppProvider = onAddAndTestInAppProvider,
            onRemoveInAppProvider = onRemoveInAppProvider,
            onSaveFreeLlm = onSaveFreeLlm,
            onTestFreeLlm = onTestFreeLlm,
            onAutoDiscoverFreeLlm = onAutoDiscoverFreeLlm
        )
    }
    item {
        ExternalConnectorsPanel(
            initial = connectorConfig,
            onSave = onSaveConnectors
        )
    }
}

@Composable
private fun IntegratedAiRouterPanel(
    initial: FreeLlmConfig,
    testStatus: String?,
    onSelectEngineMode: (AiEngineMode) -> Unit,
    onTestActiveEngine: () -> Unit,
    onToggleInAppProvider: (providerId: String, enabled: Boolean) -> Unit,
    onTestInAppProvider: (InAppFreeLlmProvider) -> Unit,
    onPromoteInAppProvider: (providerId: String) -> Unit,
    onAddAndTestInAppProvider: (presetId: String, name: String, baseUrl: String, apiKey: String, modelId: String) -> Unit,
    onRemoveInAppProvider: (providerId: String) -> Unit,
    onSaveFreeLlm: (FreeLlmConfig) -> Unit,
    onTestFreeLlm: (String, String) -> Unit,
    onAutoDiscoverFreeLlm: (String) -> Unit
) {
    var showProviders by remember { mutableStateOf(false) }
    var showExternalGateway by remember { mutableStateOf(false) }
    var showKeyDialog by remember { mutableStateOf(false) }
    var editingProvider by remember { mutableStateOf<InAppFreeLlmProvider?>(null) }
    var presetSearch by remember { mutableStateOf("") }

    val filteredProviders = remember(initial.inAppProviders, presetSearch) {
        val q = presetSearch.trim()
        if (q.isEmpty()) initial.inAppProviders
        else initial.inAppProviders.filter {
            it.name.contains(q, ignoreCase = true) ||
                it.presetId.contains(q, ignoreCase = true) ||
                it.modelId.contains(q, ignoreCase = true)
        }
    }
    val keyedProviders = initial.activeInAppProviders.filter {
        it.apiKey.isNotBlank() || it.baseUrl.startsWith("http://")
    }
    val keyedCount = keyedProviders.size
    val firstKeyedName = keyedProviders.firstOrNull()?.name
    val anonCount = initial.activeInAppProviders.count {
        it.apiKey.isBlank() &&
            !it.baseUrl.startsWith("http://") &&
            FreeLlmProviderCatalog.allowsKeyless(it.presetId)
    }

    GlassPanel(highlighted = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = EmeraldVerified)
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Motore AI: FreeLLMAPI & Gemini",
                style = MaterialTheme.typography.titleMedium,
                color = PureWhite
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Quando imposti MISTRAL_API_KEY o una chiave AI, Aurel usa quel provider rapido al #1; senza chiavi restano attivi Gemini AI e le 4 AI gratuite anonime (Kilo, Pollinations, OVHcloud AI, AI Horde).",
            style = MaterialTheme.typography.bodyMedium,
            color = BrushedSilver
        )
        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AiEngineMode.entries.forEach { mode ->
                FilterChip(
                    selected = initial.engineMode == mode,
                    onClick = { onSelectEngineMode(mode) },
                    label = { Text(mode.labelIt) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = EmeraldVerified,
                        selectedLabelColor = ObsidianBlack,
                        containerColor = SurfaceElevated,
                        labelColor = BrushedSilver
                    ),
                    modifier = Modifier.testTag("ai_mode_chip_${mode.name.lowercase()}")
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SectionBadge(
                label = when (initial.engineMode) {
                    AiEngineMode.AUTO -> if (firstKeyedName != null) {
                        "Auto • $firstKeyedName + Gemini ($anonCount anonime)"
                    } else {
                        "Auto • $anonCount AI Anonime + Gemini"
                    }
                    AiEngineMode.GEMINI_ONLY -> "Gemini AI Integrato • Sempre Attivo"
                    AiEngineMode.FREELMMAPI_ONLY -> if (firstKeyedName != null) {
                        "FreeLLMAPI • $firstKeyedName ($keyedCount chiavi, $anonCount anonime)"
                    } else {
                        "FreeLLMAPI • $anonCount Anonime ($keyedCount con chiave)"
                    }
                },
                accent = EmeraldVerified
            )
        }

        val mistralProvider = initial.inAppProviders.firstOrNull { it.presetId == "mistral" }
        val mistralReady = mistralProvider?.apiKey?.isNotBlank() == true

        Spacer(Modifier.height(10.dp))
        Button(
            onClick = {
                editingProvider = mistralProvider
                showKeyDialog = true
            },
            colors = ButtonDefaults.buttonColors(
                containerColor = if (mistralReady) SurfaceElevated else EmeraldVerified,
                contentColor = if (mistralReady) EmeraldVerified else ObsidianBlack
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("configure_mistral_api_button")
        ) {
            Icon(Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                if (mistralReady) "API Mistral Attiva al #1 (Modifica chiave)"
                else "Configura API Mistral (Risposte Istantanee)"
            )
        }

        Spacer(Modifier.height(8.dp))
        Button(
            onClick = onTestActiveEngine,
            colors = ButtonDefaults.buttonColors(containerColor = IceBlue, contentColor = ObsidianBlack),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("test_active_ai_engine_button")
        ) {
            Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Testa Motore AI Reale")
        }

        if (!testStatus.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = testStatus,
                style = MaterialTheme.typography.bodyMedium,
                color = EmeraldVerified
            )
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    editingProvider = null
                    showKeyDialog = true
                },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("add_provider_key_button")
            ) {
                Icon(Icons.Outlined.Key, contentDescription = null, tint = EmeraldVerified, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("+ Altra chiave AI", color = EmeraldVerified)
            }
            OutlinedButton(
                onClick = { showProviders = !showProviders },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("toggle_freellmapi_router_list_button")
            ) {
                Icon(Icons.Outlined.Hub, contentDescription = null, tint = IceBlue, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (showProviders) "Nascondi AI (${initial.activeInAppProviders.size})"
                    else "Router (${initial.activeInAppProviders.size} attive)",
                    color = IceBlue
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = { showExternalGateway = !showExternalGateway },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("toggle_external_gateway_button")
        ) {
            Text(
                text = if (showExternalGateway) "Nascondi Gateway Esterno (:3001)"
                else if (initial.hasExternalServerConfigured) "Gateway Esterno Attivo (${initial.baseUrl})"
                else "Collega Gateway FreeLLMAPI Esterno (Termux / PC)",
                color = BrushedSilver
            )
        }

        if (showExternalGateway) {
            Spacer(Modifier.height(8.dp))
            ExternalFreeLlmGatewayForm(
                initial = initial,
                onSave = onSaveFreeLlm,
                onTest = onTestFreeLlm,
                onAutoDiscover = onAutoDiscoverFreeLlm
            )
        }

        if (showProviders) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Sempre disponibili senza chiave (Piano Gratuito Anonimo): Kilo, Pollinations, OVHcloud AI e AI Horde. Puoi aggiungere una tua chiave gratuita su qualsiasi provider con il tasto Chiave.",
                style = MaterialTheme.typography.labelSmall,
                color = MutedSilver
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = presetSearch,
                onValueChange = { presetSearch = it },
                label = { Text("Filtra tra le ${FreeLlmProviderCatalog.presets.size} AI (es. Kilo, Pollinations, OVH, Gemini, Groq...)") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("inapp_provider_search_input")
            )
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                filteredProviders.forEachIndexed { idx, prov ->
                    val isAnonymous = FreeLlmProviderCatalog.allowsKeyless(prov.presetId)
                    val statusText = when {
                        prov.apiKey.isNotBlank() -> "${prov.modelId} • Chiave attiva"
                        isAnonymous -> "${prov.modelId} • PIANO GRATUITO ANONIMO"
                        else -> "${prov.modelId} • Richiede API Key"
                    }
                    val statusColor = when {
                        prov.apiKey.isNotBlank() || isAnonymous -> EmeraldVerified
                        else -> MutedSilver
                    }
                    GlassPanel {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "#${idx + 1} ${prov.name}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = PureWhite
                                )
                                Text(
                                    text = statusText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = statusColor
                                )
                            }
                            Switch(
                                checked = prov.enabled,
                                onCheckedChange = { onToggleInAppProvider(prov.id, it) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = ObsidianBlack,
                                    checkedTrackColor = EmeraldVerified
                                )
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (idx > 0) {
                                OutlinedButton(onClick = { onPromoteInAppProvider(prov.id) }) {
                                    Icon(
                                        Icons.Outlined.ArrowUpward,
                                        contentDescription = "Imposta come principale",
                                        tint = IceBlue,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text("#1", color = IceBlue)
                                }
                            }
                            OutlinedButton(onClick = { onTestInAppProvider(prov) }) {
                                Icon(
                                    Icons.Outlined.PlayArrow,
                                    contentDescription = "Testa provider",
                                    tint = EmeraldVerified,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Testa", color = EmeraldVerified)
                            }
                            OutlinedButton(
                                onClick = {
                                    editingProvider = prov
                                    showKeyDialog = true
                                }
                            ) {
                                Icon(
                                    Icons.Outlined.Key,
                                    contentDescription = "Imposta API Key",
                                    tint = IceBlue,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(if (prov.apiKey.isNotBlank()) "Modifica" else "Chiave", color = IceBlue)
                            }
                            if (prov.apiKey.isNotBlank() || !prov.id.startsWith("builtin_")) {
                                OutlinedButton(onClick = { onRemoveInAppProvider(prov.id) }) {
                                    Icon(
                                        Icons.Outlined.DeleteOutline,
                                        contentDescription = "Rimuovi chiave",
                                        tint = CoralAlert,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text("Rimuovi", color = CoralAlert)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showKeyDialog) {
        AddOrEditProviderKeyDialog(
            editingProvider = editingProvider,
            onDismiss = { showKeyDialog = false },
            onSaveAndTest = onAddAndTestInAppProvider
        )
    }
}

@Composable
private fun ExternalConnectorsPanel(
    initial: MarkConnectorConfig,
    onSave: (MarkConnectorConfig) -> Unit
) {
    var n8nUrl by remember { mutableStateOf(initial.n8nWebhookUrl) }
    var sheetsUrl by remember { mutableStateOf(initial.googleSheetsWebhookUrl) }
    var airtableBase by remember { mutableStateOf(initial.airtableBaseId) }
    var airtableTable by remember { mutableStateOf(initial.airtableTableName) }
    var airtableToken by remember { mutableStateOf(initial.airtableApiKey) }
    var crmUrl by remember { mutableStateOf(initial.externalCrmWebhookUrl) }
    var senderName by remember { mutableStateOf(initial.senderName) }
    var senderEmail by remember { mutableStateOf(initial.senderEmail) }
    var autonomousEnabled by remember { mutableStateOf(initial.autonomousEnabled) }

    LaunchedEffect(initial) {
        if (n8nUrl.isEmpty() && initial.n8nWebhookUrl.isNotEmpty()) n8nUrl = initial.n8nWebhookUrl
        if (sheetsUrl.isEmpty() && initial.googleSheetsWebhookUrl.isNotEmpty()) sheetsUrl = initial.googleSheetsWebhookUrl
        if (airtableBase.isEmpty() && initial.airtableBaseId.isNotEmpty()) airtableBase = initial.airtableBaseId
        if (airtableTable.isEmpty() && initial.airtableTableName.isNotEmpty()) airtableTable = initial.airtableTableName
        if (airtableToken.isEmpty() && initial.airtableApiKey.isNotEmpty()) airtableToken = initial.airtableApiKey
        if (crmUrl.isEmpty() && initial.externalCrmWebhookUrl.isNotEmpty()) crmUrl = initial.externalCrmWebhookUrl
        if (senderName.isEmpty() && initial.senderName.isNotEmpty()) senderName = initial.senderName
        if (senderEmail.isEmpty() && initial.senderEmail.isNotEmpty()) senderEmail = initial.senderEmail
        autonomousEnabled = initial.autonomousEnabled
    }

    GlassPanel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.CloudSync, contentDescription = null, tint = IceBlue)
            Spacer(Modifier.width(8.dp))
            Text("Connettori Esterni & Automazione", style = MaterialTheme.typography.titleMedium, color = PureWhite)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Colleghi flussi reali n8n, Google Sheets Webhook, Airtable REST API, CRM esterno e profilo mittente email. Nessuna integrazione non configurata viene simulata.",
            style = MaterialTheme.typography.bodyMedium,
            color = BrushedSilver
        )
        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Monitoraggio autonomo follow-up", style = MaterialTheme.typography.bodyLarge, color = PureWhite)
                Text("Controlla scadenze trattative ad app attiva", style = MaterialTheme.typography.bodyMedium, color = BrushedSilver)
            }
            Switch(
                checked = autonomousEnabled,
                onCheckedChange = { autonomousEnabled = it },
                colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBlack, checkedTrackColor = IceBlue)
            )
        }

        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = senderName,
            onValueChange = { senderName = it },
            label = { Text("Nome / Firma Mittente per Outreach") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = n8nUrl,
            onValueChange = { n8nUrl = it },
            label = { Text("n8n Webhook URL (https://...)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = sheetsUrl,
            onValueChange = { sheetsUrl = it },
            label = { Text("Google Sheets Apps Script / Webhook URL") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = airtableBase,
            onValueChange = { airtableBase = it },
            label = { Text("Airtable Base ID (es. appXXXXXXXX)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = airtableTable,
            onValueChange = { airtableTable = it },
            label = { Text("Nome Tabella Airtable (es. Leads)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = airtableToken,
            onValueChange = { airtableToken = it },
            label = { Text("Airtable Personal Access Token") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = crmUrl,
            onValueChange = { crmUrl = it },
            label = { Text("Webhook CRM / Database Esterno") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(12.dp))
        Button(
            onClick = {
                onSave(
                    initial.copy(
                        n8nWebhookUrl = n8nUrl.trim(),
                        googleSheetsWebhookUrl = sheetsUrl.trim(),
                        airtableBaseId = airtableBase.trim(),
                        airtableTableName = airtableTable.trim(),
                        airtableApiKey = airtableToken.trim(),
                        externalCrmWebhookUrl = crmUrl.trim(),
                        senderName = senderName.trim(),
                        senderEmail = senderEmail.trim(),
                        autonomousEnabled = autonomousEnabled
                    )
                )
            },
            colors = ButtonDefaults.buttonColors(containerColor = IceBlue, contentColor = ObsidianBlack),
            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("save_connectors_button")
        ) {
            Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Salva Connettori & Automazioni")
        }
    }
}
