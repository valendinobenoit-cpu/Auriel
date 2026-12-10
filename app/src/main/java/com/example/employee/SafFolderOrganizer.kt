package com.example.employee

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import com.example.ai.UnifiedAiEngine
import com.example.model.FolderOrganizationSummary
import com.example.model.WorkDocument
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private const val TAG = "SafFolderOrganizer"

/**
 * Zero-permission Storage Access Framework (SAF) folder analyzer and organizer.
 * Reads files inside a user-selected directory (`OpenDocumentTree`), classifies them
 * (using filename/MIME + real AI document analysis), creates category subfolders,
 * and moves unsorted files into their proper folders via `DocumentsContract.moveDocument`.
 */
object SafFolderOrganizer {

    private data class ChildDoc(
        val docId: String,
        val name: String,
        val mimeType: String
    )

    fun persistFolderPermission(context: Context, treeUri: Uri) {
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
        }.onFailure {
            Log.w(TAG, "Persistable tree permission not granted or already held", it)
        }
    }

    suspend fun analyzeAndOrganizeFolder(
        context: Context,
        userId: String,
        treeUri: Uri,
        unifiedAi: UnifiedAiEngine,
        maxFilesPerRun: Int = 12
    ): Result<FolderOrganizationSummary> = withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootDocId)

            val children = mutableListOf<ChildDoc>()
            resolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE
                ),
                null,
                null,
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val docId = cursor.getString(0).orEmpty()
                    val name = cursor.getString(1).orEmpty()
                    val mime = cursor.getString(2).orEmpty()
                    if (docId.isNotBlank() && name.isNotBlank() && !name.startsWith(".")) {
                        children.add(ChildDoc(docId, name, mime))
                    }
                }
            } ?: return@withContext Result.failure(
                IllegalStateException("Impossibile leggere la cartella autorizzata.")
            )

            val existingFolders = children
                .filter { it.mimeType == DocumentsContract.Document.MIME_TYPE_DIR }
                .associate { it.name to DocumentsContract.buildDocumentUriUsingTree(treeUri, it.docId) }
                .toMutableMap()

            val unsortedFiles = children
                .filter { it.mimeType != DocumentsContract.Document.MIME_TYPE_DIR }
                .take(maxFilesPerRun)

            if (unsortedFiles.isEmpty()) {
                return@withContext Result.success(
                    FolderOrganizationSummary(
                        folderName = rootDocId.substringAfterLast(':').ifBlank { "Cartella autorizzata" },
                        scannedCount = children.size,
                        organizedCount = 0,
                        summaryIt = "La cartella è già ordinata: nessun nuovo file libero da sistemare."
                    )
                )
            }

            val analyzedDocs = mutableListOf<WorkDocument>()
            var movedCount = 0

            for (file in unsortedFiles) {
                val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, file.docId)
                var targetFolderName = classifyFolderForFile(file.name, file.mimeType)

                val isDocumentFile = file.mimeType.contains("pdf") ||
                    file.mimeType.startsWith("text/") ||
                    file.name.lowercase(Locale.ROOT).endsWith(".pdf") ||
                    file.name.lowercase(Locale.ROOT).endsWith(".txt") ||
                    file.name.lowercase(Locale.ROOT).endsWith(".csv")

                if (isDocumentFile) {
                    val docRes = DocumentAndMediaEngine.readAndAnalyzeDocument(
                        context = context,
                        userId = userId,
                        uri = fileUri,
                        unifiedAi = unifiedAi
                    )
                    docRes.getOrNull()?.let { doc ->
                        analyzedDocs.add(doc)
                        targetFolderName = when (doc.docType) {
                            "INVOICE", "RECEIPT" -> "01_Fatture_Ricevute"
                            "CONTRACT" -> "02_Contratti_Accordi"
                            "QUOTE" -> "03_Preventivi_Presentazioni"
                            "EMAIL_DRAFT" -> "04_Testi_Email"
                            else -> targetFolderName
                        }
                    }
                }

                val targetFolderUri = existingFolders[targetFolderName] ?: runCatching {
                    DocumentsContract.createDocument(
                        resolver,
                        rootDocUri,
                        DocumentsContract.Document.MIME_TYPE_DIR,
                        targetFolderName
                    )?.also { createdUri ->
                        existingFolders[targetFolderName] = createdUri
                    }
                }.getOrNull()

                if (targetFolderUri != null) {
                    val moved = runCatching {
                        DocumentsContract.moveDocument(resolver, fileUri, rootDocUri, targetFolderUri) != null
                    }.getOrDefault(false)
                    if (moved) movedCount++
                }
            }

            val folderLabel = rootDocId.substringAfterLast(':').ifBlank { "Cartella" }
            val summary = buildString {
                append("Analizzati ${unsortedFiles.size} file in \"$folderLabel\"")
                if (movedCount > 0) append(" e riordinati $movedCount nelle sottocartelle dedicate")
                append(".")
            }

            Result.success(
                FolderOrganizationSummary(
                    folderName = folderLabel,
                    scannedCount = unsortedFiles.size,
                    organizedCount = movedCount,
                    analyzedDocuments = analyzedDocs,
                    summaryIt = summary
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Folder organization failed", e)
            Result.failure(e)
        }
    }

    internal fun classifyFolderForFile(fileName: String, mimeType: String): String {
        val lower = fileName.lowercase(Locale.ITALIAN)
        val mime = mimeType.lowercase(Locale.ROOT)
        return when {
            "fattur" in lower || "ricevut" in lower || "invoice" in lower || "scontrin" in lower ->
                "01_Fatture_Ricevute"
            "contratt" in lower || "accordo" in lower || "nda" in lower || "delega" in lower ->
                "02_Contratti_Accordi"
            "presentaz" in lower || "slide" in lower || "deck" in lower || "preventiv" in lower ||
                lower.endsWith(".ppt") || lower.endsWith(".pptx") || "presentation" in mime ->
                "03_Presentazioni_Preventivi"
            mime.startsWith("video/") || mime.startsWith("image/") || mime.startsWith("audio/") ||
                lower.endsWith(".mp4") || lower.endsWith(".mov") || lower.endsWith(".jpg") || lower.endsWith(".png") ->
                "05_Media_Video"
            mime.startsWith("text/") || lower.endsWith(".txt") || lower.endsWith(".md") || lower.endsWith(".doc") || lower.endsWith(".docx") ->
                "04_Testi_Email"
            else -> "06_Documenti_Vari"
        }
    }
}
