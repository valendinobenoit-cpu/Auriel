package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Slideshow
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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.unit.dp
import com.example.model.CapturedInboxItem
import com.example.model.FolderOrganizationSummary
import com.example.model.GeneratedStudioArtifact
import com.example.model.InboxChannel
import com.example.ui.components.GlassPanel
import com.example.ui.components.SectionBadge
import com.example.ui.theme.AmberForecast
import com.example.ui.theme.BrushedSilver
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.EmeraldVerified
import com.example.ui.theme.IceBlue
import com.example.ui.theme.MutedSilver
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SurfaceElevated
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class InboxFilter(val label: String) {
    ALL("Tutto"),
    EMAIL("Email"),
    MESSAGE("Messaggi")
}

fun LazyListScope.inboxMessagesListItems(
    inboxItems: List<CapturedInboxItem>,
    isNotificationListenerActive: Boolean,
    onReplyToItem: (CapturedInboxItem, String) -> Unit,
    onMarkAllRead: () -> Unit,
    onDeleteItem: (String) -> Unit,
    onSummarizeAloud: () -> Unit
) {
    item {
        InboxHeaderCard(
            itemCount = inboxItems.size,
            unreadCount = inboxItems.count { !it.readByAurel && !it.replied },
            isNotificationListenerActive = isNotificationListenerActive,
            onMarkAllRead = onMarkAllRead,
            onSummarizeAloud = onSummarizeAloud
        )
    }

    if (inboxItems.isEmpty()) {
        item {
            GlassPanel {
                Text(
                    text = if (isNotificationListenerActive) {
                        "In attesa delle prossime email (Gmail, Outlook) o messaggi (WhatsApp, Telegram, SMS). Appena arrivano, AUREL li raccoglierà e potrà leggerli e rispondervi con la sua voce."
                    } else {
                        "Attivi \"Lettura Email e Messaggi\" con il pulsante sopra per consentire ad AUREL di leggere le email e i messaggi in arrivo in tempo reale e risponderle su comando."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = BrushedSilver
                )
            }
        }
    } else {
        item {
            InboxListWithFilter(
                inboxItems = inboxItems,
                onReplyToItem = onReplyToItem,
                onDeleteItem = onDeleteItem
            )
        }
    }
}

@Composable
private fun InboxHeaderCard(
    itemCount: Int,
    unreadCount: Int,
    isNotificationListenerActive: Boolean,
    onMarkAllRead: () -> Unit,
    onSummarizeAloud: () -> Unit
) {
    val context = LocalContext.current

    GlassPanel(highlighted = true) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.NotificationsActive, contentDescription = null, tint = ChampagneGold, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Posta & Messaggi Reali", style = MaterialTheme.typography.titleLarge, color = PureWhite)
            }
            SectionBadge(
                label = if (isNotificationListenerActive) "$unreadCount nuovi" else "Da autorizzare",
                accent = if (isNotificationListenerActive) EmeraldVerified else AmberForecast
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "AUREL legge email e chat in arrivo dalle notifiche di sistema e le permette di rispondere a voce o con un tocco senza cambiare app.",
            style = MaterialTheme.typography.bodyMedium,
            color = BrushedSilver
        )
        Spacer(Modifier.height(10.dp))

        if (!isNotificationListenerActive) {
            Button(
                onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = ChampagneGold, contentColor = ObsidianBlack),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("enable_notification_listener_button")
            ) {
                Text("Attiva Lettura Email & Messaggi")
            }
            Spacer(Modifier.height(8.dp))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onSummarizeAloud,
                colors = ButtonDefaults.buttonColors(containerColor = IceBlue, contentColor = ObsidianBlack),
                modifier = Modifier
                    .weight(1f)
                    .testTag("summarize_inbox_aloud_button")
            ) {
                Icon(Icons.Outlined.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Riassumi a Voce")
            }
            OutlinedButton(
                onClick = onMarkAllRead,
                enabled = itemCount > 0,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Outlined.MarkEmailRead, contentDescription = null, tint = ChampagneGold, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Segna Letti", color = ChampagneGold)
            }
        }
    }
}

@Composable
private fun InboxListWithFilter(
    inboxItems: List<CapturedInboxItem>,
    onReplyToItem: (CapturedInboxItem, String) -> Unit,
    onDeleteItem: (String) -> Unit
) {
    var filter by remember { mutableStateOf(InboxFilter.ALL) }
    var replyingItem by remember { mutableStateOf<CapturedInboxItem?>(null) }
    var replyDraft by remember { mutableStateOf("") }

    val filtered = remember(inboxItems, filter) {
        when (filter) {
            InboxFilter.ALL -> inboxItems
            InboxFilter.EMAIL -> inboxItems.filter { it.channel == InboxChannel.EMAIL.name }
            InboxFilter.MESSAGE -> inboxItems.filter { it.channel != InboxChannel.EMAIL.name }
        }
    }

    val fmt = remember { DateTimeFormatter.ofPattern("dd/MM HH:mm", Locale.ITALIAN) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            InboxFilter.entries.forEach { f ->
                FilterChip(
                    selected = filter == f,
                    onClick = { filter = f },
                    label = { Text(f.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = ChampagneGold,
                        selectedLabelColor = ObsidianBlack,
                        containerColor = SurfaceElevated,
                        labelColor = BrushedSilver
                    )
                )
            }
        }

        filtered.forEach { item ->
            val timeStr = Instant.ofEpochMilli(item.receivedAtEpochMs)
                .atZone(ZoneId.systemDefault())
                .format(fmt)

            GlassPanel {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        SectionBadge(
                            label = "${item.sourceApp} • ${InboxChannel.fromRaw(item.channel).labelIt}",
                            accent = if (item.channel == InboxChannel.EMAIL.name) ChampagneGold else IceBlue
                        )
                        if (item.replied) {
                            SectionBadge(label = "Risposto", accent = EmeraldVerified)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(timeStr, style = MaterialTheme.typography.labelSmall, color = MutedSilver)
                        IconButton(onClick = { onDeleteItem(item.id) }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Elimina messaggio", tint = MutedSilver)
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(item.sender, style = MaterialTheme.typography.titleMedium, color = PureWhite)
                if (item.title.isNotBlank() && item.title != item.sender) {
                    Text(item.title, style = MaterialTheme.typography.labelMedium, color = ChampagneGold)
                }
                Spacer(Modifier.height(4.dp))
                Text(item.bodyPreview, style = MaterialTheme.typography.bodyMedium, color = BrushedSilver)
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        replyDraft = ""
                        replyingItem = item
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Reply, contentDescription = null, tint = IceBlue, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (item.canDirectReply) "Rispondi Subito" else "Scrivi Risposta",
                        color = IceBlue
                    )
                }
            }
        }
    }

    val currentTarget = replyingItem
    if (currentTarget != null) {
        AlertDialog(
            onDismissRequest = { replyingItem = null },
            containerColor = SurfaceElevated,
            titleContentColor = PureWhite,
            textContentColor = BrushedSilver,
            title = { Text("Risposta a ${currentTarget.sender}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = currentTarget.bodyPreview.take(180),
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedSilver
                    )
                    OutlinedTextField(
                        value = replyDraft,
                        onValueChange = { replyDraft = it },
                        label = { Text("Testo della risposta") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (replyDraft.isNotBlank()) {
                            onReplyToItem(currentTarget, replyDraft)
                            replyingItem = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ChampagneGold, contentColor = ObsidianBlack)
                ) {
                    Text("Invia")
                }
            },
            dismissButton = {
                TextButton(onClick = { replyingItem = null }) {
                    Text("Annulla", color = BrushedSilver)
                }
            }
        )
    }
}

fun LazyListScope.folderOrganizerAndStudioItems(
    authorizedFolderUri: String,
    autoOrganizeFolder: Boolean,
    isOrganizingFolder: Boolean,
    lastFolderSummary: FolderOrganizationSummary?,
    isCreatingStudioArtifact: Boolean,
    generatedArtifacts: List<GeneratedStudioArtifact>,
    onPickFolderUri: (Uri) -> Unit,
    onToggleAutoOrganizeFolder: (Boolean) -> Unit,
    onOrganizeFolderNow: () -> Unit,
    onCreatePresentation: (String) -> Unit,
    onCreateDocument: (String) -> Unit,
    onOpenOrShareArtifact: (path: String, mimeType: String, title: String) -> Unit,
    onRunAutopilotNow: () -> Unit
) {
    item {
        SafFolderOrganizerCard(
            authorizedFolderUri = authorizedFolderUri,
            autoOrganizeFolder = autoOrganizeFolder,
            isOrganizingFolder = isOrganizingFolder,
            lastFolderSummary = lastFolderSummary,
            onPickFolderUri = onPickFolderUri,
            onToggleAutoOrganizeFolder = onToggleAutoOrganizeFolder,
            onOrganizeFolderNow = onOrganizeFolderNow,
            onRunAutopilotNow = onRunAutopilotNow
        )
    }

    item {
        PresentationAndTextStudioCard(
            isCreating = isCreatingStudioArtifact,
            onCreatePresentation = onCreatePresentation,
            onCreateDocument = onCreateDocument
        )
    }

    if (generatedArtifacts.isNotEmpty()) {
        items(generatedArtifacts, key = { "${it.title}_${it.pptxPath ?: it.textPath ?: it.pdfPath}" }) { art ->
            GlassPanel {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionBadge(
                        label = if (art.artifactType == "PRESENTATION") "PowerPoint & PDF" else "Testo & PDF",
                        accent = ChampagneGold
                    )
                    Icon(
                        imageVector = if (art.artifactType == "PRESENTATION") Icons.Outlined.Slideshow else Icons.Outlined.Description,
                        contentDescription = null,
                        tint = ChampagneGold,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(art.title, style = MaterialTheme.typography.titleMedium, color = PureWhite)
                Text(art.previewSummary, style = MaterialTheme.typography.bodySmall, color = BrushedSilver)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!art.pptxPath.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = {
                                onOpenOrShareArtifact(
                                    art.pptxPath,
                                    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                                    art.title
                                )
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Apri .pptx", color = ChampagneGold)
                        }
                    }
                    if (!art.textPath.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = { onOpenOrShareArtifact(art.textPath, "text/plain", art.title) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Apri .txt", color = ChampagneGold)
                        }
                    }
                    if (!art.pdfPath.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = { onOpenOrShareArtifact(art.pdfPath, "application/pdf", art.title) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Apri .pdf", color = IceBlue)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SafFolderOrganizerCard(
    authorizedFolderUri: String,
    autoOrganizeFolder: Boolean,
    isOrganizingFolder: Boolean,
    lastFolderSummary: FolderOrganizationSummary?,
    onPickFolderUri: (Uri) -> Unit,
    onToggleAutoOrganizeFolder: (Boolean) -> Unit,
    onOrganizeFolderNow: () -> Unit,
    onRunAutopilotNow: () -> Unit
) {
    val folderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) onPickFolderUri(uri)
    }

    GlassPanel {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = ChampagneGold, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Analisi & Riordino Cartella (SAF)", style = MaterialTheme.typography.titleMedium, color = PureWhite)
            }
            SectionBadge(
                label = if (authorizedFolderUri.isNotBlank()) "Autorizzata" else "Seleziona",
                accent = if (authorizedFolderUri.isNotBlank()) EmeraldVerified else AmberForecast
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Autorizzi una cartella del telefono: AUREL analizza i file, archivia fatture/contratti e li sposta in sottocartelle ordinate.",
            style = MaterialTheme.typography.bodySmall,
            color = BrushedSilver
        )
        if (lastFolderSummary != null) {
            Spacer(Modifier.height(6.dp))
            Text(lastFolderSummary.summaryIt, style = MaterialTheme.typography.labelMedium, color = EmeraldVerified)
        }
        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { folderLauncher.launch(null) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("pick_folder_tree_button")
            ) {
                Text(if (authorizedFolderUri.isBlank()) "Scegli Cartella" else "Cambia Cartella", color = ChampagneGold)
            }
            Button(
                onClick = onOrganizeFolderNow,
                enabled = authorizedFolderUri.isNotBlank() && !isOrganizingFolder,
                colors = ButtonDefaults.buttonColors(containerColor = ChampagneGold, contentColor = ObsidianBlack),
                modifier = Modifier
                    .weight(1f)
                    .testTag("organize_folder_now_button")
            ) {
                if (isOrganizingFolder) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = ObsidianBlack, strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Text("Riordina Ora")
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Riordina automaticamente in background", style = MaterialTheme.typography.bodyMedium, color = PureWhite)
            Switch(
                checked = autoOrganizeFolder,
                onCheckedChange = onToggleAutoOrganizeFolder,
                colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBlack, checkedTrackColor = ChampagneGold)
            )
        }
        Spacer(Modifier.height(6.dp))
        OutlinedButton(
            onClick = onRunAutopilotNow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = IceBlue, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Esegui Ciclo Autopilota Correlato Ora", color = IceBlue)
        }
    }
}

@Composable
private fun PresentationAndTextStudioCard(
    isCreating: Boolean,
    onCreatePresentation: (String) -> Unit,
    onCreateDocument: (String) -> Unit
) {
    var topic by remember { mutableStateOf("") }

    GlassPanel(highlighted = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Slideshow, contentDescription = null, tint = ChampagneGold, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Studio Tuttologo: PowerPoint & Testi", style = MaterialTheme.typography.titleMedium, color = PureWhite)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Genera presentazioni PowerPoint (.pptx + .pdf) oppure documenti e testi curati (.txt + .pdf) pronti da aprire o inviare.",
            style = MaterialTheme.typography.bodySmall,
            color = BrushedSilver
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = topic,
            onValueChange = { topic = it },
            label = { Text("Tema presentazione o testo da scrivere...") },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("studio_topic_input")
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    if (topic.isNotBlank()) {
                        onCreatePresentation(topic)
                    }
                },
                enabled = !isCreating && topic.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = ChampagneGold, contentColor = ObsidianBlack),
                modifier = Modifier
                    .weight(1f)
                    .testTag("create_pptx_button")
            ) {
                if (isCreating) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = ObsidianBlack, strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Text("Crea PowerPoint")
            }
            OutlinedButton(
                onClick = {
                    if (topic.isNotBlank()) {
                        onCreateDocument(topic)
                    }
                },
                enabled = !isCreating && topic.isNotBlank(),
                modifier = Modifier
                    .weight(1f)
                    .testTag("create_doc_button")
            ) {
                Text("Scrivi Testo", color = IceBlue)
            }
        }
    }
}
