package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Hearing
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.model.AgendaItem
import com.example.model.ButlerCoreState
import com.example.model.ButlerProfile
import com.example.model.ButlerVisualStage
import com.example.model.ConversationMessage
import com.example.model.MarketSnapshot
import com.example.model.MorningBriefing
import com.example.model.NewsArticle
import com.example.model.WeatherSnapshot
import com.example.ui.components.AurelCoreOrb
import com.example.ui.components.AurelDynamicIsland
import com.example.ui.components.AurelVisualStagePanel
import com.example.ui.components.GlassPanel
import com.example.ui.theme.BrushedSilver
import com.example.ui.theme.ChampagneBright
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.DeepAnthracite
import com.example.ui.theme.EmeraldVerified
import com.example.ui.theme.GlassBorderIce
import com.example.ui.theme.GlassBorderLight
import com.example.ui.theme.ImperialGold
import com.example.ui.theme.MutedSilver
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SurfaceGlass
import com.example.ui.theme.WarmAmberGold
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun AurelCoreScreen(
    profile: ButlerProfile?,
    coreState: ButlerCoreState,
    audioLevel: Float,
    partialTranscript: String,
    voiceError: String?,
    weather: WeatherSnapshot?,
    news: List<NewsArticle>,
    markets: MarketSnapshot?,
    agendaItems: List<AgendaItem>,
    conversations: List<ConversationMessage>,
    visualStage: ButlerVisualStage,
    morningBriefing: MorningBriefing?,
    isOnline: Boolean,
    canReplaySpeech: Boolean,
    activeAiProvider: String = "Firebase AI Logic",
    markAgentActivity: String? = null,
    onMicClick: (Boolean) -> Unit,
    onInterruptClick: () -> Unit,
    onReplayClick: () -> Unit,
    onToggleWakeWord: (Boolean, Boolean) -> Unit,
    onSubmitTextQuery: (String) -> Unit,
    onGenerateBriefing: () -> Unit,
    onDismissVisualStage: () -> Unit,
    onOpenBriefingTab: () -> Unit,
    onOpenIdentitySettings: () -> Unit,
    onOpenFreeLlmConfig: () -> Unit = onOpenIdentitySettings,
    onSyncWeatherLocation: () -> Unit,
    onOpenMarkAiTab: () -> Unit = {},
    isBackgroundActive: Boolean = false,
    accessibilityActive: Boolean = false,
    onToggleBackground: (Boolean) -> Unit = {},
    proactiveSuggestions: List<com.example.model.ProactiveSuggestion> = emptyList(),
    pendingApprovalsCount: Int = 0,
    isRunningAutonomous: Boolean = false,
    onStopAllAutonomous: () -> Unit = {},
    onActOnSuggestion: (com.example.model.ProactiveSuggestion) -> Unit = {},
    onDismissSuggestion: (String) -> Unit = {},
    mediaConsentGranted: Boolean = true,
    onRequirePrivacyConsent: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showKeyboardInput by remember { mutableStateOf(false) }
    var textQuery by remember { mutableStateOf("") }

    val recordAudioLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onMicClick(true)
        }
    }

    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        if (perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        ) {
            onSyncWeatherLocation()
        }
    }

    fun hasAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    val alwaysOnAudioLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        onToggleBackground(true)
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (hasAudioPermission()) {
                onToggleBackground(true)
            } else {
                alwaysOnAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    val now = remember(weather?.fetchedAtEpochMs) { ZonedDateTime.now() }
    val timeText = now.format(DateTimeFormatter.ofPattern("HH:mm", Locale.ITALIAN))
    val dateText = now.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.ITALIAN))
        .replaceFirstChar { it.uppercase() }

    val greetingPrefix = when (now.hour) {
        in 5..12 -> "Buongiorno"
        in 13..17 -> "Buon pomeriggio"
        else -> "Buonasera"
    }
    val honorific = profile?.userHonorific ?: "signore"

    val lastAurelMessage = conversations.lastOrNull { it.role == "AUREL" }?.text
        ?: "$greetingPrefix, $honorific. Ho preparato il riepilogo della sua giornata. Tocchi la sfera per parlare con me."

    val waveWidthFraction by animateFloatAsState(
        targetValue = when (coreState) {
            ButlerCoreState.SPEAKING -> (0.42f + audioLevel * 0.52f).coerceIn(0.35f, 0.96f)
            ButlerCoreState.LISTENING -> (0.28f + audioLevel * 0.62f).coerceIn(0.25f, 0.94f)
            ButlerCoreState.THINKING -> 0.56f
            ButlerCoreState.EXECUTING -> 0.82f
            ButlerCoreState.ALARM_ACTIVE -> 0.90f
            else -> 0.18f
        },
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 300f),
        label = "captionWaveBar"
    )

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .widthIn(max = 700.dp)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Minimal JARVIS Top Status Pill
            item {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    AurelDynamicIsland(
                        coreState = coreState,
                        isOnline = isOnline,
                        activeAiProvider = activeAiProvider,
                        markAgentActivity = markAgentActivity,
                        onClick = if (!markAgentActivity.isNullOrBlank()) {
                            onOpenMarkAiTab
                        } else {
                            onOpenFreeLlmConfig
                        }
                    )
                }
            }

            // Minimal Champagne Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "$greetingPrefix, $honorific",
                            style = MaterialTheme.typography.headlineMedium,
                            color = PureWhite
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "$dateText • $timeText",
                            style = MaterialTheme.typography.labelMedium,
                            color = MutedSilver
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = SurfaceGlass.copy(alpha = 0.86f),
                            border = BorderStroke(1.dp, GlassBorderLight),
                            modifier = Modifier
                                .clickable {
                                    val fine = ContextCompat.checkSelfPermission(
                                        context, Manifest.permission.ACCESS_FINE_LOCATION
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (fine) onSyncWeatherLocation()
                                    else locationLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION
                                        )
                                    )
                                }
                                .testTag("weather_pill")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if ((weather?.weatherCode ?: 0) <= 2) Icons.Outlined.WbSunny else Icons.Outlined.Cloud,
                                    contentDescription = "Meteo attuale",
                                    tint = ChampagneGold,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = if (weather != null) {
                                        "${String.format(Locale.ITALIAN, "%.0f", weather.currentTempC)}° ${weather.cityName.substringBefore(",")}"
                                    } else {
                                        profile?.cityName ?: "Meteo"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = PureWhite
                                )
                            }
                        }

                        IconButton(
                            onClick = onOpenIdentitySettings,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("open_identity_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = "Identità e Impostazioni di Aurel",
                                tint = BrushedSilver
                            )
                        }
                    }
                }
            }

            // Centerpiece 3D OpenGL ES Golden Particle Orb + Cinematic Subtitle Caption
            item {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    AurelCoreOrb(
                        coreState = coreState,
                        audioLevel = audioLevel,
                        orbSize = 264.dp,
                        onClick = {
                            if (hasAudioPermission()) {
                                onMicClick(true)
                            } else {
                                recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    )
                    Spacer(Modifier.height(10.dp))

                    Text(
                        text = "AUREL",
                        style = MaterialTheme.typography.displayMedium.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 4.sp
                        ),
                        color = ChampagneBright
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Il tuo maggiordomo personale",
                        style = MaterialTheme.typography.titleMedium,
                        color = BrushedSilver
                    )
                    Spacer(Modifier.height(4.dp))

                    val statusPhrase = when {
                        coreState == ButlerCoreState.LISTENING && partialTranscript.isNotBlank() ->
                            "«$partialTranscript»"
                        coreState == ButlerCoreState.LISTENING ->
                            "In ascolto..."
                        coreState == ButlerCoreState.THINKING ->
                            "Elaboro e verifico le fonti..."
                        coreState == ButlerCoreState.EXECUTING ->
                            "Esecuzione autonoma in corso..."
                        coreState == ButlerCoreState.SPEAKING ->
                            "In risposta vocale..."
                        coreState == ButlerCoreState.ALARM_ACTIVE ->
                            "Sveglia mattutina attiva"
                        else -> "\"Al tuo servizio\""
                    }
                    Text(
                        text = statusPhrase,
                        style = MaterialTheme.typography.labelMedium,
                        color = when (coreState) {
                            ButlerCoreState.EXECUTING -> ChampagneBright
                            ButlerCoreState.LISTENING -> WarmAmberGold
                            ButlerCoreState.THINKING -> ImperialGold
                            else -> ChampagneGold
                        },
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(12.dp))

                    // Video-inspired minimal glowing subtitle stage on deep black
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(waveWidthFraction)
                                .height(1.5.dp)
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(
                                            androidx.compose.ui.graphics.Color.Transparent,
                                            ChampagneGold,
                                            ChampagneBright,
                                            ChampagneGold,
                                            androidx.compose.ui.graphics.Color.Transparent
                                        )
                                    )
                                )
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = if (coreState == ButlerCoreState.LISTENING && partialTranscript.isNotBlank()) {
                                partialTranscript
                            } else {
                                lastAurelMessage
                            },
                            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 23.sp),
                            color = PureWhite,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Spacer(Modifier.height(14.dp))
                    Surface(
                        shape = CircleShape,
                        color = SurfaceGlass.copy(alpha = 0.88f),
                        border = BorderStroke(
                            1.dp,
                            if (isBackgroundActive) EmeraldVerified.copy(alpha = 0.55f) else GlassBorderLight
                        ),
                        modifier = Modifier
                            .clickable {
                                if (!isBackgroundActive) {
                                    val notifOk = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                                        ContextCompat.checkSelfPermission(
                                            context, Manifest.permission.POST_NOTIFICATIONS
                                        ) == PackageManager.PERMISSION_GRANTED
                                    if (!notifOk) {
                                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else if (!hasAudioPermission()) {
                                        alwaysOnAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    } else {
                                        onToggleBackground(true)
                                    }
                                } else {
                                    onToggleBackground(false)
                                }
                            }
                            .testTag("always_on_quick_pill")
                    ) {
                        Text(
                            text = when {
                                isBackgroundActive && profile?.wakeWordEnabled == true ->
                                    "Sempre Attivo: ON • Dica \"${profile.wakeWord.ifBlank { "Aurel" }}\" ad app chiusa"
                                isBackgroundActive && accessibilityActive ->
                                    "Sempre Attivo: ON • Controllo Completo Attivo"
                                isBackgroundActive ->
                                    "Sempre Attivo: ON (Tocca per gestire)"
                                else ->
                                    "Sempre Attivo: OFF • Tocca per attivare \"Aurel\" ad app chiusa"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isBackgroundActive) EmeraldVerified else ChampagneGold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }

                    val aiNeedsFreeLlm = activeAiProvider.contains("da configurare", ignoreCase = true) ||
                        activeAiProvider.contains("non disponibile", ignoreCase = true)
                    val isUsingFreeLlm = activeAiProvider.startsWith("FreeLLMAPI", ignoreCase = true) && !aiNeedsFreeLlm
                    if (!isUsingFreeLlm) {
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            shape = CircleShape,
                            color = SurfaceGlass.copy(alpha = 0.88f),
                            border = BorderStroke(
                                1.dp,
                                (if (aiNeedsFreeLlm) WarmAmberGold else ChampagneGold).copy(alpha = 0.65f)
                            ),
                            modifier = Modifier
                                .clickable(onClick = onOpenFreeLlmConfig)
                                .testTag("connect_freellmapi_pill")
                        ) {
                            Text(
                                text = if (aiNeedsFreeLlm) {
                                    "FreeLLMAPI da configurare • Tocca qui per attivare in app"
                                } else {
                                    "Configura FreeLLMAPI in App • Gemini Fallback attivo"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (aiNeedsFreeLlm) WarmAmberGold else ChampagneGold,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }

                    if (voiceError != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = voiceError,
                            style = MaterialTheme.typography.bodyMedium,
                            color = CoralAlert,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            // Dynamic Multimedia Visual Companion Stage
            item {
                AurelVisualStagePanel(
                    stage = visualStage,
                    weather = weather,
                    markets = markets,
                    agendaItems = agendaItems,
                    morningBriefing = morningBriefing,
                    onDismiss = onDismissVisualStage,
                    onOpenBriefingTab = onOpenBriefingTab,
                    mediaConsentGranted = mediaConsentGranted,
                    onRequirePrivacyConsent = onRequirePrivacyConsent
                )
            }

            if (pendingApprovalsCount > 0 || isRunningAutonomous || proactiveSuggestions.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isRunningAutonomous) {
                            GlassPanel(highlighted = true) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "Agente autonomo al lavoro",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = ChampagneBright
                                    )
                                    Text(
                                        "ARRESTA",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = CoralAlert,
                                        modifier = Modifier
                                            .clickable(onClick = onStopAllAutonomous)
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                            .testTag("core_kill_switch")
                                    )
                                }
                            }
                        }

                        if (pendingApprovalsCount > 0) {
                            GlassPanel(
                                onClick = onOpenBriefingTab,
                                highlighted = true,
                                modifier = Modifier.testTag("core_pending_approvals_card")
                            ) {
                                Text(
                                    text = "$pendingApprovalsCount azioni richiedono la sua approvazione",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = WarmAmberGold
                                )
                                Text(
                                    text = "Tocchi per verificare e autorizzare prima dell'esecuzione.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = BrushedSilver
                                )
                            }
                        }

                        proactiveSuggestions.firstOrNull()?.let { sug ->
                            GlassPanel(
                                onClick = { onActOnSuggestion(sug) },
                                modifier = Modifier.testTag("core_proactive_card")
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("PROATTIVITÀ AURIEL", style = MaterialTheme.typography.labelSmall, color = ChampagneGold)
                                    Text(
                                        "Ignora",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MutedSilver,
                                        modifier = Modifier.clickable { onDismissSuggestion(sug.id) }
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(sug.title, style = MaterialTheme.typography.titleMedium, color = PureWhite)
                                Text(sug.message, style = MaterialTheme.typography.bodySmall, color = BrushedSilver, maxLines = 2)
                            }
                        }
                    }
                }
            }

            // Quick Action Voice Prompts + Morning Briefing CTA
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    GlassPanel(
                        onClick = onGenerateBriefing,
                        highlighted = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quick_briefing_card")
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Outlined.AutoAwesome,
                                contentDescription = null,
                                tint = ChampagneGold,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Briefing Mattutino", style = MaterialTheme.typography.titleMedium, color = PureWhite)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Genera e ascolta la rassegna in 12 punti",
                            style = MaterialTheme.typography.bodyMedium,
                            color = BrushedSilver,
                            maxLines = 2
                        )
                    }

                    GlassPanel(
                        onClick = { onSubmitTextQuery("Che cosa è successo oggi nel mondo?") },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quick_news_card")
                    ) {
                        Text("Notizie Oggi", style = MaterialTheme.typography.titleMedium, color = PureWhite)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = news.firstOrNull()?.title ?: "Chiedi il riepilogo delle notizie reali",
                            style = MaterialTheme.typography.bodyMedium,
                            color = BrushedSilver,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // MARK AI Quick Operations Bridge Card + Agenda Glance
            item {
                val pendingCount = agendaItems.count { !it.completed }
                val nextAgenda = agendaItems.firstOrNull { !it.completed }
                GlassPanel(
                    onClick = onOpenMarkAiTab,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Outlined.Hub,
                                contentDescription = null,
                                tint = ImperialGold,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "MARK AI • AGENTE COMMERCIALE",
                                style = MaterialTheme.typography.labelMedium,
                                color = ChampagneGold
                            )
                        }
                        Text(
                            text = "Apri CRM →",
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedSilver
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (!markAgentActivity.isNullOrBlank()) {
                            "Stato operativo: $markAgentActivity"
                        } else {
                            "Ricerca brand, sponsor, offerte commerciali e pipeline trattative autonome."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = BrushedSilver
                    )
                }

                Spacer(Modifier.height(12.dp))

                GlassPanel(
                    onClick = onOpenBriefingTab,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "IMPEGNI IN AGENDA ($pendingCount)",
                            style = MaterialTheme.typography.labelMedium,
                            color = ChampagneGold
                        )
                        Text(
                            text = "Apri Dashboard →",
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedSilver
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = nextAgenda?.title ?: "Nessun appuntamento o promemoria in sospeso.",
                        style = MaterialTheme.typography.titleMedium,
                        color = PureWhite
                    )
                }
            }
        }

        // Persistent Champagne-Gold Glass Voice Control Dock
        Surface(
            modifier = Modifier
                .widthIn(max = 700.dp)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            shape = RoundedCornerShape(30.dp),
            color = DeepAnthracite.copy(alpha = 0.94f),
            border = BorderStroke(1.dp, GlassBorderIce)
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                AnimatedVisibility(visible = showKeyboardInput) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = textQuery,
                            onValueChange = { textQuery = it },
                            placeholder = { Text("Scrivi una richiesta ad Aurel...", color = MutedSilver) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = ChampagneGold,
                                unfocusedBorderColor = GlassBorderLight,
                                focusedTextColor = PureWhite,
                                unfocusedTextColor = PureWhite
                            ),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("aurel_text_input")
                        )
                        FilledIconButton(
                            onClick = {
                                if (textQuery.isNotBlank()) {
                                    onSubmitTextQuery(textQuery)
                                    textQuery = ""
                                    showKeyboardInput = false
                                }
                            },
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = ChampagneGold,
                                contentColor = ObsidianBlack
                            ),
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("send_text_button")
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "Invia ad Aurel")
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            val current = profile?.wakeWordEnabled == true
                            if (!current && !hasAudioPermission()) {
                                recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            } else {
                                onToggleWakeWord(!current, hasAudioPermission())
                            }
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("wake_word_toggle")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Hearing,
                            contentDescription = "Attiva parola di risveglio Aurel",
                            tint = if (profile?.wakeWordEnabled == true) EmeraldVerified else MutedSilver
                        )
                    }

                    IconButton(
                        onClick = onReplayClick,
                        enabled = canReplaySpeech,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("replay_speech_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Replay,
                            contentDescription = "Riprendi o riascolta risposta",
                            tint = if (canReplaySpeech) BrushedSilver else MutedSilver.copy(alpha = 0.4f)
                        )
                    }

                    FilledIconButton(
                        onClick = {
                            if (coreState == ButlerCoreState.SPEAKING || coreState == ButlerCoreState.ALARM_ACTIVE) {
                                onInterruptClick()
                            } else if (hasAudioPermission()) {
                                onMicClick(true)
                            } else {
                                recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = when (coreState) {
                                ButlerCoreState.LISTENING -> WarmAmberGold
                                ButlerCoreState.EXECUTING -> ImperialGold
                                ButlerCoreState.SPEAKING, ButlerCoreState.ALARM_ACTIVE -> CoralAlert
                                else -> ChampagneGold
                            },
                            contentColor = ObsidianBlack
                        ),
                        modifier = Modifier
                            .size(58.dp)
                            .testTag("mic_button")
                    ) {
                        Icon(
                            imageVector = if (coreState == ButlerCoreState.SPEAKING || coreState == ButlerCoreState.ALARM_ACTIVE) {
                                Icons.Filled.Stop
                            } else {
                                Icons.Filled.Mic
                            },
                            contentDescription = "Attiva o interrompi ascolto vocale di Aurel",
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    IconButton(
                        onClick = { showKeyboardInput = !showKeyboardInput },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("toggle_keyboard_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Keyboard,
                            contentDescription = "Scrivi ad Aurel",
                            tint = if (showKeyboardInput) ChampagneGold else BrushedSilver
                        )
                    }

                    Text(
                        text = profile?.voiceGender?.let { if (it == "FEMALE") "F" else "M" } ?: "M",
                        style = MaterialTheme.typography.labelMedium,
                        color = ChampagneGold,
                        modifier = Modifier
                            .padding(horizontal = 10.dp)
                            .clickable(onClick = onOpenIdentitySettings)
                    )
                }
            }
        }
    }
}
