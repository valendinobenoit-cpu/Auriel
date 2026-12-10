package com.example.ai

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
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

enum class AiRoutingMode(val labelIt: String, val descriptionIt: String) {
    FREELMMAPI_THEN_FIREBASE(
        "FreeLLMAPI → Firebase AI Fallback",
        "Usa il router GitHub tashfeenahmed/freellmapi quando attivo, con failover automatico su Firebase AI Logic"
    ),
    FIREBASE_ONLY(
        "Solo Firebase AI Logic",
        "Usa direttamente Gemini via Firebase AI Logic protetto da App Check"
    ),
    FREELMMAPI_ONLY(
        "Solo FreeLLMAPI",
        "Instrada le richieste esclusivamente verso il server OpenAI-compatibile FreeLLMAPI configurato"
    );

    companion object {
        fun fromRaw(raw: String?): AiRoutingMode =
            entries.firstOrNull { it.name == raw } ?: FREELMMAPI_THEN_FIREBASE
    }
}

data class FreeLlmConfig(
    val baseUrl: String = "",
    val apiKey: String = "",
    val modelId: String = "auto",
    val routingMode: AiRoutingMode = AiRoutingMode.FREELMMAPI_THEN_FIREBASE,
    val lastDiscoveredModels: List<String> = emptyList(),
    val lastConnectionOk: Boolean = false
) {
    val isFreeLlmConfigured: Boolean
        get() = FreeLlmApiClient.normalizeBaseV1Url(baseUrl).let {
            it.startsWith("http://") || it.startsWith("https://")
        }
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

data class FreeLlmChatResult(
    val content: String,
    val modelUsed: String,
    val totalTokens: Int
)

class IntegrationsPreferencesStore(private val context: Context) {
    private object Keys {
        val FREE_LLM_BASE_URL = stringPreferencesKey("freellm_base_url")
        val FREE_LLM_API_KEY = stringPreferencesKey("freellm_api_key")
        val FREE_LLM_MODEL_ID = stringPreferencesKey("freellm_model_id")
        val AI_ROUTING_MODE = stringPreferencesKey("ai_routing_mode")
        val FREE_LLM_MODELS_CSV = stringPreferencesKey("freellm_models_csv")
        val FREE_LLM_CONN_OK = booleanPreferencesKey("freellm_conn_ok")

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
    }

    val freeLlmConfig: Flow<FreeLlmConfig> = context.integrationsDataStore.data.map { prefs ->
        FreeLlmConfig(
            baseUrl = prefs[Keys.FREE_LLM_BASE_URL].orEmpty().trim(),
            apiKey = prefs[Keys.FREE_LLM_API_KEY].orEmpty().trim(),
            modelId = prefs[Keys.FREE_LLM_MODEL_ID]?.ifBlank { "auto" } ?: "auto",
            routingMode = AiRoutingMode.fromRaw(prefs[Keys.AI_ROUTING_MODE]),
            lastDiscoveredModels = prefs[Keys.FREE_LLM_MODELS_CSV]
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty(),
            lastConnectionOk = prefs[Keys.FREE_LLM_CONN_OK] ?: false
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

    suspend fun saveFreeLlmConfig(config: FreeLlmConfig) {
        context.integrationsDataStore.edit { prefs ->
            prefs[Keys.FREE_LLM_BASE_URL] = config.baseUrl.trim()
            prefs[Keys.FREE_LLM_API_KEY] = config.apiKey.trim()
            prefs[Keys.FREE_LLM_MODEL_ID] = config.modelId.trim().ifBlank { "auto" }
            prefs[Keys.AI_ROUTING_MODE] = config.routingMode.name
            prefs[Keys.FREE_LLM_MODELS_CSV] = config.lastDiscoveredModels.joinToString(",")
            prefs[Keys.FREE_LLM_CONN_OK] = config.lastConnectionOk
        }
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
}

/**
 * Client for `tashfeenahmed/freellmapi` OpenAI-compatible `/v1` gateway.
 */
class FreeLlmApiClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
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
                    "Inserisca un URL valido (es. http://10.0.2.2:8080/v1 o https://...)"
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
                    "Nessun server FreeLLMAPI trovato su porta $port (Termux o rete Wi-Fi locale). Avvia FreeLLMAPI sul PC o inserisci l'URL manualmente."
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
                "URL base FreeLLMAPI non configurato."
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

            // Some upstream free providers behind FreeLLMAPI reject `response_format: {type: json_object}`
            // with HTTP 400/422. Retry cleanly once without `response_format` and extract JSON from text.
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
        maxTokens: Int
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
            return if (trimmed.endsWith("/v1", ignoreCase = true)) trimmed else "$trimmed/v1"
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
            val inner = lines.drop(1).dropLastWhile { it.trim() == "```" }.joinToString("\n").trim()
            return inner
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
