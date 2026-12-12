package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VideoLibrary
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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.model.SocialGrowthAnalysis
import com.example.model.SocialPlatform
import com.example.model.SocialPost
import com.example.model.SocialPostStatus
import com.example.model.SocialScreenSnapshot
import com.example.model.VideoMetadataInfo
import com.example.model.VideoProject
import com.example.model.VideoTargetFormat
import com.example.ui.components.GlassPanel
import com.example.ui.components.SectionBadge
import com.example.ui.theme.AmberForecast
import com.example.ui.theme.BrushedSilver
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.EmeraldVerified
import com.example.ui.theme.IceBlue
import com.example.ui.theme.MutedSilver
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SurfaceElevated
import java.io.File

@Composable
fun VideoAndSocialStudioHeader(
    selectedMeta: VideoMetadataInfo?,
    isProcessingVideo: Boolean,
    latestVideoProject: VideoProject?,
    accessibilityActive: Boolean = false,
    socialSnapshots: List<SocialScreenSnapshot> = emptyList(),
    socialAnalysis: SocialGrowthAnalysis? = null,
    isAnalyzingSocial: Boolean = false,
    onOpenAccessibilitySettings: () -> Unit = {},
    onOpenSocialApp: (SocialPlatform) -> Unit = {},
    onRefreshActiveSocialScreen: () -> Unit = {},
    onAnalyzeSocialSituation: (SocialPlatform?) -> Unit = {},
    onPickVideoUri: (Uri) -> Unit,
    onAnalyzeVideo: (VideoMetadataInfo, String, VideoTargetFormat) -> Unit,
    onCreateSocialPost: (SocialPlatform, String, VideoProject?) -> Unit
) {
    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickVideoUri(uri)
    }

    var brief by remember { mutableStateOf("") }
    var selectedFormat by remember { mutableStateOf(VideoTargetFormat.REEL_9_16) }

    var socialTopic by remember { mutableStateOf("") }
    var selectedPlatform by remember { mutableStateOf(SocialPlatform.INSTAGRAM) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Real In-App Social Access & Situation Analysis Card
        GlassPanel(highlighted = true) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.Analytics, contentDescription = null, tint = IceBlue, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Analisi Social Reale & Crescita", style = MaterialTheme.typography.titleLarge, color = PureWhite)
                }
                SectionBadge(
                    label = if (accessibilityActive) "Accesso Social Attivo" else "Da Attivare",
                    accent = if (accessibilityActive) EmeraldVerified else AmberForecast
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                if (accessibilityActive) {
                    "Apri Instagram, TikTok, Facebook, LinkedIn o YouTube dal telefono: Aurel legge automaticamente profilo, numeri e post sullo schermo per dirti cosa migliorare."
                } else {
                    "Attiva «AUREL Controllo Dispositivo» in Accessibilità per permettere ad Aurel di leggere i dati reali dentro le tue app social."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = BrushedSilver
            )
            if (!accessibilityActive) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onOpenAccessibilitySettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("social_analysis_accessibility_button")
                ) {
                    Icon(Icons.Outlined.AccessibilityNew, contentDescription = null, tint = IceBlue, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Attiva Lettura Schermo Social in Accessibilità", color = IceBlue)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("APRI UN SOCIAL PER ACQUISIRE I DATI REALI:", style = MaterialTheme.typography.labelSmall, color = IceBlue)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SocialPlatform.entries.forEach { p ->
                    FilterChip(
                        selected = selectedPlatform == p,
                        onClick = {
                            selectedPlatform = p
                            onOpenSocialApp(p)
                        },
                        leadingIcon = {
                            Icon(
                                Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDescription = "Apri ${p.labelIt}",
                                modifier = Modifier.size(14.dp)
                            )
                        },
                        label = { Text(p.labelIt) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = IceBlue.copy(alpha = 0.22f),
                            selectedLabelColor = PureWhite,
                            containerColor = SurfaceElevated,
                            labelColor = BrushedSilver
                        ),
                        modifier = Modifier.testTag("social_open_chip_${p.name.lowercase()}")
                    )
                }
            }

            if (socialSnapshots.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "SCHERMATE REALI ACQUISITE (${socialSnapshots.size}):",
                    style = MaterialTheme.typography.labelSmall,
                    color = EmeraldVerified
                )
                Spacer(Modifier.height(4.dp))
                socialSnapshots.take(3).forEach { snap ->
                    val detail = snap.detectedMetricsHint.ifBlank { snap.summaryText.take(120) }
                    Text(
                        "• ${snap.platformLabel}: $detail",
                        style = MaterialTheme.typography.bodySmall,
                        color = BrushedSilver
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { onAnalyzeSocialSituation(null) },
                    enabled = !isAnalyzingSocial,
                    colors = ButtonDefaults.buttonColors(containerColor = IceBlue, contentColor = ObsidianBlack),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("analyze_social_button")
                ) {
                    if (isAnalyzingSocial) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = ObsidianBlack, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Analisi social in corso...")
                    } else {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Analizza Situazione & Migliora")
                    }
                }
                IconButton(
                    onClick = onRefreshActiveSocialScreen,
                    modifier = Modifier.testTag("refresh_social_capture_button")
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Acquisisci schermata social attiva", tint = IceBlue)
                }
            }

            if (socialAnalysis != null) {
                Spacer(Modifier.height(12.dp))
                SectionBadge(
                    label = "${socialAnalysis.platformLabel} • Salute Account ${socialAnalysis.healthScore}/100",
                    accent = when {
                        socialAnalysis.healthScore >= 75 -> EmeraldVerified
                        socialAnalysis.healthScore >= 50 -> AmberForecast
                        else -> CoralAlert
                    }
                )
                Spacer(Modifier.height(6.dp))
                Text(socialAnalysis.situationSummary, style = MaterialTheme.typography.bodyMedium, color = PureWhite)
                if (socialAnalysis.strengths.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text("Punti di forza:", style = MaterialTheme.typography.labelMedium, color = EmeraldVerified)
                    socialAnalysis.strengths.forEach { s ->
                        Text("• $s", style = MaterialTheme.typography.bodySmall, color = BrushedSilver)
                    }
                }
                if (socialAnalysis.weaknesses.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text("Criticità rilevate:", style = MaterialTheme.typography.labelMedium, color = AmberForecast)
                    socialAnalysis.weaknesses.forEach { w ->
                        Text("• $w", style = MaterialTheme.typography.bodySmall, color = BrushedSilver)
                    }
                }
                if (socialAnalysis.actionableImprovements.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text("Azioni concrete per crescere subito:", style = MaterialTheme.typography.labelMedium, color = ChampagneGold)
                    socialAnalysis.actionableImprovements.forEach { act ->
                        Text("• $act", style = MaterialTheme.typography.bodySmall, color = PureWhite)
                    }
                }
                if (socialAnalysis.nextContentIdea.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            socialTopic = socialAnalysis.nextContentIdea
                            onCreateSocialPost(selectedPlatform, socialAnalysis.nextContentIdea, latestVideoProject)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("create_post_from_social_idea_button")
                    ) {
                        Icon(Icons.Outlined.Campaign, contentDescription = null, tint = ChampagneGold, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Crea Post da Idea: ${socialAnalysis.nextContentIdea.take(42)}", color = ChampagneGold)
                    }
                }
            }
        }

        // Real Video Studio Card (Zero-Permission Android Photo Picker + MediaMetadataRetriever + MediaMuxer)
        GlassPanel(highlighted = true) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Movie, contentDescription = null, tint = ChampagneGold, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Studio Montaggio Video Reale", style = MaterialTheme.typography.titleLarge, color = PureWhite)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Selezioni un video reale dalla galleria con il selettore nativo Android: Auriel estrae durata, fotogrammi reali, crea tagli MP4 on-device, sottotitoli SRT e hook virali.",
                style = MaterialTheme.typography.bodyMedium,
                color = BrushedSilver
            )
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                },
                enabled = !isProcessingVideo,
                colors = ButtonDefaults.buttonColors(containerColor = ChampagneGold, contentColor = ObsidianBlack),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pick_video_button")
            ) {
                Icon(Icons.Outlined.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (selectedMeta == null) "Seleziona Video dal Telefono" else "Cambia Video Sorgente")
            }

            if (selectedMeta != null) {
                Spacer(Modifier.height(10.dp))
                SectionBadge(
                    label = "${selectedMeta.displayName} • ${selectedMeta.durationMs / 1000}s • ${selectedMeta.width}x${selectedMeta.height}",
                    accent = EmeraldVerified
                )
                if (selectedMeta.thumbnailPaths.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        selectedMeta.thumbnailPaths.forEachIndexed { idx, path ->
                            AsyncImage(
                                model = File(path),
                                contentDescription = "Fotogramma ${idx + 1}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(72.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VideoTargetFormat.entries.forEach { fmt ->
                        FilterChip(
                            selected = selectedFormat == fmt,
                            onClick = { selectedFormat = fmt },
                            label = { Text(fmt.labelIt) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ChampagneGold,
                                selectedLabelColor = ObsidianBlack,
                                containerColor = SurfaceElevated,
                                labelColor = BrushedSilver
                            )
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = brief,
                    onValueChange = { brief = it },
                    label = { Text("Stile montaggio (es. Reel dinamico con sottotitoli)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { onAnalyzeVideo(selectedMeta, brief, selectedFormat) },
                    enabled = !isProcessingVideo,
                    colors = ButtonDefaults.buttonColors(containerColor = ChampagneGold, contentColor = ObsidianBlack),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("analyze_video_button")
                ) {
                    if (isProcessingVideo) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = ObsidianBlack, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Analisi AI e taglio in corso...")
                    } else {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Analizza Momenti, Hook e Sottotitoli SRT")
                    }
                }
            }
        }

        // Social Media Manager Card
        GlassPanel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Campaign, contentDescription = null, tint = ChampagneGold, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Social Media Manager & Piano Editoriale", style = MaterialTheme.typography.titleMedium, color = PureWhite)
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SocialPlatform.entries.forEach { p ->
                    FilterChip(
                        selected = selectedPlatform == p,
                        onClick = { selectedPlatform = p },
                        label = { Text(p.labelIt) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ChampagneGold,
                            selectedLabelColor = ObsidianBlack,
                            containerColor = SurfaceElevated,
                            labelColor = BrushedSilver
                        )
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = socialTopic,
                onValueChange = { socialTopic = it },
                label = { Text("Tema del post / Reel (usa anche l'ultimo video)") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("social_topic_input")
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    val topic = socialTopic.ifBlank { latestVideoProject?.coverTitle ?: "Aggiornamento aziendale" }
                    onCreateSocialPost(selectedPlatform, topic, latestVideoProject)
                    socialTopic = ""
                },
                colors = ButtonDefaults.buttonColors(containerColor = ChampagneGold, contentColor = ObsidianBlack),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("generate_social_post_button")
            ) {
                Text("Genera Post, Caption e Hashtag")
            }
        }
    }
}

fun LazyListScope.videoAndSocialListItems(
    selectedMeta: VideoMetadataInfo?,
    isProcessingVideo: Boolean,
    videoProjects: List<VideoProject>,
    socialPosts: List<SocialPost>,
    accessibilityActive: Boolean = false,
    socialSnapshots: List<SocialScreenSnapshot> = emptyList(),
    socialAnalysis: SocialGrowthAnalysis? = null,
    isAnalyzingSocial: Boolean = false,
    onOpenAccessibilitySettings: () -> Unit = {},
    onOpenSocialApp: (SocialPlatform) -> Unit = {},
    onRefreshActiveSocialScreen: () -> Unit = {},
    onAnalyzeSocialSituation: (SocialPlatform?) -> Unit = {},
    onPickVideoUri: (Uri) -> Unit,
    onAnalyzeVideo: (VideoMetadataInfo, String, VideoTargetFormat) -> Unit,
    onExportTrimmedMp4: (VideoProject, Long, Long, Boolean) -> Unit,
    onShareExportedMp4: (VideoProject) -> Unit,
    onDeleteVideoProject: (String) -> Unit,
    onCreateSocialPost: (SocialPlatform, String, VideoProject?) -> Unit,
    onShareSocialPost: (SocialPost) -> Unit,
    onDeleteSocialPost: (String) -> Unit
) {
    item {
        VideoAndSocialStudioHeader(
            selectedMeta = selectedMeta,
            isProcessingVideo = isProcessingVideo,
            latestVideoProject = videoProjects.firstOrNull(),
            accessibilityActive = accessibilityActive,
            socialSnapshots = socialSnapshots,
            socialAnalysis = socialAnalysis,
            isAnalyzingSocial = isAnalyzingSocial,
            onOpenAccessibilitySettings = onOpenAccessibilitySettings,
            onOpenSocialApp = onOpenSocialApp,
            onRefreshActiveSocialScreen = onRefreshActiveSocialScreen,
            onAnalyzeSocialSituation = onAnalyzeSocialSituation,
            onPickVideoUri = onPickVideoUri,
            onAnalyzeVideo = onAnalyzeVideo,
            onCreateSocialPost = onCreateSocialPost
        )
    }

    if (videoProjects.isNotEmpty()) {
        item {
            Text("PROGETTI VIDEO (${videoProjects.size})", style = MaterialTheme.typography.labelMedium, color = ChampagneGold)
        }
        items(videoProjects, key = { "vid_${it.id}" }) { proj ->
            VideoProjectCard(
                project = proj,
                isBusy = isProcessingVideo,
                onExportTrimmedMp4 = onExportTrimmedMp4,
                onShareExportedMp4 = { onShareExportedMp4(proj) },
                onDelete = { onDeleteVideoProject(proj.id) }
            )
        }
    }

    if (socialPosts.isNotEmpty()) {
        item {
            Text("PIANO EDITORIALE SOCIAL (${socialPosts.size})", style = MaterialTheme.typography.labelMedium, color = ChampagneGold)
        }
        items(socialPosts, key = { "soc_${it.id}" }) { post ->
            GlassPanel {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionBadge(
                        label = "${SocialPlatform.fromRaw(post.platform).labelIt} • ${SocialPostStatus.fromRaw(post.status).labelIt}",
                        accent = if (post.status == SocialPostStatus.SHARED.name) EmeraldVerified else AmberForecast
                    )
                    IconButton(onClick = { onDeleteSocialPost(post.id) }) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Elimina bozza social", tint = MutedSilver)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(post.title, style = MaterialTheme.typography.titleMedium, color = PureWhite)
                Text("Slot consigliato: ${post.scheduledLabel}", style = MaterialTheme.typography.labelSmall, color = ChampagneGold)
                Spacer(Modifier.height(6.dp))
                Text(post.caption, style = MaterialTheme.typography.bodyMedium, color = BrushedSilver)
                if (post.hashtags.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(post.hashtags, style = MaterialTheme.typography.labelSmall, color = ChampagneGold)
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { onShareSocialPost(post) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = null, tint = ChampagneGold, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Approva e Condividi sull'App Social", color = ChampagneGold)
                }
            }
        }
    }
}

@Composable
private fun VideoProjectCard(
    project: VideoProject,
    isBusy: Boolean,
    onExportTrimmedMp4: (VideoProject, Long, Long, Boolean) -> Unit,
    onShareExportedMp4: () -> Unit,
    onDelete: () -> Unit
) {
    var startSecText by remember(project.id) { mutableStateOf((project.trimStartMs / 1000L).toString()) }
    var endSecText by remember(project.id) { mutableStateOf((project.trimEndMs / 1000L).toString()) }
    var muteAudio by remember(project.id) { mutableStateOf(project.muteAudio) }
    var lastStartMs by remember(project.id) { mutableLongStateOf(project.trimStartMs) }

    GlassPanel {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SectionBadge(
                label = "${VideoTargetFormat.fromRaw(project.targetFormat).labelIt} • ${project.status}",
                accent = if (project.exportedFilePath != null) EmeraldVerified else ChampagneGold
            )
            IconButton(onClick = onDelete) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Elimina progetto video", tint = MutedSilver)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(project.coverTitle.ifBlank { project.title }, style = MaterialTheme.typography.titleMedium, color = PureWhite)
        Text("${project.resolutionLabel} • Durata originale ${project.durationMs / 1000}s", style = MaterialTheme.typography.labelSmall, color = MutedSilver)

        if (project.hookSuggestion.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text("Hook 3s: ${project.hookSuggestion}", style = MaterialTheme.typography.bodyMedium, color = ChampagneGold)
        }
        if (project.highlightsSummary.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(project.highlightsSummary, style = MaterialTheme.typography.bodySmall, color = BrushedSilver)
        }
        if (project.captionsSrt.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text("Sottotitoli SRT:\n${project.captionsSrt.take(280)}", style = MaterialTheme.typography.bodySmall, color = MutedSilver)
        }

        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = startSecText,
                onValueChange = { startSecText = it.filter { ch -> ch.isDigit() } },
                label = { Text("Inizio (sec)") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = endSecText,
                onValueChange = { endSecText = it.filter { ch -> ch.isDigit() } },
                label = { Text("Fine (sec)") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Rimuovi traccia audio originale", style = MaterialTheme.typography.bodyMedium, color = PureWhite)
            Switch(
                checked = muteAudio,
                onCheckedChange = { muteAudio = it },
                colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBlack, checkedTrackColor = ChampagneGold)
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    val sMs = (startSecText.toLongOrNull() ?: 0L) * 1000L
                    val eMs = ((endSecText.toLongOrNull() ?: (project.durationMs / 1000L)) * 1000L)
                        .coerceIn((sMs + 1000L).coerceAtMost(project.durationMs), project.durationMs)
                    lastStartMs = sMs
                    onExportTrimmedMp4(project, sMs, eMs, muteAudio)
                },
                enabled = !isBusy && lastStartMs >= 0L,
                colors = ButtonDefaults.buttonColors(containerColor = ChampagneGold, contentColor = ObsidianBlack),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Outlined.ContentCut, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Taglia & Esporta MP4")
            }

            if (project.exportedFilePath != null) {
                OutlinedButton(onClick = onShareExportedMp4) {
                    Icon(Icons.Outlined.Share, contentDescription = null, tint = EmeraldVerified, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Condividi", color = EmeraldVerified)
                }
            }
        }
    }
}
