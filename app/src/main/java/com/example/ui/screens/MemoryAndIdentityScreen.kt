package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Policy
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ai.AiEngineMode
import com.example.ai.PrivacyConsentConfig
import com.example.control.DeviceCapabilitiesSnapshot
import com.example.model.ButlerMemory
import com.example.model.ButlerProfile
import com.example.model.MemoryCategory
import com.example.model.VoiceGender
import com.example.ui.components.DeviceControlAndBackgroundSection
import com.example.ui.components.GlassPanel
import com.example.ui.components.SectionBadge
import com.example.ui.theme.AmberForecast
import com.example.ui.theme.BrushedSilver
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.EmeraldVerified
import com.example.ui.theme.IceBlue
import com.example.ui.theme.MutedSilver
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SurfaceElevated

@Composable
fun MemoryAndIdentityScreen(
    profile: ButlerProfile?,
    memories: List<ButlerMemory>,
    isOnline: Boolean,
    speechSupported: Boolean,
    activeAiProvider: String = "Auto • Gemini AI Integrato",
    selectedEngineMode: AiEngineMode = AiEngineMode.AUTO,
    onSelectEngineMode: (AiEngineMode) -> Unit = {},
    onOpenFreeLlmConfig: () -> Unit = {},
    onUpdateProfile: (
        honorific: String,
        voiceGender: VoiceGender,
        continuousListening: Boolean,
        wakeWordEnabled: Boolean,
        wakeWord: String,
        cityName: String,
        interests: List<String>,
        externalPhoneProvider: String?,
        externalPhoneNumber: String?,
        memoryConsentGranted: Boolean
    ) -> Unit,
    onAddMemory: (MemoryCategory, String) -> Unit,
    onUpdateMemory: (String, MemoryCategory, String) -> Unit,
    onDeleteMemory: (String) -> Unit,
    capabilities: DeviceCapabilitiesSnapshot = DeviceCapabilitiesSnapshot(),
    isBackgroundActive: Boolean = false,
    onToggleBackground: (Boolean, Boolean) -> Unit = { _, _ -> },
    onRefreshCapabilities: () -> Unit = {},
    autopilotEnabled: Boolean = true,
    onToggleAutopilot: (Boolean) -> Unit = {},
    privacyConfig: PrivacyConsentConfig = PrivacyConsentConfig(),
    onUpdatePrivacyConfig: (PrivacyConsentConfig) -> Unit = {},
    onOpenPrivacyPolicy: () -> Unit = {},
    onOpenConsentBanner: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    var honorific by remember { mutableStateOf(profile?.userHonorific ?: "signore") }
    var voiceGender by remember { mutableStateOf(VoiceGender.fromRaw(profile?.voiceGender)) }
    var continuousListening by remember { mutableStateOf(profile?.continuousListening ?: false) }
    var wakeWordEnabled by remember { mutableStateOf(profile?.wakeWordEnabled ?: false) }
    var wakeWord by remember { mutableStateOf(profile?.wakeWord ?: "Aurel") }
    var cityName by remember { mutableStateOf(profile?.cityName ?: "Milano") }
    var interestsText by remember {
        mutableStateOf(profile?.interests?.joinToString(", ") ?: "Tecnologia e AI, Economia, Italia")
    }
    var phoneProvider by remember { mutableStateOf(profile?.externalPhoneProvider.orEmpty()) }
    var phoneNumber by remember { mutableStateOf(profile?.externalPhoneNumber.orEmpty()) }
    var memoryConsent by remember { mutableStateOf(profile?.memoryConsentGranted ?: true) }

    var showMemoryDialog by remember { mutableStateOf(false) }
    var editingMemory by remember { mutableStateOf<ButlerMemory?>(null) }
    var memorySearchQuery by remember { mutableStateOf("") }

    var controllerName by remember { mutableStateOf(privacyConfig.dataControllerName) }
    var controllerAddress by remember { mutableStateOf(privacyConfig.dataControllerAddress) }
    var controllerEmail by remember { mutableStateOf(privacyConfig.dataControllerEmail) }
    var controllerVat by remember { mutableStateOf(privacyConfig.dataControllerVat) }
    var isCommercialEntity by remember { mutableStateOf(privacyConfig.isCommercialEntity) }

    LaunchedEffect(privacyConfig) {
        if (controllerName.isEmpty() && privacyConfig.dataControllerName.isNotEmpty()) {
            controllerName = privacyConfig.dataControllerName
        }
        if (controllerAddress.isEmpty() && privacyConfig.dataControllerAddress.isNotEmpty()) {
            controllerAddress = privacyConfig.dataControllerAddress
        }
        if (controllerEmail.isEmpty() && privacyConfig.dataControllerEmail.isNotEmpty()) {
            controllerEmail = privacyConfig.dataControllerEmail
        }
        if (controllerVat.isEmpty() && privacyConfig.dataControllerVat.isNotEmpty()) {
            controllerVat = privacyConfig.dataControllerVat
        }
        isCommercialEntity = privacyConfig.isCommercialEntity
    }

    LaunchedEffect(profile) {
        if (profile != null) {
            honorific = profile.userHonorific
            voiceGender = VoiceGender.fromRaw(profile.voiceGender)
            continuousListening = profile.continuousListening
            wakeWordEnabled = profile.wakeWordEnabled
            wakeWord = profile.wakeWord
            cityName = profile.cityName
            interestsText = profile.interests.joinToString(", ")
            phoneProvider = profile.externalPhoneProvider.orEmpty()
            phoneNumber = profile.externalPhoneNumber.orEmpty()
            memoryConsent = profile.memoryConsentGranted
        }
    }

    val filteredMemories = remember(memories, memorySearchQuery) {
        val q = memorySearchQuery.trim()
        if (q.isEmpty()) memories
        else memories.filter {
            it.content.contains(q, ignoreCase = true) ||
                it.category.contains(q, ignoreCase = true)
        }
    }

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize()
                .testTag("identity_lazy_column"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Section 7: IDENTITÀ DEL MAGGIORDOMO
            item {
                Column {
                    Text(
                        text = "IDENTITÀ DEL MAGGIORDOMO",
                        style = MaterialTheme.typography.labelMedium,
                        color = IceBlue
                    )
                    Text(
                        text = "AUREL • Scheda Identificativa",
                        style = MaterialTheme.typography.headlineMedium,
                        color = PureWhite
                    )
                }
            }

            item {
                GlassPanel(highlighted = true) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Badge, contentDescription = null, tint = IceBlue)
                            Spacer(Modifier.width(8.dp))
                            Text("AUREL", style = MaterialTheme.typography.titleLarge, color = PureWhite)
                        }
                        SectionBadge(
                            label = if (isOnline) "Connessione Attiva" else "Offline",
                            accent = if (isOnline) EmeraldVerified else CoralAlert
                        )
                    }

                    Spacer(Modifier.height(12.dp))

                    IdentityRow("Numero Identificativo Univoco", profile?.butlerId?.ifBlank { "In assegnazione..." } ?: "In assegnazione...")
                    IdentityRow("Tipologia ID", "Identificativo assistente digitale (non numero telefonico)")
                    IdentityRow("Motore AI Attivo", "$activeAiProvider • Pronto all'uso")
                    IdentityRow("Stato Sistema", if (speechSupported) "Operativo • Riconoscimento Vocale Attivo" else "Operativo • Voce testuale")
                    IdentityRow("Lingua Principale", "Italiano (it-IT)")
                    IdentityRow("Voce Selezionata", "${voiceGender.labelIt} (${voiceGender.descriptionIt})")
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "MOTORE AI ATTIVO",
                        style = MaterialTheme.typography.labelSmall,
                        color = IceBlue
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AiEngineMode.entries.forEach { mode ->
                            FilterChip(
                                selected = selectedEngineMode == mode,
                                onClick = { onSelectEngineMode(mode) },
                                label = { Text(mode.labelIt) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = EmeraldVerified,
                                    selectedLabelColor = ObsidianBlack,
                                    containerColor = SurfaceElevated,
                                    labelColor = BrushedSilver
                                ),
                                modifier = Modifier.testTag("identity_ai_mode_${mode.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            item {
                DeviceControlAndBackgroundSection(
                    capabilities = capabilities,
                    isBackgroundActive = isBackgroundActive,
                    wakeWordEnabled = wakeWordEnabled,
                    onToggleBackground = onToggleBackground,
                    onRefreshCapabilities = onRefreshCapabilities,
                    autopilotEnabled = autopilotEnabled,
                    onToggleAutopilot = onToggleAutopilot
                )
            }

            // External Telephony Integration (Transparent & Non-Simulated)
            item {
                GlassPanel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Call, contentDescription = null, tint = IceBlue, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Integrazione Telefonica Esterna", style = MaterialTheme.typography.titleMedium, color = PureWhite)
                    }
                    Spacer(Modifier.height(6.dp))
                    val hasRealPhone = phoneProvider.isNotBlank() && phoneNumber.isNotBlank()
                    SectionBadge(
                        label = if (hasRealPhone) "Provider configurato: $phoneProvider" else "Provider esterno non collegato — nessuna chiamata simulata",
                        accent = if (hasRealPhone) EmeraldVerified else AmberForecast
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = phoneProvider,
                        onValueChange = { phoneProvider = it },
                        label = { Text("Provider esterno (es. Twilio / SIP / VoIP)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = phoneNumber,
                        onValueChange = { phoneNumber = it },
                        label = { Text("Numero telefonico reale collegato (es. +39...)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (phoneNumber.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${phoneNumber.trim()}"))
                                context.startActivity(dialIntent)
                            }
                        ) {
                            Text("Apri Dialer di Sistema", color = IceBlue)
                        }
                    }
                }
            }

            // Real Integrations Status (FreeLLMAPI, Weather, News, Markets, Calendar, Gmail)
            item {
                GlassPanel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Email, contentDescription = null, tint = IceBlue, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Connessioni & Integrazioni", style = MaterialTheme.typography.titleMedium, color = PureWhite)
                    }
                    Spacer(Modifier.height(8.dp))
                    IdentityRow("Motore AI", "$activeAiProvider (Attivo)")
                    IdentityRow("Meteo in tempo reale", "Collegato (Open-Meteo API)")
                    IdentityRow("Notizie & Fonti", "Collegato (ANSA & BBC RSS)")
                    IdentityRow("Mercati & Valute", "Collegato (BCE Frankfurter & CoinGecko)")
                    IdentityRow("Foto Autentiche", "Collegato (Wikipedia / Wikimedia REST)")
                    IdentityRow("Gmail API (OAuth)", "Non collegata — disponibile apertura client email")
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            val emailIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
                            context.startActivity(emailIntent)
                        }
                    ) {
                        Text("Client Email", color = BrushedSilver)
                    }
                }
            }

            // Personalization & Voice Preferences
            item {
                GlassPanel {
                    Text("Preferenze Personali & Voce", style = MaterialTheme.typography.titleMedium, color = PureWhite)
                    Spacer(Modifier.height(10.dp))

                    OutlinedTextField(
                        value = honorific,
                        onValueChange = { honorific = it },
                        label = { Text("Come desidera essere chiamato (es. signore, Marco)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = cityName,
                        onValueChange = { cityName = it },
                        label = { Text("Città predefinita per il meteo") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = interestsText,
                        onValueChange = { interestsText = it },
                        label = { Text("Interessi per il briefing (separati da virgola)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))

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

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Conversazione vocale continua", style = MaterialTheme.typography.bodyLarge, color = PureWhite)
                        Switch(
                            checked = continuousListening,
                            onCheckedChange = { continuousListening = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBlack, checkedTrackColor = IceBlue)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Attivazione parola di risveglio", style = MaterialTheme.typography.bodyLarge, color = PureWhite)
                        Switch(
                            checked = wakeWordEnabled,
                            onCheckedChange = { wakeWordEnabled = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBlack, checkedTrackColor = IceBlue)
                        )
                    }

                    if (wakeWordEnabled) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = wakeWord,
                            onValueChange = { wakeWord = it },
                            label = { Text("Parola di risveglio") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            val parsedInterests = interestsText.split(",").map { it.trim() }.filter { it.isNotBlank() }
                            onUpdateProfile(
                                honorific,
                                voiceGender,
                                continuousListening,
                                wakeWordEnabled,
                                wakeWord,
                                cityName,
                                parsedInterests,
                                phoneProvider.takeIf { it.isNotBlank() },
                                phoneNumber.takeIf { it.isNotBlank() },
                                memoryConsent
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = IceBlue, contentColor = ObsidianBlack),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("save_profile_button")
                    ) {
                        Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Salva Identità e Preferenze")
                    }
                }
            }

            // Section 9: MEMORIA INTELLIGENTE (Editable, Deletable, Consent-Gated)
            item {
                GlassPanel {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Psychology, contentDescription = null, tint = IceBlue, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Memoria Intelligente", style = MaterialTheme.typography.titleMedium, color = PureWhite)
                        }
                        IconButton(
                            onClick = {
                                editingMemory = null
                                showMemoryDialog = true
                            },
                            modifier = Modifier.testTag("add_memory_button")
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = "Aggiungi memoria", tint = IceBlue)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Consenso memorizzazione contestuale", style = MaterialTheme.typography.bodyLarge, color = PureWhite)
                            Text(
                                "Nessun dato sensibile viene salvato senza la sua autorizzazione.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = BrushedSilver
                            )
                        }
                        Switch(
                            checked = memoryConsent,
                            onCheckedChange = { memoryConsent = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBlack, checkedTrackColor = IceBlue)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = memorySearchQuery,
                        onValueChange = { memorySearchQuery = it },
                        label = { Text("Cerca nella memoria centrale...") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("memory_search_input")
                    )
                }
            }

            if (filteredMemories.isEmpty()) {
                item {
                    GlassPanel {
                        Text(
                            text = if (memories.isEmpty()) {
                                "La memoria di AUREL è attualmente vuota. Può aggiungere preferenze, progetti, decisioni o storico clienti manualmente o a voce."
                            } else {
                                "Nessuna memoria corrispondente alla ricerca \"$memorySearchQuery\"."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = BrushedSilver
                        )
                    }
                }
            } else {
                items(filteredMemories, key = { it.id }) { mem ->
                    GlassPanel {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                SectionBadge(
                                    label = MemoryCategory.fromRaw(mem.category).labelIt,
                                    accent = IceBlue
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(mem.content, style = MaterialTheme.typography.bodyLarge, color = PureWhite)
                            }
                            IconButton(
                                onClick = {
                                    editingMemory = mem
                                    showMemoryDialog = true
                                }
                            ) {
                                Icon(Icons.Outlined.Edit, contentDescription = "Modifica memoria", tint = BrushedSilver)
                            }
                            IconButton(onClick = { onDeleteMemory(mem.id) }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Cancella memoria", tint = CoralAlert)
                            }
                        }
                    }
                }
            }

            item {
                GlassPanel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Policy, contentDescription = null, tint = IceBlue, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Privacy Policy, Consenso & Dati Titolare", style = MaterialTheme.typography.titleMedium, color = PureWhite)
                    }
                    Spacer(Modifier.height(8.dp))
                    IdentityRow("Google Fonts", "Offline locale in app (nessuna richiesta a Google)")
                    IdentityRow(
                        "Google Analytics",
                        if (privacyConfig.analyticsConsent) "Consenso attivo (raccolta SDK disattivata da Manifest)"
                        else "Disattivato prima del consenso"
                    )
                    IdentityRow(
                        "YouTube & Servizi Esterni",
                        if (privacyConfig.externalServicesConsent && privacyConfig.mediaEmbedsConsent) {
                            "Autorizzati dall'utente"
                        } else {
                            "Bloccati prima del consenso"
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onOpenPrivacyPolicy,
                            modifier = Modifier.weight(1f).testTag("open_privacy_policy_button")
                        ) {
                            Text("Privacy Policy", color = IceBlue)
                        }
                        OutlinedButton(
                            onClick = onOpenConsentBanner,
                            modifier = Modifier.weight(1f).testTag("reopen_consent_banner_button")
                        ) {
                            Text("Banner Consenso", color = BrushedSilver)
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Servizi esterni (Meteo/RSS/Mercati)", style = MaterialTheme.typography.bodyMedium, color = PureWhite, modifier = Modifier.weight(1f))
                        Switch(
                            checked = privacyConfig.externalServicesConsent,
                            onCheckedChange = { enabled ->
                                onUpdatePrivacyConfig(
                                    privacyConfig.copy(
                                        consentDecided = true,
                                        externalServicesConsent = enabled,
                                        consentTimestampMs = System.currentTimeMillis()
                                    )
                                )
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBlack, checkedTrackColor = IceBlue)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Media & link esterni (YouTube/Wikipedia)", style = MaterialTheme.typography.bodyMedium, color = PureWhite, modifier = Modifier.weight(1f))
                        Switch(
                            checked = privacyConfig.mediaEmbedsConsent,
                            onCheckedChange = { enabled ->
                                onUpdatePrivacyConfig(
                                    privacyConfig.copy(
                                        consentDecided = true,
                                        mediaEmbedsConsent = enabled,
                                        consentTimestampMs = System.currentTimeMillis()
                                    )
                                )
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBlack, checkedTrackColor = IceBlue)
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    Text("TITOLARE DEL TRATTAMENTO, PARTITA IVA & CONTATTI", style = MaterialTheme.typography.labelSmall, color = IceBlue)
                    Spacer(Modifier.height(6.dp))
                    SectionBadge(
                        label = if (privacyConfig.hasValidControllerDetails) {
                            "Dati Titolare e Contatti completi"
                        } else {
                            "Compila Titolare e Contatti (P. IVA se uso commerciale)"
                        },
                        accent = if (privacyConfig.hasValidControllerDetails) EmeraldVerified else AmberForecast
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = controllerName,
                        onValueChange = { controllerName = it },
                        label = { Text("Titolare del trattamento (Nome o Ragione Sociale)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("controller_name_input")
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = controllerAddress,
                        onValueChange = { controllerAddress = it },
                        label = { Text("Indirizzo / Sede legale") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("controller_address_input")
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = controllerEmail,
                        onValueChange = { controllerEmail = it },
                        label = { Text("Contatto Privacy (Email o PEC)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("controller_email_input")
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Uso commerciale / pubblico (richiede P. IVA)", style = MaterialTheme.typography.bodyMedium, color = PureWhite, modifier = Modifier.weight(1f))
                        Switch(
                            checked = isCommercialEntity,
                            onCheckedChange = { isCommercialEntity = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBlack, checkedTrackColor = IceBlue)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = controllerVat,
                        onValueChange = { controllerVat = it },
                        label = { Text(if (isCommercialEntity) "Partita IVA (obbligatoria)" else "Partita IVA (opzionale per uso privato)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("controller_vat_input")
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            onUpdatePrivacyConfig(
                                privacyConfig.copy(
                                    dataControllerName = controllerName.trim(),
                                    dataControllerAddress = controllerAddress.trim(),
                                    dataControllerEmail = controllerEmail.trim(),
                                    dataControllerVat = controllerVat.trim(),
                                    isCommercialEntity = isCommercialEntity
                                )
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = IceBlue, contentColor = ObsidianBlack),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("save_controller_details_button")
                    ) {
                        Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Salva Dati Titolare & Privacy")
                    }
                }
            }

            item {
                GlassPanel {
                    IdentityRow(
                        label = "Archiviazione Dati",
                        value = "Locale sul dispositivo (nessun accesso Google richiesto)"
                    )
                }
            }
        }
    }

    if (showMemoryDialog) {
        MemoryEditorDialog(
            initial = editingMemory,
            onDismiss = { showMemoryDialog = false },
            onSave = { cat, content ->
                val existing = editingMemory
                if (existing == null) onAddMemory(cat, content)
                else onUpdateMemory(existing.id, cat, content)
                showMemoryDialog = false
            }
        )
    }
}

@Composable
private fun IdentityRow(label: String, value: String) {
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Text(label.uppercase(), style = MaterialTheme.typography.labelSmall, color = MutedSilver)
        Text(value, style = MaterialTheme.typography.bodyLarge, color = PureWhite)
    }
}

@Composable
private fun MemoryEditorDialog(
    initial: ButlerMemory?,
    onDismiss: () -> Unit,
    onSave: (MemoryCategory, String) -> Unit
) {
    var category by remember(initial) { mutableStateOf(MemoryCategory.fromRaw(initial?.category)) }
    var content by remember(initial) { mutableStateOf(initial?.content.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceElevated,
        titleContentColor = PureWhite,
        textContentColor = BrushedSilver,
        title = { Text(if (initial == null) "Nuova Memoria" else "Modifica Memoria") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MemoryCategory.entries.take(3).forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat.labelIt) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MemoryCategory.entries.drop(3).forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat.labelIt) }
                        )
                    }
                }
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("Informazione da ricordare") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (content.isNotBlank()) onSave(category, content)
                },
                colors = ButtonDefaults.buttonColors(containerColor = IceBlue, contentColor = ObsidianBlack)
            ) {
                Text("Salva")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Annulla", color = BrushedSilver)
            }
        }
    )
}
