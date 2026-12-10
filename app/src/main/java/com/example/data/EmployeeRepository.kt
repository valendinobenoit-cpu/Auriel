package com.example.data

import com.example.data.local.AppDatabase
import com.example.data.local.AutonomousTaskEntity
import com.example.data.local.CapturedInboxItemEntity
import com.example.data.local.EmployeeAuditLogEntity
import com.example.data.local.EmployeeLocalDao
import com.example.data.local.PendingApprovalEntity
import com.example.data.local.ProactiveSuggestionEntity
import com.example.data.local.SocialPostEntity
import com.example.data.local.VideoProjectEntity
import com.example.data.local.WorkDocumentEntity
import com.example.model.ApprovalDecisionStatus
import com.example.model.AutonomousTask
import com.example.model.CapturedInboxItem
import com.example.model.EmployeeAuditEntry
import com.example.model.PendingApproval
import com.example.model.ProactiveSuggestion
import com.example.model.SocialPost
import com.example.model.VideoProject
import com.example.model.WorkDocument
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

class EmployeeRepository(
    private val dao: EmployeeLocalDao
) {
    constructor(db: AppDatabase) : this(db.employeeDao())

    fun observeTasks(userId: String): Flow<List<AutonomousTask>> =
        dao.observeTasks(userId).map { list -> list.map { it.toDomain() } }

    fun observeApprovals(userId: String): Flow<List<PendingApproval>> =
        dao.observeApprovals(userId).map { list -> list.map { it.toDomain() } }

    fun observeDocuments(userId: String): Flow<List<WorkDocument>> =
        dao.observeDocuments(userId).map { list -> list.map { it.toDomain() } }

    fun observeVideoProjects(userId: String): Flow<List<VideoProject>> =
        dao.observeVideoProjects(userId).map { list -> list.map { it.toDomain() } }

    fun observeSocialPosts(userId: String): Flow<List<SocialPost>> =
        dao.observeSocialPosts(userId).map { list -> list.map { it.toDomain() } }

    fun observeProactiveSuggestions(userId: String): Flow<List<ProactiveSuggestion>> =
        dao.observeProactiveSuggestions(userId).map { list -> list.map { it.toDomain() } }

    fun observeAuditLogs(userId: String): Flow<List<EmployeeAuditEntry>> =
        dao.observeAuditLogs(userId).map { list -> list.map { it.toDomain() } }

    fun observeInboxItems(userId: String): Flow<List<CapturedInboxItem>> =
        dao.observeInboxItems(userId).map { list -> list.map { it.toDomain() } }

    suspend fun saveTask(task: AutonomousTask): String {
        val id = task.id.ifBlank { UUID.randomUUID().toString() }
        val now = System.currentTimeMillis()
        dao.upsertTask(
            AutonomousTaskEntity(
                id = id,
                userId = task.userId,
                goal = task.goal.take(300),
                category = task.category,
                status = task.status,
                stepsJson = AutonomousTaskEntity.encodeSteps(task.steps),
                currentStepIndex = task.currentStepIndex,
                isReversible = task.isReversible,
                resultSummary = task.resultSummary.take(4000),
                createdAtEpochMs = if (task.createdAtEpochMs > 0L) task.createdAtEpochMs else now,
                updatedAtEpochMs = now
            )
        )
        return id
    }

    suspend fun getTaskOnce(userId: String, taskId: String): AutonomousTask? =
        dao.getTaskOnce(userId, taskId)?.toDomain()

    suspend fun stopAllActiveTasks(userId: String) {
        val now = System.currentTimeMillis()
        dao.stopAllActiveTasks(userId, now)
        logAudit(userId, "UTENTE", "Arresto d'emergenza", "Tutti i processi autonomi attivi sono stati interrotti.", true)
    }

    suspend fun enqueueApproval(approval: PendingApproval): String {
        val id = approval.id.ifBlank { UUID.randomUUID().toString() }
        val now = System.currentTimeMillis()
        dao.upsertApproval(
            PendingApprovalEntity(
                id = id,
                userId = approval.userId,
                taskId = approval.taskId,
                title = approval.title.take(200),
                description = approval.description.take(1000),
                riskCategory = approval.riskCategory,
                targetAppOrRecipient = approval.targetAppOrRecipient.take(200),
                payloadPreview = approval.payloadPreview.take(3000),
                status = ApprovalDecisionStatus.PENDING.name,
                createdAtEpochMs = if (approval.createdAtEpochMs > 0L) approval.createdAtEpochMs else now,
                decidedAtEpochMs = 0L
            )
        )
        return id
    }

    suspend fun decideApproval(userId: String, approvalId: String, approved: Boolean) {
        val status = if (approved) ApprovalDecisionStatus.APPROVED.name else ApprovalDecisionStatus.REJECTED.name
        dao.decideApproval(userId, approvalId, status, System.currentTimeMillis())
        logAudit(
            userId = userId,
            actor = "UTENTE",
            actionName = if (approved) "Azione approvata" else "Azione rifiutata",
            detail = "Decisione esplicita su richiesta $approvalId",
            reversible = true
        )
    }

    suspend fun saveDocument(doc: WorkDocument): String {
        val id = doc.id.ifBlank { UUID.randomUUID().toString() }
        val now = System.currentTimeMillis()
        dao.upsertDocument(
            WorkDocumentEntity(
                id = id,
                userId = doc.userId,
                title = doc.title.take(200),
                docType = doc.docType,
                sourceUri = doc.sourceUri,
                mimeType = doc.mimeType,
                extractedExcerpt = doc.extractedExcerpt.take(4000),
                summary = doc.summary.take(2000),
                amountEur = doc.amountEur,
                dueHint = doc.dueHint.take(120),
                needsApproval = doc.needsApproval,
                createdAtEpochMs = if (doc.createdAtEpochMs > 0L) doc.createdAtEpochMs else now
            )
        )
        return id
    }

    suspend fun deleteDocument(userId: String, docId: String) {
        dao.deleteDocument(userId, docId)
    }

    suspend fun saveVideoProject(project: VideoProject): String {
        val id = project.id.ifBlank { UUID.randomUUID().toString() }
        val now = System.currentTimeMillis()
        dao.upsertVideoProject(
            VideoProjectEntity(
                id = id,
                userId = project.userId,
                title = project.title.take(200),
                sourceUri = project.sourceUri,
                durationMs = project.durationMs,
                resolutionLabel = project.resolutionLabel,
                targetFormat = project.targetFormat,
                trimStartMs = project.trimStartMs,
                trimEndMs = project.trimEndMs,
                muteAudio = project.muteAudio,
                hookSuggestion = project.hookSuggestion.take(600),
                highlightsSummary = project.highlightsSummary.take(1500),
                captionsSrt = project.captionsSrt.take(4000),
                coverTitle = project.coverTitle.take(200),
                audioNotes = project.audioNotes.take(600),
                exportedFilePath = project.exportedFilePath,
                status = project.status,
                createdAtEpochMs = if (project.createdAtEpochMs > 0L) project.createdAtEpochMs else now
            )
        )
        return id
    }

    suspend fun deleteVideoProject(userId: String, projectId: String) {
        dao.deleteVideoProject(userId, projectId)
    }

    suspend fun saveSocialPost(post: SocialPost): String {
        val id = post.id.ifBlank { UUID.randomUUID().toString() }
        val now = System.currentTimeMillis()
        dao.upsertSocialPost(
            SocialPostEntity(
                id = id,
                userId = post.userId,
                platform = post.platform,
                title = post.title.take(200),
                caption = post.caption.take(2500),
                hashtags = post.hashtags.take(500),
                videoProjectId = post.videoProjectId,
                scheduledLabel = post.scheduledLabel.take(120),
                status = post.status,
                performanceNotes = post.performanceNotes.take(1000),
                createdAtEpochMs = if (post.createdAtEpochMs > 0L) post.createdAtEpochMs else now
            )
        )
        return id
    }

    suspend fun deleteSocialPost(userId: String, postId: String) {
        dao.deleteSocialPost(userId, postId)
    }

    suspend fun saveProactiveSuggestion(suggestion: ProactiveSuggestion): String {
        val id = suggestion.id.ifBlank { UUID.randomUUID().toString() }
        val now = System.currentTimeMillis()
        dao.upsertProactiveSuggestion(
            ProactiveSuggestionEntity(
                id = id,
                userId = suggestion.userId,
                title = suggestion.title.take(160),
                message = suggestion.message.take(600),
                category = suggestion.category,
                actionPrompt = suggestion.actionPrompt.take(300),
                dismissed = suggestion.dismissed,
                createdAtEpochMs = if (suggestion.createdAtEpochMs > 0L) suggestion.createdAtEpochMs else now
            )
        )
        return id
    }

    suspend fun dismissProactiveSuggestion(userId: String, id: String) {
        dao.dismissProactiveSuggestion(userId, id)
    }

    suspend fun logAudit(
        userId: String,
        actor: String,
        actionName: String,
        detail: String,
        reversible: Boolean
    ) {
        dao.insertAuditLog(
            EmployeeAuditLogEntity(
                id = UUID.randomUUID().toString(),
                userId = userId,
                actor = actor,
                actionName = actionName.take(160),
                detail = detail.take(1000),
                reversible = reversible,
                createdAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun saveInboxItem(item: CapturedInboxItem): String {
        val id = item.id.ifBlank { UUID.randomUUID().toString() }
        dao.upsertInboxItem(
            CapturedInboxItemEntity(
                id = id,
                userId = item.userId,
                sourceApp = item.sourceApp.take(80),
                packageName = item.packageName.take(120),
                channel = item.channel,
                sender = item.sender.take(120),
                title = item.title.take(200),
                bodyPreview = item.bodyPreview.take(1000),
                canDirectReply = item.canDirectReply,
                replyKey = item.replyKey,
                replied = item.replied,
                readByAurel = item.readByAurel,
                receivedAtEpochMs = if (item.receivedAtEpochMs > 0L) item.receivedAtEpochMs else System.currentTimeMillis()
            )
        )
        return id
    }

    suspend fun markAllInboxRead(userId: String) {
        dao.markAllInboxRead(userId)
    }

    suspend fun markInboxReplied(userId: String, itemId: String) {
        dao.markInboxReplied(userId, itemId)
    }

    suspend fun deleteInboxItem(userId: String, itemId: String) {
        dao.deleteInboxItem(userId, itemId)
    }
}
