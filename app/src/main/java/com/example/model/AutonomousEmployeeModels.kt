package com.example.model

enum class UserEmotion(val labelIt: String) {
    NEUTRAL("Neutro"),
    WORRIED("Preoccupato"),
    SATISFIED("Soddisfatto"),
    ANGRY("Irritato"),
    HURRIED("Di fretta"),
    JOKING("Scherzoso"),
    PROFESSIONAL("Professionale"),
    SEEKING_ADVICE("In cerca di consiglio");

    companion object {
        fun fromRaw(raw: String?): UserEmotion =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: NEUTRAL
    }
}

enum class VoiceToneStyle(
    val labelIt: String,
    val pitchMultiplier: Float,
    val rateMultiplier: Float,
    val pauseMs: Long
) {
    WARM_CALM("Sereno e Rilassante", 0.99f, 0.98f, 230L),
    CRISP_EXECUTIVE("Diretto e Rapido", 1.00f, 1.06f, 150L),
    EMPATHETIC("Empatico e Rassicurante", 0.97f, 0.95f, 260L),
    WITTY("Brillante e Leggero", 1.02f, 1.01f, 200L),
    URGENT("Chiaro e Prioritario", 1.01f, 1.04f, 165L);

    companion object {
        fun fromRaw(raw: String?): VoiceToneStyle =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: WARM_CALM
    }
}

enum class AutonomousTaskStatus(val labelIt: String) {
    PLANNING("Pianificazione"),
    RUNNING("In esecuzione"),
    AWAITING_APPROVAL("In attesa di conferma"),
    COMPLETED("Completato"),
    PAUSED("In pausa"),
    STOPPED("Arrestato dall'utente"),
    FAILED("Errore");

    companion object {
        fun fromRaw(raw: String?): AutonomousTaskStatus =
            entries.firstOrNull { it.name == raw } ?: PLANNING
    }
}

enum class ApprovalRiskCategory(val labelIt: String) {
    PAYMENT("Pagamento / Spesa"),
    CONTRACT("Contratto / Accordo"),
    BINDING_EMAIL("Invio Email / Proposta Vincolante"),
    IRREVERSIBLE_DELETE("Eliminazione Irreversibile"),
    SENSITIVE_SHARE("Condivisione Dati Riservati"),
    SOCIAL_PUBLISH("Pubblicazione Social Ufficiale");

    companion object {
        fun fromRaw(raw: String?): ApprovalRiskCategory =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: BINDING_EMAIL
    }
}

enum class ApprovalDecisionStatus(val labelIt: String) {
    PENDING("Da approvare"),
    APPROVED("Approvata"),
    REJECTED("Rifiutata");

    companion object {
        fun fromRaw(raw: String?): ApprovalDecisionStatus =
            entries.firstOrNull { it.name == raw } ?: PENDING
    }
}

enum class WorkDocumentType(val labelIt: String) {
    INVOICE("Fattura"),
    RECEIPT("Ricevuta"),
    QUOTE("Preventivo"),
    CONTRACT("Contratto"),
    REPORT("Report"),
    EMAIL_DRAFT("Bozza Email");

    companion object {
        fun fromRaw(raw: String?): WorkDocumentType =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: REPORT
    }
}

enum class VideoTargetFormat(val labelIt: String, val ratioLabel: String) {
    REEL_9_16("Instagram Reel", "9:16 Verticale"),
    TIKTOK_9_16("TikTok", "9:16 Verticale"),
    SHORTS_9_16("YouTube Shorts", "9:16 Verticale"),
    AD_16_9("Video Promo / YouTube", "16:9 Orizzontale"),
    SQUARE_1_1("Post Feed Quadrato", "1:1 Quadrato");

    companion object {
        fun fromRaw(raw: String?): VideoTargetFormat =
            entries.firstOrNull { it.name == raw } ?: REEL_9_16
    }
}

enum class SocialPlatform(val labelIt: String) {
    INSTAGRAM("Instagram"),
    TIKTOK("TikTok"),
    FACEBOOK("Facebook"),
    YOUTUBE_SHORTS("YouTube Shorts"),
    LINKEDIN("LinkedIn"),
    X("X / Twitter"),
    THREADS("Threads");

    companion object {
        fun fromRaw(raw: String?): SocialPlatform =
            entries.firstOrNull {
                it.name.equals(raw?.trim(), ignoreCase = true) ||
                    it.labelIt.equals(raw?.trim(), ignoreCase = true)
            } ?: INSTAGRAM
    }
}

enum class SocialPostStatus(val labelIt: String) {
    IDEA("Idea"),
    DRAFT("Bozza"),
    AWAITING_APPROVAL("Da approvare"),
    SHARED("Condiviso su dispositivo"),
    SCHEDULED_WEBHOOK("Inviato a Webhook");

    companion object {
        fun fromRaw(raw: String?): SocialPostStatus =
            entries.firstOrNull { it.name == raw } ?: DRAFT
    }
}

enum class ProactiveCategory(val labelIt: String) {
    MEETING("Riunioni"),
    CLIENT("Clienti"),
    OPPORTUNITY("Opportunità"),
    DEADLINE("Scadenze"),
    ADMIN("Amministrazione"),
    CONTENT("Video & Social");

    companion object {
        fun fromRaw(raw: String?): ProactiveCategory =
            entries.firstOrNull { it.name == raw } ?: DEADLINE
    }
}

data class AutonomousStep(
    val index: Int,
    val title: String,
    val detail: String,
    val requiresApproval: Boolean = false,
    val riskCategory: ApprovalRiskCategory? = null,
    val completed: Boolean = false
)

data class AutonomousTask(
    val id: String = "",
    val userId: String = "",
    val goal: String = "",
    val category: String = "WORK",
    val status: String = AutonomousTaskStatus.PLANNING.name,
    val steps: List<AutonomousStep> = emptyList(),
    val currentStepIndex: Int = 0,
    val isReversible: Boolean = true,
    val resultSummary: String = "",
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
)

data class PendingApproval(
    val id: String = "",
    val userId: String = "",
    val taskId: String = "",
    val title: String = "",
    val description: String = "",
    val riskCategory: String = ApprovalRiskCategory.BINDING_EMAIL.name,
    val targetAppOrRecipient: String = "",
    val payloadPreview: String = "",
    val status: String = ApprovalDecisionStatus.PENDING.name,
    val createdAtEpochMs: Long = 0L,
    val decidedAtEpochMs: Long = 0L
)

data class WorkDocument(
    val id: String = "",
    val userId: String = "",
    val title: String = "",
    val docType: String = WorkDocumentType.REPORT.name,
    val sourceUri: String = "",
    val mimeType: String = "",
    val extractedExcerpt: String = "",
    val summary: String = "",
    val amountEur: Double? = null,
    val dueHint: String = "",
    val needsApproval: Boolean = false,
    val createdAtEpochMs: Long = 0L
)

data class VideoMetadataInfo(
    val uriString: String,
    val displayName: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val thumbnailPaths: List<String> = emptyList()
)

data class VideoProject(
    val id: String = "",
    val userId: String = "",
    val title: String = "",
    val sourceUri: String = "",
    val durationMs: Long = 0L,
    val resolutionLabel: String = "",
    val targetFormat: String = VideoTargetFormat.REEL_9_16.name,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L,
    val muteAudio: Boolean = false,
    val hookSuggestion: String = "",
    val highlightsSummary: String = "",
    val captionsSrt: String = "",
    val coverTitle: String = "",
    val audioNotes: String = "",
    val exportedFilePath: String? = null,
    val status: String = "ANALYZED",
    val createdAtEpochMs: Long = 0L
)

data class SocialPost(
    val id: String = "",
    val userId: String = "",
    val platform: String = SocialPlatform.INSTAGRAM.name,
    val title: String = "",
    val caption: String = "",
    val hashtags: String = "",
    val videoProjectId: String? = null,
    val scheduledLabel: String = "",
    val status: String = SocialPostStatus.DRAFT.name,
    val performanceNotes: String = "",
    val createdAtEpochMs: Long = 0L
)

data class ProactiveSuggestion(
    val id: String = "",
    val userId: String = "",
    val title: String = "",
    val message: String = "",
    val category: String = ProactiveCategory.DEADLINE.name,
    val actionPrompt: String = "",
    val dismissed: Boolean = false,
    val createdAtEpochMs: Long = 0L
)

data class EmployeeAuditEntry(
    val id: String = "",
    val userId: String = "",
    val actor: String = "AURIEL",
    val actionName: String = "",
    val detail: String = "",
    val reversible: Boolean = true,
    val createdAtEpochMs: Long = 0L
)

data class WorkOverviewReport(
    val runningTasksCount: Int = 0,
    val completedTasksCount: Int = 0,
    val pendingApprovalsCount: Int = 0,
    val managedClientsCount: Int = 0,
    val hotOpportunitiesCount: Int = 0,
    val documentsCount: Int = 0,
    val invoicesTotalEur: Double = 0.0,
    val videosEditedCount: Int = 0,
    val socialDraftsCount: Int = 0,
    val executiveSummaryIt: String = ""
)

enum class InboxChannel(val labelIt: String) {
    EMAIL("Email"),
    MESSAGE("Messaggio"),
    WORK_ALERT("Notifica App");

    companion object {
        fun fromRaw(raw: String?): InboxChannel =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: WORK_ALERT
    }
}

data class CapturedInboxItem(
    val id: String = "",
    val userId: String = "",
    val sourceApp: String = "",
    val packageName: String = "",
    val channel: String = InboxChannel.MESSAGE.name,
    val sender: String = "",
    val title: String = "",
    val bodyPreview: String = "",
    val canDirectReply: Boolean = false,
    val replyKey: String = "",
    val replied: Boolean = false,
    val readByAurel: Boolean = false,
    val receivedAtEpochMs: Long = 0L
)

data class FolderOrganizationSummary(
    val folderName: String,
    val scannedCount: Int,
    val organizedCount: Int,
    val analyzedDocuments: List<WorkDocument> = emptyList(),
    val summaryIt: String = ""
)

data class GeneratedStudioArtifact(
    val title: String,
    val artifactType: String,
    val pptxPath: String? = null,
    val pdfPath: String? = null,
    val textPath: String? = null,
    val previewSummary: String = ""
)

data class SocialScreenSnapshot(
    val packageName: String,
    val platformLabel: String,
    val summaryText: String,
    val extractedLines: List<String> = emptyList(),
    val detectedMetricsHint: String = "",
    val capturedAtEpochMs: Long = System.currentTimeMillis()
)

data class SocialGrowthAnalysis(
    val platformLabel: String = "Social Media",
    val healthScore: Int = 0,
    val situationSummary: String = "",
    val strengths: List<String> = emptyList(),
    val weaknesses: List<String> = emptyList(),
    val actionableImprovements: List<String> = emptyList(),
    val nextContentIdea: String = "",
    val analyzedAtEpochMs: Long = System.currentTimeMillis()
)
