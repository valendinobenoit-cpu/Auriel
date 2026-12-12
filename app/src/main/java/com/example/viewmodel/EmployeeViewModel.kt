package com.example.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.IntegrationsPreferencesStore
import com.example.ai.UnifiedAiEngine
import com.example.background.AurelNotificationListenerService
import com.example.control.AurelAccessibilityService
import com.example.control.DeviceControlManager
import com.example.data.ButlerRepository
import com.example.data.EmployeeRepository
import com.example.data.MarkCrmRepository
import com.example.employee.AutonomousEmployeeEngine
import com.example.employee.AutopilotEngine
import com.example.employee.DocumentAndMediaEngine
import com.example.employee.PresentationStudioEngine
import com.example.employee.SafFolderOrganizer
import com.example.model.AgendaItem
import com.example.model.ApprovalDecisionStatus
import com.example.model.ApprovalRiskCategory
import com.example.model.AutonomousTask
import com.example.model.AutonomousTaskStatus
import com.example.model.CapturedInboxItem
import com.example.model.DeviceCalendarEvent
import com.example.model.EmployeeAuditEntry
import com.example.model.FolderOrganizationSummary
import com.example.model.GeneratedStudioArtifact
import com.example.model.InboxChannel
import com.example.model.MarkCompanyLead
import com.example.model.MarkDealOffer
import com.example.model.PendingApproval
import com.example.model.ProactiveSuggestion
import com.example.model.SocialGrowthAnalysis
import com.example.model.SocialPlatform
import com.example.model.SocialPost
import com.example.model.SocialPostStatus
import com.example.model.SocialScreenSnapshot
import com.example.model.VideoMetadataInfo
import com.example.model.VideoProject
import com.example.model.VideoTargetFormat
import com.example.model.WorkDocument
import com.example.model.WorkOverviewReport
import com.example.network.LiveIntelRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

private const val TAG = "EmployeeViewModel"
private const val STREAM_TIMEOUT_MS = 5000L

class EmployeeViewModel(
    private val repository: EmployeeRepository,
    private val unifiedAi: UnifiedAiEngine,
    private val engine: AutonomousEmployeeEngine = AutonomousEmployeeEngine(unifiedAi),
    val currentUserId: String
) : ViewModel() {

    private fun <T> Flow<T>.toStream(label: String): StateFlow<StreamState<T>> =
        this.map<T, StreamState<T>> { StreamState.Success(it) }
            .catch { err ->
                if (err is CancellationException) throw err
                Log.w(TAG, "Stream error ($label)", err)
                emit(StreamState.Error(err.localizedMessage ?: label))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STREAM_TIMEOUT_MS),
                initialValue = StreamState.Loading
            )

    val tasksState: StateFlow<StreamState<List<AutonomousTask>>> =
        repository.observeTasks(currentUserId).toStream("Errore attività autonome")

    val approvalsState: StateFlow<StreamState<List<PendingApproval>>> =
        repository.observeApprovals(currentUserId).toStream("Errore coda approvazioni")

    val documentsState: StateFlow<StreamState<List<WorkDocument>>> =
        repository.observeDocuments(currentUserId).toStream("Errore archivio documenti")

    val videoProjectsState: StateFlow<StreamState<List<VideoProject>>> =
        repository.observeVideoProjects(currentUserId).toStream("Errore progetti video")

    val socialPostsState: StateFlow<StreamState<List<SocialPost>>> =
        repository.observeSocialPosts(currentUserId).toStream("Errore piano social")

    val proactiveState: StateFlow<StreamState<List<ProactiveSuggestion>>> =
        repository.observeProactiveSuggestions(currentUserId).toStream("Errore suggerimenti proattivi")

    val auditLogsState: StateFlow<StreamState<List<EmployeeAuditEntry>>> =
        repository.observeAuditLogs(currentUserId).toStream("Errore registro audit")

    val inboxItemsState: StateFlow<StreamState<List<CapturedInboxItem>>> =
        repository.observeInboxItems(currentUserId).toStream("Errore posta e messaggi")

    val socialSnapshots: StateFlow<List<SocialScreenSnapshot>> =
        AurelAccessibilityService.socialSnapshotsFlow

    private val _socialAnalysis = MutableStateFlow<SocialGrowthAnalysis?>(null)
    val socialAnalysis: StateFlow<SocialGrowthAnalysis?> = _socialAnalysis.asStateFlow()

    private val _isAnalyzingSocial = MutableStateFlow(false)
    val isAnalyzingSocial: StateFlow<Boolean> = _isAnalyzingSocial.asStateFlow()

    private val _isRunningAutonomous = MutableStateFlow(false)
    val isRunningAutonomous: StateFlow<Boolean> = _isRunningAutonomous.asStateFlow()

    private val _isAnalyzingDocument = MutableStateFlow(false)
    val isAnalyzingDocument: StateFlow<Boolean> = _isAnalyzingDocument.asStateFlow()

    private val _isProcessingVideo = MutableStateFlow(false)
    val isProcessingVideo: StateFlow<Boolean> = _isProcessingVideo.asStateFlow()

    private val _isOrganizingFolder = MutableStateFlow(false)
    val isOrganizingFolder: StateFlow<Boolean> = _isOrganizingFolder.asStateFlow()

    private val _isCreatingStudioArtifact = MutableStateFlow(false)
    val isCreatingStudioArtifact: StateFlow<Boolean> = _isCreatingStudioArtifact.asStateFlow()

    private val _selectedVideoMeta = MutableStateFlow<VideoMetadataInfo?>(null)
    val selectedVideoMeta: StateFlow<VideoMetadataInfo?> = _selectedVideoMeta.asStateFlow()

    private val _lastFolderSummary = MutableStateFlow<FolderOrganizationSummary?>(null)
    val lastFolderSummary: StateFlow<FolderOrganizationSummary?> = _lastFolderSummary.asStateFlow()

    private val _generatedArtifacts = MutableStateFlow<List<GeneratedStudioArtifact>>(emptyList())
    val generatedArtifacts: StateFlow<List<GeneratedStudioArtifact>> = _generatedArtifacts.asStateFlow()

    private val _employeeBanner = MutableStateFlow<String?>(null)
    val employeeBanner: StateFlow<String?> = _employeeBanner.asStateFlow()

    private var activeGoalJob: Job? = null

    fun clearBanner() {
        _employeeBanner.value = null
    }

    fun startAutonomousGoal(goal: String, contextSummary: String) {
        val cleanGoal = goal.trim()
        if (cleanGoal.isEmpty()) return

        activeGoalJob?.cancel()
        activeGoalJob = viewModelScope.launch {
            _isRunningAutonomous.value = true
            try {
                repository.logAudit(
                    userId = currentUserId,
                    actor = "AURIEL",
                    actionName = "Avvio pianificazione autonoma",
                    detail = cleanGoal,
                    reversible = true
                )
                val planned = engine.planGoal(currentUserId, cleanGoal, contextSummary)
                    .getOrElse { err ->
                        _employeeBanner.value = err.localizedMessage ?: "Impossibile pianificare l'obiettivo."
                        return@launch
                    }

                repository.saveTask(planned)
                executeTaskFromIndex(planned, 0, contextSummary)
            } finally {
                _isRunningAutonomous.value = false
            }
        }
    }

    private suspend fun executeTaskFromIndex(
        initialTask: AutonomousTask,
        startIndex: Int,
        contextSummary: String
    ) {
        var task = initialTask.copy(status = AutonomousTaskStatus.RUNNING.name)
        repository.saveTask(task)

        val deliverables = StringBuilder(task.resultSummary)
        val steps = task.steps.toMutableList()

        for (idx in startIndex until steps.size) {
            val step = steps[idx]
            if (step.requiresApproval) {
                val approval = PendingApproval(
                    id = UUID.randomUUID().toString(),
                    userId = currentUserId,
                    taskId = task.id,
                    title = step.title,
                    description = step.detail,
                    riskCategory = (step.riskCategory ?: ApprovalRiskCategory.BINDING_EMAIL).name,
                    targetAppOrRecipient = task.category,
                    payloadPreview = deliverables.toString().ifBlank { step.detail },
                    status = ApprovalDecisionStatus.PENDING.name,
                    createdAtEpochMs = System.currentTimeMillis()
                )
                repository.enqueueApproval(approval)
                task = task.copy(
                    status = AutonomousTaskStatus.AWAITING_APPROVAL.name,
                    steps = steps,
                    currentStepIndex = idx,
                    resultSummary = deliverables.toString().trim(),
                    updatedAtEpochMs = System.currentTimeMillis()
                )
                repository.saveTask(task)
                repository.logAudit(
                    userId = currentUserId,
                    actor = "AURIEL",
                    actionName = "In attesa di approvazione umana",
                    detail = "Bloccato passaggio sensibile: ${step.title}",
                    reversible = true
                )
                _employeeBanner.value = "Passaggio sensibile in attesa di conferma: ${step.title}"
                return
            }

            val output = engine.generateStepDeliverable(task.goal, step, contextSummary)
            if (deliverables.isNotEmpty()) deliverables.append("\n\n")
            deliverables.append("• ${step.title}: $output")
            steps[idx] = step.copy(completed = true)
            task = task.copy(
                steps = steps.toList(),
                currentStepIndex = idx + 1,
                resultSummary = deliverables.toString().trim(),
                updatedAtEpochMs = System.currentTimeMillis()
            )
            repository.saveTask(task)
        }

        val doneTask = task.copy(
            status = AutonomousTaskStatus.COMPLETED.name,
            currentStepIndex = steps.size,
            updatedAtEpochMs = System.currentTimeMillis()
        )
        repository.saveTask(doneTask)
        repository.logAudit(
            userId = currentUserId,
            actor = "AURIEL",
            actionName = "Obiettivo completato",
            detail = task.goal,
            reversible = true
        )
        _employeeBanner.value = "Obiettivo completato: ${task.goal}"
    }

    fun decideApproval(approval: PendingApproval, approved: Boolean, contextSummary: String) {
        viewModelScope.launch {
            repository.decideApproval(currentUserId, approval.id, approved)
            val linkedTask = repository.getTaskOnce(currentUserId, approval.taskId)
            if (linkedTask != null) {
                if (approved) {
                    val steps = linkedTask.steps.toMutableList()
                    val idx = linkedTask.currentStepIndex
                    if (idx in steps.indices) {
                        steps[idx] = steps[idx].copy(completed = true)
                    }
                    val updated = linkedTask.copy(
                        steps = steps,
                        currentStepIndex = (idx + 1).coerceAtMost(steps.size),
                        status = AutonomousTaskStatus.RUNNING.name,
                        updatedAtEpochMs = System.currentTimeMillis()
                    )
                    repository.saveTask(updated)
                    _isRunningAutonomous.value = true
                    try {
                        executeTaskFromIndex(updated, updated.currentStepIndex, contextSummary)
                    } finally {
                        _isRunningAutonomous.value = false
                    }
                } else {
                    repository.saveTask(
                        linkedTask.copy(
                            status = AutonomousTaskStatus.PAUSED.name,
                            resultSummary = (linkedTask.resultSummary + "\n\n[Annullato dall'utente al passaggio: ${approval.title}]").trim(),
                            updatedAtEpochMs = System.currentTimeMillis()
                        )
                    )
                }
            }
            _employeeBanner.value = if (approved) {
                "Azione approvata ed eseguita: ${approval.title}"
            } else {
                "Azione rifiutata in sicurezza: ${approval.title}"
            }
        }
    }

    fun stopAllAutonomousTasks() {
        activeGoalJob?.cancel()
        activeGoalJob = null
        _isRunningAutonomous.value = false
        viewModelScope.launch {
            repository.stopAllActiveTasks(currentUserId)
            _employeeBanner.value = "Arresto d'emergenza attivato: processi autonomi interrotti."
        }
    }

    fun analyzeImportedDocument(context: Context, uri: Uri) {
        viewModelScope.launch {
            _isAnalyzingDocument.value = true
            val res = DocumentAndMediaEngine.readAndAnalyzeDocument(context, currentUserId, uri, unifiedAi)
            _isAnalyzingDocument.value = false
            res.onSuccess { doc ->
                repository.saveDocument(doc)
                repository.logAudit(
                    userId = currentUserId,
                    actor = "AURIEL",
                    actionName = "Analisi documento",
                    detail = "${doc.title} (${doc.docType})",
                    reversible = true
                )
                if (doc.needsApproval) {
                    repository.enqueueApproval(
                        PendingApproval(
                            id = UUID.randomUUID().toString(),
                            userId = currentUserId,
                            taskId = "",
                            title = "Conferma operazione documento: ${doc.title}",
                            description = doc.summary,
                            riskCategory = ApprovalRiskCategory.CONTRACT.name,
                            targetAppOrRecipient = "Archivio Amministrativo",
                            payloadPreview = doc.dueHint,
                            status = ApprovalDecisionStatus.PENDING.name
                        )
                    )
                }
                _employeeBanner.value = "Documento analizzato e archiviato: ${doc.title}"
            }.onFailure { err ->
                _employeeBanner.value = err.localizedMessage ?: "Errore lettura documento."
            }
        }
    }

    fun deleteDocument(docId: String) {
        viewModelScope.launch {
            repository.deleteDocument(currentUserId, docId)
        }
    }

    fun inspectPickedVideo(context: Context, uri: Uri) {
        viewModelScope.launch {
            _isProcessingVideo.value = true
            val res = DocumentAndMediaEngine.inspectVideoFromUri(context, uri)
            _isProcessingVideo.value = false
            res.onSuccess { meta ->
                _selectedVideoMeta.value = meta
                _employeeBanner.value = "Video pronto in studio: ${meta.displayName} (${meta.durationMs / 1000}s)"
            }.onFailure { err ->
                _employeeBanner.value = err.localizedMessage ?: "Impossibile aprire il video."
            }
        }
    }

    fun analyzeVideoInStudio(meta: VideoMetadataInfo, brief: String, format: VideoTargetFormat) {
        viewModelScope.launch {
            _isProcessingVideo.value = true
            val res = DocumentAndMediaEngine.analyzeVideoWithAi(currentUserId, meta, brief, format, unifiedAi)
            _isProcessingVideo.value = false
            res.onSuccess { project ->
                repository.saveVideoProject(project)
                repository.logAudit(
                    userId = currentUserId,
                    actor = "AURIEL",
                    actionName = "Analisi & regia video",
                    detail = "${project.title} -> ${format.labelIt}",
                    reversible = true
                )
                _employeeBanner.value = "Analisi video completata: tagli e sottotitoli SRT pronti."
            }.onFailure { err ->
                _employeeBanner.value = err.localizedMessage ?: "Analisi video non riuscita."
            }
        }
    }

    fun trimAndExportVideo(
        context: Context,
        project: VideoProject,
        startMs: Long,
        endMs: Long,
        muteAudio: Boolean
    ) {
        viewModelScope.launch {
            _isProcessingVideo.value = true
            val res = DocumentAndMediaEngine.trimVideoMp4(context, project, startMs, endMs, muteAudio)
            _isProcessingVideo.value = false
            res.onSuccess { outFile ->
                repository.saveVideoProject(
                    project.copy(
                        trimStartMs = startMs,
                        trimEndMs = endMs,
                        muteAudio = muteAudio,
                        exportedFilePath = outFile.absolutePath,
                        status = "EXPORTED_MP4"
                    )
                )
                repository.logAudit(
                    userId = currentUserId,
                    actor = "AURIEL",
                    actionName = "Esportazione MP4 reale",
                    detail = outFile.name,
                    reversible = true
                )
                _employeeBanner.value = "Clip MP4 esportata (${outFile.length() / 1024} KB). Pronta per condivisione."
            }.onFailure { err ->
                _employeeBanner.value = err.localizedMessage ?: "Errore esportazione MP4."
            }
        }
    }

    fun shareExportedVideo(context: Context, project: VideoProject) {
        val path = project.exportedFilePath ?: return
        val file = File(path)
        if (!file.exists()) {
            _employeeBanner.value = "File esportato non trovato. Rieseguire il taglio MP4."
            return
        }
        DocumentAndMediaEngine.shareExportedFile(context, file, "video/mp4", project.coverTitle.ifBlank { project.title })
    }

    fun deleteVideoProject(projectId: String) {
        viewModelScope.launch {
            repository.deleteVideoProject(currentUserId, projectId)
        }
    }

    fun createSocialDraft(
        platform: SocialPlatform,
        topic: String,
        videoProject: VideoProject?,
        contextSummary: String
    ) {
        viewModelScope.launch {
            val res = engine.generateSocialPost(currentUserId, platform, topic, videoProject, contextSummary)
            res.onSuccess { post ->
                repository.saveSocialPost(post)
                repository.logAudit(
                    userId = currentUserId,
                    actor = "AURIEL",
                    actionName = "Bozza social preparata",
                    detail = "${platform.labelIt}: ${post.title}",
                    reversible = true
                )
                _employeeBanner.value = "Contenuto ${platform.labelIt} pronto per approvazione e condivisione."
            }.onFailure { err ->
                _employeeBanner.value = err.localizedMessage ?: "Errore generazione contenuto social."
            }
        }
    }

    fun approveAndShareSocialPost(context: Context, post: SocialPost) {
        viewModelScope.launch {
            val shared = engine.shareSocialPostViaIntent(context, post)
            if (shared) {
                repository.saveSocialPost(post.copy(status = SocialPostStatus.SHARED.name))
                repository.logAudit(
                    userId = currentUserId,
                    actor = "UTENTE",
                    actionName = "Condivisione social approvata",
                    detail = "${post.platform} • ${post.title}",
                    reversible = false
                )
            } else {
                _employeeBanner.value = "Nessuna app disponibile per la condivisione."
            }
        }
    }

    fun deleteSocialPost(postId: String) {
        viewModelScope.launch {
            repository.deleteSocialPost(currentUserId, postId)
        }
    }

    fun openAccessibilitySettings(context: Context) {
        DeviceControlManager.openAccessibilitySettings(context)
    }

    fun openSocialApp(context: Context, platform: SocialPlatform) {
        val res = DeviceControlManager.openSocialPlatformApp(context, platform)
        _employeeBanner.value = res.feedbackIt
    }

    fun refreshActiveSocialScreen() {
        val snap = AurelAccessibilityService.instance?.captureActiveWindowIfSocial()
        if (snap != null) {
            _employeeBanner.value = "Schermata ${snap.platformLabel} acquisita."
        } else {
            _employeeBanner.value = "Nessuna app social attiva ora: apra Instagram, TikTok, Facebook o LinkedIn con Accessibilità attiva."
        }
    }

    fun analyzeSocialAccountSituation(
        platformFilter: SocialPlatform? = null,
        contextSummary: String
    ) {
        viewModelScope.launch {
            _isAnalyzingSocial.value = true
            try {
                AurelAccessibilityService.instance?.captureActiveWindowIfSocial()
                val snapshots = AurelAccessibilityService.getCapturedSocialSnapshots()
                val allInbox = (inboxItemsState.value as? StreamState.Success)?.data.orEmpty()
                val socialInbox = allInbox.filter { AurelAccessibilityService.isSocialPackage(it.packageName) }
                val posts = (socialPostsState.value as? StreamState.Success)?.data.orEmpty()

                val res = engine.analyzeSocialSituation(
                    platformFilter = platformFilter,
                    socialSnapshots = snapshots,
                    socialInboxItems = socialInbox,
                    socialPosts = posts,
                    unifiedContext = contextSummary
                )
                res.onSuccess { analysis ->
                    _socialAnalysis.value = analysis
                    repository.logAudit(
                        userId = currentUserId,
                        actor = "AURIEL",
                        actionName = "Analisi Social (${analysis.platformLabel})",
                        detail = "Punteggio ${analysis.healthScore}/100 • ${analysis.actionableImprovements.size} miglioramenti",
                        reversible = true
                    )
                    _employeeBanner.value = "Analisi ${analysis.platformLabel} completata (${analysis.healthScore}/100)."
                }.onFailure { err ->
                    _employeeBanner.value = err.localizedMessage
                        ?: "Apri una app social con Accessibilità attiva per acquisire i dati reali."
                }
            } finally {
                _isAnalyzingSocial.value = false
            }
        }
    }

    fun runProactiveScan(
        agendaItems: List<AgendaItem>,
        deviceEvents: List<DeviceCalendarEvent>,
        leads: List<MarkCompanyLead>,
        deals: List<MarkDealOffer>
    ) {
        viewModelScope.launch {
            val currentApprovals = (approvalsState.value as? StreamState.Success)?.data.orEmpty()
                .filter { it.status == ApprovalDecisionStatus.PENDING.name }
            val docs = (documentsState.value as? StreamState.Success)?.data.orEmpty()
            val social = (socialPostsState.value as? StreamState.Success)?.data.orEmpty()
            val existing = (proactiveState.value as? StreamState.Success)?.data.orEmpty()

            val discovered = engine.scanForProactiveSuggestions(
                userId = currentUserId,
                agendaItems = agendaItems,
                deviceEvents = deviceEvents,
                pendingApprovals = currentApprovals,
                documents = docs,
                leads = leads,
                deals = deals,
                socialPosts = social,
                existingActiveSuggestions = existing
            )
            discovered.forEach { repository.saveProactiveSuggestion(it) }
            if (discovered.isNotEmpty()) {
                _employeeBanner.value = "${discovered.size} nuove iniziative proattive rilevate da AURIEL."
            }
        }
    }

    fun dismissSuggestion(id: String) {
        viewModelScope.launch {
            repository.dismissProactiveSuggestion(currentUserId, id)
        }
    }

    fun computeOverviewReport(
        leads: List<MarkCompanyLead>,
        deals: List<MarkDealOffer>
    ): WorkOverviewReport {
        val tasks = (tasksState.value as? StreamState.Success)?.data.orEmpty()
        val approvals = (approvalsState.value as? StreamState.Success)?.data.orEmpty()
        val docs = (documentsState.value as? StreamState.Success)?.data.orEmpty()
        val videos = (videoProjectsState.value as? StreamState.Success)?.data.orEmpty()
        val social = (socialPostsState.value as? StreamState.Success)?.data.orEmpty()
        return engine.buildOverviewReport(tasks, approvals, leads, deals, docs, videos, social)
    }

    fun replyToInboxItem(context: Context, item: CapturedInboxItem, replyText: String) {
        val cleanReply = replyText.trim()
        if (cleanReply.isEmpty()) return
        viewModelScope.launch {
            val sentDirect = if (item.replyKey.isNotBlank() &&
                AurelNotificationListenerService.hasLiveReplyAction(item.replyKey)
            ) {
                AurelNotificationListenerService.sendDirectReply(context, item.replyKey, cleanReply)
            } else {
                false
            }

            if (sentDirect) {
                repository.markInboxReplied(currentUserId, item.id)
                repository.logAudit(
                    userId = currentUserId,
                    actor = "AURIEL",
                    actionName = "Risposta diretta (${item.sourceApp})",
                    detail = "A ${item.sender}: ${cleanReply.take(120)}",
                    reversible = false
                )
                _employeeBanner.value = "Risposta inviata tramite ${item.sourceApp} a ${item.sender}."
            } else {
                val res = when {
                    item.channel == InboxChannel.EMAIL.name -> DeviceControlManager.composeEmail(
                        context = context,
                        target = item.sender,
                        subject = "Re: ${item.title}",
                        body = cleanReply
                    )
                    item.packageName.contains("whatsapp", ignoreCase = true) -> DeviceControlManager.composeWhatsApp(
                        context = context,
                        target = item.sender,
                        body = cleanReply
                    )
                    else -> DeviceControlManager.composeSms(
                        context = context,
                        target = item.sender,
                        body = cleanReply
                    )
                }
                if (res.succeeded) {
                    repository.markInboxReplied(currentUserId, item.id)
                    repository.logAudit(
                        userId = currentUserId,
                        actor = "AURIEL",
                        actionName = "Risposta aperta in ${item.sourceApp}",
                        detail = "A ${item.sender}: ${cleanReply.take(120)}",
                        reversible = true
                    )
                }
                _employeeBanner.value = res.feedbackIt
            }
        }
    }

    fun replyByTargetName(context: Context, targetName: String, replyText: String, channelHint: String?) {
        val currentItems = (inboxItemsState.value as? StreamState.Success)?.data.orEmpty()
        val matched = currentItems.firstOrNull { item ->
            targetName.isNotBlank() && (
                item.sender.contains(targetName, ignoreCase = true) ||
                    item.title.contains(targetName, ignoreCase = true)
                )
        }
        if (matched != null) {
            replyToInboxItem(context, matched, replyText)
        } else {
            val synthetic = CapturedInboxItem(
                id = "",
                userId = currentUserId,
                sourceApp = if (channelHint.equals("EMAIL", ignoreCase = true)) "Email" else "Messaggi",
                packageName = if (channelHint.equals("EMAIL", ignoreCase = true)) "com.google.android.gm" else "com.whatsapp",
                channel = if (channelHint.equals("EMAIL", ignoreCase = true)) InboxChannel.EMAIL.name else InboxChannel.MESSAGE.name,
                sender = targetName,
                title = "Messaggio da AUREL",
                bodyPreview = ""
            )
            replyToInboxItem(context, synthetic, replyText)
        }
    }

    fun markAllInboxRead() {
        viewModelScope.launch {
            repository.markAllInboxRead(currentUserId)
            _employeeBanner.value = "Posta e messaggi segnati come letti."
        }
    }

    fun deleteInboxItem(itemId: String) {
        viewModelScope.launch {
            repository.deleteInboxItem(currentUserId, itemId)
        }
    }

    fun setAuthorizedFolderUri(context: Context, prefsStore: IntegrationsPreferencesStore, treeUri: Uri) {
        SafFolderOrganizer.persistFolderPermission(context, treeUri)
        viewModelScope.launch {
            prefsStore.saveAutopilotAndFolderConfig(authorizedFolderUri = treeUri.toString())
            organizeAuthorizedFolder(context, treeUri.toString())
        }
    }

    fun organizeAuthorizedFolder(context: Context, treeUriString: String) {
        if (treeUriString.isBlank()) {
            _employeeBanner.value = "Selezioni prima una cartella da autorizzare."
            return
        }
        viewModelScope.launch {
            _isOrganizingFolder.value = true
            val res = SafFolderOrganizer.analyzeAndOrganizeFolder(
                context = context,
                userId = currentUserId,
                treeUri = Uri.parse(treeUriString),
                unifiedAi = unifiedAi
            )
            _isOrganizingFolder.value = false
            res.onSuccess { summary ->
                _lastFolderSummary.value = summary
                summary.analyzedDocuments.forEach { doc -> repository.saveDocument(doc) }
                repository.logAudit(
                    userId = currentUserId,
                    actor = "AURIEL",
                    actionName = "Analisi & Riordino Cartella",
                    detail = summary.summaryIt,
                    reversible = true
                )
                _employeeBanner.value = summary.summaryIt
            }.onFailure { err ->
                _employeeBanner.value = err.localizedMessage ?: "Impossibile riordinare la cartella."
            }
        }
    }

    fun createPresentation(context: Context, topic: String, contextSummary: String) {
        val clean = topic.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            _isCreatingStudioArtifact.value = true
            val res = PresentationStudioEngine.createPresentation(context, clean, contextSummary, unifiedAi)
            _isCreatingStudioArtifact.value = false
            res.onSuccess { artifact ->
                _generatedArtifacts.value = listOf(artifact) + _generatedArtifacts.value
                repository.logAudit(
                    userId = currentUserId,
                    actor = "AURIEL",
                    actionName = "Creazione PowerPoint (.pptx + .pdf)",
                    detail = artifact.previewSummary,
                    reversible = true
                )
                _employeeBanner.value = artifact.previewSummary
            }.onFailure { err ->
                _employeeBanner.value = err.localizedMessage ?: "Errore generazione presentazione."
            }
        }
    }

    fun createDocument(context: Context, topic: String, contextSummary: String) {
        val clean = topic.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            _isCreatingStudioArtifact.value = true
            val res = PresentationStudioEngine.createWrittenDocument(context, clean, contextSummary, unifiedAi)
            _isCreatingStudioArtifact.value = false
            res.onSuccess { artifact ->
                _generatedArtifacts.value = listOf(artifact) + _generatedArtifacts.value
                repository.logAudit(
                    userId = currentUserId,
                    actor = "AURIEL",
                    actionName = "Redazione Testo (.txt + .pdf)",
                    detail = artifact.previewSummary,
                    reversible = true
                )
                _employeeBanner.value = artifact.previewSummary
            }.onFailure { err ->
                _employeeBanner.value = err.localizedMessage ?: "Errore stesura documento."
            }
        }
    }

    fun openOrShareArtifact(context: Context, path: String, mimeType: String, title: String) {
        val opened = PresentationStudioEngine.openOrShareFile(context, path, mimeType, title)
        if (!opened) {
            _employeeBanner.value = "Nessuna app disponibile sul dispositivo per aprire questo file."
        }
    }

    fun runCorrelatedAutopilot(
        context: Context,
        butlerRepo: ButlerRepository,
        markRepo: MarkCrmRepository,
        liveIntel: LiveIntelRepository,
        prefsStore: IntegrationsPreferencesStore
    ) {
        viewModelScope.launch {
            _isRunningAutonomous.value = true
            try {
                val res = AutopilotEngine.runCorrelatedCycle(
                    context = context,
                    userId = currentUserId,
                    butlerRepo = butlerRepo,
                    employeeRepo = repository,
                    markRepo = markRepo,
                    liveIntel = liveIntel,
                    prefsStore = prefsStore,
                    unifiedAi = unifiedAi,
                    forceFolderOrganization = true
                )
                res.onSuccess { report ->
                    if (report.folderSummary != null) {
                        _lastFolderSummary.value = report.folderSummary
                    }
                    _employeeBanner.value = report.spokenDigestIt
                }.onFailure { err ->
                    _employeeBanner.value = err.localizedMessage ?: "Errore esecuzione autopilota."
                }
            } finally {
                _isRunningAutonomous.value = false
            }
        }
    }
}
