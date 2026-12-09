package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Dangerous
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.ApprovalDecisionStatus
import com.example.model.ApprovalRiskCategory
import com.example.model.AutonomousTask
import com.example.model.AutonomousTaskStatus
import com.example.model.PendingApproval
import com.example.model.ProactiveCategory
import com.example.model.ProactiveSuggestion
import com.example.model.WorkOverviewReport
import com.example.ui.components.GlassPanel
import com.example.ui.components.SectionBadge
import com.example.ui.theme.AmberForecast
import com.example.ui.theme.BrushedSilver
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.EmeraldVerified
import com.example.ui.theme.MutedSilver
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.PureWhite

@Composable
fun AutonomousWorkLauncherPanel(
    overview: WorkOverviewReport,
    isRunningAutonomous: Boolean,
    onStartGoal: (String) -> Unit,
    onStopAll: () -> Unit,
    onRunProactiveScan: () -> Unit
) {
    var goalInput by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassPanel(highlighted = true) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionBadge(label = "Dipendente AI Autonomo", accent = ChampagneGold)
                if (isRunningAutonomous || overview.runningTasksCount > 0) {
                    Button(
                        onClick = onStopAll,
                        colors = ButtonDefaults.buttonColors(containerColor = CoralAlert, contentColor = PureWhite),
                        modifier = Modifier.testTag("emergency_kill_switch_button")
                    ) {
                        Icon(Icons.Outlined.Dangerous, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Arresto")
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Text("Pianifica & Delega Obiettivi", style = MaterialTheme.typography.titleLarge, color = PureWhite)
            Spacer(Modifier.height(4.dp))
            Text(overview.executiveSummaryIt, style = MaterialTheme.typography.bodyMedium, color = BrushedSilver)

            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricMiniCard("Attive", "${overview.runningTasksCount}", Modifier.weight(1f))
                MetricMiniCard("Concluse", "${overview.completedTasksCount}", Modifier.weight(1f))
                MetricMiniCard("Da approvare", "${overview.pendingApprovalsCount}", Modifier.weight(1f))
                MetricMiniCard("Clienti/Lead", "${overview.managedClientsCount}", Modifier.weight(1f))
            }

            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = goalInput,
                onValueChange = { goalInput = it },
                label = { Text("Obiettivo (es. Organizzami un viaggio o il lavoro)") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("autonomous_goal_input")
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        if (goalInput.isNotBlank()) {
                            onStartGoal(goalInput)
                            goalInput = ""
                        }
                    },
                    enabled = !isRunningAutonomous && goalInput.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = ChampagneGold, contentColor = ObsidianBlack),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("start_autonomous_goal_button")
                ) {
                    if (isRunningAutonomous) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = ObsidianBlack, strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                        Text("Esecuzione...")
                    } else {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Avvia Piano")
                    }
                }
                OutlinedButton(
                    onClick = onRunProactiveScan,
                    modifier = Modifier.testTag("proactive_scan_button")
                ) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = ChampagneGold, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Analisi Proattiva", color = ChampagneGold)
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(
                    "Organizza lavoro oggi",
                    "Prepara viaggio business",
                    "Piano email clienti"
                ).forEach { preset ->
                    OutlinedButton(
                        onClick = { goalInput = preset },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(preset, style = MaterialTheme.typography.labelSmall, color = BrushedSilver, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricMiniCard(label: String, value: String, modifier: Modifier = Modifier) {
    GlassPanel(modifier = modifier) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = ChampagneGold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MutedSilver, maxLines = 1)
    }
}

fun LazyListScope.autonomousWorkListItems(
    overview: WorkOverviewReport,
    isRunningAutonomous: Boolean,
    tasks: List<AutonomousTask>,
    approvals: List<PendingApproval>,
    proactiveSuggestions: List<ProactiveSuggestion>,
    onStartGoal: (String) -> Unit,
    onStopAll: () -> Unit,
    onRunProactiveScan: () -> Unit,
    onDecideApproval: (PendingApproval, Boolean) -> Unit,
    onActOnSuggestion: (ProactiveSuggestion) -> Unit,
    onDismissSuggestion: (String) -> Unit
) {
    item {
        AutonomousWorkLauncherPanel(
            overview = overview,
            isRunningAutonomous = isRunningAutonomous,
            onStartGoal = onStartGoal,
            onStopAll = onStopAll,
            onRunProactiveScan = onRunProactiveScan
        )
    }

    val pendingApprovals = approvals.filter { it.status == ApprovalDecisionStatus.PENDING.name }
    if (pendingApprovals.isNotEmpty()) {
        item {
            Text(
                text = "CODA APPROVAZIONI UMANE (${pendingApprovals.size})",
                style = MaterialTheme.typography.labelMedium,
                color = AmberForecast
            )
        }
        items(pendingApprovals, key = { "app_${it.id}" }) { app ->
            GlassPanel(highlighted = true, modifier = Modifier.testTag("approval_card_${app.id}")) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Shield, contentDescription = null, tint = AmberForecast, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    SectionBadge(
                        label = ApprovalRiskCategory.fromRaw(app.riskCategory).labelIt,
                        accent = AmberForecast
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(app.title, style = MaterialTheme.typography.titleMedium, color = PureWhite)
                Spacer(Modifier.height(4.dp))
                Text(app.description, style = MaterialTheme.typography.bodyMedium, color = BrushedSilver)
                if (app.payloadPreview.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = app.payloadPreview,
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedSilver,
                        maxLines = 4
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onDecideApproval(app, true) },
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldVerified, contentColor = ObsidianBlack),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("approve_action_button")
                    ) {
                        Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Approva ed Esegui")
                    }
                    OutlinedButton(
                        onClick = { onDecideApproval(app, false) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("reject_action_button")
                    ) {
                        Icon(Icons.Outlined.Close, contentDescription = null, tint = CoralAlert, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Rifiuta", color = CoralAlert)
                    }
                }
            }
        }
    }

    if (proactiveSuggestions.isNotEmpty()) {
        item {
            Text("INIZIATIVE PROATTIVE AURIEL", style = MaterialTheme.typography.labelMedium, color = ChampagneGold)
        }
        items(proactiveSuggestions, key = { "sug_${it.id}" }) { sug ->
            GlassPanel {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionBadge(label = ProactiveCategory.fromRaw(sug.category).labelIt, accent = ChampagneGold)
                    TextButton(onClick = { onDismissSuggestion(sug.id) }) {
                        Text("Ignora", color = MutedSilver)
                    }
                }
                Text(sug.title, style = MaterialTheme.typography.titleMedium, color = PureWhite)
                Spacer(Modifier.height(4.dp))
                Text(sug.message, style = MaterialTheme.typography.bodyMedium, color = BrushedSilver)
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { onActOnSuggestion(sug) }) {
                    Text("Affida ad Auriel", color = ChampagneGold)
                }
            }
        }
    }

    item {
        Text("PIANI E ATTIVITÀ AUTONOME (${tasks.size})", style = MaterialTheme.typography.labelMedium, color = ChampagneGold)
    }

    if (tasks.isEmpty()) {
        item {
            GlassPanel {
                Text(
                    "Nessun piano multi-step avviato. Inserisca un obiettivo sopra oppure chieda a voce ad Auriel di organizzare il lavoro o un viaggio.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BrushedSilver
                )
            }
        }
    } else {
        items(tasks, key = { "task_${it.id}" }) { task ->
            val st = AutonomousTaskStatus.fromRaw(task.status)
            val accent = when (st) {
                AutonomousTaskStatus.COMPLETED -> EmeraldVerified
                AutonomousTaskStatus.AWAITING_APPROVAL -> AmberForecast
                AutonomousTaskStatus.STOPPED, AutonomousTaskStatus.FAILED -> CoralAlert
                else -> ChampagneGold
            }
            GlassPanel {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionBadge(label = "${task.category} • ${st.labelIt}", accent = accent)
                    Text("${task.currentStepIndex}/${task.steps.size} step", style = MaterialTheme.typography.labelSmall, color = MutedSilver)
                }
                Spacer(Modifier.height(6.dp))
                Text(task.goal, style = MaterialTheme.typography.titleMedium, color = PureWhite)
                Spacer(Modifier.height(6.dp))
                task.steps.forEach { step ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(vertical = 2.dp)
                    ) {
                        Icon(
                            imageVector = when {
                                step.completed -> Icons.Outlined.CheckCircle
                                step.requiresApproval -> Icons.Outlined.HourglassTop
                                else -> Icons.Outlined.RadioButtonUnchecked
                            },
                            contentDescription = null,
                            tint = if (step.completed) EmeraldVerified else if (step.requiresApproval) AmberForecast else MutedSilver,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = step.title + if (step.requiresApproval && !step.completed) " (Richiede conferma)" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (step.completed) PureWhite else BrushedSilver
                        )
                    }
                }
                if (task.resultSummary.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(task.resultSummary, style = MaterialTheme.typography.bodyMedium, color = BrushedSilver)
                }
            }
        }
    }
}
