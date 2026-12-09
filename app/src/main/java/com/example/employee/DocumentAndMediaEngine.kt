package com.example.employee

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.content.FileProvider
import com.example.ai.UnifiedAiEngine
import com.example.model.VideoMetadataInfo
import com.example.model.VideoProject
import com.example.model.VideoTargetFormat
import com.example.model.WorkDocument
import com.example.model.WorkDocumentType
import com.google.firebase.ai.type.Schema
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.Locale
import java.util.UUID

private const val TAG = "DocumentAndMediaEngine"

object DocumentAndMediaEngine {

    private val documentSchema = Schema.obj(
        properties = mapOf(
            "docType" to Schema.enumeration(
                values = listOf("INVOICE", "RECEIPT", "QUOTE", "CONTRACT", "REPORT", "EMAIL_DRAFT"),
                description = "Classificazione esatta del documento reale"
            ),
            "amountEur" to Schema.double(
                description = "Importo economico principale in EUR se presente nel testo, altrimenti null",
                nullable = true
            ),
            "dueHint" to Schema.string(
                description = "Scadenza o data rilevante trovata nel documento (es. 'Scadenza 30/05/2026'), altrimenti 'Nessuna scadenza esplicita'"
            ),
            "summary" to Schema.string(
                description = "Sintesi esecutiva chiara e accurata in italiano basata solo sul contenuto reale"
            ),
            "needsApproval" to Schema.boolean(
                description = "true se è un contratto, fattura da pagare o accordo vincolante che richiede ok umano"
            )
        ),
        optionalProperties = listOf("amountEur")
    )

    private val videoAiSchema = Schema.obj(
        properties = mapOf(
            "hookSuggestion" to Schema.string(description = "Hook iniziale ad alta ritenzione per i primi 3 secondi"),
            "highlightsSummary" to Schema.string(description = "Segmenti migliori con timestamp reali entro la durata del video"),
            "recommendedStartMs" to Schema.integer(description = "Millisecondo iniziale consigliato per il taglio principale"),
            "recommendedEndMs" to Schema.integer(description = "Millisecondo finale consigliato per il taglio principale"),
            "captionsSrt" to Schema.string(description = "Sottotitoli temporizzati in formato SRT pronti per il formato scelto"),
            "coverTitle" to Schema.string(description = "Titolo breve ad alto impatto per copertina"),
            "audioNotes" to Schema.string(description = "Indicazioni pratiche per musica, ritmo e pulizia audio")
        )
    )

    suspend fun readAndAnalyzeDocument(
        context: Context,
        userId: String,
        uri: Uri,
        unifiedAi: UnifiedAiEngine
    ): Result<WorkDocument> = withContext(Dispatchers.IO) {
        try {
            val mimeType = context.contentResolver.getType(uri) ?: "application/octet-stream"
            val displayName = queryDisplayName(context, uri) ?: "Documento_${System.currentTimeMillis()}"
            val rawBytes = context.contentResolver.openInputStream(uri)?.use { stream ->
                stream.readBytes().take(512 * 1024).toByteArray()
            } ?: return@withContext Result.failure(IllegalStateException("Impossibile leggere il file selezionato."))

            val extractedText = extractReadableText(rawBytes, mimeType)
            val excerpt = extractedText.take(3500).ifBlank {
                "File binario ($mimeType, ${rawBytes.size / 1024} KB). Nome file: $displayName."
            }

            val aiPrompt = """
                Analizza e classifica questo documento reale caricato dall'utente.
                Nome file: $displayName
                Tipo MIME: $mimeType
                Dimensione letta: ${rawBytes.size} byte
                Contenuto estratto:
                $excerpt
            """.trimIndent()

            val aiRes = unifiedAi.generateStructuredJson(
                systemPrompt = "Sei il responsabile documentale e amministrativo di AURIEL. Classifica con precisione e non inventare importi o date assenti dal testo.",
                userPrompt = aiPrompt,
                firebaseSchema = documentSchema,
                maxOutputTokens = 2048,
                jsonExampleHint = """{"docType":"INVOICE|RECEIPT|QUOTE|CONTRACT|REPORT|EMAIL_DRAFT","amountEur":null,"dueHint":"...","summary":"...","needsApproval":true}"""
            )

            val parsed = aiRes.getOrNull()?.let { raw ->
                runCatching { JSONObject(raw) }.getOrNull()
            }

            val docType = WorkDocumentType.fromRaw(parsed?.optString("docType")).name
            val amountEur = if (parsed != null && parsed.has("amountEur") && !parsed.isNull("amountEur")) {
                parsed.optDouble("amountEur").takeIf { !it.isNaN() }
            } else null
            val dueHint = parsed?.optString("dueHint").orEmpty().ifBlank { "Verifica manuale consigliata" }
            val summary = parsed?.optString("summary").orEmpty().ifBlank {
                "Documento importato ($displayName, ${rawBytes.size / 1024} KB). Estratto disponibile per consultazione."
            }
            val needsApproval = parsed?.optBoolean("needsApproval")
                ?: (docType == WorkDocumentType.CONTRACT.name || docType == WorkDocumentType.INVOICE.name)

            Result.success(
                WorkDocument(
                    id = UUID.randomUUID().toString(),
                    userId = userId,
                    title = displayName,
                    docType = docType,
                    sourceUri = uri.toString(),
                    mimeType = mimeType,
                    extractedExcerpt = excerpt.take(1600),
                    summary = summary,
                    amountEur = amountEur,
                    dueHint = dueHint,
                    needsApproval = needsApproval,
                    createdAtEpochMs = System.currentTimeMillis()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Document analysis failed", e)
            Result.failure(e)
        }
    }

    suspend fun inspectVideoFromUri(
        context: Context,
        uri: Uri
    ): Result<VideoMetadataInfo> = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(1000L) ?: 1000L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            val displayName = queryDisplayName(context, uri) ?: "Video_${System.currentTimeMillis()}.mp4"

            val thumbsDir = File(context.cacheDir, "video_thumbs").apply { mkdirs() }
            val thumbPaths = mutableListOf<String>()
            val fractions = listOf(0.08, 0.45, 0.82)
            fractions.forEachIndexed { idx, frac ->
                val timeUs = ((durationMs * frac).toLong() * 1000L).coerceAtLeast(0L)
                val bmp = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (bmp != null) {
                    val file = File(thumbsDir, "thumb_${System.currentTimeMillis()}_$idx.jpg")
                    FileOutputStream(file).use { out ->
                        bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
                    }
                    bmp.recycle()
                    thumbPaths.add(file.absolutePath)
                }
            }

            Result.success(
                VideoMetadataInfo(
                    uriString = uri.toString(),
                    displayName = displayName,
                    durationMs = durationMs,
                    width = width,
                    height = height,
                    rotationDegrees = rotation,
                    thumbnailPaths = thumbPaths
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Video inspection failed", e)
            Result.failure(e)
        } finally {
            runCatching { retriever.release() }
        }
    }

    suspend fun analyzeVideoWithAi(
        userId: String,
        meta: VideoMetadataInfo,
        userBrief: String,
        targetFormat: VideoTargetFormat,
        unifiedAi: UnifiedAiEngine
    ): Result<VideoProject> {
        val durationSec = meta.durationMs / 1000.0
        val resLabel = if (meta.width > 0 && meta.height > 0) "${meta.width}x${meta.height}" else "Risoluzione standard"
        val prompt = """
            Analizza questo video reale per il montaggio nello studio AURIEL:
            - Nome file: ${meta.displayName}
            - Durata reale: ${String.format(Locale.US, "%.1f", durationSec)} secondi (${meta.durationMs} ms)
            - Risoluzione nativa: $resLabel (rotazione ${meta.rotationDegrees}°)
            - Formato destinazione: ${targetFormat.labelIt} (${targetFormat.ratioLabel})
            - Obiettivo dell'utente: ${userBrief.ifBlank { "Creare un taglio coinvolgente e dinamico pronto per la pubblicazione" }}

            Restituisci un intervallo consigliato `recommendedStartMs`..`recommendedEndMs` rigorosamente compreso tra 0 e ${meta.durationMs} ms, sottotitoli SRT realistici, hook iniziale, titolo copertina e note audio/ritmo.
        """.trimIndent()

        val aiRes = unifiedAi.generateStructuredJson(
            systemPrompt = "Sei il Video Editor & Content Strategist di AURIEL. Proponi tagli precisi dentro i millisecondi reali del video e sottotitoli SRT puliti.",
            userPrompt = prompt,
            firebaseSchema = videoAiSchema,
            maxOutputTokens = 3072,
            jsonExampleHint = """{"hookSuggestion":"...","highlightsSummary":"...","recommendedStartMs":0,"recommendedEndMs":15000,"captionsSrt":"1\n00:00:00,000 --> 00:00:03,000\n...","coverTitle":"...","audioNotes":"..."}"""
        )

        val obj = aiRes.getOrElse { return Result.failure(it) }.let { JSONObject(it) }
        val startMs = obj.optLong("recommendedStartMs", 0L).coerceIn(0L, (meta.durationMs - 1000L).coerceAtLeast(0L))
        val rawEnd = obj.optLong("recommendedEndMs", meta.durationMs)
        val endMs = rawEnd.coerceIn((startMs + 1000L).coerceAtMost(meta.durationMs), meta.durationMs)

        return Result.success(
            VideoProject(
                id = UUID.randomUUID().toString(),
                userId = userId,
                title = meta.displayName,
                sourceUri = meta.uriString,
                durationMs = meta.durationMs,
                resolutionLabel = resLabel,
                targetFormat = targetFormat.name,
                trimStartMs = startMs,
                trimEndMs = endMs,
                muteAudio = false,
                hookSuggestion = obj.optString("hookSuggestion"),
                highlightsSummary = obj.optString("highlightsSummary"),
                captionsSrt = obj.optString("captionsSrt"),
                coverTitle = obj.optString("coverTitle"),
                audioNotes = obj.optString("audioNotes"),
                exportedFilePath = null,
                status = "ANALYZED",
                createdAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    /**
     * Real on-device MP4 trimmer using Android MediaExtractor + MediaMuxer.
     * Writes an actual playable .mp4 file into app files/exports without needing broad storage permissions.
     */
    suspend fun trimVideoMp4(
        context: Context,
        project: VideoProject,
        startMs: Long,
        endMs: Long,
        muteAudio: Boolean
    ): Result<File> = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        val exportsDir = File(context.filesDir, "exports").apply { mkdirs() }
        val safeName = project.title.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(36)
        val outFile = File(exportsDir, "auriel_${safeName}_${System.currentTimeMillis()}.mp4")

        try {
            val uri = Uri.parse(project.sourceUri)
            extractor.setDataSource(context, uri, null)
            val trackCount = extractor.trackCount
            if (trackCount <= 0) {
                return@withContext Result.failure(IllegalStateException("Nessuna traccia video/audio trovata nel file."))
            }

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val retriever = MediaMetadataRetriever()
            runCatching {
                retriever.setDataSource(context, uri)
                val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                if (rot in listOf(0, 90, 180, 270)) muxer.setOrientationHint(rot)
            }
            runCatching { retriever.release() }

            val indexMap = HashMap<Int, Int>()
            var maxBufferSize = 256 * 1024

            for (i in 0 until trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                val keep = mime.startsWith("video/") || (!muteAudio && mime.startsWith("audio/"))
                if (keep) {
                    extractor.selectTrack(i)
                    val dstTrack = muxer.addTrack(format)
                    indexMap[i] = dstTrack
                    if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        maxBufferSize = maxOf(maxBufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    }
                }
            }

            if (indexMap.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("Tracce compatibili MP4 non trovate."))
            }

            val startUs = startMs.coerceAtLeast(0L) * 1000L
            val endUs = endMs.coerceAtLeast(startMs + 500L) * 1000L
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val buffer = ByteBuffer.allocate(maxBufferSize)
            val bufferInfo = MediaCodec.BufferInfo()
            muxer.start()

            while (true) {
                bufferInfo.offset = 0
                bufferInfo.size = extractor.readSampleData(buffer, 0)
                if (bufferInfo.size < 0) {
                    bufferInfo.size = 0
                    break
                }
                val sampleTimeUs = extractor.sampleTime
                if (sampleTimeUs > endUs) break

                if (sampleTimeUs >= startUs) {
                    val trackIdx = extractor.sampleTrackIndex
                    val dstIdx = indexMap[trackIdx]
                    if (dstIdx != null) {
                        bufferInfo.presentationTimeUs = (sampleTimeUs - startUs).coerceAtLeast(0L)
                        bufferInfo.flags = extractor.sampleFlags
                        muxer.writeSampleData(dstIdx, buffer, bufferInfo)
                    }
                }
                extractor.advance()
            }

            muxer.stop()
            muxer.release()
            muxer = null

            if (!outFile.exists() || outFile.length() == 0L) {
                return@withContext Result.failure(IllegalStateException("Esportazione MP4 vuota: verifica il formato sorgente."))
            }
            Result.success(outFile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "MP4 trim failed", e)
            runCatching { outFile.delete() }
            Result.failure(e)
        } finally {
            runCatching { extractor.release() }
            runCatching { muxer?.release() }
        }
    }

    fun shareExportedFile(context: Context, file: File, mimeType: String, title: String): Boolean {
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, title)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, title).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Share exported file failed", e)
            false
        }
    }

    private fun extractReadableText(bytes: ByteArray, mimeType: String): String {
        val isPlainText = mimeType.startsWith("text/") ||
            mimeType.contains("json") ||
            mimeType.contains("xml") ||
            mimeType.contains("csv")
        if (isPlainText) {
            return String(bytes, Charsets.UTF_8).trim()
        }
        // Extract printable text runs from PDF/Office streams cleanly without hallucination
        val sb = StringBuilder()
        var currentRun = StringBuilder()
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            if (c in 32..126 || c == 10 || c == 13 || c in 192..255) {
                currentRun.append(c.toChar())
            } else {
                if (currentRun.length >= 6) {
                    val token = currentRun.toString().trim()
                    if (!token.startsWith("obj") && !token.startsWith("endobj") && !token.startsWith("xref")) {
                        sb.append(token).append(' ')
                    }
                }
                currentRun = StringBuilder()
            }
            if (sb.length >= 3500) break
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }
}
