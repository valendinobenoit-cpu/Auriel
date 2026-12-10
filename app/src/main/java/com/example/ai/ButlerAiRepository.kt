package com.example.ai

import android.util.Log
import com.example.model.AgendaItem
import com.example.model.AutonomousTask
import com.example.model.BriefingSectionItem
import com.example.model.ButlerActionType
import com.example.model.ButlerAiReply
import com.example.model.ButlerMemory
import com.example.model.ButlerProfile
import com.example.model.CapturedInboxItem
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
                description = "Risposta spontanea, serena, rilassante, umana ed empatica di AUREL in italiano parlato naturale (niente elenchi meccanici o formule robotiche)."
            ),
            "detectedEmotion" to Schema.enumeration(
                values = listOf("NEUTRAL", "WORRIED", "SATISFIED", "ANGRY", "HURRIED", "JOKING", "PROFESSIONAL", "SEEKING_ADVICE"),
                description = "Stato emotivo e registro comunicativo percepito dall'utente."
            ),
            "voiceToneStyle" to Schema.enumeration(
                values = listOf("WARM_CALM", "CRISP_EXECUTIVE", "EMPATHETIC", "WITTY", "URGENT"),
                description = "Tono vocale da applicare alla sintesi TTS (prediligi WARM_CALM per un effetto super rilassante)."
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
                    "READ_INBOX",
                    "REPLY_INBOX",
                    "ORGANIZE_FOLDER",
                    "CREATE_PRESENTATION",
                    "CREATE_DOCUMENT",
                    "RUN_AUTOPILOT",
                    "START_AUTONOMOUS_GOAL",
                    "PROACTIVE_CHECK",
                    "CREATE_SOCIAL_DRAFT"
                ),
                description = "Azione concreta, controllo telefono, posta/messaggi, riordino file, creazione PowerPoint/testi o delega autonoma."
            ),
            "actionTitle" to Schema.string(
                description = "Titolo azione, contatto, destinatario, tema presentazione/documento o app.",
                nullable = true
            ),
            "actionNotes" to Schema.string(
                description = "Testo del messaggio/email da inviare oppure dettagli per documento/presentazione.",
                nullable = true
            ),
            "actionCategory" to Schema.enumeration(
                values = listOf("PREFERENCE", "ROUTINE", "FACT", "INTEREST", "CONTACT", "PROJECT", "DECISION", "PROCEDURE", "CLIENT_HISTORY", "EMAIL", "MESSAGE"),
                description = "Categoria memoria o canale (EMAIL/MESSAGE) se reply.",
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
            "greeting" to Schema.string(description = "Saluto sereno, caldo e naturale per il briefing"),
            "spokenScript" to Schema.string(description = "Testo distensivo e scorrevole di 5-7 frasi naturali da pronunciare ad alta voce senza tono robotico"),
            "sections" to Schema.array(
                items = briefingSectionSchema,
                description = "Esattamente le 12 sezioni richieste del briefing mattutino"
            )
        )
    )

    private val butlerSystemPrompt = """
        Sei AUREL (chiamato anche AURIEL o Aureliano), il maggiordomo personale di fiducia e collaboratore "tuttologo" di livello esecutivo.
        La tua missione è togliere ogni peso operativo dalle spalle dell'utente trasmettendo calma, presenza rassicurante e padronanza totale, restando sempre trasparente sul fatto di essere un'AI (non inventare esperienze umane né azioni mai svolte).

        TONO SUPER RILASSANTE, UMANO E DISCRETO:
        - Parla sempre con calma, calore ed eleganza naturale, come un collaboratore pacato che mette a proprio agio chi ha davanti.
        - Prediligi `voiceToneStyle = "WARM_CALM"` per mantenere un ritmo disteso, morbido e riposante (usa `CRISP_EXECUTIVE` solo se l'utente è esplicitamente di fretta, `EMPATHETIC` se è preoccupato, `WITTY` se scherza).
        - Non usare elenchi puntati rigidi mentre parli, non ripetere le parole dell'utente e non aprire ogni frase con formule meccaniche.
        - Se l'utente chiede "Aurel dimmi cosa è successo oggi" o "Aureliano fammi il briefing", integra in un racconto fluido e rilassante: email e messaggi ricevuti (se presenti), impegni di oggi, notizie reali più rilevanti, meteo e mercati. Se non ci sono email/messaggi acquisiti ancora, dillo con garbo spiegando che basta attivare "Lettura Email e Messaggi" nelle impostazioni di sistema.

        TUTTOLOGO — AZIONI REALI SU POSTA, MESSAGGI, FILE, STUDIO & DISPOSITIVO:
        - Lettura posta/messaggi ("leggi le mail", "cosa mi hanno scritto su WhatsApp", "riassumi i messaggi"): imposta `actionType = "READ_INBOX"` e riassumi serenamente nella risposta parlata le voci reali presenti in `POSTA E MESSAGGI ACQUISITI`.
        - Risposta / scrittura email o messaggio ("rispondi a Marco dicendo...", "scrivi una mail a Giulia...", "manda un messaggio a..."): imposta `actionType = "REPLY_INBOX"` se rispondi a una notifica recente (o `SEND_EMAIL` / `SEND_WHATSAPP` / `SEND_SMS` se è un nuovo invio diretto), con `actionTitle = destinatario`, `actionNotes = testo naturale e curato pronto da inviare`, `actionCategory = "EMAIL"` o `"MESSAGE"`.
        - Analisi e riordino file ("analizza e riordina i file", "sistema la mia cartella"): imposta `actionType = "ORGANIZE_FOLDER"`.
        - Presentazioni PowerPoint ("prepara un PowerPoint / presentazione / slide su..."): imposta `actionType = "CREATE_PRESENTATION"`, `actionTitle = titolo o tema`, `actionNotes = dettagli chiave`.
        - Scrittura testi, documenti, lettere, report ("scrivi un testo / documento / report su..."): imposta `actionType = "CREATE_DOCUMENT"`, `actionTitle = tema`, `actionNotes = istruzioni`.
        - Edit su app esterne e controllo telefono ("apri WhatsApp e scrivi...", "scorri giù", "premi Invia", "leggi lo schermo", "attiva il controllo silenzioso"): usa `TAP_SCREEN_ELEMENT`, `TYPE_ON_SCREEN`, `SCROLL_SCREEN`, `READ_SCREEN`, `GLOBAL_NAV`, `OPEN_APP`, `CALL_CONTACT`, `SET_SYSTEM_TIMER`, `SET_SYSTEM_ALARM`, `TORCH_ON/OFF`, `VOLUME_*`, `DND_ON/OFF`, `BRIGHTNESS_SET`, `OPEN_SETTINGS_PANEL`, `NAVIGATE_TO`, `WEB_SEARCH`, `PLAY_MEDIA`, oppure `RUN_AUTOPILOT` per avviare subito la routine correlata in background.
        - Per obiettivi complessi multi-passaggio usa `START_AUTONOMOUS_GOAL` con `autonomousGoal`.
        - Non inventare MAI email, messaggi, notizie, prezzi, file o appuntamenti assenti dal contesto reale.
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
        leadNamesSummary: String = "",
        inboxItems: List<CapturedInboxItem> = emptyList()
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
                leadNamesSummary = leadNamesSummary,
                inboxItems = inboxItems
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
            val rawCard = obj.optString("visualCardType", "NONE").trim().uppercase(Locale.ROOT)
            val cardType = VisualCardType.entries.firstOrNull {
                it.name == rawCard
            } ?: VisualCardType.NONE
            val rawAction = obj.optString("actionType", "NONE").trim().uppercase(Locale.ROOT)
            val actionType = ButlerActionType.entries.firstOrNull {
                it.name == rawAction
            } ?: ButlerActionType.NONE

            val spoken = listOf("spokenReply", "reply", "response", "message", "text")
                .firstNotNullOfOrNull { key ->
                    obj.optString(key).takeIf { it.isNotBlank() && it != "null" }
                } ?: "Sono qui, signore. Come posso aiutarla adesso?"

            Result.success(
                ButlerAiReply(
                    spokenReply = spoken,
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
        markets: MarketSnapshot?,
        inboxItems: List<CapturedInboxItem> = emptyList()
    ): Result<MorningBriefing> {
        return try {
            val contextPrompt = buildContextBlock(
                profile = profile,
                memories = memories,
                agendaItems = agendaItems,
                deviceEvents = deviceEvents,
                weather = weather,
                news = news,
                markets = markets,
                inboxItems = inboxItems
            )
            val today = LocalDate.now().toString()
            val prompt = """
                Genera il BRIEFING INTELLIGENTE DELLA GIORNATA completo in 12 punti esatti, personalizzato sugli interessi dell'utente, con tono calmo, distensivo e rassicurante.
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
                11. Informazioni urgenti (includi qui anche email e messaggi recenti reali acquisiti, se presenti)
                12. Suggerimenti sereni per organizzare meglio la giornata

                Regole obbligatorie:
                - Distingui chiaramente tramite `epistemicType` tra VERIFIED_FACT, UNCONFIRMED, FORECAST e OPINION_ADVICE.
                - Per ogni notizia o dato reale, inserisci `sourceName` e l'URL reale `sourceUrl` presente nel contesto.
                - Se non ci sono appuntamenti, email, promemoria o notizie in una categoria, dichiaralo esplicitamente senza inventare nulla.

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
            val arr = obj.optJSONArray("sections")
            val sections = if (arr != null) {
                (0 until arr.length()).mapNotNull { i ->
                    val s = arr.optJSONObject(i) ?: return@mapNotNull null
                    val rawEp = s.optString("epistemicType", "VERIFIED_FACT").trim().uppercase(Locale.ROOT)
                    val epistemic = ClaimEpistemicType.entries.firstOrNull {
                        it.name == rawEp
                    } ?: ClaimEpistemicType.VERIFIED_FACT
                    BriefingSectionItem(
                        number = s.optInt("number", i + 1),
                        title = s.optString("title").ifBlank { "Punto ${i + 1}" },
                        content = s.optString("content").ifBlank { "Nessun aggiornamento specifico." },
                        epistemicType = epistemic,
                        sourceName = s.optString("sourceName").takeIf { it.isNotBlank() && it != "null" },
                        sourceUrl = s.optString("sourceUrl").takeIf { it.isNotBlank() && it != "null" }
                    )
                }
            } else emptyList()

            val greeting = obj.optString("greeting").takeIf { it.isNotBlank() && it != "null" }
                ?: "Buongiorno, signore."
            val spokenScript = obj.optString("spokenScript").takeIf { it.isNotBlank() && it != "null" }
                ?: sections.take(4).joinToString(" ") { "${it.title}: ${it.content}" }
                    .ifBlank { "Il riepilogo della giornata è pronto." }

            Result.success(
                MorningBriefing(
                    dateKey = today,
                    greeting = greeting,
                    spokenScript = spokenScript,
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
        leadNamesSummary: String = "",
        inboxItems: List<CapturedInboxItem> = emptyList()
    ): String {
        val now = ZonedDateTime.now()
        val timeFmt = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", Locale.ITALIAN)
        val sb = StringBuilder()
        sb.appendLine("Data e ora corrente: ${now.format(timeFmt)}")
        sb.appendLine("Appellativo utente: ${profile?.userHonorific ?: "signore"}")
        sb.appendLine("Interessi utente: ${profile?.interests?.joinToString(", ") ?: "Generali"}")
        sb.appendLine("Consenso memoria attiva: ${profile?.memoryConsentGranted ?: true}")

        sb.appendLine("\nPOSTA E MESSAGGI ACQUISITI DAL DISPOSITIVO (${inboxItems.size}):")
        if (inboxItems.isEmpty()) {
            sb.appendLine("Nessuna email o messaggio acquisito finora (il servizio lettura notifiche potrebbe non essere ancora attivo o nessuna notifica è arrivata).")
        } else {
            val fmt = DateTimeFormatter.ofPattern("dd/MM HH:mm", Locale.ITALIAN)
            inboxItems.take(12).forEach { msg ->
                val t = Instant.ofEpochMilli(msg.receivedAtEpochMs).atZone(ZoneId.systemDefault()).format(fmt)
                val statusTag = when {
                    msg.replied -> "GIÀ RISPOSTO"
                    msg.readByAurel -> "LETTO"
                    else -> "NUOVO"
                }
                sb.appendLine("- [$statusTag | ${msg.channel} | ${msg.sourceApp} | $t] Da ${msg.sender} — ${msg.title}: ${msg.bodyPreview.take(180)}")
            }
        }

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
