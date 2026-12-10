package com.example.employee

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.example.ai.UnifiedAiEngine
import com.example.model.GeneratedStudioArtifact
import com.google.firebase.ai.type.Schema
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Real document & slide-deck generator producing authentic PowerPoint (.pptx OpenXML ZIP),
 * widescreen dark-champagne (.pdf) slide decks, and formatted executive texts (.txt).
 */
object PresentationStudioEngine {

    data class SlideSpec(
        val title: String,
        val bullets: List<String>,
        val speakerNote: String
    )

    private val slideSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Titolo principale della presentazione"),
            "subtitle" to Schema.string(description = "Sottotitolo sintetico"),
            "slides" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "heading" to Schema.string(description = "Titolo della slide"),
                        "bullets" to Schema.array(items = Schema.string(), description = "3-4 punti chiave sintetici"),
                        "speakerNote" to Schema.string(description = "Nota vocale breve da esporre a voce")
                    )
                ),
                description = "Da 4 a 6 slide ben strutturate in italiano"
            )
        )
    )

    private val textDocSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Titolo del documento o testo"),
            "body" to Schema.string(description = "Testo completo pronto all'uso in italiano naturale e curato"),
            "summary" to Schema.string(description = "Breve riepilogo di 1 frase")
        )
    )

    suspend fun createPresentation(
        context: Context,
        topic: String,
        contextSummary: String,
        unifiedAi: UnifiedAiEngine
    ): Result<GeneratedStudioArtifact> = withContext(Dispatchers.IO) {
        try {
            val prompt = """
                Prepara una presentazione professionale completa su questo tema:
                "$topic"

                Contesto disponibile:
                $contextSummary

                Crea da 4 a 6 slide chiare, concrete e ben strutturate in italiano.
            """.trimIndent()

            val aiRes = unifiedAi.generateStructuredJson(
                systemPrompt = "Sei il designer di presentazioni executive di AUREL. Scrivi slide incisive, chiare e pronte da presentare.",
                userPrompt = prompt,
                firebaseSchema = slideSchema,
                maxOutputTokens = 3072,
                jsonExampleHint = """{"title":"...","subtitle":"...","slides":[{"heading":"...","bullets":["...","..."],"speakerNote":"..."}]}"""
            ).getOrElse { return@withContext Result.failure(it) }

            val obj = JSONObject(aiRes)
            val deckTitle = obj.optString("title", topic).ifBlank { topic }
            val subtitle = obj.optString("subtitle", "Preparato da AUREL")
            val slidesJson = obj.optJSONArray("slides")

            val slides = buildList {
                add(SlideSpec(deckTitle, listOf(subtitle, "Documento generato automaticamente da AUREL"), subtitle))
                if (slidesJson != null) {
                    for (i in 0 until slidesJson.length()) {
                        val s = slidesJson.optJSONObject(i) ?: continue
                        val heading = s.optString("heading", "Slide ${i + 1}")
                        val bulletsArr = s.optJSONArray("bullets")
                        val bullets = buildList {
                            if (bulletsArr != null) {
                                for (j in 0 until bulletsArr.length()) {
                                    val b = bulletsArr.optString(j).trim()
                                    if (b.isNotEmpty()) add(b)
                                }
                            }
                        }.ifEmpty { listOf(s.optString("speakerNote", heading)) }
                        add(SlideSpec(heading, bullets, s.optString("speakerNote", "")))
                    }
                }
            }

            val exportsDir = File(context.filesDir, "exports").apply { mkdirs() }
            val stamp = System.currentTimeMillis()
            val safeName = deckTitle.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(28).ifBlank { "deck" }

            val pptxFile = File(exportsDir, "aurel_${safeName}_$stamp.pptx")
            writeValidPptxFile(pptxFile, slides)

            val pdfFile = File(exportsDir, "aurel_${safeName}_$stamp.pdf")
            writeWidescreenPdfDeck(pdfFile, slides)

            Result.success(
                GeneratedStudioArtifact(
                    title = deckTitle,
                    artifactType = "PRESENTATION",
                    pptxPath = pptxFile.absolutePath,
                    pdfPath = pdfFile.absolutePath,
                    previewSummary = "Presentazione \"$deckTitle\" pronta (${slides.size} slide in .pptx e .pdf)."
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun createWrittenDocument(
        context: Context,
        topic: String,
        contextSummary: String,
        unifiedAi: UnifiedAiEngine
    ): Result<GeneratedStudioArtifact> = withContext(Dispatchers.IO) {
        try {
            val prompt = """
                Scrivi un testo completo, naturale e curato per questa richiesta:
                "$topic"

                Contesto disponibile:
                $contextSummary
            """.trimIndent()

            val aiRes = unifiedAi.generateStructuredJson(
                systemPrompt = "Sei il collaboratore editoriale di AUREL. Scrivi testi fluidi, professionali e pronti da copiare o inviare.",
                userPrompt = prompt,
                firebaseSchema = textDocSchema,
                maxOutputTokens = 3072,
                jsonExampleHint = """{"title":"...","body":"...","summary":"..."}"""
            ).getOrElse { return@withContext Result.failure(it) }

            val obj = JSONObject(aiRes)
            val title = obj.optString("title", topic).ifBlank { topic }
            val body = obj.optString("body").ifBlank { topic }
            val summary = obj.optString("summary", body.take(140))

            val exportsDir = File(context.filesDir, "exports").apply { mkdirs() }
            val stamp = System.currentTimeMillis()
            val safeName = title.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(28).ifBlank { "testo" }

            val txtFile = File(exportsDir, "aurel_${safeName}_$stamp.txt")
            txtFile.writeText("$title\n${"=".repeat(title.length.coerceAtMost(50))}\n\n$body\n")

            val pdfFile = File(exportsDir, "aurel_${safeName}_$stamp.pdf")
            writeWidescreenPdfDeck(
                pdfFile,
                listOf(
                    SlideSpec(
                        title = title,
                        bullets = body.split("\n").map { it.trim() }.filter { it.isNotEmpty() }.take(12),
                        speakerNote = summary
                    )
                )
            )

            Result.success(
                GeneratedStudioArtifact(
                    title = title,
                    artifactType = "DOCUMENT",
                    pdfPath = pdfFile.absolutePath,
                    textPath = txtFile.absolutePath,
                    previewSummary = summary.ifBlank { "Documento \"$title\" pronto." }
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    internal fun writeValidPptxFile(outFile: File, slides: List<SlideSpec>) {
        val safeSlides = slides.ifEmpty { listOf(SlideSpec("Presentazione AUREL", listOf("Contenuto pronto"), "")) }
        ZipOutputStream(FileOutputStream(outFile)).use { zip ->
            fun putEntry(name: String, xml: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(xml.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }

            val slideOverrides = safeSlides.indices.joinToString("\n") { i ->
                """<Override PartName="/ppt/slides/slide${i + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>"""
            }
            putEntry(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>
  <Override PartName="/ppt/slideMasters/slideMaster1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml"/>
  <Override PartName="/ppt/slideLayouts/slideLayout1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml"/>
  $slideOverrides
</Types>"""
            )

            putEntry(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="ppt/presentation.xml"/>
</Relationships>"""
            )

            val sldIdLst = safeSlides.indices.joinToString("\n") { i ->
                """<p:sldId id="${256 + i}" r:id="rId${i + 2}"/>"""
            }
            putEntry(
                "ppt/presentation.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:presentation xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:sldMasterIdLst><p:sldMasterId id="2147483648" r:id="rId1"/></p:sldMasterIdLst>
  <p:sldIdLst>$sldIdLst</p:sldIdLst>
  <p:sldSz cx="12192000" cy="6858000"/>
  <p:notesSz cx="6858000" cy="9144000"/>
</p:presentation>"""
            )

            val presRels = safeSlides.indices.joinToString("\n") { i ->
                """<Relationship Id="rId${i + 2}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide${i + 1}.xml"/>"""
            }
            putEntry(
                "ppt/_rels/presentation.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="slideMasters/slideMaster1.xml"/>
  $presRels
</Relationships>"""
            )

            putEntry(
                "ppt/slideMasters/slideMaster1.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sldMaster xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld>
  <p:sldLayoutIdLst><p:sldLayoutId id="2147483649" r:id="rId1"/></p:sldLayoutIdLst>
</p:sldMaster>"""
            )

            putEntry(
                "ppt/slideMasters/_rels/slideMaster1.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>
</Relationships>"""
            )

            putEntry(
                "ppt/slideLayouts/slideLayout1.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sldLayout xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" type="titleAndContent">
  <p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld>
</p:sldLayout>"""
            )

            putEntry(
                "ppt/slideLayouts/_rels/slideLayout1.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="../slideMasters/slideMaster1.xml"/>
</Relationships>"""
            )

            safeSlides.forEachIndexed { idx, slide ->
                val bulletParagraphs = slide.bullets.joinToString("\n") { b ->
                    """<a:p><a:r><a:rPr lang="it-IT" sz="2000"/><a:t>• ${escapeXml(b)}</a:t></a:r></a:p>"""
                }
                putEntry(
                    "ppt/slides/slide${idx + 1}.xml",
                    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:cSld>
    <p:bg><p:bgPr><a:solidFill><a:srgbClr val="0A0A0C"/></a:solidFill></p:bgPr></p:bg>
    <p:spTree>
      <p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>
      <p:grpSpPr/>
      <p:sp>
        <p:nvSpPr><p:cNvPr id="2" name="Title"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>
        <p:spPr><a:xfrm><a:off x="685800" y="457200"/><a:ext cx="10820400" cy="1143000"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr>
        <p:txBody><a:bodyPr/><a:lstStyle/><a:p><a:r><a:rPr lang="it-IT" sz="3200" b="1"><a:solidFill><a:srgbClr val="E6C87A"/></a:solidFill></a:rPr><a:t>${escapeXml(slide.title)}</a:t></a:r></a:p></p:txBody>
      </p:sp>
      <p:sp>
        <p:nvSpPr><p:cNvPr id="3" name="Body"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>
        <p:spPr><a:xfrm><a:off x="685800" y="1828800"/><a:ext cx="10820400" cy="4343400"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr>
        <p:txBody><a:bodyPr/>$bulletParagraphs</p:txBody>
      </p:sp>
    </p:spTree>
  </p:cSld>
</p:sld>"""
                )
                putEntry(
                    "ppt/slides/_rels/slide${idx + 1}.xml.rels",
                    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>
</Relationships>"""
                )
            }
        }
    }

    internal fun writeWidescreenPdfDeck(outFile: File, slides: List<SlideSpec>) {
        val safeSlides = slides.ifEmpty {
            listOf(SlideSpec("AUREL Executive Document", listOf("Contenuto generato da AUREL"), ""))
        }
        try {
            val pdf = PdfDocument()
            try {
                val width = 1280
                val height = 720
                val bgPaint = Paint().apply { color = Color.rgb(8, 8, 10) }
                val accentPaint = Paint().apply {
                    color = Color.rgb(218, 178, 92)
                    strokeWidth = 3f
                }
                val titlePaint = TextPaint().apply {
                    color = Color.rgb(236, 206, 134)
                    textSize = 38f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    isAntiAlias = true
                }
                val bodyPaint = TextPaint().apply {
                    color = Color.rgb(240, 240, 245)
                    textSize = 24f
                    isAntiAlias = true
                }
                val footerPaint = Paint().apply {
                    color = Color.rgb(160, 165, 175)
                    textSize = 18f
                    isAntiAlias = true
                }

                safeSlides.forEachIndexed { idx, slide ->
                    val pageInfo = PdfDocument.PageInfo.Builder(width, height, idx + 1).create()
                    val page = pdf.startPage(pageInfo)
                    val canvas = page.canvas
                    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
                    canvas.drawLine(72f, 136f, width - 72f, 136f, accentPaint)

                    val titleLayout = StaticLayout.Builder.obtain(
                        slide.title, 0, slide.title.length, titlePaint, width - 144
                    ).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
                    canvas.save()
                    canvas.translate(72f, 64f)
                    titleLayout.draw(canvas)
                    canvas.restore()

                    val bodyText = slide.bullets.joinToString("\n\n") { "• $it" }
                    val bodyLayout = StaticLayout.Builder.obtain(
                        bodyText, 0, bodyText.length, bodyPaint, width - 144
                    ).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
                    canvas.save()
                    canvas.translate(72f, 176f)
                    bodyLayout.draw(canvas)
                    canvas.restore()

                    canvas.drawText(
                        "AUREL Executive Studio • Slide ${idx + 1}/${safeSlides.size}",
                        72f,
                        height - 36f,
                        footerPaint
                    )
                    pdf.finishPage(page)
                }

                FileOutputStream(outFile).use { pdf.writeTo(it) }
            } finally {
                runCatching { pdf.close() }
            }
        } catch (_: Throwable) {
            writeFallbackPdfDeck(outFile, safeSlides)
        }
    }

    private fun writeFallbackPdfDeck(outFile: File, slides: List<SlideSpec>) {
        val baos = java.io.ByteArrayOutputStream()
        fun writeAscii(text: String) {
            baos.write(text.toByteArray(Charsets.ISO_8859_1))
        }

        writeAscii("%PDF-1.4\n")
        val totalObjects = 4 + slides.size * 2
        val offsets = LongArray(totalObjects + 1)

        fun startObj(id: Int, body: String) {
            offsets[id] = baos.size().toLong()
            writeAscii("$id 0 obj\n$body\nendobj\n")
        }

        val pageKids = (0 until slides.size).joinToString(" ") { idx -> "${5 + idx * 2} 0 R" }
        startObj(1, "<< /Type /Catalog /Pages 2 0 R >>")
        startObj(2, "<< /Type /Pages /Kids [ $pageKids ] /Count ${slides.size} >>")
        startObj(3, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")
        startObj(4, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >>")

        slides.forEachIndexed { idx, slide ->
            val pageObjId = 5 + idx * 2
            val contentObjId = 6 + idx * 2
            val stream = buildString {
                append("0.03 0.03 0.04 rg 0 0 960 540 re f\n")
                append("0.85 0.70 0.36 RG 2 w 54 440 m 906 440 l S\n")
                append("BT /F2 24 Tf 0.93 0.81 0.53 rg 54 470 Td (${escapePdfText(slide.title.take(80))}) Tj ET\n")
                var y = 405
                slide.bullets.take(8).forEach { bullet ->
                    val wrapped = "- ${bullet.trim()}".chunked(88).take(3)
                    wrapped.forEach { line ->
                        if (y > 60) {
                            append("BT /F1 14 Tf 0.94 0.94 0.96 rg 54 $y Td (${escapePdfText(line)}) Tj ET\n")
                            y -= 22
                        }
                    }
                    y -= 8
                }
                append(
                    "BT /F1 11 Tf 0.63 0.65 0.69 rg 54 28 Td (${escapePdfText("AUREL Executive Studio - Slide ${idx + 1}/${slides.size}")}) Tj ET\n"
                )
            }
            val streamBytes = stream.toByteArray(Charsets.ISO_8859_1)
            startObj(
                pageObjId,
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 960 540] /Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents $contentObjId 0 R >>"
            )
            offsets[contentObjId] = baos.size().toLong()
            writeAscii("$contentObjId 0 obj\n<< /Length ${streamBytes.size} >>\nstream\n")
            baos.write(streamBytes)
            writeAscii("\nendstream\nendobj\n")
        }

        val xrefStart = baos.size().toLong()
        writeAscii("xref\n0 ${totalObjects + 1}\n")
        writeAscii("0000000000 65535 f \n")
        for (id in 1..totalObjects) {
            writeAscii(String.format(java.util.Locale.US, "%010d 00000 n \n", offsets[id]))
        }
        writeAscii("trailer\n<< /Size ${totalObjects + 1} /Root 1 0 R >>\nstartxref\n$xrefStart\n%%EOF\n")
        outFile.writeBytes(baos.toByteArray())
    }

    private fun escapePdfText(text: String): String = text
        .map { ch -> if (ch.code in 32..255) ch else ' ' }
        .joinToString("")
        .replace("\\", "\\\\")
        .replace("(", "\\(")
        .replace(")", "\\)")

    fun openOrShareFile(context: Context, filePath: String, mimeType: String, title: String): Boolean {
        return try {
            val file = File(filePath)
            if (!file.exists()) return false
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(viewIntent, title).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun escapeXml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
