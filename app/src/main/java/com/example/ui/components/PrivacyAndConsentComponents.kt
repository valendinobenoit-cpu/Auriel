package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GppGood
import androidx.compose.material.icons.outlined.Policy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ai.PrivacyConsentConfig
import com.example.ui.theme.AmberForecast
import com.example.ui.theme.BrushedSilver
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.DeepAnthracite
import com.example.ui.theme.EmeraldVerified
import com.example.ui.theme.GlassBorderIce
import com.example.ui.theme.IceBlue
import com.example.ui.theme.MutedSilver
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SurfaceElevated

@Composable
fun PrivacyConsentBanner(
    currentConfig: PrivacyConsentConfig,
    onAcceptAll: () -> Unit,
    onRejectAll: () -> Unit,
    onSaveCustom: (externalServices: Boolean, mediaEmbeds: Boolean, analytics: Boolean) -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showCustomize by remember { mutableStateOf(false) }
    var externalServices by remember(currentConfig) {
        mutableStateOf(currentConfig.externalServicesConsent)
    }
    var mediaEmbeds by remember(currentConfig) {
        mutableStateOf(currentConfig.mediaEmbedsConsent)
    }
    var analytics by remember(currentConfig) {
        mutableStateOf(currentConfig.analyticsConsent)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("privacy_consent_banner"),
        shape = RoundedCornerShape(22.dp),
        color = DeepAnthracite.copy(alpha = 0.98f),
        border = BorderStroke(1.dp, GlassBorderIce),
        shadowElevation = 12.dp
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = Icons.Outlined.GppGood,
                        contentDescription = null,
                        tint = ChampagneGold,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Consenso Privacy & Servizi Esterni",
                        style = MaterialTheme.typography.titleMedium,
                        color = PureWhite
                    )
                }
                TextButton(
                    onClick = onOpenPrivacyPolicy,
                    modifier = Modifier.testTag("consent_privacy_policy_button")
                ) {
                    Text("Privacy Policy", color = IceBlue)
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = "AUREL utilizza font salvati localmente (nessuna richiesta a Google Fonts) e disattiva Google Analytics di default. Prima di caricare meteo, notizie RSS, mercati, immagini Wikipedia o contenuti esterni (inclusi link YouTube), puoi scegliere liberamente se accettare o rifiutare.",
                style = MaterialTheme.typography.bodyMedium,
                color = BrushedSilver
            )

            if (showCustomize) {
                Spacer(Modifier.height(10.dp))
                ConsentSwitchRow(
                    title = "Servizi esterni informativi",
                    subtitle = "Open-Meteo, RSS ANSA/BBC, BCE Frankfurter, CoinGecko",
                    checked = externalServices,
                    onCheckedChange = { externalServices = it }
                )
                ConsentSwitchRow(
                    title = "Media & collegamenti esterni (YouTube/Wikipedia)",
                    subtitle = "Anteprime Wikimedia e apertura link YouTube/siti esterni",
                    checked = mediaEmbeds,
                    onCheckedChange = { mediaEmbeds = it }
                )
                ConsentSwitchRow(
                    title = "Analitica / telemetria di sessione",
                    subtitle = "Google Analytics disattivato di default prima del consenso",
                    checked = analytics,
                    onCheckedChange = { analytics = it }
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onRejectAll,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("consent_reject_all_button")
                ) {
                    Text("Rifiuta", color = PureWhite)
                }
                if (showCustomize) {
                    Button(
                        onClick = { onSaveCustom(externalServices, mediaEmbeds, analytics) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = IceBlue,
                            contentColor = ObsidianBlack
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("consent_save_custom_button")
                    ) {
                        Text("Salva Scelte")
                    }
                } else {
                    OutlinedButton(
                        onClick = { showCustomize = true },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("consent_customize_button")
                    ) {
                        Text("Personalizza", color = IceBlue)
                    }
                }
                Button(
                    onClick = onAcceptAll,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EmeraldVerified,
                        contentColor = ObsidianBlack
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("consent_accept_all_button")
                ) {
                    Text("Accetta")
                }
            }
        }
    }
}

@Composable
private fun ConsentSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = PureWhite)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MutedSilver)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianBlack,
                checkedTrackColor = IceBlue
            )
        )
    }
}

@Composable
fun PrivacyPolicyDialog(
    privacyConfig: PrivacyConsentConfig,
    onReopenBanner: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceElevated,
        titleContentColor = PureWhite,
        textContentColor = BrushedSilver,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Policy, contentDescription = null, tint = IceBlue)
                Spacer(Modifier.width(8.dp))
                Text("Informativa Privacy (GDPR)")
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PolicySection(
                    heading = "1. Titolare del Trattamento, Partita IVA e Contatti",
                    body = buildString {
                        val name = privacyConfig.dataControllerName.trim()
                        val addr = privacyConfig.dataControllerAddress.trim()
                        val email = privacyConfig.dataControllerEmail.trim()
                        val vat = privacyConfig.dataControllerVat.trim()
                        append("Titolare: ")
                        append(name.ifBlank { "Non ancora indicato (configurabile in Identità → Privacy & Dati Titolare)" })
                        append("\nSede / Indirizzo: ")
                        append(addr.ifBlank { "Non indicato" })
                        append("\nContatto / Email / PEC: ")
                        append(email.ifBlank { "Non indicato" })
                        append("\nPartita IVA: ")
                        when {
                            vat.isNotBlank() -> append(vat)
                            privacyConfig.isCommercialEntity -> append("Obbligatoria per uso commerciale — da inserire in Identità → Privacy")
                            else -> append("Non applicabile (utilizzo personale / privato non commerciale)")
                        }
                    }
                )
                HorizontalDivider(color = MutedSilver.copy(alpha = 0.25f))
                PolicySection(
                    heading = "2. Dati Trattati e Archiviazione Locale",
                    body = "Preferenze vocali, memoria contestuale, agenda, allarmi, contatti CRM e chiavi API FreeLLMAPI inserite dall'utente sono salvati esclusivamente in locale sul dispositivo tramite database cifrato di sistema Android (Room e DataStore). Nessuna chiave personale viene condivisa con terzi non autorizzati."
                )
                PolicySection(
                    heading = "3. Google Fonts (Zero Richieste Esterne)",
                    body = "I caratteri tipografici dell'app (Space Grotesk, Plus Jakarta Sans, JetBrains Mono) sono inclusi offline nel pacchetto dell'app. Non vengono inviate richieste ai server Google Fonts."
                )
                PolicySection(
                    heading = "4. Google Analytics e Tracciamento",
                    body = "La raccolta automatica di Google Analytics e dell'ID pubblicitario (AdID) è disattivata a livello di Manifest Android. Nessun dato analitico viene raccolto prima del consenso esplicito dell'utente."
                )
                PolicySection(
                    heading = "5. Cookie, Consenso e Servizi Esterni (Incluso YouTube)",
                    body = "L'app non utilizza WebView con cookie di profilazione di terze parti. I servizi esterni (Open-Meteo, RSS ANSA/BBC, BCE Frankfurter, CoinGecko, anteprime Wikipedia/Wikimedia ed eventuali collegamenti esterni YouTube o siti terzi) restano bloccati fino al consenso esplicito tramite il banner dedicato (Accetta / Rifiuta / Personalizza)."
                )
                PolicySection(
                    heading = "6. Intelligenza Artificiale (Solo FreeLLMAPI)",
                    body = "Quando l'utente invia un comando vocale o testuale, la richiesta viene elaborata esclusivamente tramite FreeLLMAPI (con i 49 provider precompilati o l'eventuale gateway locale :3001). Firebase AI Logic e App Check non sono utilizzati dall'app."
                )
                PolicySection(
                    heading = "7. Diritti dell'Interessato (Artt. 15–22 GDPR)",
                    body = "L'utente può in ogni momento accedere, modificare, esportare o cancellare memorie e impostazioni locali, oppure revocare o modificare il consenso Privacy dalla sezione Identità dell'app."
                )
                if (!privacyConfig.hasValidControllerDetails) {
                    Text(
                        text = "Nota legale: se distribuisci l'app pubblicamente o per attività commerciale, compila Nome/Ragione Sociale, Email di contatto e Partita IVA nella sezione Identità → Dati Titolare.",
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberForecast,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = IceBlue, contentColor = ObsidianBlack),
                modifier = Modifier.testTag("close_privacy_policy_button")
            ) {
                Text("Chiudi")
            }
        },
        dismissButton = {
            TextButton(onClick = {
                onDismiss()
                onReopenBanner()
            }) {
                Text("Gestisci Consensi", color = ChampagneGold)
            }
        }
    )
}

@Composable
private fun PolicySection(heading: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(heading, style = MaterialTheme.typography.titleSmall, color = PureWhite)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = BrushedSilver)
    }
}
