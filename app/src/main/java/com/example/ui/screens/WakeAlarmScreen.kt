package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.alarm.ButlerAlarmScheduler
import com.example.model.VoiceGender
import com.example.model.WakeAlarm
import com.example.model.WakeMode
import com.example.ui.components.GlassPanel
import com.example.ui.components.SectionBadge
import com.example.ui.theme.AmberForecast
import com.example.ui.theme.BrushedSilver
import com.example.ui.theme.EmeraldVerified
import com.example.ui.theme.IceBlue
import com.example.ui.theme.MutedSilver
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SurfaceElevated
import java.util.Locale

private val WEEK_DAYS = listOf(
    "MON" to "Lun",
    "TUE" to "Mar",
    "WED" to "Mer",
    "THU" to "Gio",
    "FRI" to "Ven",
    "SAT" to "Sab",
    "SUN" to "Dom"
)

@Composable
fun WakeAlarmScreen(
    alarm: WakeAlarm?,
    scheduleStatus: ButlerAlarmScheduler.ScheduleStatus?,
    onSaveAlarm: (Int, Int, List<String>, Boolean, VoiceGender, Int, WakeMode, Boolean) -> Unit,
    onTestWakeNow: (Int, Int, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    var hour by remember(alarm?.id) { mutableIntStateOf(alarm?.hour ?: 7) }
    var minute by remember(alarm?.id) { mutableIntStateOf(alarm?.minute ?: 0) }
    var days by remember(alarm?.id) {
        mutableStateOf(alarm?.daysOfWeek ?: listOf("MON", "TUE", "WED", "THU", "FRI"))
    }
    var enabled by remember(alarm?.id) { mutableStateOf(alarm?.enabled ?: false) }
    var voiceGender by remember(alarm?.id) { mutableStateOf(VoiceGender.fromRaw(alarm?.voiceGender)) }
    var volumePercent by remember(alarm?.id) { mutableIntStateOf(alarm?.volumePercent ?: 85) }
    var wakeMode by remember(alarm?.id) { mutableStateOf(WakeMode.fromRaw(alarm?.wakeMode)) }
    var autoBriefing by remember(alarm?.id) { mutableStateOf(alarm?.autoBriefing ?: true) }

    LaunchedEffect(alarm) {
        if (alarm != null) {
            hour = alarm.hour
            minute = alarm.minute
            days = alarm.daysOfWeek
            enabled = alarm.enabled
            voiceGender = VoiceGender.fromRaw(alarm.voiceGender)
            volumePercent = alarm.volumePercent
            wakeMode = WakeMode.fromRaw(alarm.wakeMode)
            autoBriefing = alarm.autoBriefing
        }
    }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    val exactGranted = remember(scheduleStatus) {
        ButlerAlarmScheduler.canScheduleExactAlarms(context)
    }

    val notifGranted = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else true
    }

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column {
                    Text(
                        text = "RISVEGLIO INTELLIGENTE",
                        style = MaterialTheme.typography.labelMedium,
                        color = IceBlue
                    )
                    Text(
                        text = "La Sveglia del Maggiordomo",
                        style = MaterialTheme.typography.headlineMedium,
                        color = PureWhite
                    )
                }
            }

            // Main Time & Enable Card
            item {
                GlassPanel(highlighted = enabled) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = String.format(Locale.ITALIAN, "%02d:%02d", hour, minute),
                                style = MaterialTheme.typography.displayLarge,
                                color = PureWhite
                            )
                            Text(
                                text = if (enabled) "Sveglia programmata" else "Sveglia disattivata",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (enabled) EmeraldVerified else MutedSilver
                            )
                        }
                        Switch(
                            checked = enabled,
                            onCheckedChange = {
                                enabled = it
                                if (it && !notifGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = ObsidianBlack,
                                checkedTrackColor = IceBlue
                            ),
                            modifier = Modifier.testTag("alarm_enabled_switch")
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    // Refined Hour / Minute Steppers
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("ORA", style = MaterialTheme.typography.labelSmall, color = MutedSilver)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { hour = (hour + 23) % 24 }) {
                                    Text("−", style = MaterialTheme.typography.titleLarge, color = IceBlue)
                                }
                                Text(
                                    text = String.format(Locale.ITALIAN, "%02d", hour),
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = PureWhite
                                )
                                IconButton(onClick = { hour = (hour + 1) % 24 }) {
                                    Text("+", style = MaterialTheme.typography.titleLarge, color = IceBlue)
                                }
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("MINUTI", style = MaterialTheme.typography.labelSmall, color = MutedSilver)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { minute = (minute + 55) % 60 }) {
                                    Text("−", style = MaterialTheme.typography.titleLarge, color = IceBlue)
                                }
                                Text(
                                    text = String.format(Locale.ITALIAN, "%02d", minute),
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = PureWhite
                                )
                                IconButton(onClick = { minute = (minute + 5) % 60 }) {
                                    Text("+", style = MaterialTheme.typography.titleLarge, color = IceBlue)
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text("GIORNI DELLA SETTIMANA", style = MaterialTheme.typography.labelSmall, color = MutedSilver)
                    Spacer(Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        WEEK_DAYS.forEach { (code, shortLabel) ->
                            val selected = code in days
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    days = if (selected) days - code else days + code
                                },
                                label = { Text(shortLabel, style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = IceBlue,
                                    selectedLabelColor = ObsidianBlack,
                                    containerColor = SurfaceElevated,
                                    labelColor = BrushedSilver
                                )
                            )
                        }
                    }
                }
            }

            // Voice, Volume & Wake Mode Card
            item {
                GlassPanel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.RecordVoiceOver, contentDescription = null, tint = IceBlue, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Voce, Volume e Modalità", style = MaterialTheme.typography.titleMedium, color = PureWhite)
                    }
                    Spacer(Modifier.height(12.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VoiceGender.entries.forEach { vg ->
                            FilterChip(
                                selected = voiceGender == vg,
                                onClick = { voiceGender = vg },
                                label = { Text(vg.labelIt) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = IceBlue,
                                    selectedLabelColor = ObsidianBlack,
                                    containerColor = SurfaceElevated,
                                    labelColor = BrushedSilver
                                )
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text("Volume Voce: $volumePercent%", style = MaterialTheme.typography.bodyMedium, color = BrushedSilver)
                    Slider(
                        value = volumePercent.toFloat(),
                        onValueChange = { volumePercent = it.toInt() },
                        valueRange = 10f..100f,
                        colors = SliderDefaults.colors(
                            thumbColor = IceBlue,
                            activeTrackColor = IceBlue
                        )
                    )

                    Spacer(Modifier.height(10.dp))
                    Text("MODALITÀ DI RISVEGLIO", style = MaterialTheme.typography.labelSmall, color = MutedSilver)
                    Spacer(Modifier.height(6.dp))
                    WakeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = wakeMode == mode,
                            onClick = { wakeMode = mode },
                            label = { Text(mode.labelIt) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = IceBlue,
                                selectedLabelColor = ObsidianBlack,
                                containerColor = SurfaceElevated,
                                labelColor = BrushedSilver
                            ),
                            modifier = Modifier.padding(end = 6.dp)
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Briefing mattutino automatico", style = MaterialTheme.typography.titleMedium, color = PureWhite)
                            Text(
                                "Dopo il saluto delle ${String.format(Locale.ITALIAN, "%d:%02d", hour, minute)}, legge meteo, agenda e notizie.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = BrushedSilver
                            )
                        }
                        Switch(
                            checked = autoBriefing,
                            onCheckedChange = { autoBriefing = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBlack, checkedTrackColor = IceBlue)
                        )
                    }
                }
            }

            // Real OS Capabilities & Permissions Transparency Notice
            item {
                GlassPanel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (exactGranted && notifGranted) Icons.Outlined.NotificationsActive else Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = if (exactGranted && notifGranted) EmeraldVerified else AmberForecast,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Stato Reale del Sistema Operativo", style = MaterialTheme.typography.titleMedium, color = PureWhite)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionBadge(
                            label = if (exactGranted) "Sveglie esatte: Attive" else "Sveglie esatte: Limitate",
                            accent = if (exactGranted) EmeraldVerified else AmberForecast
                        )
                        SectionBadge(
                            label = if (notifGranted) "Notifiche: Consentite" else "Notifiche: Da consentire",
                            accent = if (notifGranted) EmeraldVerified else AmberForecast
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Android utilizza AlarmManager per attivare una notifica prioritaria all'orario impostato. Se l'app è completamente chiusa o il dispositivo ha restrizioni in background, il sistema mostra la notifica di risveglio per avviare subito la voce di AUREL.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = BrushedSilver
                    )
                    if (!exactGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
                            }
                        ) {
                            Text("Autorizza Sveglie Esatte in Android", color = IceBlue)
                        }
                    }
                }
            }

            // Save + Instant Test Actions
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            onSaveAlarm(
                                hour,
                                minute,
                                days,
                                enabled,
                                voiceGender,
                                volumePercent,
                                wakeMode,
                                autoBriefing
                            )
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = IceBlue,
                            contentColor = ObsidianBlack
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("save_alarm_button")
                    ) {
                        Icon(Icons.Outlined.Alarm, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Salva Sveglia")
                    }

                    OutlinedButton(
                        onClick = { onTestWakeNow(hour, minute, autoBriefing) },
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("test_alarm_button")
                    ) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, tint = IceBlue, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Prova Ora", color = IceBlue)
                    }
                }
            }
        }
    }
}
