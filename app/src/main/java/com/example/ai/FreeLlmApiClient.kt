package com.example.ai

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

val Context.integrationsDataStore: DataStore<Preferences> by preferencesDataStore(name = "aurel_mark_integrations")

enum class AiEngineMode(val labelIt: String) {
    AUTO("Auto (Gemini + FreeLLMAPI)"),
    GEMINI_ONLY("Gemini AI"),
    FREELMMAPI_ONLY("FreeLLMAPI (49 AI)");

    companion object {
        fun fromRaw(raw: String?): AiEngineMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: AUTO
    }
}

data class InAppFreeLlmProvider(
    val id: String,
    val presetId: String,
    val name: String,
    val baseUrl: String,
    val apiKey: String = "",
    val modelId: String = "auto",
    val enabled: Boolean = true,
    val lastConnectionOk: Boolean = false,
    val lastModels: List<String> = emptyList()
)

data class FreeLlmProviderPreset(
    val id: String,
    val name: String,
    val baseUrl: String,
    val defaultModel: String,
    val hintIt: String,
    val allowsKeyless: Boolean = false
)

object FreeLlmProviderCatalog {
    val presets: List<FreeLlmProviderPreset> = listOf(
        FreeLlmProviderPreset("groq", "Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile", "Gratuito e velocissimo • console.groq.com"),
        FreeLlmProviderPreset("cerebras", "Cerebras", "https://api.cerebras.ai/v1", "llama-3.3-70b", "Free tier ad altissima velocità • cloud.cerebras.ai"),
        FreeLlmProviderPreset("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "meta-llama/llama-3.3-70b-instruct:free", "Modelli :free • openrouter.ai/keys"),
        FreeLlmProviderPreset("sambanova", "SambaNova", "https://api.sambanova.ai/v1", "Meta-Llama-3.3-70B-Instruct", "Free tier Llama 70B • cloud.sambanova.ai"),
        FreeLlmProviderPreset("mistral", "Mistral AI", "https://api.mistral.ai/v1", "mistral-small-latest", "Free tier Experiment • console.mistral.ai"),
        FreeLlmProviderPreset("gemini_openai", "Gemini (AI Studio)", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.5-flash", "Chiave AI Studio personale • aistudio.google.com/apikey"),
        FreeLlmProviderPreset("github", "GitHub Models", "https://models.inference.ai.azure.com", "gpt-4o-mini", "Token GitHub PAT gratuito • github.com/marketplace/models"),
        FreeLlmProviderPreset("nvidia", "NVIDIA NIM", "https://integrate.api.nvidia.com/v1", "meta/llama-3.3-70b-instruct", "Crediti gratuiti • build.nvidia.com"),
        FreeLlmProviderPreset("together", "Together AI", "https://api.together.xyz/v1", "meta-llama/Llama-3.3-70B-Instruct-Turbo-Free", "Modelli free-tier • api.together.xyz"),
        FreeLlmProviderPreset("fireworks", "Fireworks AI", "https://api.fireworks.ai/inference/v1", "accounts/fireworks/models/llama-v3p3-70b-instruct", "Crediti iniziali gratuiti • fireworks.ai"),
        FreeLlmProviderPreset("cohere", "Cohere", "https://api.cohere.ai/compatibility/v1", "command-r-plus-08-2024", "Trial key gratuita • dashboard.cohere.com"),
        FreeLlmProviderPreset("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat", "API OpenAI-compat • platform.deepseek.com"),
        FreeLlmProviderPreset("huggingface", "HuggingFace", "https://router.huggingface.co/v1", "Qwen/Qwen2.5-72B-Instruct", "HF Token gratuito • huggingface.co/settings/tokens"),
        FreeLlmProviderPreset("cloudflare", "Cloudflare AI", "https://api.cloudflare.com/client/v4/accounts/ACCOUNT_ID/ai/v1", "@cf/meta/llama-3.3-70b-instruct-fp8-fast", "10.000 neurons/giorno gratis (ACCOUNT_ID)"),
        FreeLlmProviderPreset("hyperbolic", "Hyperbolic", "https://api.hyperbolic.xyz/v1", "meta-llama/Llama-3.3-70B-Instruct", "Crediti di prova gratuiti • app.hyperbolic.xyz"),
        FreeLlmProviderPreset("chutes", "Chutes AI", "https://llm.chutes.ai/v1", "deepseek-ai/DeepSeek-V3-0324", "Inference decentralizzata • chutes.ai"),
        FreeLlmProviderPreset("glhf", "GLHF Chat", "https://glhf.chat/api/openai/v1", "hf:meta-llama/Llama-3.3-70B-Instruct", "Free tier modelli open-source • glhf.chat"),
        FreeLlmProviderPreset("kluster", "Kluster AI", "https://api.kluster.ai/v1", "klusterai/Meta-Llama-3.3-70B-Instruct-Turbo", "Crediti gratuiti • platform.kluster.ai"),
        FreeLlmProviderPreset("scaleway", "Scaleway AI", "https://api.scaleway.ai/v1", "llama-3.3-70b-instruct", "Crediti europei gratuiti • console.scaleway.com"),
        FreeLlmProviderPreset("ovh", "OVHcloud AI", "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1", "Meta-Llama-3_3-70B-Instruct", "AI Endpoints free tier • endpoints.ai.cloud.ovh.net"),
        FreeLlmProviderPreset("novita", "Novita AI", "https://api.novita.ai/v3/openai", "meta-llama/llama-3.3-70b-instruct", "Crediti iniziali gratuiti • novita.ai"),
        FreeLlmProviderPreset("siliconflow", "SiliconFlow", "https://api.siliconflow.com/v1", "Qwen/Qwen2.5-72B-Instruct", "Modelli free-tier • cloud.siliconflow.com"),
        FreeLlmProviderPreset("deepinfra", "DeepInfra", "https://api.deepinfra.com/v1/openai", "meta-llama/Llama-3.3-70B-Instruct", "Crediti di test gratuiti • deepinfra.com"),
        FreeLlmProviderPreset("featherless", "Featherless", "https://api.featherless.ai/v1", "meta-llama/Meta-Llama-3.1-8B-Instruct", "Modelli open weights • featherless.ai"),
        FreeLlmProviderPreset("baseten", "Baseten", "https://inference.baseten.co/v1", "meta-llama/Llama-3.3-70B-Instruct", "Crediti starter gratuiti • app.baseten.co"),
        FreeLlmProviderPreset("friendli", "FriendliAI", "https://api.friendli.ai/serverless/v1", "meta-llama-3.3-70b-instruct", "Serverless free credits • suite.friendli.ai"),
        FreeLlmProviderPreset("nebius", "Nebius AI", "https://api.studio.nebius.com/v1", "meta-llama/Llama-3.3-70B-Instruct", "Crediti di prova gratuiti • studio.nebius.com"),
        FreeLlmProviderPreset("lambda", "Lambda AI", "https://api.lambdalabs.com/v1", "llama3.3-70b-instruct-fp8", "Lambda Inference API • cloud.lambdalabs.com"),
        FreeLlmProviderPreset("targon", "Targon", "https://api.targon.com/v1", "meta-llama/Llama-3.3-70B-Instruct", "Inference veloce • targon.com"),
        FreeLlmProviderPreset("parasail", "Parasail", "https://api.parasail.io/v1", "meta-llama/Llama-3.3-70B-Instruct", "Batch & serverless inference • parasail.io"),
        FreeLlmProviderPreset("ai21", "AI21 Labs", "https://api.ai21.com/studio/v1", "jamba-large-1.6", "Crediti free trial • studio.ai21.com"),
        FreeLlmProviderPreset("xai", "xAI Grok", "https://api.x.ai/v1", "grok-3-mini", "API Grok OpenAI-compat • console.x.ai"),
        FreeLlmProviderPreset("perplexity", "Perplexity", "https://api.perplexity.ai", "sonar", "Ricerca AI online • perplexity.ai/settings/api"),
        FreeLlmProviderPreset("qwen", "Alibaba Qwen", "https://dashscope-intl.aliyuncs.com/compatible-mode/v1", "qwen-plus", "Free quota Qwen • modelstudio.console.alibabacloud.com"),
        FreeLlmProviderPreset("zhipu", "Zhipu GLM", "https://open.bigmodel.cn/api/paas/v4", "glm-4-flash", "GLM-4-Flash gratuito • open.bigmodel.cn"),
        FreeLlmProviderPreset("moonshot", "Moonshot Kimi", "https://api.moonshot.ai/v1", "moonshot-v1-8k", "Crediti iniziali gratuiti • platform.moonshot.ai"),
        FreeLlmProviderPreset("yi", "01.AI Yi", "https://api.lingyiwanwu.com/v1", "yi-lightning", "Modelli Yi OpenAI-compat • platform.01.ai"),
        FreeLlmProviderPreset("minimax", "MiniMax", "https://api.minimaxi.chat/v1", "MiniMax-Text-01", "API MiniMax • platform.minimaxi.com"),
        FreeLlmProviderPreset("stepfun", "StepFun", "https://api.stepfun.com/v1", "step-1-8k", "API StepFun • platform.stepfun.com"),
        FreeLlmProviderPreset("baichuan", "Baichuan", "https://api.baichuan-ai.com/v1", "Baichuan4-Air", "API Baichuan • platform.baichuan-ai.com"),
        FreeLlmProviderPreset("upstage", "Upstage Solar", "https://api.upstage.ai/v1/solar", "solar-pro", "Crediti di prova • console.upstage.ai"),
        FreeLlmProviderPreset("arcee", "Arcee AI", "https://conductor.arcee.ai/v1", "auto", "Arcee Conductor • conductor.arcee.ai"),
        FreeLlmProviderPreset("inception", "Inception", "https://api.inceptionlabs.ai/v1", "mercury-coder-small", "Diffusion LLM veloce • inceptionlabs.ai"),
        FreeLlmProviderPreset("inference_net", "Inference.net", "https://api.inference.net/v1", "meta-llama/llama-3.2-3b-instruct/fp-8", "Crediti gratuiti • inference.net"),
        FreeLlmProviderPreset("aimlapi", "AI/ML API", "https://api.aimlapi.com/v1", "gpt-4o-mini", "Gateway multi-modello • aimlapi.com"),
        FreeLlmProviderPreset("requesty", "Requesty", "https://router.requesty.ai/v1", "openai/gpt-4o-mini", "Router LLM unificato • requesty.ai"),
        FreeLlmProviderPreset("venice", "Venice AI", "https://api.venice.ai/api/v1", "llama-3.3-70b", "Privacy inference • venice.ai"),
        FreeLlmProviderPreset("pollinations", "Pollinations", "https://text.pollinations.ai/openai", "openai", "Endpoint open comunitario • pollinations.ai"),
        FreeLlmProviderPreset("custom", "Gateway Personalizzato", "https://api.example.com/v1", "auto", "Gateway OpenAI-compat personalizzato (/v1)")
    )

    fun findById(id: String): FreeLlmProviderPreset? = presets.firstOrNull { it.id == id }

    fun allowsKeyless(presetId: String): Boolean = findById(presetId)?.allowsKeyless == true

    fun sanitizeBuildSecret(raw: String): String {
        val cleaned = raw.trim().trim('"')
        return if (cleaned.isBlank() ||
            cleaned.equals("UNSET", ignoreCase = true) ||
            cleaned.startsWith("OPTIONAL_", ignoreCase = true)
        ) {
            ""
        } else {
            cleaned
        }
    }

    fun buildTimeKeyForPreset(presetId: String): String = sanitizeBuildSecret(
        when (presetId) {
            "groq" -> BuildConfig.GROQ_API_KEY
            "cerebras" -> BuildConfig.CEREBRAS_API_KEY
            "openrouter" -> BuildConfig.OPENROUTER_API_KEY
            "sambanova" -> BuildConfig.SAMBANOVA_API_KEY
            "mistral" -> BuildConfig.MISTRAL_API_KEY
            "gemini_openai" -> ""
            "github" -> BuildConfig.GITHUB_MODELS_TOKEN
            "nvidia" -> BuildConfig.NVIDIA_API_KEY
            "together" -> BuildConfig.TOGETHER_API_KEY
            "fireworks" -> BuildConfig.FIREWORKS_API_KEY
            "cohere" -> BuildConfig.COHERE_API_KEY
            "deepseek" -> BuildConfig.DEEPSEEK_API_KEY
            "huggingface" -> BuildConfig.HUGGINGFACE_API_KEY
            else -> ""
        }
    )

    fun defaultInAppProviders(): List<InAppFreeLlmProvider> = presets.map { preset ->
        val buildKey = buildTimeKeyForPreset(preset.id)
        InAppFreeLlmProvider(
            id = "builtin_${preset.id}",
            presetId = preset.id,
            name = preset.name,
            baseUrl = FreeLlmApiClient.normalizeBaseV1Url(preset.baseUrl),
            apiKey = buildKey,
            modelId = preset.defaultModel,
            enabled = true,
            lastConnectionOk = buildKey.isNotBlank() || preset.allowsKeyless,
            lastModels = listOf(preset.defaultModel)
        )
    }
}

data class FreeLlmConfig(
    val engineMode: AiEngineMode = AiEngineMode.AUTO,
    val baseUrl: String = FreeLlmProviderCatalog.sanitizeBuildSecret(BuildConfig.FREELMMAPI_BASE_URL),
    val apiKey: String = FreeLlmProviderCatalog.sanitizeBuildSecret(BuildConfig.FREELMMAPI_API_KEY),
    val modelId: String = "auto",
    val lastDiscoveredModels: List<String> = emptyList(),
    val lastConnectionOk: Boolean = false,
    val inAppProviders: List<InAppFreeLlmProvider> = FreeLlmProviderCatalog.defaultInAppProviders()
) {
    val hasExternalServerConfigured: Boolean
        get() = FreeLlmApiClient.normalizeBaseV1Url(baseUrl).let {
            it.startsWith("http://") || it.startsWith("https://")
        }

    val activeInAppProviders: List<InAppFreeLlmProvider>
        get() = inAppProviders.filter { it.enabled && it.baseUrl.isNotBlank() }

    val readyInAppProviders: List<InAppFreeLlmProvider>
        get() = activeInAppProviders.filter { provider ->
            provider.apiKey.isNotBlank() ||
                provider.baseUrl.startsWith("http://") ||
                FreeLlmProviderCatalog.allowsKeyless(provider.presetId)
        }

    val isFreeLlmConfigured: Boolean
        get() = hasExternalServerConfigured || activeInAppProviders.isNotEmpty()
}

data class BackgroundControlConfig(
    val alwaysOnEnabled: Boolean = false,
    val wakeWordEnabled: Boolean = true,
    val autopilotEnabled: Boolean = true,
    val autoOrganizeFolder: Boolean = false,
    val authorizedFolderUri: String = ""
)

data class MarkConnectorConfig(
    val n8nWebhookUrl: String = "",
    val googleSheetsWebhookUrl: String = "",
    val airtableBaseId: String = "",
    val airtableTableName: String = "",
    val airtableApiKey: String = "",
    val externalCrmWebhookUrl: String = "",
    val senderName: String = "",
    val senderEmail: String = "",
    val autonomousEnabled: Boolean = false,
    val autonomousIntervalMinutes: Int = 60,
    val dailyCostCapTokens: Int = 120_000
)

data class PrivacyConsentConfig(
    val consentDecided: Boolean = false,
    val externalServicesConsent: Boolean = false,
    val mediaEmbedsConsent: Boolean = false,
    val analyticsConsent: Boolean = false,
    val consentTimestampMs: Long = 0L,
    val dataControllerName: String = "",
    val dataControllerAddress: String = "",
    val dataControllerEmail: String = "",
    val dataControllerVat: String = "",
    val isCommercialEntity: Boolean = false
) {
    val hasValidControllerDetails: Boolean
        get() = dataControllerName.isNotBlank() &&
            dataControllerEmail.isNotBlank() &&
            (!isCommercialEntity || dataControllerVat.isNotBlank())
}

data class FreeLlmChatResult(
    val content: String,
    val modelUsed: String,
    val totalTokens: Int
)

class IntegrationsPreferencesStore(private val context: Context) {
    private object Keys {
        val AI_ENGINE_MODE = stringPreferencesKey("aurel_ai_engine_mode")
        val FREE_LLM_BASE_URL = stringPreferencesKey("freellm_base_url")
        val FREE_LLM_API_KEY = stringPreferencesKey("freellm_api_key")
        val FREE_LLM_MODEL_ID = stringPreferencesKey("freellm_model_id")
        val FREE_LLM_MODELS_CSV = stringPreferencesKey("freellm_models_csv")
        val FREE_LLM_CONN_OK = booleanPreferencesKey("freellm_conn_ok")
        val IN_APP_PROVIDERS_JSON = stringPreferencesKey("freellm_in_app_providers_json")

        val ALWAYS_ON_BG_ENABLED = booleanPreferencesKey("aurel_always_on_bg_enabled")
        val BG_WAKE_WORD_ENABLED = booleanPreferencesKey("aurel_bg_wake_word_enabled")
        val AUTOPILOT_ENABLED = booleanPreferencesKey("aurel_autopilot_enabled")
        val AUTO_ORGANIZE_FOLDER = booleanPreferencesKey("aurel_auto_organize_folder")
        val AUTHORIZED_FOLDER_URI = stringPreferencesKey("aurel_authorized_folder_uri")

        val N8N_WEBHOOK_URL = stringPreferencesKey("mark_n8n_webhook_url")
        val SHEETS_WEBHOOK_URL = stringPreferencesKey("mark_sheets_webhook_url")
        val AIRTABLE_BASE_ID = stringPreferencesKey("mark_airtable_base_id")
        val AIRTABLE_TABLE_NAME = stringPreferencesKey("mark_airtable_table_name")
        val AIRTABLE_API_KEY = stringPreferencesKey("mark_airtable_api_key")
        val EXTERNAL_CRM_URL = stringPreferencesKey("mark_external_crm_url")
        val SENDER_NAME = stringPreferencesKey("mark_sender_name")
        val SENDER_EMAIL = stringPreferencesKey("mark_sender_email")
        val AUTONOMOUS_ENABLED = booleanPreferencesKey("mark_autonomous_enabled")
        val AUTONOMOUS_INTERVAL_MIN = intPreferencesKey("mark_autonomous_interval_min")
        val DAILY_COST_CAP_TOKENS = intPreferencesKey("mark_daily_cost_cap_tokens")

        val PRIVACY_CONSENT_DECIDED = booleanPreferencesKey("privacy_consent_decided")
        val PRIVACY_EXTERNAL_SERVICES = booleanPreferencesKey("privacy_external_services")
        val PRIVACY_MEDIA_EMBEDS = booleanPreferencesKey("privacy_media_embeds")
        val PRIVACY_ANALYTICS = booleanPreferencesKey("privacy_analytics")
        val PRIVACY_CONSENT_TS = longPreferencesKey("privacy_consent_timestamp_ms")
        val CONTROLLER_NAME = stringPreferencesKey("privacy_controller_name")
        val CONTROLLER_ADDRESS = stringPreferencesKey("privacy_controller_address")
        val CONTROLLER_EMAIL = stringPreferencesKey("privacy_controller_email")
        val CONTROLLER_VAT = stringPreferencesKey("privacy_controller_vat")
        val CONTROLLER_COMMERCIAL = booleanPreferencesKey("privacy_controller_commercial")
    }

    val freeLlmConfig: Flow<FreeLlmConfig> = context.integrationsDataStore.data.map { prefs ->
        val rawProviders = prefs[Keys.IN_APP_PROVIDERS_JSON]
        val parsedProviders = if (rawProviders.isNullOrBlank()) {
            FreeLlmProviderCatalog.defaultInAppProviders()
        } else {
            parseInAppProviders(rawProviders).map { provider ->
                if (provider.apiKey.isBlank()) {
                    val buildKey = FreeLlmProviderCatalog.buildTimeKeyForPreset(provider.presetId)
                    if (buildKey.isNotBlank()) provider.copy(apiKey = buildKey, lastConnectionOk = true) else provider
                } else {
                    provider
                }
            }
        }
        val savedBaseUrl = prefs[Keys.FREE_LLM_BASE_URL].orEmpty().trim()
        val effectiveBaseUrl = savedBaseUrl.ifBlank {
            FreeLlmProviderCatalog.sanitizeBuildSecret(BuildConfig.FREELMMAPI_BASE_URL)
        }
        val savedKey = prefs[Keys.FREE_LLM_API_KEY].orEmpty().trim()
        val effectiveKey = savedKey.ifBlank {
            FreeLlmProviderCatalog.sanitizeBuildSecret(BuildConfig.FREELMMAPI_API_KEY)
        }

        FreeLlmConfig(
            engineMode = AiEngineMode.fromRaw(prefs[Keys.AI_ENGINE_MODE]),
            baseUrl = effectiveBaseUrl,
            apiKey = effectiveKey,
            modelId = prefs[Keys.FREE_LLM_MODEL_ID]?.ifBlank { "auto" } ?: "auto",
            lastDiscoveredModels = prefs[Keys.FREE_LLM_MODELS_CSV]
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty(),
            lastConnectionOk = prefs[Keys.FREE_LLM_CONN_OK] ?: false,
            inAppProviders = parsedProviders
        )
    }

    val backgroundControlConfig: Flow<BackgroundControlConfig> = context.integrationsDataStore.data.map { prefs ->
        BackgroundControlConfig(
            alwaysOnEnabled = prefs[Keys.ALWAYS_ON_BG_ENABLED] ?: false,
            wakeWordEnabled = prefs[Keys.BG_WAKE_WORD_ENABLED] ?: true,
            autopilotEnabled = prefs[Keys.AUTOPILOT_ENABLED] ?: true,
            autoOrganizeFolder = prefs[Keys.AUTO_ORGANIZE_FOLDER] ?: false,
            authorizedFolderUri = prefs[Keys.AUTHORIZED_FOLDER_URI].orEmpty()
        )
    }

    val connectorConfig: Flow<MarkConnectorConfig> = context.integrationsDataStore.data.map { prefs ->
        MarkConnectorConfig(
            n8nWebhookUrl = prefs[Keys.N8N_WEBHOOK_URL].orEmpty(),
            googleSheetsWebhookUrl = prefs[Keys.SHEETS_WEBHOOK_URL].orEmpty(),
            airtableBaseId = prefs[Keys.AIRTABLE_BASE_ID].orEmpty(),
            airtableTableName = prefs[Keys.AIRTABLE_TABLE_NAME].orEmpty(),
            airtableApiKey = prefs[Keys.AIRTABLE_API_KEY].orEmpty(),
            externalCrmWebhookUrl = prefs[Keys.EXTERNAL_CRM_URL].orEmpty(),
            senderName = prefs[Keys.SENDER_NAME].orEmpty(),
            senderEmail = prefs[Keys.SENDER_EMAIL].orEmpty(),
            autonomousEnabled = prefs[Keys.AUTONOMOUS_ENABLED] ?: false,
            autonomousIntervalMinutes = prefs[Keys.AUTONOMOUS_INTERVAL_MIN] ?: 60,
            dailyCostCapTokens = prefs[Keys.DAILY_COST_CAP_TOKENS] ?: 120_000
        )
    }

    val privacyConsentConfig: Flow<PrivacyConsentConfig> = context.integrationsDataStore.data.map { prefs ->
        PrivacyConsentConfig(
            consentDecided = prefs[Keys.PRIVACY_CONSENT_DECIDED] ?: false,
            externalServicesConsent = prefs[Keys.PRIVACY_EXTERNAL_SERVICES] ?: false,
            mediaEmbedsConsent = prefs[Keys.PRIVACY_MEDIA_EMBEDS] ?: false,
            analyticsConsent = prefs[Keys.PRIVACY_ANALYTICS] ?: false,
            consentTimestampMs = prefs[Keys.PRIVACY_CONSENT_TS] ?: 0L,
            dataControllerName = prefs[Keys.CONTROLLER_NAME].orEmpty(),
            dataControllerAddress = prefs[Keys.CONTROLLER_ADDRESS].orEmpty(),
            dataControllerEmail = prefs[Keys.CONTROLLER_EMAIL].orEmpty(),
            dataControllerVat = prefs[Keys.CONTROLLER_VAT].orEmpty(),
            isCommercialEntity = prefs[Keys.CONTROLLER_COMMERCIAL] ?: false
        )
    }

    suspend fun saveFreeLlmConfig(config: FreeLlmConfig) {
        context.integrationsDataStore.edit { prefs ->
            prefs[Keys.AI_ENGINE_MODE] = config.engineMode.name
            prefs[Keys.FREE_LLM_BASE_URL] = config.baseUrl.trim()
            prefs[Keys.FREE_LLM_API_KEY] = config.apiKey.trim()
            prefs[Keys.FREE_LLM_MODEL_ID] = config.modelId.trim().ifBlank { "auto" }
            prefs[Keys.FREE_LLM_MODELS_CSV] = config.lastDiscoveredModels.joinToString(",")
            prefs[Keys.FREE_LLM_CONN_OK] = config.lastConnectionOk
            prefs[Keys.IN_APP_PROVIDERS_JSON] = encodeInAppProviders(config.inAppProviders)
        }
    }

    suspend fun saveAiEngineMode(mode: AiEngineMode) {
        context.integrationsDataStore.edit { prefs ->
            prefs[Keys.AI_ENGINE_MODE] = mode.name
        }
    }

    private fun parseInAppProviders(rawJson: String?): List<InAppFreeLlmProvider> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(rawJson)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val baseUrl = obj.optString("baseUrl").trim()
                    if (id.isEmpty() || baseUrl.isEmpty()) continue
                    val modelsArr = obj.optJSONArray("lastModels")
                    val models = if (modelsArr != null) {
                        (0 until modelsArr.length()).mapNotNull { idx ->
                            modelsArr.optString(idx).trim().takeIf { it.isNotEmpty() }
                        }
                    } else emptyList()
                    add(
                        InAppFreeLlmProvider(
                            id = id,
                            presetId = obj.optString("presetId", "custom"),
                            name = obj.optString("name", "Provider"),
                            baseUrl = baseUrl,
                            apiKey = obj.optString("apiKey", ""),
                            modelId = obj.optString("modelId", "auto").ifBlank { "auto" },
                            enabled = obj.optBoolean("enabled", true),
                            lastConnectionOk = obj.optBoolean("lastConnectionOk", false),
                            lastModels = models
                        )
                    )
                }
            }
        }.getOrElse { emptyList() }
    }

    private fun encodeInAppProviders(providers: List<InAppFreeLlmProvider>): String {
        val arr = JSONArray()
        providers.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("presetId", p.presetId)
                    put("name", p.name)
                    put("baseUrl", p.baseUrl)
                    put("apiKey", p.apiKey)
                    put("modelId", p.modelId)
                    put("enabled", p.enabled)
                    put("lastConnectionOk", p.lastConnectionOk)
                    put("lastModels", JSONArray(p.lastModels))
                }
            )
        }
        return arr.toString()
    }

    suspend fun saveBackgroundControlConfig(alwaysOnEnabled: Boolean, wakeWordEnabled: Boolean) {
        context.integrationsDataStore.edit { prefs ->
            prefs[Keys.ALWAYS_ON_BG_ENABLED] = alwaysOnEnabled
            prefs[Keys.BG_WAKE_WORD_ENABLED] = wakeWordEnabled
        }
    }

    suspend fun saveAutopilotAndFolderConfig(
        autopilotEnabled: Boolean? = null,
        autoOrganizeFolder: Boolean? = null,
        authorizedFolderUri: String? = null
    ) {
        context.integrationsDataStore.edit { prefs ->
            if (autopilotEnabled != null) prefs[Keys.AUTOPILOT_ENABLED] = autopilotEnabled
            if (autoOrganizeFolder != null) prefs[Keys.AUTO_ORGANIZE_FOLDER] = autoOrganizeFolder
            if (authorizedFolderUri != null) prefs[Keys.AUTHORIZED_FOLDER_URI] = authorizedFolderUri.trim()
        }
    }

    suspend fun saveConnectorConfig(config: MarkConnectorConfig) {
        context.integrationsDataStore.edit { prefs ->
            prefs[Keys.N8N_WEBHOOK_URL] = config.n8nWebhookUrl.trim()
            prefs[Keys.SHEETS_WEBHOOK_URL] = config.googleSheetsWebhookUrl.trim()
            prefs[Keys.AIRTABLE_BASE_ID] = config.airtableBaseId.trim()
            prefs[Keys.AIRTABLE_TABLE_NAME] = config.airtableTableName.trim()
            prefs[Keys.AIRTABLE_API_KEY] = config.airtableApiKey.trim()
            prefs[Keys.EXTERNAL_CRM_URL] = config.externalCrmWebhookUrl.trim()
            prefs[Keys.SENDER_NAME] = config.senderName.trim()
            prefs[Keys.SENDER_EMAIL] = config.senderEmail.trim()
            prefs[Keys.AUTONOMOUS_ENABLED] = config.autonomousEnabled
            prefs[Keys.AUTONOMOUS_INTERVAL_MIN] = config.autonomousIntervalMinutes.coerceIn(15, 1440)
            prefs[Keys.DAILY_COST_CAP_TOKENS] = config.dailyCostCapTokens.coerceIn(5_000, 1_000_000)
        }
    }

    suspend fun savePrivacyConsentConfig(config: PrivacyConsentConfig) {
        context.integrationsDataStore.edit { prefs ->
            prefs[Keys.PRIVACY_CONSENT_DECIDED] = config.consentDecided
            prefs[Keys.PRIVACY_EXTERNAL_SERVICES] = config.externalServicesConsent
            prefs[Keys.PRIVACY_MEDIA_EMBEDS] = config.mediaEmbedsConsent
            prefs[Keys.PRIVACY_ANALYTICS] = config.analyticsConsent
            prefs[Keys.PRIVACY_CONSENT_TS] = config.consentTimestampMs
            prefs[Keys.CONTROLLER_NAME] = config.dataControllerName.trim()
            prefs[Keys.CONTROLLER_ADDRESS] = config.dataControllerAddress.trim()
            prefs[Keys.CONTROLLER_EMAIL] = config.dataControllerEmail.trim()
            prefs[Keys.CONTROLLER_VAT] = config.dataControllerVat.trim()
            prefs[Keys.CONTROLLER_COMMERCIAL] = config.isCommercialEntity
        }
    }
}

/**
 * Client for `tashfeenahmed/freellmapi` OpenAI-compatible `/v1` gateway and 49 built-in providers.
 */
class FreeLlmApiClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    internal fun normalizeBaseV1Url(raw: String): String =
        FreeLlmApiClient.normalizeBaseV1Url(raw)

    suspend fun testModelsEndpoint(baseUrl: String, apiKey: String): Result<List<String>> =
        withContext(Dispatchers.IO) {
            try {
                val v1 = normalizeBaseV1Url(baseUrl)
                require(v1.startsWith("http://") || v1.startsWith("https://")) {
                    "URL endpoint non valido."
                }
                val reqBuilder = Request.Builder()
                    .url("$v1/models")
                    .get()
                    .header("Accept", "application/json")
                if (apiKey.isNotBlank()) {
                    reqBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
                }
                http.newCall(reqBuilder.build()).execute().use { resp ->
                    val bodyStr = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(
                            IllegalStateException("FreeLLMAPI ha risposto HTTP ${resp.code}: ${bodyStr.take(180)}")
                        )
                    }
                    val models = parseModelsResponse(bodyStr)
                    Result.success(models)
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun discoverLocalServer(
        apiKey: String = "",
        port: Int = 3001
    ): Result<Pair<String, List<String>>> = withContext(Dispatchers.IO) {
        val localIps = collectLocalSiteIpv4s()
        val candidates = buildCandidateDiscoveryUrls(localIps, port)
        val probeClient = http.newBuilder()
            .connectTimeout(350, TimeUnit.MILLISECONDS)
            .readTimeout(650, TimeUnit.MILLISECONDS)
            .writeTimeout(350, TimeUnit.MILLISECONDS)
            .build()

        val found = AtomicReference<Pair<String, List<String>>?>(null)
        val semaphore = Semaphore(40)
        coroutineScope {
            candidates.map { candidateV1 ->
                async {
                    if (found.get() != null) return@async
                    semaphore.withPermit {
                        if (found.get() != null) return@withPermit
                        try {
                            val reqBuilder = Request.Builder()
                                .url("$candidateV1/models")
                                .get()
                                .header("Accept", "application/json")
                            if (apiKey.isNotBlank()) {
                                reqBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
                            }
                            probeClient.newCall(reqBuilder.build()).execute().use { resp ->
                                if (resp.isSuccessful) {
                                    val body = resp.body?.string().orEmpty()
                                    val models = runCatching { parseModelsResponse(body) }.getOrElse { emptyList() }
                                    found.compareAndSet(null, candidateV1 to models)
                                }
                            }
                        } catch (_: Exception) {
                            // Host unreachable or port closed
                        }
                    }
                }
            }.awaitAll()
        }

        val hit = found.get()
        if (hit != null) {
            Result.success(hit)
        } else {
            Result.failure(
                IllegalStateException(
                    "Nessun server FreeLLMAPI trovato su porta $port (Termux o Wi-Fi locale)."
                )
            )
        }
    }

    private fun collectLocalSiteIpv4s(): List<String> = runCatching {
        buildList {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return@buildList
            while (ifaces.hasMoreElements()) {
                val ni = ifaces.nextElement()
                if (!ni.isUp || ni.isLoopback) continue
                val addrs = ni.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        addr.hostAddress?.let { add(it) }
                    }
                }
            }
        }
    }.getOrElse { emptyList() }

    suspend fun chatCompletion(
        config: FreeLlmConfig,
        systemPrompt: String,
        userPrompt: String,
        historyPairs: List<Pair<String, String>> = emptyList(),
        expectJsonObject: Boolean = true,
        maxTokens: Int = 2048
    ): Result<FreeLlmChatResult> = withContext(Dispatchers.IO) {
        try {
            val v1 = normalizeBaseV1Url(config.baseUrl)
            require(v1.startsWith("http://") || v1.startsWith("https://")) {
                "URL base FreeLLMAPI non valido."
            }

            val messages = JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", systemPrompt))
                historyPairs.forEach { (role, text) ->
                    put(
                        JSONObject()
                            .put("role", if (role == "user") "user" else "assistant")
                            .put("content", text)
                    )
                }
                put(JSONObject().put("role", "user").put("content", userPrompt))
            }

            val modelToUse = config.modelId.trim().ifBlank {
                config.lastDiscoveredModels.firstOrNull() ?: "auto"
            }

            val firstAttempt = executeCompletionCall(
                v1Url = v1,
                apiKey = config.apiKey,
                modelToUse = modelToUse,
                messages = messages,
                includeJsonResponseFormat = expectJsonObject,
                maxTokens = maxTokens
            )

            if (expectJsonObject && firstAttempt.httpCode in listOf(400, 422)) {
                val fallbackAttempt = executeCompletionCall(
                    v1Url = v1,
                    apiKey = config.apiKey,
                    modelToUse = modelToUse,
                    messages = messages,
                    includeJsonResponseFormat = false,
                    maxTokens = maxTokens
                )
                return@withContext if (fallbackAttempt.isSuccess) {
                    val parsed = parseChatCompletionResponse(fallbackAttempt.body, modelToUse, expectJsonObject)
                    Result.success(parsed)
                } else {
                    Result.failure(
                        IllegalStateException(
                            "FreeLLMAPI HTTP ${fallbackAttempt.httpCode}: ${fallbackAttempt.body.take(200)}"
                        )
                    )
                }
            }

            if (!firstAttempt.isSuccess) {
                return@withContext Result.failure(
                    IllegalStateException("FreeLLMAPI HTTP ${firstAttempt.httpCode}: ${firstAttempt.body.take(200)}")
                )
            }

            val parsed = parseChatCompletionResponse(firstAttempt.body, modelToUse, expectJsonObject)
            Result.success(parsed)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun testProviderEndpoint(provider: InAppFreeLlmProvider): Result<List<String>> =
        withContext(Dispatchers.IO) {
            val normalizedUrl = normalizeBaseV1Url(provider.baseUrl)
            val modelsRes = testModelsEndpoint(normalizedUrl, provider.apiKey)
            if (modelsRes.isSuccess) return@withContext modelsRes
            val resolvedModel = resolveProviderModel(provider)
            val pingRes = chatCompletionForProvider(
                provider = provider.copy(baseUrl = normalizedUrl, modelId = resolvedModel),
                systemPrompt = "Rispondi solo con un JSON valido.",
                userPrompt = "Restituisci esattamente {\"ok\":true}",
                expectJsonObject = true,
                maxTokens = 64
            )
            pingRes.map { listOf(resolvedModel) }
        }

    suspend fun chatCompletionForProvider(
        provider: InAppFreeLlmProvider,
        systemPrompt: String,
        userPrompt: String,
        historyPairs: List<Pair<String, String>> = emptyList(),
        expectJsonObject: Boolean = true,
        maxTokens: Int = 2048
    ): Result<FreeLlmChatResult> = withContext(Dispatchers.IO) {
        try {
            val v1 = normalizeBaseV1Url(provider.baseUrl)
            require(v1.startsWith("http://") || v1.startsWith("https://")) {
                "URL endpoint non valido per ${provider.name}."
            }
            val messages = JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", systemPrompt))
                historyPairs.forEach { (role, text) ->
                    put(
                        JSONObject()
                            .put("role", if (role == "user") "user" else "assistant")
                            .put("content", text)
                    )
                }
                put(JSONObject().put("role", "user").put("content", userPrompt))
            }

            val modelToUse = resolveProviderModel(provider)
            val extraHeaders = if (provider.presetId == "openrouter" || v1.contains("openrouter.ai", ignoreCase = true)) {
                mapOf(
                    "HTTP-Referer" to "https://aurel.butler.app",
                    "X-Title" to "AUREL AI Butler"
                )
            } else emptyMap()

            val firstAttempt = executeCompletionCall(
                v1Url = v1,
                apiKey = provider.apiKey,
                modelToUse = modelToUse,
                messages = messages,
                includeJsonResponseFormat = expectJsonObject,
                maxTokens = maxTokens,
                extraHeaders = extraHeaders
            )

            if (expectJsonObject && firstAttempt.httpCode in listOf(400, 422)) {
                val fallbackAttempt = executeCompletionCall(
                    v1Url = v1,
                    apiKey = provider.apiKey,
                    modelToUse = modelToUse,
                    messages = messages,
                    includeJsonResponseFormat = false,
                    maxTokens = maxTokens,
                    extraHeaders = extraHeaders
                )
                return@withContext if (fallbackAttempt.isSuccess) {
                    val parsed = parseChatCompletionResponse(fallbackAttempt.body, modelToUse, expectJsonObject)
                    Result.success(parsed)
                } else {
                    Result.failure(
                        IllegalStateException(
                            "${provider.name} HTTP ${fallbackAttempt.httpCode}: ${fallbackAttempt.body.take(200)}"
                        )
                    )
                }
            }

            if (!firstAttempt.isSuccess) {
                return@withContext Result.failure(
                    IllegalStateException("${provider.name} HTTP ${firstAttempt.httpCode}: ${firstAttempt.body.take(200)}")
                )
            }

            val parsed = parseChatCompletionResponse(firstAttempt.body, modelToUse, expectJsonObject)
            Result.success(parsed)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun resolveProviderModel(provider: InAppFreeLlmProvider): String {
        val raw = provider.modelId.trim()
        if (raw.isNotBlank() && !raw.equals("auto", ignoreCase = true)) return raw
        val discovered = provider.lastModels.firstOrNull { it.isNotBlank() && !it.equals("auto", ignoreCase = true) }
        if (discovered != null) return discovered
        return FreeLlmProviderCatalog.findById(provider.presetId)?.defaultModel ?: "auto"
    }

    private data class RawHttpAttempt(
        val isSuccess: Boolean,
        val httpCode: Int,
        val body: String
    )

    private fun executeCompletionCall(
        v1Url: String,
        apiKey: String,
        modelToUse: String,
        messages: JSONArray,
        includeJsonResponseFormat: Boolean,
        maxTokens: Int,
        extraHeaders: Map<String, String> = emptyMap()
    ): RawHttpAttempt {
        val payload = JSONObject().apply {
            put("model", modelToUse)
            put("messages", messages)
            put("temperature", 0.35)
            put("max_tokens", maxTokens)
            if (includeJsonResponseFormat) {
                put("response_format", JSONObject().put("type", "json_object"))
            }
        }
        val reqBuilder = Request.Builder()
            .url("$v1Url/chat/completions")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("Accept", "application/json")
        if (apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
        }
        extraHeaders.forEach { (k, v) -> reqBuilder.header(k, v) }
        http.newCall(reqBuilder.build()).execute().use { resp ->
            return RawHttpAttempt(
                isSuccess = resp.isSuccessful,
                httpCode = resp.code,
                body = resp.body?.string().orEmpty()
            )
        }
    }

    companion object {
        private val THINK_BLOCK_REGEX = Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)
        private val LOCAL_HOST_PREFIX_REGEX = Regex("^(localhost|127\\.0\\.0\\.1|10\\.\\d+\\.\\d+\\.\\d+|192\\.168\\.\\d+\\.\\d+|172\\.(1[6-9]|2\\d|3[01])\\.\\d+\\.\\d+|[^/]+:\\d+)(/.*)?$", RegexOption.IGNORE_CASE)

        fun normalizeBaseV1Url(raw: String): String {
            var trimmed = raw.trim()
            if (trimmed.isEmpty()) return ""
            if (!trimmed.startsWith("http://", ignoreCase = true) &&
                !trimmed.startsWith("https://", ignoreCase = true)
            ) {
                trimmed = if (LOCAL_HOST_PREFIX_REGEX.matches(trimmed)) {
                    "http://$trimmed"
                } else {
                    "https://$trimmed"
                }
            }
            trimmed = trimmed.trimEnd('/')
            when {
                trimmed.endsWith("/chat/completions", ignoreCase = true) ->
                    trimmed = trimmed.dropLast("/chat/completions".length)
                trimmed.endsWith("/models", ignoreCase = true) ->
                    trimmed = trimmed.dropLast("/models".length)
            }
            trimmed = trimmed.trimEnd('/')
            return when {
                trimmed.endsWith("/v1", ignoreCase = true) -> trimmed
                trimmed.endsWith("/openai", ignoreCase = true) -> trimmed
                trimmed.endsWith("/v4", ignoreCase = true) -> trimmed
                trimmed.endsWith("/v1/solar", ignoreCase = true) -> trimmed
                trimmed.contains("models.inference.ai.azure.com", ignoreCase = true) -> trimmed
                trimmed.contains("api.perplexity.ai", ignoreCase = true) -> trimmed
                else -> "$trimmed/v1"
            }
        }

        fun parseModelsResponse(rawJson: String): List<String> {
            val trimmed = rawJson.trim()
            if (trimmed.startsWith("[")) {
                return extractIdsFromArray(JSONArray(trimmed))
            }
            val obj = JSONObject(trimmed)
            val data = obj.optJSONArray("data") ?: obj.optJSONArray("models") ?: return emptyList()
            return extractIdsFromArray(data)
        }

        private fun extractIdsFromArray(array: JSONArray): List<String> = buildList {
            for (i in 0 until array.length()) {
                val asObj = array.optJSONObject(i)
                val id = if (asObj != null) {
                    asObj.optString("id").ifBlank { asObj.optString("name") }.trim()
                } else {
                    array.optString(i).trim()
                }
                if (id.isNotEmpty()) add(id)
            }
        }

        fun parseChatCompletionResponse(
            rawJson: String,
            fallbackModel: String,
            expectJsonObject: Boolean = true
        ): FreeLlmChatResult {
            val root = JSONObject(rawJson)
            val choices = root.optJSONArray("choices")
                ?: throw IllegalStateException("Risposta FreeLLMAPI priva di campo choices")
            val firstChoice = choices.optJSONObject(0)
                ?: throw IllegalStateException("Nessuna choice restituita da FreeLLMAPI")
            val message = firstChoice.optJSONObject("message")
                ?: throw IllegalStateException("Choice priva di message")
            val rawContent = extractMessageContentText(message)
            val withoutThink = stripThinkingTags(rawContent)
            val cleaned = if (expectJsonObject) {
                extractJsonObject(stripMarkdownCodeFence(withoutThink))
            } else {
                stripMarkdownCodeFence(withoutThink)
            }
            val usage = root.optJSONObject("usage")
            val tokens = usage?.optInt("total_tokens", 0)?.takeIf { it > 0 }
                ?: (cleaned.length / 4).coerceAtLeast(1)
            val modelUsed = root.optString("model").ifBlank { fallbackModel }
            return FreeLlmChatResult(
                content = cleaned,
                modelUsed = modelUsed,
                totalTokens = tokens
            )
        }

        fun buildCandidateDiscoveryUrls(localIpv4s: List<String>, port: Int = 3001): List<String> {
            val ordered = linkedSetOf(
                "http://127.0.0.1:$port/v1",
                "http://localhost:$port/v1",
                "http://10.0.2.2:$port/v1"
            )
            localIpv4s.forEach { ip ->
                val parts = ip.split(".")
                if (parts.size == 4) {
                    val prefix = "${parts[0]}.${parts[1]}.${parts[2]}"
                    val ownLast = parts[3].toIntOrNull()
                    for (host in 1..254) {
                        if (host != ownLast) {
                            ordered.add("http://$prefix.$host:$port/v1")
                        }
                    }
                }
            }
            return ordered.toList()
        }

        private fun extractMessageContentText(message: JSONObject): String {
            val rawAny = message.opt("content")
            return when (rawAny) {
                is String -> rawAny.trim()
                is JSONArray -> buildString {
                    for (i in 0 until rawAny.length()) {
                        val part = rawAny.optJSONObject(i)
                        if (part != null) {
                            val txt = part.optString("text")
                                .ifBlank { part.optString("content") }
                            if (txt.isNotBlank()) append(txt)
                        } else {
                            append(rawAny.optString(i))
                        }
                    }
                }.trim()
                null -> ""
                else -> message.optString("content").trim()
            }
        }

        fun stripThinkingTags(text: String): String =
            text.replace(THINK_BLOCK_REGEX, "").trim()

        fun stripMarkdownCodeFence(text: String): String {
            val trimmed = text.trim()
            if (!trimmed.startsWith("```")) return trimmed
            val lines = trimmed.lines()
            if (lines.size <= 2) return trimmed.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            return lines.drop(1).dropLastWhile { it.trim() == "```" }.joinToString("\n").trim()
        }

        fun extractJsonObject(text: String): String {
            val trimmed = text.trim()
            val firstBrace = trimmed.indexOf('{')
            val lastBrace = trimmed.lastIndexOf('}')
            if (firstBrace >= 0 && lastBrace > firstBrace) {
                return trimmed.substring(firstBrace, lastBrace + 1).trim()
            }
            return trimmed
        }
    }
}
