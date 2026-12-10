package com.example.ui.screens

import android.net.Uri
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
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.WorkDocument
import com.example.model.WorkDocumentType
import com.example.ui.components.GlassPanel
import com.example.ui.components.SectionBadge
import com.example.ui.theme.AmberForecast
import com.example.ui.theme.BrushedSilver
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.EmeraldVerified
import com.example.ui.theme.MutedSilver
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.PureWhite
import java.util.Locale

@Composable
fun DocumentImporterHeader(
    isAnalyzing: Boolean,
    docCount: Int,
    totalEur: Double,
    onPickDocumentUri: (Uri) -> Unit
) {
    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onPickDocumentUri(uri)
    }

    GlassPanel(highlighted = true) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Description, contentDescription = null, tint = ChampagneGold, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Documenti & Amministrazione", style = MaterialTheme.typography.titleLarge, color = PureWhite)
            }
            SectionBadge(label = "$docCount archiviati", accent = ChampagneGold)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Importi reali via Storage Access Framework (PDF, TXT, CSV, JSON). Auriel classifica fatture, contratti, preventivi e segnala scadenze prima di qualsiasi operazione.",
            style = MaterialTheme.typography.bodyMedium,
            color = BrushedSilver
        )
        if (totalEur > 0.0) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Totale importi rilevati nei documenti: €${String.format(Locale.ITALIAN, "%.2f", totalEur)}",
                style = MaterialTheme.typography.labelMedium,
                color = EmeraldVerified
            )
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = {
                docPicker.launch(
                    arrayOf(
                        "application/pdf",
                        "text/plain",
                        "text/csv",
                        "application/json",
                        "text/*"
                    )
                )
            },
            enabled = !isAnalyzing,
            colors = ButtonDefaults.buttonColors(containerColor = ChampagneGold, contentColor = ObsidianBlack),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("pick_document_button")
        ) {
            if (isAnalyzing) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), color = ObsidianBlack, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Analisi documento reale in corso...")
            } else {
                Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Importa & Analizza Documento")
            }
        }
    }
}

fun LazyListScope.documentAdminListItems(
    documents: List<WorkDocument>,
    isAnalyzing: Boolean,
    onPickDocumentUri: (Uri) -> Unit,
    onDeleteDocument: (String) -> Unit,
    authorizedFolderUri: String = "",
    autoOrganizeFolder: Boolean = false,
    isOrganizingFolder: Boolean = false,
    lastFolderSummary: com.example.model.FolderOrganizationSummary? = null,
    isCreatingStudioArtifact: Boolean = false,
    generatedArtifacts: List<com.example.model.GeneratedStudioArtifact> = emptyList(),
    onPickFolderUri: (Uri) -> Unit = {},
    onToggleAutoOrganizeFolder: (Boolean) -> Unit = {},
    onOrganizeFolderNow: () -> Unit = {},
    onCreatePresentation: (String) -> Unit = {},
    onCreateDocument: (String) -> Unit = {},
    onOpenOrShareArtifact: (String, String, String) -> Unit = { _, _, _ -> },
    onRunAutopilotNow: () -> Unit = {}
) {
    folderOrganizerAndStudioItems(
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

    item {
        val totalEur = documents.mapNotNull { it.amountEur }.sum()
        DocumentImporterHeader(
            isAnalyzing = isAnalyzing,
            docCount = documents.size,
            totalEur = totalEur,
            onPickDocumentUri = onPickDocumentUri
        )
    }

    if (documents.isEmpty()) {
        item {
            GlassPanel {
                Text(
                    "Nessun documento importato. Selezioni una fattura, ricevuta, preventivo o contratto dal dispositivo per estrarre i dati reali.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BrushedSilver
                )
            }
        }
    } else {
        items(documents, key = { "doc_${it.id}" }) { doc ->
            GlassPanel {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        SectionBadge(
                            label = WorkDocumentType.fromRaw(doc.docType).labelIt,
                            accent = if (doc.needsApproval) AmberForecast else EmeraldVerified
                        )
                        if (doc.amountEur != null) {
                            SectionBadge(
                                label = "€${String.format(Locale.ITALIAN, "%.2f", doc.amountEur)}",
                                accent = ChampagneGold
                            )
                        }
                    }
                    IconButton(onClick = { onDeleteDocument(doc.id) }) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Rimuovi documento", tint = MutedSilver)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(doc.title, style = MaterialTheme.typography.titleMedium, color = PureWhite)
                Text(doc.dueHint, style = MaterialTheme.typography.labelSmall, color = ChampagneGold)
                Spacer(Modifier.height(6.dp))
                Text(doc.summary, style = MaterialTheme.typography.bodyMedium, color = BrushedSilver)
            }
        }
    }
}
