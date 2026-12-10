package com.example.ui.screens

import android.content.Intent
import android.provider.Settings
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
import androidx.compose.material.icons.outlined.Dangerous
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.control.DeviceCapabilitiesSnapshot
import com.example.model.EmployeeAuditEntry
import com.example.ui.components.GlassPanel
import com.example.ui.components.SectionBadge
import com.example.ui.theme.AmberForecast
import com.example.ui.theme.BrushedSilver
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.EmeraldVerified
import com.example.ui.theme.MutedSilver
import com.example.ui.theme.PureWhite
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun ConnectedAppsAndAuditHeader(
    capabilities: DeviceCapabilitiesSnapshot,
    activeAiProvider: String,
    isRunningAutonomous: Boolean,
    onStopAll: () -> Unit,
    onOpenIdentitySettings: () -> Unit
) {
    val context = LocalContext.current

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassPanel(highlighted = true) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Security, contentDescription = null, tint = ChampagneGold, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("App Collegate, Permessi & Sicurezza", style = MaterialTheme.typography.titleLarge, color = PureWhite)
                }
                SectionBadge(
                    label = if (isRunningAutonomous) "Agente Attivo" else "Controllo Utente",
                    accent = if (isRunningAutonomous) AmberForecast else EmeraldVerified
                )
            }
            Spacer(Modifier.height(8.dp))

            AuditCapRow("Motore AI Intelligente", activeAiProvider, true)
            AuditCapRow("Servizio Sempre Attivo (Background)", if (capabilities.backgroundServiceRunning) "Attivo in notifica" else "Disattivato", capabilities.backgroundServiceRunning)
            AuditCapRow("Microfono & Voce Espressiva", if (capabilities.microphoneGranted) "Autorizzato" else "Da autorizzare", capabilities.microphoneGranted)
            AuditCapRow("Lettura Email & Messaggi (Notifiche)", if (capabilities.notificationListenerActive) "Attivo in tempo reale" else "Da autorizzare", capabilities.notificationListenerActive)
            AuditCapRow("Accessibilità (Controllo App Esterno)", if (capabilities.accessibilityActive) "Attivo" else "Non attivo", capabilities.accessibilityActive)
            AuditCapRow("Contatti & Chiamate Rapide", if (capabilities.contactsGranted) "Autorizzati" else "Solo su conferma manuale", capabilities.contactsGranted)
            AuditCapRow("Photo Picker & Documenti SAF", "Nativo zero-permessi (Privacy-first)", true)
            AuditCapRow("Email / WhatsApp / Share Social", "Invio controllato tramite app ufficiali o Webhook", true)
            AuditCapRow("Limiti OS trasparenti", "PIN bancari, 2FA, pagamenti e cancellazioni restano sempre bloccati fino al suo ok", true)

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        })
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Accessibilità OS", color = ChampagneGold)
                }
                OutlinedButton(
                    onClick = {
                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        })
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Lettura Posta", color = ChampagneGold)
                }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = onOpenIdentitySettings,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Identità & Memoria", color = BrushedSilver)
            }

            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onStopAll,
                colors = ButtonDefaults.buttonColors(containerColor = CoralAlert, contentColor = PureWhite),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("audit_kill_switch_button")
            ) {
                Icon(Icons.Outlined.Dangerous, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Interrompi Subito Tutte le Azioni Autonome")
            }
        }
    }
}

@Composable
private fun AuditCapRow(label: String, status: String, ok: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = PureWhite, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Text(
            text = status,
            style = MaterialTheme.typography.labelSmall,
            color = if (ok) EmeraldVerified else AmberForecast
        )
    }
}

fun LazyListScope.auditAndPermissionsListItems(
    capabilities: DeviceCapabilitiesSnapshot,
    activeAiProvider: String,
    isRunningAutonomous: Boolean,
    auditLogs: List<EmployeeAuditEntry>,
    onStopAll: () -> Unit,
    onOpenIdentitySettings: () -> Unit
) {
    item {
        ConnectedAppsAndAuditHeader(
            capabilities = capabilities,
            activeAiProvider = activeAiProvider,
            isRunningAutonomous = isRunningAutonomous,
            onStopAll = onStopAll,
            onOpenIdentitySettings = onOpenIdentitySettings
        )
    }

    item {
        Text("REGISTRO AZIONI AUTONOME & AUDIT (${auditLogs.size})", style = MaterialTheme.typography.labelMedium, color = ChampagneGold)
    }

    if (auditLogs.isEmpty()) {
        item {
            GlassPanel {
                Text(
                    "Nessuna azione registrata finora. Ogni attività di Auriel e ogni approvazione utente viene tracciata qui.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BrushedSilver
                )
            }
        }
    } else {
        val fmt = DateTimeFormatter.ofPattern("dd/MM HH:mm:ss", Locale.ITALIAN)
        items(auditLogs, key = { "aud_${it.id}" }) { log ->
            val timeStr = Instant.ofEpochMilli(log.createdAtEpochMs).atZone(ZoneId.systemDefault()).format(fmt)
            GlassPanel {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionBadge(
                        label = "${log.actor} • ${log.actionName}",
                        accent = if (log.reversible) ChampagneGold else AmberForecast
                    )
                    Text(timeStr, style = MaterialTheme.typography.labelSmall, color = MutedSilver)
                }
                Spacer(Modifier.height(4.dp))
                Text(log.detail, style = MaterialTheme.typography.bodyMedium, color = BrushedSilver)
            }
        }
    }
}
