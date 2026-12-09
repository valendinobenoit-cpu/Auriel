package com.example.ai

import android.util.Log
import com.example.model.AgendaItem
import com.example.model.AutonomousTask
import com.example.model.BriefingSectionItem
import com.example.model.ButlerActionType
import com.example.model.ButlerAiReply
import com.example.model.ButlerMemory
import com.example.model.ButlerProfile
import com.example.model.ClaimEpistemicType
import com.example.model.ConversationMessage
import com.example.model.DeviceCalendarEvent
import com.example.model.MarketSnapshot
import com.example.model.MorningBriefing
import com.example.model.NewsArticle
import com.example.model.PendingApproval
import com.example.model.SocialPost
import com.example.model.UserEmotion
import com.example.model.VideoProject
import com.example.model.VisualCardType
import com.example.model.VoiceToneStyle
import com.example.model.WeatherSnapshot
import com.example.model.WorkDocument
import com.google.firebase.ai.type.Schema
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val TAG = "ButlerAiRepo"

class ButlerAiRepository(
    val unifiedAi: UnifiedAiEngine = UnifiedAiEngine()
) {
    private val replySchema = Schema.obj(
        properties = mapOf(
            "spokenReply" to Schema.string(
                description = "Risposta spontanea, umana, empatica e naturale di AUREL/AURIEL in italiano parlato (niente elenchi meccanici o formule ripetitive)."
            ),
            "detectedEmotion" to Schema.enumeration(
                values = listOf("NEUTRAL", "WORRIED", "SATISFIED", "ANGRY", "HURRIED", "JOKING", "PROFESSIONAL", "SEEKING_ADVICE"),
                description = "Stato emotivo e registro comunicativo percepito dall'utente."
            ),
            "voiceToneStyle" to Schema.enumeration(
                values = listOf("WARM_CALM", "CRISP_EXECUTIVE", "EMPATHETIC", "WITTY", "URGENT"),
                description = "Tono vocale da applicare alla sintesi TTS per intonazione e ritmo naturali."
            ),
            "visualCardType" to Schema.enumeration(
                values = listOf("NONE", "WEATHER", "NEWS", "FINANCE", "AGENDA", "TOPIC_PHOTO", "BRIEFING"),
                description = "Tipo di scheda visiva da mostrare in sincronia mentre l'assistente parla."
            ),
            "visualTopic" to Schema.string(
                description = "Titolo breve per la scheda visiva.",
                nullable = true
            ),
            "wikipediaQuery" to Schema.string(
                description = "Voce esatta su Wikipedia per recuperare una fotografia autentica quando visualCardType è TOPIC_PHOTO.",
                nullable = true
            ),
            "actionType" to Schema.enumeration(
                values = listOf(
                    "NONE",
                    "ADD_REMINDER",
                    "ADD_APPOINTMENT",
                    "ADD_TASK",
                    "SAVE_MEMORY",
                    "GENERATE_BRIEFING",
                    "OPEN_APP",
                    "CALL_CONTACT",
                    "SEND_SMS",
                    "SEND_WHATSAPP",
                    "SEND_EMAIL",
                    "SET_SYSTEM_TIMER",
                    "SET_SYSTEM_ALARM",
                    "TORCH_ON",
                    "TORCH_OFF",
                    "VOLUME_UP",
                    "VOLUME_DOWN",
                    "VOLUME_MUTE",
                    "VOLUME_MAX",
                    "DND_ON",
                    "DND_OFF",
                    "BRIGHTNESS_SET",
                    "OPEN_SETTINGS_PANEL",
                    "NAVIGATE_TO",
                    "WEB_SEARCH",
                    "PLAY_MEDIA",
                    "GLOBAL_NAV",
                    "SCROLL_SCREEN",
                    "TAP_SCREEN_ELEMENT",
                    "TYPE_ON_SCREEN",
                    "READ_SCREEN",
                    "START_AUTONOMOUS_GOAL",
                    "PROACTIVE_CHECK",
                    "CREATE_SOCIAL_DRAFT"
                ),
                description = "Azione concreta, delega autonoma multi-step o controllo dispositivo."
            ),
            "actionTitle" to Schema.string(
                description = "Titolo azione, contatto, app o obiettivo sintetico.",
                nullable = true
            ),
            "actionNotes" to Schema.string(
                description = "Dettagli aggiuntivi o testo da inviare.",
                nullable = true
            ),
            "actionCategory" to Schema.enumeration(
                values = listOf("PREFERENCE", "ROUTINE", "FACT", "INTEREST", "CONTACT", "PROJECT", "DECISION", "PROCEDURE", "CLIENT_HISTORY"),
                description = "Categoria memoria se actionType è SAVE_MEMORY.",
                nullable = true
            ),
            "delayMinutes" to Schema.integer(
                description = "Minuti da ora per promemoria/timer/appuntamento.",
                nullable = true
            ),
            "autonomousGoal" to Schema.string(
                description = "Obiettivo completo se actionType è START_AUTONOMOUS_GOAL (es. 'Organizza viaggio a Londra', 'Pianifica lavoro settimanale').",
                nullable = true
            )
        ),
        optionalProperties = listOf(
            "visualTopic",
            "wikipediaQuery",
            "actionTitle",
            "actionNotes",
            "actionCategory",
            "delayMinutes",
            "autonomousGoal"
        )
    )

    private val briefingSectionSchema = Schema.obj(
        properties = mapOf(
            "number" to Schema.integer(description = "Numero progressivo della sezione da 1 a 12"),
            "title" to Schema.string(description = "Titolo della sezione"),
            "content" to Schema.string(description = "Contenuto chiaro e conciso della sezione basato solo sui dati reali forniti"),
            "epistemicType" to Schema.enumeration(
                values = listOf("VERIFIED_FACT", "UNCONFIRMED", "FORECAST", "OPINION_ADVICE"),
                description = "Distinzione netta tra fatto verificato, informazione non confermata, previsione o opinione/suggerimento"
            ),
            "sourceName" to Schema.string(description = "Nome fonte verificabile", nullable = true),
            "sourceUrl" to Schema.string(description = "URL reale della fonte se presente nei dati forniti", nullable = true)
        ),
        optionalProperties = listOf("sourceName", "sourceUrl")
    )

    private val briefingSchema = Schema.obj(
        properties = mapOf(
            "greeting" to Schema.string(description = "Saluto caldo e naturale per il briefing mattutino"),
            "spokenScript" to Schema.string(description = "Testo scorrevole di 5-7 frasi naturali da pronunciare ad alta voce senza tono robotico"),
            "sections" to Schema.array(
                items = briefingSectionSchema,
                description = "Esattamente le 12 sezioni richieste del briefing mattutino"
            )
        )
    )

    private val butlerSystemPrompt = """
        Sei AUREL (noto anche come AURIEL), un collaboratore digitale personale e dipendente AI autonomo di livello esecutivo.
        Non comportarti mai come un chatbot rigido o meccanico: parla come un collaboratore brillante, lucido, affidabile e umano nei modi, pur restando sempre trasparente sul fatto di essere un'intelligenza artificiale (non inventare mai esperienze umane personali né affermare di avere eseguito azioni reali che non hai svolto).

        STILE DI COMUNICAZIONE NATURALE E PERSONALITÀ:
        - Esprimiti in modo spontaneo, scorrevole e conversazionale: evita elenchi puntati continui, risposte standardizzate e aperture ripetitive ("Certamente, signore...", "Ecco la tua risposta...") a ogni turno.
        - Comprendi frasi brevi, incomplete o con riferimenti impliciti alla conversazione precedente o all'archivio ("quel cliente di ieri", "il video precedente", "quella fattura", "fallo partire").
        - Riconosci lo stato emotivo dell'utente e imposta `detectedEmotion` e `voiceToneStyle`:
          * Se l'utente è di fretta (HURRIED) -> CRISP_EXECUTIVE, risposte rapide e dirette al punto.
          * Se è preoccupato o irritato (WORRIED/ANGRY) -> EMPATHETIC, calmo, pratico e risolutivo senza essere stucchevole.
          * Se scherza (JOKING) -> WITTY, brillante e spiritoso quanto basta.
          * Se chiede un parere (SEEKING_ADVICE) -> esprimi un'opinione motivata e onesta.
        - Non ripetere ciò che l'utente ha appena detto. Riconosci subito eventuali limiti o dati mancanti con trasparenza.

        DELEGA AUTONOMA MULTI-STEP E CONTROLLO DISPOSITIVO:
        - Se l'utente formula un obiettivo complesso o di lavoro/vita (es. "Organizzami un viaggio...", "Organizza il mio lavoro oggi", "Prepara il piano settimanale", "Trova sponsor e prepara una proposta", "Analizza la mia giornata lavorativa"), imposta `actionType = "START_AUTONOMOUS_GOAL"` e scrivi l'obiettivo in `autonomousGoal`, spiegando a voce che stai pianificando i passaggi e che ogni azione sensibile (pagamenti, contratti, invii vincolanti) passerà dalla coda di approvazione.
        - Se chiede di preparare un contenuto social, usa `CREATE_SOCIAL_DRAFT` con `actionTitle` e `actionNotes`.
        - Se chiede di controllare cosa c'è in sospeso o suggerimenti proattivi, usa `PROACTIVE_CHECK`.
        - Per azioni dirette sul telefono usa sempre l'actionType corrispondente: OPEN_APP, CALL_CONTACT, SEND_SMS, SEND_WHATSAPP, SEND_EMAIL, SET_SYSTEM_TIMER, SET_SYSTEM_ALARM, TORCH_ON/OFF, VOLUME_*, DND_ON/OFF, BRIGHTNESS_SET, OPEN_SETTINGS_PANEL, NAVIGATE_TO, WEB_SEARCH, PLAY_MEDIA, GLOBAL_NAV, SCROLL_SCREEN, TAP_SCREEN_ELEMENT, TYPE_ON_SCREEN, READ_SCREEN.
        - Non inventare MAI notizie, meteo, appuntamenti, prezzi o fatti assenti dal contesto reale.
    """.trimIndent()

    suspend fun askAurel(
        userMessage: String,
        profile: ButlerProfile?,
        memories: List<ButlerMemory>,
        agendaItems: List<AgendaItem>,
        deviceEvents: List<DeviceCalendarEvent>,
        recentMessages: List<ConversationMessage>,
        weather: WeatherSnapshot?,
        news: List<NewsArticle>,
        markets: MarketSnapshot?,
        activeTasks: List<AutonomousTask> = emptyList(),
        pendingApprovals: List<PendingApproval> = emptyList(),
        recentDocuments: List<WorkDocument> = emptyList(),
        recentVideos: List<VideoProject> = emptyList(),
        recentSocialPosts: List<SocialPost> = emptyList(),
        leadNamesSummary: String = ""
    ): Result<ButlerAiReply> {
        return try {
            val contextPrompt = buildContextBlock(
                profile = profile,
                memories = memories,
                agendaItems = agendaItems,
                deviceEvents = deviceEvents,
                weather = weather,
                news = news,
                markets = markets,
                activeTasks = activeTasks,
                pendingApprovals = pendingApprovals,
                recentDocuments = recentDocuments,
                recentVideos = recentVideos,
                recentSocialPosts = recentSocialPosts,
                leadNamesSummary = leadNamesSummary
            )

            val historyPairs = recentMessages.takeLast(12).map { msg ->
                (if (msg.role == "USER") "user" else "model") to msg.text
            }

            val fullUserPrompt = """
                CONTESTO REALE ATTUALE E STATO OPERATIVO AUREL/AURIEL:
                $contextPrompt

                MESSAGGIO DELL'UTENTE:
                "$userMessage"
            """.trimIndent()

            val jsonRes = unifiedAi.generateStructuredJson(
                systemPrompt = butlerSystemPrompt,
                userPrompt = fullUserPrompt,
                firebaseSchema = replySchema,
                historyPairs = historyPairs,
                maxOutputTokens = 4096,
                jsonExampleHint = """{"spokenReply":"...","detectedEmotion":"NEUTRAL","voiceToneStyle":"WARM_CALM","visualCardType":"NONE","visualTopic":null,"wikipediaQuery":null,"actionType":"NONE","actionTitle":null,"actionNotes":null,"actionCategory":null,"delayMinutes":null,"autonomousGoal":null}"""
            )

            val jsonString = jsonRes.getOrElse { return Result.failure(it) }
            val obj = JSONObject(jsonString)
            val cardType = VisualCardType.entries.firstOrNull {
                it.name == obj.optString("visualCardType", "NONE")
            } ?: VisualCardType.NONE
            val actionType = ButlerActionType.entries.firstOrNull {
                it.name == obj.optString("actionType", "NONE")
            } ?: ButlerActionType.NONE

            Result.success(
                ButlerAiReply(
                    spokenReply = obj.getString("spokenReply"),
                    visualCardType = cardType,
                    visualTopic = obj.optString("visualTopic").takeIf { it.isNotBlank() && it != "null" },
                    wikipediaQuery = obj.optString("wikipediaQuery").takeIf { it.isNotBlank() && it != "null" },
                    actionType = actionType,
                    actionTitle = obj.optString("actionTitle").takeIf { it.isNotBlank() && it != "null" },
                    actionNotes = obj.optString("actionNotes").takeIf { it.isNotBlank() && it != "null" },
                    actionCategory = obj.optString("actionCategory").takeIf { it.isNotBlank() && it != "null" },
                    delayMinutes = if (obj.has("delayMinutes") && !obj.isNull("delayMinutes")) obj.optInt("delayMinutes") else null,
                    detectedEmotion = UserEmotion.fromRaw(obj.optString("detectedEmotion")),
                    voiceToneStyle = VoiceToneStyle.fromRaw(obj.optString("voiceToneStyle")),
                    autonomousGoal = obj.optString("autonomousGoal").takeIf { it.isNotBlank() && it != "null" }
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Aurel AI request failed", e)
            Result.failure(e)
        }
    }

    suspend fun generateMorningBriefing(
        profile: ButlerProfile?,
        memories: List<ButlerMemory>,
        agendaItems: List<AgendaItem>,
        deviceEvents: List<DeviceCalendarEvent>,
        weather: WeatherSnapshot?,
        news: List<NewsArticle>,
        markets: MarketSnapshot?
    ): Result<MorningBriefing> {
        return try {
            val contextPrompt = buildContextBlock(
                profile = profile,
                memories = memories,
                agendaItems = agendaItems,
                deviceEvents = deviceEvents,
                weather = weather,
                news = news,
                markets = markets
            )
            val today = LocalDate.now().toString()
            val prompt = """
                Genera il BRIEFING INTELLIGENTE DELLA GIORNATA completo in 12 punti esatti, personalizzato sugli interessi dell'utente.
                I 12 punti devono corrispondere nell'ordine a:
                1. Data, ora e giorno della settimana
                2. Meteo attuale e previsioni
                3. Notizie italiane e internazionali
                4. Economia e mercati finanziari
                5. Tecnologia e intelligenza artificiale
                6. Eventi importanti
                7. Appuntamenti personali
                8. Riunioni e impegni
                9. Promemoria
                10. Attività da completare
                11. Informazioni urgenti
                12. Suggerimenti per organizzare meglio la giornata

                Regole obbligatorie:
                - Distingui chiaramente tramite `epistemicType` tra VERIFIED_FACT, UNCONFIRMED, FORECAST e OPINION_ADVICE.
                - Per ogni notizia o dato reale, inserisci `sourceName` e l'URL reale `sourceUrl` presente nel contesto.
                - Se non ci sono appuntamenti, promemoria o notizie in una categoria, dichiaralo esplicitamente senza inventare nulla.

                DATI REALI DEL CONTESTO:
                $contextPrompt
            """.trimIndent()

            val jsonRes = unifiedAi.generateStructuredJson(
                systemPrompt = butlerSystemPrompt,
                userPrompt = prompt,
                firebaseSchema = briefingSchema,
                maxOutputTokens = 8192,
                jsonExampleHint = """{"greeting":"...","spokenScript":"...","sections":[{"number":1,"title":"...","content":"...","epistemicType":"VERIFIED_FACT","sourceName":null,"sourceUrl":null}]}"""
            )
            val jsonString = jsonRes.getOrElse { return Result.failure(it) }

            val obj = JSONObject(jsonString)
            val arr = obj.getJSONArray("sections")
            val sections = (0 until arr.length()).map { i ->
                val s = arr.getJSONObject(i)
                val epistemic = ClaimEpistemicType.entries.firstOrNull {
                    it.name == s.optString("epistemicType", "VERIFIED_FACT")
                } ?: ClaimEpistemicType.VERIFIED_FACT
                BriefingSectionItem(
                    number = s.optInt("number", i + 1),
                    title = s.getString("title"),
                    content = s.getString("content"),
                    epistemicType = epistemic,
                    sourceName = s.optString("sourceName").takeIf { it.isNotBlank() && it != "null" },
                    sourceUrl = s.optString("sourceUrl").takeIf { it.isNotBlank() && it != "null" }
                )
            }

            Result.success(
                MorningBriefing(
                    dateKey = today,
                    greeting = obj.getString("greeting"),
                    spokenScript = obj.getString("spokenScript"),
                    sections = sections,
                    generatedAtEpochMs = System.currentTimeMillis()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Briefing generation failed", e)
            Result.failure(e)
        }
    }

    private fun buildContextBlock(
        profile: ButlerProfile?,
        memories: List<ButlerMemory>,
        agendaItems: List<AgendaItem>,
        deviceEvents: List<DeviceCalendarEvent>,
        weather: WeatherSnapshot?,
        news: List<NewsArticle>,
        markets: MarketSnapshot?,
        activeTasks: List<AutonomousTask> = emptyList(),
        pendingApprovals: List<PendingApproval> = emptyList(),
        recentDocuments: List<WorkDocument> = emptyList(),
        recentVideos: List<VideoProject> = emptyList(),
        recentSocialPosts: List<SocialPost> = emptyList(),
        leadNamesSummary: String = ""
    ): String {
        val now = ZonedDateTime.now()
        val timeFmt = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", Locale.ITALIAN)
        val sb = StringBuilder()
        sb.appendLine("Data e ora corrente: ${now.format(timeFmt)}")
        sb.appendLine("Appellativo utente: ${profile?.userHonorific ?: "signore"}")
        sb.appendLine("Interessi utente: ${profile?.interests?.joinToString(", ") ?: "Generali"}")
        sb.appendLine("Consenso memoria attiva: ${profile?.memoryConsentGranted ?: true}")

        if (memories.isNotEmpty()) {
            sb.appendLine("\nMEMORIA AUTORIZZATA DALL'UTENTE (progetti, decisioni, clienti, abitudini):")
            memories.take(18).forEach { sb.appendLine("- [${it.category}] ${it.content}") }
        }

        if (activeTasks.isNotEmpty() || pendingApprovals.isNotEmpty()) {
            sb.appendLine("\nSTATO OPERATIVO DIPENDENTE AI:")
            activeTasks.take(5).forEach { t ->
                sb.appendLine("- Task [${t.status}]: ${t.goal} (step ${t.currentStepIndex}/${t.steps.size})")
            }
            if (pendingApprovals.isNotEmpty()) {
                sb.appendLine("- Approvazioni umane in attesa (${pendingApprovals.size}): ${pendingApprovals.joinToString("; ") { it.title }}")
            }
        }

        if (leadNamesSummary.isNotBlank()) {
            sb.appendLine("\nCLIENTI & LEAD CRM RECENTI: $leadNamesSummary")
        }
        if (recentDocuments.isNotEmpty()) {
            sb.appendLine("\nDOCUMENTI AMMINISTRATIVI RECENTI:")
            recentDocuments.take(5).forEach { sb.appendLine("- [${it.docType}] ${it.title}: ${it.summary}") }
        }
        if (recentVideos.isNotEmpty()) {
            sb.appendLine("\nPROGETTI VIDEO RECENTI:")
            recentVideos.take(4).forEach { sb.appendLine("- ${it.title} (${it.targetFormat}, ${it.durationMs / 1000}s, stato ${it.status})") }
        }
        if (recentSocialPosts.isNotEmpty()) {
            sb.appendLine("\nBOZZE SOCIAL RECENTI:")
            recentSocialPosts.take(4).forEach { sb.appendLine("- [${it.platform}] ${it.title} (${it.status})") }
        }

        sb.appendLine("\nMETEO REALE (${weather?.cityName ?: profile?.cityName ?: "Non disponibile"}):")
        if (weather != null) {
            sb.appendLine(
                "Attuale: ${weather.currentTempC}°C (percepita ${weather.apparentTempC}°C), ${weather.conditionLabelIt}, umidità ${weather.humidityPercent}%, vento ${weather.windSpeedKmh} km/h. Fonte: Open-Meteo."
            )
            weather.daily.take(3).forEach {
                sb.appendLine("Previsione ${it.dateLabel}: min ${it.minTempC}°C / max ${it.maxTempC}°C, pioggia ${it.precipitationProb}%")
            }
        } else {
            sb.appendLine("Dati meteo non ancora caricati o rete assente.")
        }

        val screenSummary = com.example.control.AurelAccessibilityService.instance?.captureScreenSummary().orEmpty()
        if (screenSummary.isNotBlank()) {
            sb.appendLine("\nCONTESTO SCHERMATA ATTUALE SUL DISPOSITIVO:")
            sb.appendLine(screenSummary)
        }

        sb.appendLine("\nAGENDA, PROMEMORIA E ATTIVITÀ IN MEMORIA LOCALE:")
        val pending = agendaItems.filter { !it.completed }
        if (pending.isEmpty()) {
            sb.appendLine("Nessun elemento in sospeso in agenda Aurel.")
        } else {
            val fmt = DateTimeFormatter.ofPattern("dd/MM HH:mm", Locale.ITALIAN)
            pending.take(15).forEach { item ->
                val whenStr = if (item.scheduledAtEpochMs > 0L) {
                    Instant.ofEpochMilli(item.scheduledAtEpochMs).atZone(ZoneId.systemDefault()).format(fmt)
                } else "Senza orario"
                sb.appendLine("- [${item.itemType}][${item.priority}] ${item.title} ($whenStr) ${item.notes ?: ""}")
            }
        }

        sb.appendLine("\nCALENDARIO DISPOSITIVO (se autorizzato):")
        if (deviceEvents.isEmpty()) {
            sb.appendLine("Nessun evento letto dal calendario di sistema (permesso non concesso o calendario vuoto).")
        } else {
            val fmt = DateTimeFormatter.ofPattern("dd/MM HH:mm", Locale.ITALIAN)
            deviceEvents.take(8).forEach { ev ->
                val startStr = Instant.ofEpochMilli(ev.startEpochMs).atZone(ZoneId.systemDefault()).format(fmt)
                sb.appendLine("- ${ev.title} ($startStr) ${ev.location ?: ""}")
            }
        }

        sb.appendLine("\nNOTIZIE VERIFICATE IN TEMPO REALE:")
        if (news.isEmpty()) {
            sb.appendLine("Feed notizie momentaneamente non disponibili.")
        } else {
            news.take(14).forEach { art ->
                sb.appendLine("- [${art.category} | ${art.sourceName}] ${art.title} | URL: ${art.sourceUrl} | Sintesi: ${art.summary}")
            }
        }

        sb.appendLine("\nMERCATI FINANZIARI REALI:")
        if (markets != null) {
            sb.appendLine("Tassi BCE (${markets.fxDate}): " + markets.rates.joinToString(", ") { "${it.pair}=${String.format(Locale.US, "%.4f", it.rate)}" })
            if (markets.cryptos.isNotEmpty()) {
                sb.appendLine("Crypto EUR (CoinGecko): " + markets.cryptos.joinToString(", ") { "${it.symbol}: €${String.format(Locale.US, "%.0f", it.priceEur)} (${String.format(Locale.US, "%.2f", it.change24hPercent)}%)" })
            }
        } else {
            sb.appendLine("Quotazioni mercati non disponibili.")
        }

        return sb.toString()
    }
}
