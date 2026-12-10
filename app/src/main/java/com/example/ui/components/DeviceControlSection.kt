package com.example.ui.components

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.background.AurelOverlayActivity
import com.example.control.DeviceCapabilitiesSnapshot
import com.example.ui.theme.AmberForecast
import com.example.ui.theme.BrushedSilver
import com.example.ui.theme.EmeraldVerified
import com.example.ui.theme.IceBlue
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SurfaceElevated

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeviceControlAndBackgroundSection(
    capabilities: DeviceCapabilitiesSnapshot,
    isBackgroundActive: Boolean,
    wakeWordEnabled: Boolean,
    onToggleBackground: (enable: Boolean, enableWakeWord: Boolean) -> Unit,
    onRefreshCapabilities: () -> Unit,
    autopilotEnabled: Boolean = true,
    onToggleAutopilot: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showAccessibilityDisclosure by remember { mutableStateOf(false) }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        onToggleBackground(true, capabilities.microphoneGranted && wakeWordEnabled)
        onRefreshCapabilities()
    }

    val contactsAndCallLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onRefreshCapabilities()
    }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        onToggleBackground(true, granted)
        onRefreshCapabilities()
    }

    val assistantRoleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        onRefreshCapabilities()
    }

    GlassPanel(highlighted = isBackgroundActive, modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Bolt, contentDescription = null, tint = IceBlue, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Sempre Attivo & Controllo Dispositivo", style = MaterialTheme.typography.titleMedium, color = PureWhite)
            }
            SectionBadge(
                label = if (isBackgroundActive) "Attivo in Background" else "Spento",
                accent = if (isBackgroundActive) EmeraldVerified else AmberForecast
            )
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = "Permette ad AUREL di rispondere con il comando vocale \"Auriel\" / \"Aurel\" / \"Jarvis\", tenendo premuto il tasto di spegnimento o dal riquadro rapido anche ad app chiusa.",
            style = MaterialTheme.typography.bodyMedium,
            color = BrushedSilver
        )

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Servizio AUREL in background", style = MaterialTheme.typography.bodyLarge, color = PureWhite)
                Text("Notifica persistente con risposta vocale/testo immediata", style = MaterialTheme.typography.bodySmall, color = BrushedSilver)
            }
            Switch(
                checked = isBackgroundActive,
                onCheckedChange = { wantEnable ->
                    if (wantEnable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !capabilities.notificationsGranted) {
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else if (wantEnable && !capabilities.microphoneGranted) {
                        micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    } else {
                        onToggleBackground(wantEnable, wantEnable && capabilities.microphoneGranted)
                    }
                },
                colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBlack, checkedTrackColor = IceBlue),
                modifier = Modifier.testTag("toggle_always_on_switch")
            )
        }

        if (isBackgroundActive) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Ascolto \"Aurel / Jarvis\" in background", style = MaterialTheme.typography.bodyLarge, color = PureWhite)
                    Text("Cede automaticamente il microfono durante chiamate o altre app", style = MaterialTheme.typography.bodySmall, color = BrushedSilver)
                }
                Switch(
                    checked = wakeWordEnabled,
                    onCheckedChange = { enableWake ->
                        if (enableWake && !capabilities.microphoneGranted) {
                            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        } else {
                            onToggleBackground(true, enableWake)
                        }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBlack, checkedTrackColor = IceBlue),
                    modifier = Modifier.testTag("toggle_bg_wakeword_switch")
                )
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Autopilota silenzioso correlato", style = MaterialTheme.typography.bodyLarge, color = PureWhite)
                Text("Collega posta, agenda e file quando non è occupato", style = MaterialTheme.typography.bodySmall, color = BrushedSilver)
            }
            Switch(
                checked = autopilotEnabled,
                onCheckedChange = onToggleAutopilot,
                colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBlack, checkedTrackColor = IceBlue),
                modifier = Modifier.testTag("toggle_autopilot_switch")
            )
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    context.startActivity(
                        Intent(context, AurelOverlayActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        }
                    )
                },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Outlined.OpenInNew, contentDescription = null, tint = IceBlue, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Overlay Rapido", color = IceBlue)
            }

            OutlinedButton(
                onClick = { showAccessibilityDisclosure = true },
                modifier = Modifier
                    .weight(1f)
                    .testTag("enable_accessibility_button")
            ) {
                Icon(Icons.Outlined.AccessibilityNew, contentDescription = null, tint = if (capabilities.accessibilityActive) EmeraldVerified else IceBlue, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    if (capabilities.accessibilityActive) "Accessibilità OK" else "Controllo Schermo",
                    color = if (capabilities.accessibilityActive) EmeraldVerified else IceBlue
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        Text("AUTORIZZAZIONI CONTROLLO SISTEMA", style = MaterialTheme.typography.labelSmall, color = IceBlue)
        Spacer(Modifier.height(6.dp))

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CapabilityChip(
                label = if (capabilities.contactsGranted && capabilities.callPhoneGranted) "Contatti & Chiamate OK" else "Autorizza Contatti & Chiamate",
                granted = capabilities.contactsGranted && capabilities.callPhoneGranted,
                onClick = {
                    contactsAndCallLauncher.launch(
                        arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE)
                    )
                }
            )
            CapabilityChip(
                label = if (capabilities.writeSettingsGranted) "Luminosità OK" else "Permesso Luminosità",
                granted = capabilities.writeSettingsGranted,
                onClick = {
                    val i = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                    context.startActivity(i)
                }
            )
            CapabilityChip(
                label = if (capabilities.dndPolicyGranted) "Non Disturbare OK" else "Permesso Non Disturbare",
                granted = capabilities.dndPolicyGranted,
                onClick = {
                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                }
            )
            CapabilityChip(
                label = if (capabilities.defaultAssistantActive) "Tasto Spegnimento OK" else "Attiva Tasto Spegnimento",
                granted = capabilities.defaultAssistantActive,
                onClick = {
                    val intent = com.example.control.DeviceControlManager.createDigitalAssistantSetupIntent(context)
                    runCatching { assistantRoleLauncher.launch(intent) }
                        .onFailure {
                            runCatching { context.startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }
                        }
                },
                modifier = Modifier.testTag("default_assistant_setup_button")
            )
            CapabilityChip(
                label = if (capabilities.notificationListenerActive) "Email & Messaggi OK" else "Lettura Email & Messaggi",
                granted = capabilities.notificationListenerActive,
                onClick = {
                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
            )
            CapabilityChip(
                label = if (capabilities.batteryOptimizationIgnored) "Batteria Libera OK" else "Ignora Risparmio Batteria",
                granted = capabilities.batteryOptimizationIgnored,
                onClick = {
                    val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                    context.startActivity(i)
                }
            )
        }
    }

    if (showAccessibilityDisclosure) {
        AlertDialog(
            onDismissRequest = { showAccessibilityDisclosure = false },
            containerColor = SurfaceElevated,
            titleContentColor = PureWhite,
            textContentColor = BrushedSilver,
            title = { Text("Controllo Dispositivo (Accessibilità)") },
            text = {
                Text(
                    "Attivando \"AUREL Controllo Dispositivo\" nelle Impostazioni di Accessibilità di Android, autorizzi esplicitamente AUREL a eseguire su tuo comando vocale:\n\n" +
                        "• Navigazione di sistema (Home, Indietro, App Recenti, Notifiche, Blocco Schermo, Screenshot)\n" +
                        "• Scorrimento e tocco di pulsanti nelle app aperte\n" +
                        "• Inserimento testo nei campi selezionati e lettura dello schermo corrente\n\n" +
                        "Nessuna azione viene eseguita senza un tuo comando diretto."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showAccessibilityDisclosure = false
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IceBlue, contentColor = ObsidianBlack)
                ) {
                    Text("Apri Impostazioni")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAccessibilityDisclosure = false }) {
                    Text("Annulla", color = BrushedSilver)
                }
            }
        )
    }
}

@Composable
private fun CapabilityChip(
    label: String,
    granted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    AssistChip(
        onClick = onClick,
        modifier = modifier,
        label = { Text(label) },
        leadingIcon = {
            Icon(
                imageVector = if (granted) Icons.Outlined.CheckCircle else Icons.Outlined.Tune,
                contentDescription = null,
                tint = if (granted) EmeraldVerified else IceBlue,
                modifier = Modifier.size(16.dp)
            )
        },
        colors = AssistChipDefaults.assistChipColors(
            containerColor = SurfaceElevated,
            labelColor = if (granted) EmeraldVerified else PureWhite
        )
    )
}
