package com.example.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.example.model.ApprovalRiskCategory
import com.example.model.AutonomousStep
import com.example.model.AutonomousTask
import com.example.model.CapturedInboxItem
import com.example.model.EmployeeAuditEntry
import com.example.model.PendingApproval
import com.example.model.ProactiveSuggestion
import com.example.model.SocialPost
import com.example.model.VideoProject
import com.example.model.WorkDocument
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

@Entity(tableName = "autonomous_tasks")
data class AutonomousTaskEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val goal: String,
    val category: String,
    val status: String,
    val stepsJson: String,
    val currentStepIndex: Int,
    val isReversible: Boolean,
    val resultSummary: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
) {
    fun toDomain(): AutonomousTask = AutonomousTask(
        id = id,
        userId = userId,
        goal = goal,
        category = category,
        status = status,
        steps = parseStepsJson(stepsJson),
        currentStepIndex = currentStepIndex,
        isReversible = isReversible,
        resultSummary = resultSummary,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs
    )

    companion object {
        fun encodeSteps(steps: List<AutonomousStep>): String {
            val arr = JSONArray()
            steps.forEach { s ->
                arr.put(
                    JSONObject().apply {
                        put("index", s.index)
                        put("title", s.title)
                        put("detail", s.detail)
                        put("requiresApproval", s.requiresApproval)
                        put("riskCategory", s.riskCategory?.name ?: "")
                        put("completed", s.completed)
                    }
                )
            }
            return arr.toString()
        }

        fun parseStepsJson(raw: String): List<AutonomousStep> {
            return try {
                val arr = JSONArray(raw)
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    val riskRaw = o.optString("riskCategory", "").takeIf { it.isNotBlank() }
                    AutonomousStep(
                        index = o.optInt("index", i),
                        title = o.optString("title", ""),
                        detail = o.optString("detail", ""),
                        requiresApproval = o.optBoolean("requiresApproval", false),
                        riskCategory = riskRaw?.let { ApprovalRiskCategory.fromRaw(it) },
                        completed = o.optBoolean("completed", false)
                    )
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}

@Entity(tableName = "pending_approvals")
data class PendingApprovalEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val taskId: String,
    val title: String,
    val description: String,
    val riskCategory: String,
    val targetAppOrRecipient: String,
    val payloadPreview: String,
    val status: String,
    val createdAtEpochMs: Long,
    val decidedAtEpochMs: Long
) {
    fun toDomain(): PendingApproval = PendingApproval(
        id = id,
        userId = userId,
        taskId = taskId,
        title = title,
        description = description,
        riskCategory = riskCategory,
        targetAppOrRecipient = targetAppOrRecipient,
        payloadPreview = payloadPreview,
        status = status,
        createdAtEpochMs = createdAtEpochMs,
        decidedAtEpochMs = decidedAtEpochMs
    )
}

@Entity(tableName = "work_documents")
data class WorkDocumentEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val title: String,
    val docType: String,
    val sourceUri: String,
    val mimeType: String,
    val extractedExcerpt: String,
    val summary: String,
    val amountEur: Double?,
    val dueHint: String,
    val needsApproval: Boolean,
    val createdAtEpochMs: Long
) {
    fun toDomain(): WorkDocument = WorkDocument(
        id = id,
        userId = userId,
        title = title,
        docType = docType,
        sourceUri = sourceUri,
        mimeType = mimeType,
        extractedExcerpt = extractedExcerpt,
        summary = summary,
        amountEur = amountEur,
        dueHint = dueHint,
        needsApproval = needsApproval,
        createdAtEpochMs = createdAtEpochMs
    )
}

@Entity(tableName = "video_projects")
data class VideoProjectEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val title: String,
    val sourceUri: String,
    val durationMs: Long,
    val resolutionLabel: String,
    val targetFormat: String,
    val trimStartMs: Long,
    val trimEndMs: Long,
    val muteAudio: Boolean,
    val hookSuggestion: String,
    val highlightsSummary: String,
    val captionsSrt: String,
    val coverTitle: String,
    val audioNotes: String,
    val exportedFilePath: String?,
    val status: String,
    val createdAtEpochMs: Long
) {
    fun toDomain(): VideoProject = VideoProject(
        id = id,
        userId = userId,
        title = title,
        sourceUri = sourceUri,
        durationMs = durationMs,
        resolutionLabel = resolutionLabel,
        targetFormat = targetFormat,
        trimStartMs = trimStartMs,
        trimEndMs = trimEndMs,
        muteAudio = muteAudio,
        hookSuggestion = hookSuggestion,
        highlightsSummary = highlightsSummary,
        captionsSrt = captionsSrt,
        coverTitle = coverTitle,
        audioNotes = audioNotes,
        exportedFilePath = exportedFilePath,
        status = status,
        createdAtEpochMs = createdAtEpochMs
    )
}

@Entity(tableName = "social_posts")
data class SocialPostEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val platform: String,
    val title: String,
    val caption: String,
    val hashtags: String,
    val videoProjectId: String?,
    val scheduledLabel: String,
    val status: String,
    val performanceNotes: String,
    val createdAtEpochMs: Long
) {
    fun toDomain(): SocialPost = SocialPost(
        id = id,
        userId = userId,
        platform = platform,
        title = title,
        caption = caption,
        hashtags = hashtags,
        videoProjectId = videoProjectId,
        scheduledLabel = scheduledLabel,
        status = status,
        performanceNotes = performanceNotes,
        createdAtEpochMs = createdAtEpochMs
    )
}

@Entity(tableName = "proactive_suggestions")
data class ProactiveSuggestionEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val title: String,
    val message: String,
    val category: String,
    val actionPrompt: String,
    val dismissed: Boolean,
    val createdAtEpochMs: Long
) {
    fun toDomain(): ProactiveSuggestion = ProactiveSuggestion(
        id = id,
        userId = userId,
        title = title,
        message = message,
        category = category,
        actionPrompt = actionPrompt,
        dismissed = dismissed,
        createdAtEpochMs = createdAtEpochMs
    )
}

@Entity(tableName = "employee_audit_logs")
data class EmployeeAuditLogEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val actor: String,
    val actionName: String,
    val detail: String,
    val reversible: Boolean,
    val createdAtEpochMs: Long
) {
    fun toDomain(): EmployeeAuditEntry = EmployeeAuditEntry(
        id = id,
        userId = userId,
        actor = actor,
        actionName = actionName,
        detail = detail,
        reversible = reversible,
        createdAtEpochMs = createdAtEpochMs
    )
}

@Entity(tableName = "captured_inbox_items")
data class CapturedInboxItemEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val sourceApp: String,
    val packageName: String,
    val channel: String,
    val sender: String,
    val title: String,
    val bodyPreview: String,
    val canDirectReply: Boolean,
    val replyKey: String,
    val replied: Boolean,
    val readByAurel: Boolean,
    val receivedAtEpochMs: Long
) {
    fun toDomain(): CapturedInboxItem = CapturedInboxItem(
        id = id,
        userId = userId,
        sourceApp = sourceApp,
        packageName = packageName,
        channel = channel,
        sender = sender,
        title = title,
        bodyPreview = bodyPreview,
        canDirectReply = canDirectReply,
        replyKey = replyKey,
        replied = replied,
        readByAurel = readByAurel,
        receivedAtEpochMs = receivedAtEpochMs
    )
}

@Dao
interface EmployeeLocalDao {
    @Query("SELECT * FROM autonomous_tasks WHERE userId = :userId ORDER BY updatedAtEpochMs DESC LIMIT 40")
    fun observeTasks(userId: String): Flow<List<AutonomousTaskEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(task: AutonomousTaskEntity)

    @Query("SELECT * FROM autonomous_tasks WHERE id = :id AND userId = :userId LIMIT 1")
    suspend fun getTaskOnce(userId: String, id: String): AutonomousTaskEntity?

    @Query("UPDATE autonomous_tasks SET status = 'STOPPED', updatedAtEpochMs = :now WHERE userId = :userId AND status IN ('PLANNING', 'RUNNING')")
    suspend fun stopAllActiveTasks(userId: String, now: Long)

    @Query("SELECT * FROM pending_approvals WHERE userId = :userId ORDER BY createdAtEpochMs DESC LIMIT 50")
    fun observeApprovals(userId: String): Flow<List<PendingApprovalEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertApproval(approval: PendingApprovalEntity)

    @Query("UPDATE pending_approvals SET status = :status, decidedAtEpochMs = :now WHERE id = :id AND userId = :userId")
    suspend fun decideApproval(userId: String, id: String, status: String, now: Long)

    @Query("SELECT * FROM work_documents WHERE userId = :userId ORDER BY createdAtEpochMs DESC LIMIT 50")
    fun observeDocuments(userId: String): Flow<List<WorkDocumentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDocument(doc: WorkDocumentEntity)

    @Query("DELETE FROM work_documents WHERE id = :id AND userId = :userId")
    suspend fun deleteDocument(userId: String, id: String)

    @Query("SELECT * FROM video_projects WHERE userId = :userId ORDER BY createdAtEpochMs DESC LIMIT 30")
    fun observeVideoProjects(userId: String): Flow<List<VideoProjectEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVideoProject(project: VideoProjectEntity)

    @Query("DELETE FROM video_projects WHERE id = :id AND userId = :userId")
    suspend fun deleteVideoProject(userId: String, id: String)

    @Query("SELECT * FROM social_posts WHERE userId = :userId ORDER BY createdAtEpochMs DESC LIMIT 50")
    fun observeSocialPosts(userId: String): Flow<List<SocialPostEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSocialPost(post: SocialPostEntity)

    @Query("DELETE FROM social_posts WHERE id = :id AND userId = :userId")
    suspend fun deleteSocialPost(userId: String, id: String)

    @Query("SELECT * FROM proactive_suggestions WHERE userId = :userId AND dismissed = 0 ORDER BY createdAtEpochMs DESC LIMIT 20")
    fun observeProactiveSuggestions(userId: String): Flow<List<ProactiveSuggestionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProactiveSuggestion(item: ProactiveSuggestionEntity)

    @Query("UPDATE proactive_suggestions SET dismissed = 1 WHERE id = :id AND userId = :userId")
    suspend fun dismissProactiveSuggestion(userId: String, id: String)

    @Query("SELECT * FROM employee_audit_logs WHERE userId = :userId ORDER BY createdAtEpochMs DESC LIMIT 80")
    fun observeAuditLogs(userId: String): Flow<List<EmployeeAuditLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAuditLog(entry: EmployeeAuditLogEntity)

    @Query("SELECT * FROM captured_inbox_items WHERE userId = :userId ORDER BY receivedAtEpochMs DESC LIMIT 80")
    fun observeInboxItems(userId: String): Flow<List<CapturedInboxItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertInboxItem(item: CapturedInboxItemEntity)

    @Query("UPDATE captured_inbox_items SET readByAurel = 1 WHERE userId = :userId")
    suspend fun markAllInboxRead(userId: String)

    @Query("UPDATE captured_inbox_items SET replied = 1, readByAurel = 1 WHERE id = :id AND userId = :userId")
    suspend fun markInboxReplied(userId: String, id: String)

    @Query("DELETE FROM captured_inbox_items WHERE id = :id AND userId = :userId")
    suspend fun deleteInboxItem(userId: String, id: String)
}
