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
import com.example.ai.AiRoutingMode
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
                text = "Richieste sessione: ${telemetry.totalRequests} (FreeLLMAPI: ${telemetry.freeLlmRequests} • Firebase AI: ${telemetry.firebaseAiRequests})",
                style = MaterialTheme.typography.bodyMedium,
                color = BrushedSilver
            )
            Text(
                text = "Token stimati: ${telemetry.totalEstimatedTokens} / $dailyCapTokens",
                style = MaterialTheme.typography.bodyMedium,
                color = if (telemetry.totalEstimatedTokens > dailyCapTokens * 0.85) AmberForecast else EmeraldVerified
            )
            telemetry.lastFallbackNotice?.let {
                Spacer(Modifier.height(4.dp))
                Text(it, style = MaterialTheme.typography.labelSmall, color = AmberForecast)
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
    onRemoveInAppProvider: (providerId: String) -> Unit = {}
) {
    item {
        FreeLlmConfigPanel(
            initial = freeLlmConfig,
            testStatus = freeLlmTestStatus,
            onSave = onSaveFreeLlm,
            onTest = onTestFreeLlm,
            onAutoDiscover = onAutoDiscoverFreeLlm,
            onAddAndTestInAppProvider = onAddAndTestInAppProvider,
            onToggleInAppProvider = onToggleInAppProvider,
            onTestInAppProvider = onTestInAppProvider,
            onPromoteInAppProvider = onPromoteInAppProvider,
            onRemoveInAppProvider = onRemoveInAppProvider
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
private fun FreeLlmConfigPanel(
    initial: FreeLlmConfig,
    testStatus: String?,
    onSave: (FreeLlmConfig) -> Unit,
    onTest: (String, String) -> Unit,
    onAutoDiscover: (String) -> Unit,
    onAddAndTestInAppProvider: (presetId: String, name: String, baseUrl: String, apiKey: String, modelId: String) -> Unit,
    onToggleInAppProvider: (providerId: String, enabled: Boolean) -> Unit,
    onTestInAppProvider: (InAppFreeLlmProvider) -> Unit,
    onPromoteInAppProvider: (providerId: String) -> Unit,
    onRemoveInAppProvider: (providerId: String) -> Unit
) {
    var selectedPreset by remember { mutableStateOf(FreeLlmProviderCatalog.presets.first()) }
    var presetSearch by remember { mutableStateOf("") }
    var inAppName by remember { mutableStateOf(selectedPreset.name) }
    var inAppUrl by remember { mutableStateOf(selectedPreset.baseUrl) }
    var inAppModel by remember { mutableStateOf(selectedPreset.defaultModel) }
    var inAppKey by remember { mutableStateOf("") }
    var showKeyPlain by remember { mutableStateOf(false) }

    var baseUrl by remember { mutableStateOf(initial.baseUrl) }
    var apiKey by remember { mutableStateOf(initial.apiKey) }
    var modelId by remember { mutableStateOf(initial.modelId) }
    var routingMode by remember { mutableStateOf(initial.routingMode) }
    var showExternalServerSection by remember { mutableStateOf(initial.hasExternalServerConfigured) }

    LaunchedEffect(initial) {
        if (initial.baseUrl.isNotEmpty() && (baseUrl.isEmpty() || initial.lastConnectionOk)) {
            baseUrl = initial.baseUrl
        }
        if (apiKey.isEmpty() && initial.apiKey.isNotEmpty()) apiKey = initial.apiKey
        modelId = initial.modelId
        routingMode = initial.routingMode
        if (initial.hasExternalServerConfigured) showExternalServerSection = true
    }

    val filteredPresets = remember(presetSearch) {
        val q = presetSearch.trim()
        if (q.isEmpty()) FreeLlmProviderCatalog.presets
        else FreeLlmProviderCatalog.presets.filter {
            it.name.contains(q, ignoreCase = true) ||
                it.id.contains(q, ignoreCase = true) ||
                it.defaultModel.contains(q, ignoreCase = true)
        }
    }

    GlassPanel(highlighted = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Hub, contentDescription = null, tint = IceBlue)
            Spacer(Modifier.width(8.dp))
            Text(
                text = "FreeLLMAPI Integrato (${FreeLlmProviderCatalog.presets.size} AI)",
                style = MaterialTheme.typography.titleMedium,
                color = PureWhite
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Catalogo completo di ${FreeLlmProviderCatalog.presets.size} provider FreeLLMAPI già integrati in app con rotazione automatica su 429/errori, più Gemini (Firebase AI Logic) già attivo all'avvio.",
            style = MaterialTheme.typography.bodyMedium,
            color = BrushedSilver
        )
        Spacer(Modifier.height(8.dp))
        val hasFirebase = remember { runCatching { com.google.firebase.FirebaseApp.getInstance() }.isSuccess }
        val activeProviders = initial.activeInAppProviders
        SectionBadge(
            label = when {
                activeProviders.isNotEmpty() ->
                    "FreeLLMAPI In-App Attivo • ${activeProviders.first().name} (${activeProviders.size} attivi su ${FreeLlmProviderCatalog.presets.size})"
                initial.hasExternalServerConfigured ->
                    if (initial.lastConnectionOk) "FreeLLMAPI Server Attivo • ${initial.modelId}" else "Endpoint salvato • ${initial.baseUrl}"
                hasFirebase ->
                    "AI Iniziale Attiva: Gemini (Firebase AI Logic) • ${FreeLlmProviderCatalog.presets.size} AI pronte"
                else ->
                    "Scegli tra ${FreeLlmProviderCatalog.presets.size} provider FreeLLMAPI qui sotto"
            },
            accent = if (activeProviders.isNotEmpty() || initial.lastConnectionOk || hasFirebase) {
                EmeraldVerified
            } else {
                AmberForecast
            }
        )
        Spacer(Modifier.height(12.dp))

        Text(
            text = "1. CATALOGO ${FreeLlmProviderCatalog.presets.size} AI IN APP (${filteredPresets.size} VISIBILI)",
            style = MaterialTheme.typography.labelSmall,
            color = IceBlue
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = presetSearch,
            onValueChange = { presetSearch = it },
            label = { Text("Cerca tra i ${FreeLlmProviderCatalog.presets.size} provider (es. Groq, DeepSeek, Cohere...)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("inapp_provider_search_input")
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            filteredPresets.forEach { preset ->
                FilterChip(
                    selected = selectedPreset.id == preset.id,
                    onClick = {
                        selectedPreset = preset
                        inAppName = preset.name
                        inAppUrl = preset.baseUrl
                        inAppModel = preset.defaultModel
                    },
                    label = { Text(preset.name) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = IceBlue,
                        selectedLabelColor = ObsidianBlack,
                        containerColor = SurfaceElevated,
                        labelColor = BrushedSilver
                    ),
                    modifier = Modifier.testTag("preset_chip_${preset.id}")
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = selectedPreset.hintIt,
            style = MaterialTheme.typography.labelSmall,
            color = MutedSilver
        )

        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = inAppKey,
            onValueChange = { inAppKey = it },
            label = { Text("API Key ${selectedPreset.name}") },
            singleLine = true,
            visualTransformation = if (showKeyPlain) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                androidx.compose.material3.TextButton(onClick = { showKeyPlain = !showKeyPlain }) {
                    Text(if (showKeyPlain) "Nascondi" else "Mostra", color = IceBlue)
                }
            },
            modifier = Modifier.fillMaxWidth().testTag("inapp_provider_key_input")
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = inAppModel,
            onValueChange = { inAppModel = it },
            label = { Text("Modello (precompilato, modificabile)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("inapp_provider_model_input")
        )
        if (selectedPreset.id == "custom") {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = inAppName,
                onValueChange = { inAppName = it },
                label = { Text("Nome provider") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = inAppUrl,
                onValueChange = { inAppUrl = it },
                label = { Text("Endpoint OpenAI /v1 (https://... o http://...)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(Modifier.height(10.dp))
        Button(
            onClick = {
                onAddAndTestInAppProvider(
                    selectedPreset.id,
                    inAppName,
                    inAppUrl,
                    inAppKey,
                    inAppModel
                )
            },
            colors = ButtonDefaults.buttonColors(containerColor = EmeraldVerified, contentColor = ObsidianBlack),
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("add_inapp_provider_button")
        ) {
            Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Testa & Attiva ${selectedPreset.name} in App")
        }

        if (initial.inAppProviders.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Text(
                text = "2. ROUTER IN-APP ATTIVO (PRIORITÀ & ROTAZIONE AUTOMATICA)",
                style = MaterialTheme.typography.labelSmall,
                color = EmeraldVerified
            )
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                initial.inAppProviders.forEachIndexed { idx, prov ->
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
                                    text = "${prov.modelId} • ${if (prov.lastConnectionOk) "Verificato" else "Da testare"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (prov.lastConnectionOk) EmeraldVerified else AmberForecast
                                )
                            }
                            Switch(
                                checked = prov.enabled,
                                onCheckedChange = { onToggleInAppProvider(prov.id, it) },
                                colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBlack, checkedTrackColor = EmeraldVerified)
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (idx > 0) {
                                OutlinedButton(onClick = { onPromoteInAppProvider(prov.id) }) {
                                    Icon(Icons.Outlined.ArrowUpward, contentDescription = "Imposta come principale", tint = IceBlue, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("#1", color = IceBlue)
                                }
                            }
                            OutlinedButton(onClick = { onTestInAppProvider(prov) }) {
                                Icon(Icons.Outlined.PlayArrow, contentDescription = "Testa provider", tint = EmeraldVerified, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Testa", color = EmeraldVerified)
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = { onRemoveInAppProvider(prov.id) }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Rimuovi provider", tint = CoralAlert)
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text("MODALITÀ ROUTING AI", style = MaterialTheme.typography.labelSmall, color = IceBlue)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            AiRoutingMode.entries.forEach { mode ->
                FilterChip(
                    selected = routingMode == mode,
                    onClick = {
                        routingMode = mode
                        onSave(initial.copy(routingMode = mode))
                    },
                    label = { Text(mode.labelIt) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = IceBlue,
                        selectedLabelColor = ObsidianBlack,
                        containerColor = SurfaceElevated,
                        labelColor = BrushedSilver
                    )
                )
            }
        }

        if (!testStatus.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = testStatus,
                style = MaterialTheme.typography.bodyMedium,
                color = if (testStatus.startsWith("Errore")) CoralAlert else EmeraldVerified
            )
        }

        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = { showExternalServerSection = !showExternalServerSection },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = if (showExternalServerSection) "Nascondi Server Esterno (:3001)" else "Opzionale: Collega Server FreeLLMAPI Esterno (:3001)",
                color = BrushedSilver
            )
        }

        if (showExternalServerSection) {
            Spacer(Modifier.height(10.dp))
            Text("SERVER ESTERNO FREELMAPI (:3001)", style = MaterialTheme.typography.labelSmall, color = IceBlue)
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "PC Wi-Fi :3001" to "http://192.168.1.100:3001/v1",
                    "Termux Telefono :3001" to "http://127.0.0.1:3001/v1",
                    "Emulatore :3001" to "http://10.0.2.2:3001/v1"
                ).forEach { (label, presetUrl) ->
                    FilterChip(
                        selected = baseUrl.trim() == presetUrl,
                        onClick = { baseUrl = presetUrl },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = IceBlue,
                            selectedLabelColor = ObsidianBlack,
                            containerColor = SurfaceElevated,
                            labelColor = BrushedSilver
                        )
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it },
                label = { Text("URL Server FreeLLMAPI (es. http://192.168.1.X:3001/v1)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("freellmapi_url_input")
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = modelId,
                onValueChange = { modelId = it },
                label = { Text("Modello server (es. auto)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = { Text("Token opzionale server") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = { onAutoDiscover(apiKey) },
                modifier = Modifier.fillMaxWidth().testTag("autodiscover_freellmapi_button")
            ) {
                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = EmeraldVerified, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Rileva Auto (:3001 su Wi-Fi / Termux)", color = EmeraldVerified)
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onTest(baseUrl, apiKey) },
                    modifier = Modifier.weight(1f).testTag("test_freellmapi_button")
                ) {
                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = IceBlue, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Testa /v1/models", color = IceBlue)
                }
                Button(
                    onClick = {
                        onSave(
                            initial.copy(
                                baseUrl = baseUrl.trim(),
                                apiKey = apiKey.trim(),
                                modelId = modelId.trim().ifBlank { "auto" },
                                routingMode = routingMode
                            )
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IceBlue, contentColor = ObsidianBlack),
                    modifier = Modifier.weight(1f).testTag("save_freellmapi_button")
                ) {
                    Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Salva AI")
                }
            }
        }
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
