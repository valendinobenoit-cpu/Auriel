package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.R
import com.example.model.AgendaItem
import com.example.model.AgendaItemType
import com.example.model.ClaimEpistemicType
import com.example.model.ConversationMessage
import com.example.model.DailyBriefingRecord
import com.example.model.DeviceCalendarEvent
import com.example.model.MarketSnapshot
import com.example.model.MorningBriefing
import com.example.model.NewsArticle
import com.example.model.PriorityLevel
import com.example.model.WeatherSnapshot
import com.example.ui.components.GlassPanel
import com.example.ui.components.SectionBadge
import com.example.ui.components.SparklineCanvas
import com.example.ui.theme.AmberForecast
import com.example.ui.theme.BrushedSilver
import com.example.ui.theme.CoralAlert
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

import com.example.control.DeviceCapabilitiesSnapshot
import com.example.model.AutonomousTask
import com.example.model.CapturedInboxItem
import com.example.model.EmployeeAuditEntry
import com.example.model.FolderOrganizationSummary
import com.example.model.GeneratedStudioArtifact
import com.example.model.PendingApproval
import com.example.model.ProactiveSuggestion
import com.example.model.SocialGrowthAnalysis
import com.example.model.SocialPlatform
import com.example.model.SocialPost
import com.example.model.SocialScreenSnapshot
import com.example.model.VideoMetadataInfo
import com.example.model.VideoProject
import com.example.model.VideoTargetFormat
import com.example.model.WorkDocument
import com.example.model.WorkOverviewReport

private enum class DashboardSection(val label: String) {
    BRIEFING("Briefing"),
    INBOX("Posta & Messaggi"),
    AUTONOMOUS_WORK("Lavoro & Approva"),
    DOCUMENTS("Documenti"),
    VIDEO_SOCIAL("Video & Social"),
    AGENDA("Agenda & Attività"),
    NEWS("Notizie"),
    WEATHER_MARKETS("Meteo & Mercati"),
    AUDIT("Controllo & Audit"),
    COMMANDS_HISTORY("Comandi & Storico")
}

@Composable
fun DashboardScreen(
    morningBriefing: MorningBriefing?,
    savedBriefings: List<DailyBriefingRecord>,
    isGeneratingBriefing: Boolean,
    isRefreshingIntel: Boolean,
    agendaItems: List<AgendaItem>,
    deviceEvents: List<DeviceCalendarEvent>,
    news: List<NewsArticle>,
    weather: WeatherSnapshot?,
    markets: MarketSnapshot?,
    conversations: List<ConversationMessage>,
    onGenerateBriefing: () -> Unit,
    onSpeakBriefing: (String) -> Unit,
    onRefreshIntel: () -> Unit,
    onRefreshDeviceCalendar: () -> Unit,
    onAddAgendaItem: (String, String?, AgendaItemType, Long, PriorityLevel) -> Unit,
    onToggleAgendaCompleted: (String, Boolean) -> Unit,
    onDeleteAgendaItem: (String) -> Unit,
    onClearConversations: () -> Unit,
    onRunVoiceCommandPrompt: (String) -> Unit,
    workOverview: WorkOverviewReport = WorkOverviewReport(),
    isRunningAutonomous: Boolean = false,
    autonomousTasks: List<AutonomousTask> = emptyList(),
    pendingApprovals: List<PendingApproval> = emptyList(),
    proactiveSuggestions: List<ProactiveSuggestion> = emptyList(),
    workDocuments: List<WorkDocument> = emptyList(),
    isAnalyzingDocument: Boolean = false,
    selectedVideoMeta: VideoMetadataInfo? = null,
    isProcessingVideo: Boolean = false,
    videoProjects: List<VideoProject> = emptyList(),
    socialPosts: List<SocialPost> = emptyList(),
    auditLogs: List<EmployeeAuditEntry> = emptyList(),
    capabilities: DeviceCapabilitiesSnapshot = DeviceCapabilitiesSnapshot(),
    activeAiProvider: String = "Gemini AI Integrato",
    onStartAutonomousGoal: (String) -> Unit = {},
    onStopAllAutonomous: () -> Unit = {},
    onRunProactiveScan: () -> Unit = {},
    onDecideApproval: (PendingApproval, Boolean) -> Unit = { _, _ -> },
    onActOnSuggestion: (ProactiveSuggestion) -> Unit = {},
    onDismissSuggestion: (String) -> Unit = {},
    onPickDocumentUri: (Uri) -> Unit = {},
    onDeleteDocument: (String) -> Unit = {},
    onPickVideoUri: (Uri) -> Unit = {},
    onAnalyzeVideo: (VideoMetadataInfo, String, VideoTargetFormat) -> Unit = { _, _, _ -> },
    onExportTrimmedMp4: (VideoProject, Long, Long, Boolean) -> Unit = { _, _, _, _ -> },
    onShareExportedMp4: (VideoProject) -> Unit = {},
    onDeleteVideoProject: (String) -> Unit = {},
    onCreateSocialPost: (SocialPlatform, String, VideoProject?) -> Unit = { _, _, _ -> },
    onShareSocialPost: (SocialPost) -> Unit = {},
    onDeleteSocialPost: (String) -> Unit = {},
    onOpenIdentitySettings: () -> Unit = {},
    inboxItems: List<CapturedInboxItem> = emptyList(),
    authorizedFolderUri: String = "",
    autoOrganizeFolder: Boolean = false,
    isOrganizingFolder: Boolean = false,
    lastFolderSummary: FolderOrganizationSummary? = null,
    isCreatingStudioArtifact: Boolean = false,
    generatedArtifacts: List<GeneratedStudioArtifact> = emptyList(),
    onReplyToInboxItem: (CapturedInboxItem, String) -> Unit = { _, _ -> },
    onMarkAllInboxRead: () -> Unit = {},
    onDeleteInboxItem: (String) -> Unit = {},
    onSummarizeInboxAloud: () -> Unit = {},
    onPickFolderUri: (Uri) -> Unit = {},
    onToggleAutoOrganizeFolder: (Boolean) -> Unit = {},
    onOrganizeFolderNow: () -> Unit = {},
    onCreatePresentation: (String) -> Unit = {},
    onCreateDocument: (String) -> Unit = {},
    onOpenOrShareArtifact: (String, String, String) -> Unit = { _, _, _ -> },
    onRunAutopilotNow: () -> Unit = {},
    socialSnapshots: List<SocialScreenSnapshot> = emptyList(),
    socialAnalysis: SocialGrowthAnalysis? = null,
    isAnalyzingSocial: Boolean = false,
    onOpenAccessibilitySettings: () -> Unit = {},
    onOpenSocialApp: (SocialPlatform) -> Unit = {},
    onRefreshActiveSocialScreen: () -> Unit = {},
    onAnalyzeSocialSituation: (SocialPlatform?) -> Unit = {},
    mediaConsentGranted: Boolean = true,
    onRequirePrivacyConsent: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var selectedSection by remember { mutableStateOf(DashboardSection.BRIEFING) }
    var showAddAgendaDialog by remember { mutableStateOf(false) }

    val calendarLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onRefreshDeviceCalendar()
    }

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize()
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "IL MIO MAGGIORDOMO",
                        style = MaterialTheme.typography.labelMedium,
                        color = IceBlue
                    )
                    Text(
                        text = "Centro Operativo Aurel",
                        style = MaterialTheme.typography.headlineMedium,
                        color = PureWhite
                    )
                }
                IconButton(
                    onClick = onRefreshIntel,
                    modifier = Modifier.testTag("refresh_intel_button")
                ) {
                    if (isRefreshingIntel) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = IceBlue, strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Aggiorna dati reali", tint = IceBlue)
                    }
                }
            }

            // Section Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DashboardSection.entries.forEach { sec ->
                    FilterChip(
                        selected = selectedSection == sec,
                        onClick = { selectedSection = sec },
                        label = { Text(sec.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = IceBlue,
                            selectedLabelColor = ObsidianBlack,
                            containerColor = SurfaceElevated,
                            labelColor = BrushedSilver
                        ),
                        modifier = Modifier.testTag("dash_tab_${sec.name.lowercase()}")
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
                    DashboardSection.BRIEFING -> {
                        item {
                            GlassPanel(highlighted = true) {
                                Image(
                                    painter = painterResource(id = R.drawable.img_briefing_header),
                                    contentDescription = "Illustrazione editoriale del briefing",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(120.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                )
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    text = morningBriefing?.greeting ?: "Briefing Intelligente in 12 Punti",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = PureWhite
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "Distinzione trasparente tra fatti verificati (con fonte), informazioni non confermate, previsioni e suggerimenti.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = BrushedSilver
                                )
                                Spacer(Modifier.height(12.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(
                                        onClick = onGenerateBriefing,
                                        enabled = !isGeneratingBriefing,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = IceBlue,
                                            contentColor = ObsidianBlack
                                        ),
                                        modifier = Modifier.testTag("generate_briefing_button")
                                    ) {
                                        if (isGeneratingBriefing) {
                                            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = ObsidianBlack, strokeWidth = 2.dp)
                                            Spacer(Modifier.width(8.dp))
                                            Text("Elaborazione...")
                                        } else {
                                            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text("Genera Briefing")
                                        }
                                    }

                                    if (morningBriefing != null) {
                                        OutlinedButton(
                                            onClick = { onSpeakBriefing(morningBriefing.spokenScript) }
                                        ) {
                                            Icon(Icons.Outlined.VolumeUp, contentDescription = null, tint = IceBlue, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Ascolta", color = IceBlue)
                                        }
                                    }
                                }
                            }
                        }

                        if (morningBriefing != null) {
                            items(morningBriefing.sections, key = { it.number }) { sec ->
                                val badgeColor = when (sec.epistemicType) {
                                    ClaimEpistemicType.VERIFIED_FACT -> EmeraldVerified
                                    ClaimEpistemicType.UNCONFIRMED -> CoralAlert
                                    ClaimEpistemicType.FORECAST -> AmberForecast
                                    ClaimEpistemicType.OPINION_ADVICE -> VioletOpinion
                                }
                                GlassPanel {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${sec.number}. ${sec.title}",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = PureWhite,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        SectionBadge(label = sec.epistemicType.labelIt, accent = badgeColor)
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = sec.content,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = BrushedSilver
                                    )
                                    if (!sec.sourceName.isNullOrBlank()) {
                                        Spacer(Modifier.height(8.dp))
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = if (!sec.sourceUrl.isNullOrBlank()) {
                                                Modifier.clickable {
                                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(sec.sourceUrl)))
                                                }
                                            } else Modifier
                                        ) {
                                            Text(
                                                text = "Fonte: ${sec.sourceName}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (!sec.sourceUrl.isNullOrBlank()) IceBlue else MutedSilver
                                            )
                                            if (!sec.sourceUrl.isNullOrBlank()) {
                                                Spacer(Modifier.width(4.dp))
                                                Icon(
                                                    Icons.AutoMirrored.Outlined.OpenInNew,
                                                    contentDescription = "Apri fonte",
                                                    tint = IceBlue,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        } else if (savedBriefings.isNotEmpty()) {
                            items(savedBriefings, key = { it.id }) { rec ->
                                GlassPanel {
                                    Text("Briefing archiviato • ${rec.dateKey}", style = MaterialTheme.typography.labelMedium, color = IceBlue)
                                    Spacer(Modifier.height(6.dp))
                                    Text(rec.summaryText, style = MaterialTheme.typography.bodyMedium, color = BrushedSilver)
                                }
                            }
                        }
                    }

                    DashboardSection.INBOX -> {
                        inboxMessagesListItems(
                            inboxItems = inboxItems,
                            isNotificationListenerActive = capabilities.notificationListenerActive,
                            onReplyToItem = onReplyToInboxItem,
                            onMarkAllRead = onMarkAllInboxRead,
                            onDeleteItem = onDeleteInboxItem,
                            onSummarizeAloud = onSummarizeInboxAloud
                        )
                    }

                    DashboardSection.AUTONOMOUS_WORK -> {
                        autonomousWorkListItems(
                            overview = workOverview,
                            isRunningAutonomous = isRunningAutonomous,
                            tasks = autonomousTasks,
                            approvals = pendingApprovals,
                            proactiveSuggestions = proactiveSuggestions,
                            onStartGoal = onStartAutonomousGoal,
                            onStopAll = onStopAllAutonomous,
                            onRunProactiveScan = onRunProactiveScan,
                            onDecideApproval = onDecideApproval,
                            onActOnSuggestion = onActOnSuggestion,
                            onDismissSuggestion = onDismissSuggestion
                        )
                    }

                    DashboardSection.DOCUMENTS -> {
                        documentAdminListItems(
                            documents = workDocuments,
                            isAnalyzing = isAnalyzingDocument,
                            onPickDocumentUri = onPickDocumentUri,
                            onDeleteDocument = onDeleteDocument,
                            authorizedFolderUri = authorizedFolderUri,
                            autoOrganizeFolder = autoOrganizeFolder,
                            isOrganizingFolder = isOrganizingFolder,
                            lastFolderSummary = lastFolderSummary,
                            isCreatingStudioArtifact = isCreatingStudioArtifact,
                            generatedArtifacts = generatedArtifacts,
                            onPickFolderUri = onPickFolderUri,
                            onToggleAutoOrganizeFolder = onToggleAutoOrganizeFolder,
                            onOrganizeFolderNow = onOrganizeFolderNow,
                            onCreatePresentation = onCreatePresentation,
                            onCreateDocument = onCreateDocument,
                            onOpenOrShareArtifact = onOpenOrShareArtifact,
                            onRunAutopilotNow = onRunAutopilotNow
                        )
                    }

                    DashboardSection.VIDEO_SOCIAL -> {
                        videoAndSocialListItems(
                            selectedMeta = selectedVideoMeta,
                            isProcessingVideo = isProcessingVideo,
                            videoProjects = videoProjects,
                            socialPosts = socialPosts,
                            accessibilityActive = capabilities.accessibilityActive,
                            socialSnapshots = socialSnapshots,
                            socialAnalysis = socialAnalysis,
                            isAnalyzingSocial = isAnalyzingSocial,
                            onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                            onOpenSocialApp = onOpenSocialApp,
                            onRefreshActiveSocialScreen = onRefreshActiveSocialScreen,
                            onAnalyzeSocialSituation = onAnalyzeSocialSituation,
                            onPickVideoUri = onPickVideoUri,
                            onAnalyzeVideo = onAnalyzeVideo,
                            onExportTrimmedMp4 = onExportTrimmedMp4,
                            onShareExportedMp4 = onShareExportedMp4,
                            onDeleteVideoProject = onDeleteVideoProject,
                            onCreateSocialPost = onCreateSocialPost,
                            onShareSocialPost = onShareSocialPost,
                            onDeleteSocialPost = onDeleteSocialPost
                        )
                    }

                    DashboardSection.AUDIT -> {
                        auditAndPermissionsListItems(
                            capabilities = capabilities,
                            activeAiProvider = activeAiProvider,
                            isRunningAutonomous = isRunningAutonomous,
                            auditLogs = auditLogs,
                            onStopAll = onStopAllAutonomous,
                            onOpenIdentitySettings = onOpenIdentitySettings
                        )
                    }

                    DashboardSection.AGENDA -> {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = { showAddAgendaDialog = true },
                                    colors = ButtonDefaults.buttonColors(containerColor = IceBlue, contentColor = ObsidianBlack),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("add_agenda_button")
                                ) {
                                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Nuovo Impegno")
                                }

                                OutlinedButton(
                                    onClick = {
                                        val granted = ContextCompat.checkSelfPermission(
                                            context, Manifest.permission.READ_CALENDAR
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (granted) onRefreshDeviceCalendar()
                                        else calendarLauncher.launch(Manifest.permission.READ_CALENDAR)
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Outlined.CalendarMonth, contentDescription = null, tint = IceBlue, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Calendario", color = IceBlue)
                                }
                            }
                        }

                        if (deviceEvents.isNotEmpty()) {
                            item {
                                Text(
                                    text = "EVENTI CALENDARIO DISPOSITIVO",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = EmeraldVerified
                                )
                            }
                            items(deviceEvents, key = { "dev_${it.id}" }) { ev ->
                                val fmt = DateTimeFormatter.ofPattern("EEE dd MMM • HH:mm", Locale.ITALIAN)
                                val timeStr = Instant.ofEpochMilli(ev.startEpochMs).atZone(ZoneId.systemDefault()).format(fmt)
                                GlassPanel {
                                    Text(ev.title, style = MaterialTheme.typography.titleMedium, color = PureWhite)
                                    Text(
                                        text = timeStr + (ev.location?.let { " • $it" } ?: ""),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = BrushedSilver
                                    )
                                }
                            }
                        }

                        item {
                            Text(
                                text = "APPUNTAMENTI, PROMEMORIA E ATTIVITÀ AUREL",
                                style = MaterialTheme.typography.labelMedium,
                                color = IceBlue
                            )
                        }

                        if (agendaItems.isEmpty()) {
                            item {
                                GlassPanel {
                                    Text(
                                        text = "Nessun impegno registrato. Dica ad Aurel «Ricordami di chiamare Marco domani» o aggiunga una voce manualmente.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = BrushedSilver
                                    )
                                }
                            }
                        } else {
                            items(agendaItems, key = { it.id }) { item ->
                                GlassPanel {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconButton(onClick = { onToggleAgendaCompleted(item.id, !item.completed) }) {
                                            Icon(
                                                imageVector = if (item.completed) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                                                contentDescription = "Segna completato",
                                                tint = if (item.completed) EmeraldVerified else IceBlue
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.title,
                                                style = MaterialTheme.typography.titleMedium.copy(
                                                    textDecoration = if (item.completed) TextDecoration.LineThrough else TextDecoration.None
                                                ),
                                                color = if (item.completed) MutedSilver else PureWhite
                                            )
                                            val typeLabel = AgendaItemType.fromRaw(item.itemType).labelIt
                                            val whenText = if (item.scheduledAtEpochMs > 0L) {
                                                val fmt = DateTimeFormatter.ofPattern("dd/MM HH:mm", Locale.ITALIAN)
                                                Instant.ofEpochMilli(item.scheduledAtEpochMs).atZone(ZoneId.systemDefault()).format(fmt)
                                            } else "Senza scadenza"
                                            Text(
                                                text = "$typeLabel • $whenText • Priorità ${PriorityLevel.fromRaw(item.priority).labelIt}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MutedSilver
                                            )
                                            if (!item.notes.isNullOrBlank()) {
                                                Spacer(Modifier.height(2.dp))
                                                Text(item.notes, style = MaterialTheme.typography.bodyMedium, color = BrushedSilver)
                                            }
                                        }
                                        IconButton(onClick = { onDeleteAgendaItem(item.id) }) {
                                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Elimina", tint = MutedSilver)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    DashboardSection.NEWS -> {
                        if (news.isEmpty()) {
                            item {
                                GlassPanel {
                                    Text(
                                        text = "Feed notizie non disponibili o caricamento in corso.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = BrushedSilver
                                    )
                                }
                            }
                        } else {
                            items(news, key = { it.sourceUrl + it.title }) { art ->
                                GlassPanel(
                                    onClick = {
                                        if (mediaConsentGranted) {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(art.sourceUrl)))
                                        } else {
                                            onRequirePrivacyConsent()
                                        }
                                    }
                                ) {
                                    if (!art.imageUrl.isNullOrBlank() && mediaConsentGranted) {
                                        AsyncImage(
                                            model = art.imageUrl,
                                            contentDescription = art.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(150.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                        )
                                        Spacer(Modifier.height(10.dp))
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        SectionBadge(
                                            label = when {
                                                !mediaConsentGranted && !art.imageUrl.isNullOrBlank() ->
                                                    "Media esterni bloccati • ${art.sourceName}"
                                                !art.imageUrl.isNullOrBlank() ->
                                                    "Foto autentica • ${art.sourceName}"
                                                else ->
                                                    "Fonte verificata • ${art.sourceName}"
                                            },
                                            accent = if (mediaConsentGranted) EmeraldVerified else AmberForecast
                                        )
                                        Text(art.category, style = MaterialTheme.typography.labelSmall, color = IceBlue)
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Text(art.title, style = MaterialTheme.typography.titleMedium, color = PureWhite)
                                    if (art.summary.isNotBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = art.summary,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = BrushedSilver,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("Leggi articolo originale", style = MaterialTheme.typography.labelSmall, color = IceBlue)
                                        Spacer(Modifier.width(4.dp))
                                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, tint = IceBlue, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                        }
                    }

                    DashboardSection.WEATHER_MARKETS -> {
                        item {
                            GlassPanel(highlighted = true) {
                                SectionBadge(label = "Meteo in tempo reale • Open-Meteo", accent = EmeraldVerified)
                                Spacer(Modifier.height(8.dp))
                                if (weather != null) {
                                    Text(
                                        text = "${weather.cityName}: ${String.format(Locale.ITALIAN, "%.1f", weather.currentTempC)}°C",
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = PureWhite
                                    )
                                    Text(
                                        text = "${weather.conditionLabelIt} • Umidità ${weather.humidityPercent}% • Vento ${weather.windSpeedKmh} km/h",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = BrushedSilver
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    SparklineCanvas(values = weather.hourly.map { it.tempC }, lineColor = IceBlue)
                                    Spacer(Modifier.height(10.dp))
                                    weather.daily.forEach { d ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 4.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(d.dateLabel, style = MaterialTheme.typography.bodyMedium, color = PureWhite)
                                            Text("Pioggia ${d.precipitationProb}%", style = MaterialTheme.typography.labelSmall, color = IceBlue)
                                            Text(
                                                "${String.format(Locale.ITALIAN, "%.0f", d.minTempC)}° / ${String.format(Locale.ITALIAN, "%.0f", d.maxTempC)}°",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = BrushedSilver
                                            )
                                        }
                                    }
                                } else {
                                    Text("Dati meteo non ancora disponibili.", style = MaterialTheme.typography.bodyMedium, color = MutedSilver)
                                }
                            }
                        }

                        item {
                            GlassPanel {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SectionBadge(label = "Dati BCE & CoinGecko", accent = EmeraldVerified)
                                    SectionBadge(label = "Illustrazione concettuale", accent = VioletOpinion)
                                }
                                Spacer(Modifier.height(10.dp))
                                Image(
                                    painter = painterResource(id = R.drawable.img_finance_illustration),
                                    contentDescription = "Illustrazione mercati",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(110.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                )
                                Spacer(Modifier.height(10.dp))
                                if (markets != null) {
                                    Text("Tassi di cambio ufficiali (${markets.fxDate})", style = MaterialTheme.typography.titleMedium, color = PureWhite)
                                    Spacer(Modifier.height(6.dp))
                                    markets.rates.forEach { rate ->
                                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(rate.pair, style = MaterialTheme.typography.bodyLarge, color = PureWhite)
                                                Text(String.format(Locale.US, "%.4f", rate.rate), style = MaterialTheme.typography.titleMedium, color = IceBlue)
                                            }
                                            SparklineCanvas(values = rate.history, lineColor = IceBlue)
                                        }
                                    }
                                    if (markets.cryptos.isNotEmpty()) {
                                        Spacer(Modifier.height(8.dp))
                                        markets.cryptos.forEach { c ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 4.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text("${c.name} (${c.symbol})", style = MaterialTheme.typography.bodyMedium, color = PureWhite)
                                                val color = if (c.change24hPercent >= 0) EmeraldVerified else CoralAlert
                                                Text(
                                                    "€${String.format(Locale.ITALIAN, "%.0f", c.priceEur)} (${String.format(Locale.US, "%+.2f", c.change24hPercent)}%)",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = color
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    Text("Quotazioni di mercato non disponibili.", style = MaterialTheme.typography.bodyMedium, color = MutedSilver)
                                }
                            }
                        }
                    }

                    DashboardSection.COMMANDS_HISTORY -> {
                        item {
                            GlassPanel(highlighted = true) {
                                Text("COMANDI VOCALI E SUGGERIMENTI RAPIDI", style = MaterialTheme.typography.labelMedium, color = IceBlue)
                                Spacer(Modifier.height(8.dp))
                                val commands = listOf(
                                    "Che cosa è successo oggi nel mondo?",
                                    "Che tempo farà domani?",
                                    "Spiegami cosa sta succedendo nei mercati.",
                                    "Quali sono i miei appuntamenti?",
                                    "Ricordami di chiamare Marco domani.",
                                    "Mostrami le immagini di Roma antica."
                                )
                                commands.forEach { cmd ->
                                    SurfaceButtonRow(
                                        text = cmd,
                                        onClick = { onRunVoiceCommandPrompt(cmd) }
                                    )
                                }
                            }
                        }

                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("CRONOLOGIA CONVERSAZIONI", style = MaterialTheme.typography.labelMedium, color = IceBlue)
                                if (conversations.isNotEmpty()) {
                                    TextButton(onClick = onClearConversations) {
                                        Text("Svuota cronologia", color = CoralAlert)
                                    }
                                }
                            }
                        }

                        if (conversations.isEmpty()) {
                            item {
                                GlassPanel {
                                    Text("Nessuna conversazione registrata.", style = MaterialTheme.typography.bodyMedium, color = MutedSilver)
                                }
                            }
                        } else {
                            items(conversations.reversed(), key = { it.id }) { msg ->
                                GlassPanel {
                                    Text(
                                        text = if (msg.role == "USER") "LEI" else "AUREL",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (msg.role == "USER") BrushedSilver else IceBlue
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(msg.text, style = MaterialTheme.typography.bodyLarge, color = PureWhite)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddAgendaDialog) {
        AddAgendaItemDialog(
            onDismiss = { showAddAgendaDialog = false },
            onSave = { title, notes, type, priority, hoursAhead ->
                val whenMs = if (hoursAhead > 0) System.currentTimeMillis() + hoursAhead * 3_600_000L else 0L
                onAddAgendaItem(title, notes, type, whenMs, priority)
                showAddAgendaDialog = false
            }
        )
    }
}

@Composable
private fun SurfaceButtonRow(text: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("«$text»", style = MaterialTheme.typography.bodyMedium, color = PureWhite, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Esegui comando", tint = IceBlue, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun AddAgendaItemDialog(
    onDismiss: () -> Unit,
    onSave: (String, String?, AgendaItemType, PriorityLevel, Int) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf(AgendaItemType.REMINDER) }
    var selectedPriority by remember { mutableStateOf(PriorityLevel.NORMAL) }
    var hoursAhead by remember { mutableIntStateOf(2) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceElevated,
        titleContentColor = PureWhite,
        textContentColor = BrushedSilver,
        title = { Text("Nuovo Impegno per Aurel") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Titolo") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Note (opzionale)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AgendaItemType.entries.forEach { t ->
                        FilterChip(
                            selected = selectedType == t,
                            onClick = { selectedType = t },
                            label = { Text(t.labelIt) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PriorityLevel.entries.forEach { p ->
                        FilterChip(
                            selected = selectedPriority == p,
                            onClick = { selectedPriority = p },
                            label = { Text(p.labelIt) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0 to "Nessun orario", 2 to "Tra 2h", 24 to "Domani").forEach { (h, lbl) ->
                        FilterChip(
                            selected = hoursAhead == h,
                            onClick = { hoursAhead = h },
                            label = { Text(lbl) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (title.isNotBlank()) {
                        onSave(title, notes.takeIf { it.isNotBlank() }, selectedType, selectedPriority, hoursAhead)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = IceBlue, contentColor = ObsidianBlack)
            ) {
                Text("Salva")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Annulla", color = BrushedSilver)
            }
        }
    )
}
