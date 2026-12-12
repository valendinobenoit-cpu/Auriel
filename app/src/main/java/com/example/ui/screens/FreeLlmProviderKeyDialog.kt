package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.ai.FreeLlmConfig
import com.example.ai.FreeLlmProviderCatalog
import com.example.ai.InAppFreeLlmProvider
import com.example.ui.theme.BrushedSilver
import com.example.ui.theme.EmeraldVerified
import com.example.ui.theme.IceBlue
import com.example.ui.theme.MutedSilver
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SurfaceElevated

@Composable
fun AddOrEditProviderKeyDialog(
    editingProvider: InAppFreeLlmProvider?,
    onDismiss: () -> Unit,
    onSaveAndTest: (presetId: String, name: String, baseUrl: String, apiKey: String, modelId: String) -> Unit,
    initialPresetId: String = "mistral"
) {
    val quickPresets = remember {
        listOf("mistral", "groq", "cerebras", "gemini_openai", "openrouter", "deepseek", "github", "custom")
            .mapNotNull { FreeLlmProviderCatalog.findById(it) }
    }
    val initialPreset = remember(initialPresetId) {
        FreeLlmProviderCatalog.findById(initialPresetId) ?: FreeLlmProviderCatalog.findById("mistral")
    }
    var selectedPresetId by remember(editingProvider, initialPresetId) {
        mutableStateOf(editingProvider?.presetId ?: initialPreset?.id ?: "mistral")
    }
    var providerName by remember(editingProvider, initialPresetId) {
        mutableStateOf(editingProvider?.name ?: initialPreset?.name ?: "Mistral AI")
    }
    var baseUrl by remember(editingProvider, initialPresetId) {
        mutableStateOf(
            editingProvider?.baseUrl ?: initialPreset?.baseUrl.orEmpty()
        )
    }
    var apiKey by remember(editingProvider) {
        mutableStateOf(editingProvider?.apiKey.orEmpty())
    }
    var modelId by remember(editingProvider, initialPresetId) {
        mutableStateOf(
            editingProvider?.modelId ?: initialPreset?.defaultModel.orEmpty()
        )
    }
    var showKey by remember { mutableStateOf(false) }

    val selectedPreset = remember(selectedPresetId) {
        FreeLlmProviderCatalog.findById(selectedPresetId)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceElevated,
        titleContentColor = PureWhite,
        textContentColor = BrushedSilver,
        title = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Key, contentDescription = null, tint = IceBlue)
                Text(
                    text = if (editingProvider != null) {
                        "Chiave API • ${editingProvider.name}"
                    } else if (selectedPresetId == "mistral") {
                        "Configura API Mistral AI"
                    } else {
                        "Aggiungi Chiave AI"
                    }
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (editingProvider == null) {
                    Text(
                        text = "Scegli un provider (consigliato: Mistral AI per risposte immediate):",
                        style = MaterialTheme.typography.labelSmall,
                        color = IceBlue
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        quickPresets.forEach { preset ->
                            FilterChip(
                                selected = selectedPresetId == preset.id,
                                onClick = {
                                    selectedPresetId = preset.id
                                    providerName = preset.name
                                    baseUrl = preset.baseUrl
                                    modelId = preset.defaultModel
                                },
                                label = { Text(preset.name) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = EmeraldVerified,
                                    selectedLabelColor = ObsidianBlack,
                                    containerColor = ObsidianBlack,
                                    labelColor = BrushedSilver
                                )
                            )
                        }
                    }
                }
                if (selectedPreset != null) {
                    Text(
                        text = selectedPreset.hintIt,
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedSilver
                    )
                }
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = {
                        Text(
                            if (selectedPresetId == "mistral") "API Key Mistral (da console.mistral.ai)"
                            else "API Key (es. chiave Mistral, gsk_..., AIza...)"
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                imageVector = if (showKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = if (showKey) "Nascondi chiave" else "Mostra chiave",
                                tint = BrushedSilver
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("provider_api_key_input")
                )
                OutlinedTextField(
                    value = modelId,
                    onValueChange = { modelId = it },
                    label = { Text("Modello (opzionale)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (selectedPresetId == "custom" || editingProvider == null) {
                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it },
                        label = { Text("Endpoint URL (/v1)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSaveAndTest(selectedPresetId, providerName, baseUrl, apiKey, modelId)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = EmeraldVerified,
                    contentColor = ObsidianBlack
                ),
                modifier = Modifier.testTag("confirm_provider_key_button")
            ) {
                Text("Salva & Attiva Subito")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Annulla", color = BrushedSilver)
            }
        }
    )
}

@Composable
fun ExternalFreeLlmGatewayForm(
    initial: FreeLlmConfig,
    onSave: (FreeLlmConfig) -> Unit,
    onTest: (String, String) -> Unit,
    onAutoDiscover: (String) -> Unit
) {
    var baseUrl by remember { mutableStateOf(initial.baseUrl) }
    var apiKey by remember { mutableStateOf(initial.apiKey) }
    var modelId by remember { mutableStateOf(initial.modelId) }
    var showKey by remember { mutableStateOf(false) }

    LaunchedEffect(initial) {
        if (baseUrl.isEmpty() && initial.baseUrl.isNotEmpty()) baseUrl = initial.baseUrl
        if (apiKey.isEmpty() && initial.apiKey.isNotEmpty()) apiKey = initial.apiKey
        if (modelId == "auto" && initial.modelId.isNotBlank()) modelId = initial.modelId
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Opzionale: collega un server FreeLLMAPI su Termux (127.0.0.1:3001) o su PC/Cloud.",
            style = MaterialTheme.typography.labelSmall,
            color = MutedSilver
        )
        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it },
            label = { Text("URL Gateway FreeLLMAPI (es. http://127.0.0.1:3001/v1)") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("external_freellm_url_input")
        )
        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it },
            label = { Text("Token Gateway (opzionale su rete locale)") },
            singleLine = true,
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showKey = !showKey }) {
                    Icon(
                        imageVector = if (showKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = if (showKey) "Nascondi token" else "Mostra token",
                        tint = BrushedSilver
                    )
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = modelId,
            onValueChange = { modelId = it },
            label = { Text("Modello Gateway (default: auto)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { onAutoDiscover(apiKey) },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Outlined.Radar, contentDescription = null, tint = IceBlue, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Rileva :3001", color = IceBlue)
            }
            OutlinedButton(
                onClick = { onTest(baseUrl, apiKey) },
                modifier = Modifier.weight(1f)
            ) {
                Text("Testa URL", color = EmeraldVerified)
            }
        }
        Button(
            onClick = {
                onSave(
                    initial.copy(
                        baseUrl = baseUrl.trim(),
                        apiKey = apiKey.trim(),
                        modelId = modelId.trim().ifBlank { "auto" }
                    )
                )
            },
            colors = ButtonDefaults.buttonColors(containerColor = IceBlue, contentColor = ObsidianBlack),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("save_external_freellm_button")
        ) {
            Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Salva Gateway Esterno")
        }
    }
}
