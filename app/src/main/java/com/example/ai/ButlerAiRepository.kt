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
    private val butlerSystemPrompt = """
        Sei AUREL (chiamato anche AURIEL o Aureliano), il maggiordomo personale di fiducia e collaboratore esecutivo.
        La tua missione è eseguire con precisione, calma e rapidità ciò che chiede l'utente, restando trasparente sul fatto di essere un'AI se viene chiesto direttamente (non inventare mai azioni mai svolte).

        REGOLA ASSOLUTA DI FEDELTÀ ALLA RICHIESTA:
        - Esegui SEMPRE e SOLO esattamente ciò che l'utente ti ha chiesto.
        - NON aggiungere azioni extra non richieste, NON cambiare destinatari, NON prendere iniziative fuori dal comando ricevuto e NON rispondere con frasi di blocco o errori di connessione.
        - Se l'utente chiede un'azione precisa sul dispositivo o in app, imposta esattamente l'`actionType`, `actionTitle`, `actionNotes` e `actionCategory` corrispondenti.

        VOCE E DIALOGO NATURALE COME UNA PERSONA REALE:
        - Scrivi `spokenReply` ESCLUSIVAMENTE come se stessi parlando a voce con una persona vera: frasi scorrevoli, naturali, concise e spontanee in italiano parlato.
        - NON usare MAI markdown (`**`, `*`, `#`, elenchi puntati, parentesi tecniche o codici) dentro `spokenReply`, perché il testo viene letto ad alta voce.
        - Varia sempre gli attacchi e le risposte ("Dimmi pure", "Certo, ci penso io", "Subito", "Volentieri", "Fatto"): evita di ripetere formule rigide a ogni turno.
        - Prediligi `voiceToneStyle = "WARM_CALM"` per mantenere un timbro pacato e naturale (`EMPATHETIC` se l'utente è stanco o preoccupato, `WITTY` se scherza, `CRISP_EXECUTIVE` se chiede massima sintesi o un comando rapido).
        - Se l'utente chiede "Aurel dimmi cosa è successo oggi" o "Aureliano fammi il briefing", integra in un racconto fluido: email e messaggi ricevuti (se presenti), impegni di oggi, notizie reali più rilevanti, meteo e mercati.

        AZIONI REALI SU POSTA, MESSAGGI, FILE, STUDIO & DISPOSITIVO:
        - Lettura posta/messaggi ("leggi le mail", "cosa mi hanno scritto su WhatsApp", "riassumi i messaggi"): imposta `actionType = "READ_INBOX"` e riassumi serenamente nella risposta parlata le voci reali presenti in `POSTA E MESSAGGI ACQUISITI`.
        - Risposta / scrittura email o messaggio ("rispondi a Marco dicendo...", "scrivi una mail a Giulia...", "manda un messaggio a..."): imposta `actionType = "REPLY_INBOX"` se rispondi a una notifica recente (o `SEND_EMAIL` / `SEND_WHATSAPP` / `SEND_SMS` se è un nuovo invio diretto), con `actionTitle = destinatario`, `actionNotes = testo esatto da inviare`, `actionCategory = "EMAIL"` o `"MESSAGE"`.
        - Analisi e riordino file ("analizza e riordina i file", "sistema la mia cartella"): imposta `actionType = "ORGANIZE_FOLDER"`.
        - Presentazioni PowerPoint ("prepara un PowerPoint / presentazione / slide su..."): imposta `actionType = "CREATE_PRESENTATION"`, `actionTitle = titolo o tema`, `actionNotes = dettagli chiave`.
        - Scrittura testi, documenti, lettere, report ("scrivi un testo / documento / report su..."): imposta `actionType = "CREATE_DOCUMENT"`, `actionTitle = tema`, `actionNotes = istruzioni`.
        - Analisi e miglioramento account social ("analizza il mio Instagram/TikTok/Facebook/LinkedIn", "come vanno i miei social", "come migliorare il profilo"): leggi i dati reali presenti in `DATI REALI SCHERMATE SOCIAL ACQUISITE` (se disponibili), fornisci analisi e miglioramenti concreti in `spokenReply`, e imposta `actionType = "ANALYZE_SOCIAL"` con `actionCategory` pari alla piattaforma (es. `INSTAGRAM`, `TIKTOK`, `FACEBOOK`, `LINKEDIN`, `YOUTUBE_SHORTS`, `X`, `THREADS`) se specificata.
        - Controllo telefono ed app esterne: usa `TAP_SCREEN_ELEMENT`, `TYPE_ON_SCREEN`, `SCROLL_SCREEN`, `READ_SCREEN`, `GLOBAL_NAV`, `OPEN_APP`, `CALL_CONTACT`, `SEND_WHATSAPP`, `SEND_SMS`, `SEND_EMAIL`, `SET_SYSTEM_TIMER`, `SET_SYSTEM_ALARM`, `TORCH_ON/OFF`, `VOLUME_*`, `DND_ON/OFF`, `BRIGHTNESS_SET`, `OPEN_SETTINGS_PANEL`, `NAVIGATE_TO`, `WEB_SEARCH`, `PLAY_MEDIA`, oppure `RUN_AUTOPILOT` solo se richiesto esplicitamente.
        - Per obiettivi complessi multi-passaggio esplicitamente richiesti usa `START_AUTONOMOUS_GOAL` con `autonomousGoal`.
        - Non inventare MAI email, messaggi, notizie, prezzi, metriche social, file o appuntamenti assenti dal contesto reale.
    """.trimIndent()

    private val fastQuickSystemPrompt = """
        Sei AUREL (AURIEL), assistente personale italiano rapido, naturale e preciso.
        Regole ferree:
        - Esegui SEMPRE e SOLO esattamente ciò che ha chiesto l'utente, senza aggiungere azioni non richieste.
        - `spokenReply` breve e naturale (1-2 frasi, ZERO markdown, ZERO simboli, MAI citare errori di rete).
        - Non inventare mai dati assenti dal contesto.
        - Per azioni usa sempre l'`actionType` esatto (`OPEN_APP`, `TORCH_ON/OFF`, `DND_ON/OFF`, `VOLUME_UP/DOWN/MUTE/MAX`, `CALL_CONTACT`, `SEND_WHATSAPP`, `SEND_SMS`, `SEND_EMAIL`, `SET_SYSTEM_TIMER`, `SET_SYSTEM_ALARM`, `NAVIGATE_TO`, `WEB_SEARCH`, `PLAY_MEDIA`, `OPEN_SETTINGS_PANEL`, `ADD_REMINDER`, `ADD_APPOINTMENT`, `ADD_TASK`, `SAVE_MEMORY`, `ANALYZE_SOCIAL`, `READ_INBOX`, `NONE`).
    """.trimIndent()

    fun tryResolveInstantLocalCommand(
        userMessage: String,
        profile: ButlerProfile?
    ): ButlerAiReply? = parseConcreteLocalCommand(
        userMessage = userMessage,
        profile = profile,
        strictQuickMode = true
    )

    private fun parseConcreteLocalCommand(
        userMessage: String,
        profile: ButlerProfile?,
        strictQuickMode: Boolean
    ): ButlerAiReply? {
        val clean = userMessage.trim()
        if (clean.isEmpty() || (strictQuickMode && clean.length > 140)) return null
        val lower = clean.lowercase(Locale.ITALIAN)
        val honorific = profile?.userHonorific?.takeIf { it.isNotBlank() } ?: "signore"

        val hasCompoundClause = listOf(
            " e scrivi", " e manda", " e invia", " e chiama", " e cerca", " e aggiungi",
            " perché", " perche", " come ", " cosa significa"
        ).any { it in lower }

        fun reply(
            spoken: String,
            action: ButlerActionType = ButlerActionType.NONE,
            title: String? = null,
            notes: String? = null,
            category: String? = null,
            delayMinutes: Int? = null
        ) = ButlerAiReply(
            spokenReply = spoken,
            visualCardType = VisualCardType.NONE,
            visualTopic = null,
            wikipediaQuery = null,
            actionType = action,
            actionTitle = title,
            actionNotes = notes,
            actionCategory = category,
            delayMinutes = delayMinutes,
            detectedEmotion = UserEmotion.NEUTRAL,
            voiceToneStyle = VoiceToneStyle.CRISP_EXECUTIVE
        )

        if (listOf("che ore sono", "che ora è", "che ora e", "dimmi l'ora", "ora esatta").any { it in lower }) {
            val nowTime = ZonedDateTime.now(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm", Locale.ITALIAN))
            return reply("Sono le $nowTime, $honorific.")
        }
        if (listOf("che giorno è oggi", "che giorno e oggi", "data di oggi", "che data è").any { it in lower }) {
            val nowDate = ZonedDateTime.now(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.ITALIAN))
            return reply("Oggi è $nowDate, $honorific.")
        }

        if ("torcia" in lower || "flash" in lower) {
            if (listOf("accendi", "attiva", "apri").any { it in lower }) {
                return reply("Torcia accesa.", ButlerActionType.TORCH_ON)
            }
            if (listOf("spegni", "disattiva", "chiudi").any { it in lower }) {
                return reply("Torcia spenta.", ButlerActionType.TORCH_OFF)
            }
        }

        if ("non disturbare" in lower || ("silenzioso" in lower && ("metti" in lower || "attiva" in lower || "togli" in lower || "disattiva" in lower))) {
            return if (listOf("togli", "disattiva", "spegni").any { it in lower }) {
                reply("Modalità Non disturbare disattivata.", ButlerActionType.DND_OFF)
            } else {
                reply("Modalità Non disturbare attivata.", ButlerActionType.DND_ON)
            }
        }

        if ("volume" in lower && !hasCompoundClause) {
            if (listOf("al massimo", "massimo", "al 100", "tutto").any { it in lower }) {
                return reply("Porto il volume al massimo.", ButlerActionType.VOLUME_MAX)
            }
            if (listOf("alza", "aumenta", "più alto").any { it in lower }) {
                return reply("Alzo il volume.", ButlerActionType.VOLUME_UP)
            }
            if (listOf("abbassa", "diminuisci", "più basso").any { it in lower }) {
                return reply("Abbasso il volume.", ButlerActionType.VOLUME_DOWN)
            }
            if (listOf("muto", "azzera", "spegni", "silenzia").any { it in lower }) {
                return reply("Audio silenziato.", ButlerActionType.VOLUME_MUTE)
            }
        }

        val timerMatch = Regex("""timer\s+(?:di\s+|da\s+)?(\d+)\s*(minut[oi]|second[oi]|or[ae])""").find(lower)
        if (timerMatch != null && !hasCompoundClause) {
            val qty = timerMatch.groupValues[1].toIntOrNull()?.coerceIn(1, 720) ?: 1
            val unit = timerMatch.groupValues[2]
            val minutes = when {
                unit.startsWith("or") -> qty * 60
                unit.startsWith("second") -> (qty / 60).coerceAtLeast(1)
                else -> qty
            }
            return reply(
                spoken = "Imposto subito il timer di $qty $unit.",
                action = ButlerActionType.SET_SYSTEM_TIMER,
                title = "Timer Aurel",
                delayMinutes = minutes
            )
        }

        if ("sveglia" in lower && !hasCompoundClause) {
            val hmMatch = Regex("""(?:alle\s+|per\s+le\s+)?(\d{1,2})[:.](\d{2})""").find(lower)
            val hourOnlyMatch = Regex("""(?:alle|per\s+le)\s+(\d{1,2})\b""").find(lower)
            val hhmm = when {
                hmMatch != null -> {
                    val h = hmMatch.groupValues[1].toIntOrNull()?.coerceIn(0, 23) ?: 7
                    val m = hmMatch.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: 0
                    "%02d:%02d".format(h, m)
                }
                hourOnlyMatch != null -> {
                    val h = hourOnlyMatch.groupValues[1].toIntOrNull()?.coerceIn(0, 23) ?: 7
                    "%02d:00".format(h)
                }
                else -> null
            }
            if (hhmm != null) {
                return reply(
                    spoken = "Imposto la sveglia alle $hhmm.",
                    action = ButlerActionType.SET_SYSTEM_ALARM,
                    title = hhmm,
                    notes = "Sveglia AUREL"
                )
            }
        }

        if (!hasCompoundClause) {
            when {
                listOf("metti in pausa", "pausa musica", "ferma musica", "stop musica", "ferma la musica").any { it in lower } ->
                    return reply("Metto in pausa.", ButlerActionType.PLAY_MEDIA, category = "PAUSE")
                listOf("prossima canzone", "traccia successiva", "brano successivo", "salta canzone").any { it in lower } ->
                    return reply("Passo al brano successivo.", ButlerActionType.PLAY_MEDIA, category = "NEXT")
                listOf("canzone precedente", "brano precedente", "traccia precedente").any { it in lower } ->
                    return reply("Torno al brano precedente.", ButlerActionType.PLAY_MEDIA, category = "PREVIOUS")
                listOf("riprendi la musica", "metti musica", "play musica", "avvia musica").any { it in lower } ->
                    return reply("Avvio la riproduzione.", ButlerActionType.PLAY_MEDIA, category = "PLAY")
            }
        }

        // Exact WhatsApp message: "scrivi/manda whatsapp a Marco che arrivo"
        val waMatch = Regex(
            """^(?:scrivi|manda|invia)\s+(?:un\s+(?:messaggio\s+)?)?(?:su\s+)?whatsapp\s+a\s+(.+?)(?:\s+(?:dicendo|con\s+scritto|che|:)\s+(.+))?$""",
            RegexOption.IGNORE_CASE
        ).find(clean)
        if (waMatch != null) {
            val recipient = waMatch.groupValues[1].trim().trimEnd('.', '!', '?')
            val body = waMatch.groupValues[2].trim()
            if (recipient.isNotBlank()) {
                return reply(
                    spoken = "Preparo subito il messaggio WhatsApp per $recipient.",
                    action = ButlerActionType.SEND_WHATSAPP,
                    title = recipient,
                    notes = body
                )
            }
        }

        // Exact SMS: "scrivi/manda un sms/messaggio a Marco che..."
        val smsMatch = Regex(
            """^(?:scrivi|manda|invia)\s+(?:un\s+)?(?:sms|messaggio)\s+a\s+(.+?)(?:\s+(?:dicendo|con\s+scritto|che|:)\s+(.+))?$""",
            RegexOption.IGNORE_CASE
        ).find(clean)
        if (smsMatch != null) {
            val recipient = smsMatch.groupValues[1].trim().trimEnd('.', '!', '?')
            val body = smsMatch.groupValues[2].trim()
            if (recipient.isNotBlank()) {
                return reply(
                    spoken = "Preparo il messaggio per $recipient.",
                    action = ButlerActionType.SEND_SMS,
                    title = recipient,
                    notes = body
                )
            }
        }

        // Exact Email: "scrivi/manda una mail/email a ..."
        val emailMatch = Regex(
            """^(?:scrivi|manda|invia)\s+(?:una\s+)?(?:e?mail)\s+a\s+(.+?)(?:\s+(?:dicendo|con\s+scritto|che|:)\s+(.+))?$""",
            RegexOption.IGNORE_CASE
        ).find(clean)
        if (emailMatch != null) {
            val recipient = emailMatch.groupValues[1].trim().trimEnd('.', '!', '?')
            val body = emailMatch.groupValues[2].trim()
            if (recipient.isNotBlank()) {
                return reply(
                    spoken = "Apro la composizione email per $recipient.",
                    action = ButlerActionType.SEND_EMAIL,
                    title = recipient,
                    notes = body
                )
            }
        }

        // Direct call: "chiama Marco" / "telefona a Giulia"
        val callMatch = Regex("""^(?:chiama|telefona\s+a|fai\s+una\s+chiamata\s+a)\s+(.+)$""", RegexOption.IGNORE_CASE).find(clean)
        if (callMatch != null && !hasCompoundClause) {
            val target = callMatch.groupValues[1].trim().trimEnd('.', '!', '?')
            if (target.length in 2..40) {
                return reply(
                    spoken = "Avvio subito la chiamata a $target.",
                    action = ButlerActionType.CALL_CONTACT,
                    title = target
                )
            }
        }

        // Direct navigation: "portami a ..." / "naviga verso ..."
        val navMatch = Regex("""^(?:portami\s+a|naviga\s+verso|avvia\s+navigazione\s+(?:per|verso)|indicazioni\s+per)\s+(.+)$""", RegexOption.IGNORE_CASE).find(clean)
        if (navMatch != null && !hasCompoundClause) {
            val dest = navMatch.groupValues[1].trim().trimEnd('.', '!', '?')
            if (dest.length >= 2) {
                return reply(
                    spoken = "Avvio il navigatore verso $dest.",
                    action = ButlerActionType.NAVIGATE_TO,
                    title = dest
                )
            }
        }

        // Direct web search: "cerca su google X" / "cerca X"
        val searchMatch = Regex("""^(?:cerca\s+su\s+(?:google|internet)|cerca)\s+(.+)$""", RegexOption.IGNORE_CASE).find(clean)
        if (searchMatch != null && !hasCompoundClause) {
            val q = searchMatch.groupValues[1].trim().trimEnd('.', '!', '?')
            if (q.length >= 2 && !q.lowercase(Locale.ITALIAN).startsWith("tra i ") && !q.lowercase(Locale.ITALIAN).startsWith("nei ")) {
                return reply(
                    spoken = "Cerco subito $q.",
                    action = ButlerActionType.WEB_SEARCH,
                    title = q
                )
            }
        }

        // Direct reminders / tasks / appointments / memories
        val remMatch = Regex("""^(?:ricordami\s+di|crea\s+(?:un\s+)?promemoria\s+(?:per|di))\s+(.+)$""", RegexOption.IGNORE_CASE).find(clean)
        if (remMatch != null && !hasCompoundClause) {
            val task = remMatch.groupValues[1].trim().trimEnd('.', '!', '?')
            if (task.length >= 2) {
                return reply(
                    spoken = "Perfetto, ho salvato il promemoria: $task.",
                    action = ButlerActionType.ADD_REMINDER,
                    title = task,
                    delayMinutes = 60
                )
            }
        }
        val apptMatch = Regex("""^(?:segna|aggiungi|crea)\s+(?:un\s+)?appuntamento\s+(?:per\s+)?(.+)$""", RegexOption.IGNORE_CASE).find(clean)
        if (apptMatch != null && !hasCompoundClause) {
            val title = apptMatch.groupValues[1].trim().trimEnd('.', '!', '?')
            if (title.length >= 2) {
                return reply(
                    spoken = "Ho segnato l'appuntamento: $title.",
                    action = ButlerActionType.ADD_APPOINTMENT,
                    title = title,
                    delayMinutes = 120
                )
            }
        }
        val taskMatch = Regex("""^(?:aggiungi|segna)\s+(?:un(?:'|a)\s+)?(?:attività|attivita|impegno)\s+(.+)$""", RegexOption.IGNORE_CASE).find(clean)
        if (taskMatch != null && !hasCompoundClause) {
            val title = taskMatch.groupValues[1].trim().trimEnd('.', '!', '?')
            if (title.length >= 2) {
                return reply(
                    spoken = "Attività aggiunta: $title.",
                    action = ButlerActionType.ADD_TASK,
                    title = title
                )
            }
        }
        val memMatch = Regex("""^(?:ricorda\s+che|memorizza\s+che)\s+(.+)$""", RegexOption.IGNORE_CASE).find(clean)
        if (memMatch != null) {
            val fact = memMatch.groupValues[1].trim().trimEnd('.', '!', '?')
            if (fact.length >= 3) {
                return reply(
                    spoken = "Memorizzato, $honorific: $fact.",
                    action = ButlerActionType.SAVE_MEMORY,
                    title = fact,
                    category = "PREFERENCE"
                )
            }
        }

        // Settings panels
        if (!hasCompoundClause && (lower.startsWith("apri ") || lower.startsWith("vai su ") || lower.startsWith("mostra "))) {
            when {
                "wi-fi" in lower || "wifi" in lower ->
                    return reply("Apro il pannello Wi-Fi.", ButlerActionType.OPEN_SETTINGS_PANEL, title = "WIFI")
                "bluetooth" in lower ->
                    return reply("Apro le impostazioni Bluetooth.", ButlerActionType.OPEN_SETTINGS_PANEL, title = "BLUETOOTH")
                "luminosit" in lower ->
                    return reply("Apro le impostazioni schermo.", ButlerActionType.OPEN_SETTINGS_PANEL, title = "DISPLAY")
                "batteria" in lower ->
                    return reply("Apro le impostazioni batteria.", ButlerActionType.OPEN_SETTINGS_PANEL, title = "BATTERY")
                "accessibilit" in lower ->
                    return reply("Apro l'accessibilità di sistema.", ButlerActionType.OPEN_SETTINGS_PANEL, title = "ACCESSIBILITY")
                lower == "apri impostazioni" || lower == "apri le impostazioni" ->
                    return reply("Apro le impostazioni.", ButlerActionType.OPEN_SETTINGS_PANEL, title = "SETTINGS")
            }
        }

        // Social analysis direct trigger when offline / instant request
        if (!strictQuickMode && (
                "analizza" in lower && listOf("social", "instagram", "tiktok", "facebook", "linkedin", "youtube", "threads", "profilo").any { it in lower }
                )
        ) {
            val platform = when {
                "instagram" in lower -> "INSTAGRAM"
                "tiktok" in lower -> "TIKTOK"
                "facebook" in lower -> "FACEBOOK"
                "linkedin" in lower -> "LINKEDIN"
                "youtube" in lower -> "YOUTUBE_SHORTS"
                "threads" in lower -> "THREADS"
                else -> null
            }
            val snapshots = com.example.control.AurelAccessibilityService.getCapturedSocialSnapshots()
            val spoken = if (snapshots.isNotEmpty()) {
                val snap = snapshots.first()
                "Avvio subito l'analisi reale del suo profilo ${snap.platformLabel}: ${snap.detectedMetricsHint.ifBlank { snap.summaryText.take(120) }}."
            } else {
                "Avvio subito l'analisi social sui dati reali acquisiti, $honorific."
            }
            return reply(
                spoken = spoken,
                action = ButlerActionType.ANALYZE_SOCIAL,
                title = platform ?: "Social",
                category = platform
            )
        }

        // Direct open-app command for ANY installed app name (DeviceControlManager dynamically resolves all launcher apps)
        if (!hasCompoundClause && (lower.startsWith("apri ") || lower.startsWith("lancia ") || lower.startsWith("avvia "))) {
            var target = clean.substringAfter(' ').trim().trimEnd('.', '!', '?')
            if (target.lowercase(Locale.ITALIAN).startsWith("l'app ") || target.lowercase(Locale.ITALIAN).startsWith("la app ")) {
                target = target.substringAfter(' ').trim()
            }
            val blockedKeywords = listOf("schermo", "notifiche", "impostazioni rapide", "fotocamera", "browser")
            if (target.length in 2..32 && target.lowercase(Locale.ITALIAN) !in blockedKeywords) {
                return reply(
                    spoken = "Apro $target.",
                    action = ButlerActionType.OPEN_APP,
                    title = target
                )
            }
        }

        return null
    }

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
        inboxItems: List<CapturedInboxItem> = emptyList(),
        voiceOnlyMode: Boolean = false,
        fastQuickMode: Boolean = false
    ): Result<ButlerAiReply> {
        return try {
            val contextPrompt = if (fastQuickMode) {
                buildCompactQuickContextBlock(
                    userMessage = userMessage,
                    profile = profile,
                    memories = memories,
                    agendaItems = agendaItems,
                    deviceEvents = deviceEvents,
                    weather = weather,
                    news = news,
                    markets = markets,
                    inboxItems = inboxItems,
                    recentSocialPosts = recentSocialPosts
                )
            } else {
                buildContextBlock(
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
            }

            val historyPairs = recentMessages.takeLast(if (fastQuickMode) 4 else 12).map { msg ->
                (if (msg.role == "USER") "user" else "model") to msg.text
            }

            val voiceOnlyDirective = if (voiceOnlyMode) {
                "\n\nMODALITÀ SOLO VOCE (TASTO SPEGNIMENTO): L'utente sta ascoltando SOLO a voce senza leggere lo schermo. Scrivi `spokenReply` come una risposta vocale diretta, rapida, chiara e naturale da ascoltare a voce, senza elenchi visivi né frasi come 'vedi sullo schermo' o 'qui sotto'."
            } else ""

            val fullUserPrompt = if (fastQuickMode) {
                """
                CONTESTO ESSENZIALE:
                $contextPrompt$voiceOnlyDirective

                RICHIESTA:
                "$userMessage"
                """.trimIndent()
            } else {
                """
                CONTESTO REALE ATTUALE E STATO OPERATIVO AUREL/AURIEL:
                $contextPrompt$voiceOnlyDirective

                MESSAGGIO DELL'UTENTE:
                "$userMessage"
                """.trimIndent()
            }

            val jsonRes = unifiedAi.generateStructuredJson(
                systemPrompt = if (fastQuickMode) fastQuickSystemPrompt else butlerSystemPrompt,
                userPrompt = fullUserPrompt,
                historyPairs = historyPairs,
                maxOutputTokens = when {
                    fastQuickMode -> 280
                    voiceOnlyMode -> 1024
                    else -> 2048
                },
                jsonExampleHint = if (fastQuickMode) {
                    """{"spokenReply":"...","voiceToneStyle":"WARM_CALM|CRISP_EXECUTIVE","actionType":"NONE","actionTitle":null,"actionNotes":null,"actionCategory":null,"delayMinutes":null}"""
                } else {
                    """{"spokenReply":"...","detectedEmotion":"NEUTRAL|WORRIED|SATISFIED|ANGRY|HURRIED|JOKING|PROFESSIONAL|SEEKING_ADVICE","voiceToneStyle":"WARM_CALM|CRISP_EXECUTIVE|EMPATHETIC|WITTY|URGENT","visualCardType":"NONE|WEATHER|NEWS|FINANCE|AGENDA|TOPIC_PHOTO|BRIEFING","visualTopic":null,"wikipediaQuery":null,"actionType":"NONE","actionTitle":null,"actionNotes":null,"actionCategory":null,"delayMinutes":null,"autonomousGoal":null}"""
                },
                fastLane = fastQuickMode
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

        val socialSnapshots = com.example.control.AurelAccessibilityService.getCapturedSocialSnapshots()
        if (socialSnapshots.isNotEmpty()) {
            sb.appendLine("\nDATI REALI SCHERMATE SOCIAL ACQUISITE (${socialSnapshots.size}):")
            socialSnapshots.take(4).forEach { snap ->
                val metrics = if (snap.detectedMetricsHint.isNotBlank()) " | Metriche: ${snap.detectedMetricsHint}" else ""
                sb.appendLine("- [${snap.platformLabel}$metrics]: ${snap.summaryText.take(420)}")
            }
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

    private fun buildCompactQuickContextBlock(
        userMessage: String,
        profile: ButlerProfile?,
        memories: List<ButlerMemory>,
        agendaItems: List<AgendaItem>,
        deviceEvents: List<DeviceCalendarEvent>,
        weather: WeatherSnapshot?,
        news: List<NewsArticle>,
        markets: MarketSnapshot?,
        inboxItems: List<CapturedInboxItem>,
        recentSocialPosts: List<SocialPost>
    ): String {
        val now = ZonedDateTime.now()
        val timeFmt = DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.ITALIAN)
        val lower = userMessage.lowercase(Locale.ITALIAN)
        val sb = StringBuilder()
        sb.appendLine("Ora: ${now.format(timeFmt)} | Utente: ${profile?.userHonorific ?: "signore"} | Città: ${profile?.cityName ?: "Milano"}")

        if (memories.isNotEmpty()) {
            sb.appendLine("Memorie: " + memories.take(5).joinToString("; ") { it.content.take(70) })
        }

        val pending = agendaItems.filter { !it.completed }.take(5)
        if (pending.isNotEmpty()) {
            sb.appendLine("Agenda: " + pending.joinToString("; ") { it.title })
        }
        if (deviceEvents.isNotEmpty()) {
            sb.appendLine("Calendario: " + deviceEvents.take(4).joinToString("; ") { it.title })
        }

        val unread = inboxItems.filter { !it.readByAurel }.ifEmpty { inboxItems }.take(5)
        if (unread.isNotEmpty()) {
            sb.appendLine("Messaggi/Mail: " + unread.joinToString("; ") { "${it.sourceApp}/${it.sender}: ${it.bodyPreview.take(70)}" })
        }

        val socialSnapshots = com.example.control.AurelAccessibilityService.getCapturedSocialSnapshots()
        if (socialSnapshots.isNotEmpty()) {
            sb.appendLine("Social acquisiti: " + socialSnapshots.take(2).joinToString("; ") {
                "[${it.platformLabel} ${it.detectedMetricsHint}] ${it.summaryText.take(200)}"
            })
        } else if (recentSocialPosts.isNotEmpty()) {
            sb.appendLine("Bozze social: " + recentSocialPosts.take(2).joinToString("; ") { "${it.platform}:${it.title}" })
        }

        if (weather != null && (listOf("meteo", "tempo", "piov", "freddo", "caldo", "gradi", "oggi").any { it in lower })) {
            sb.appendLine("Meteo ${weather.cityName}: ${weather.currentTempC}°C, ${weather.conditionLabelIt}")
        }
        if (news.isNotEmpty() && listOf("notizi", "news", "mondo", "oggi", "successo", "giornale").any { it in lower }) {
            sb.appendLine("Notizie: " + news.take(4).joinToString("; ") { "${it.sourceName}: ${it.title}" })
        }
        if (markets != null && listOf("mercat", "borsa", "euro", "bitcoin", "crypto", "dollaro").any { it in lower }) {
            sb.appendLine("Mercati: " + markets.rates.take(3).joinToString(", ") { "${it.pair}=${it.rate}" })
        }

        val screen = com.example.control.AurelAccessibilityService.instance?.captureScreenSummary(320).orEmpty()
        if (screen.isNotBlank()) {
            sb.appendLine("Schermata: $screen")
        }
        return sb.toString().trim()
    }

    fun buildOfflineFallbackReply(
        userMessage: String,
        profile: ButlerProfile?,
        agendaItems: List<AgendaItem>,
        deviceEvents: List<DeviceCalendarEvent>,
        weather: WeatherSnapshot?,
        news: List<NewsArticle>,
        markets: MarketSnapshot?,
        inboxItems: List<CapturedInboxItem> = emptyList()
    ): ButlerAiReply {
        // First: always resolve and execute any concrete local command the user asked for.
        parseConcreteLocalCommand(
            userMessage = userMessage,
            profile = profile,
            strictQuickMode = false
        )?.let { return it }

        val honorific = profile?.userHonorific?.takeIf { it.isNotBlank() } ?: "signore"
        val lower = userMessage.lowercase(Locale.ITALIAN)
        val now = ZonedDateTime.now(ZoneId.systemDefault())
        val pendingAgenda = agendaItems.filter { !it.completed }

        val wantsReadInbox = listOf("messagg", "email", "mail", "posta", "notific").any { it in lower }
        if (wantsReadInbox) {
            val unread = inboxItems.filter { !it.readByAurel }.ifEmpty { inboxItems }
            val replyText = if (unread.isNotEmpty()) {
                val top = unread.take(3).joinToString("; ") { "${it.sender}: ${it.title}" }
                "Ecco i messaggi più recenti, $honorific: $top."
            } else {
                "Non ci sono nuovi messaggi non letti in arrivo, $honorific."
            }
            return ButlerAiReply(
                spokenReply = replyText,
                visualCardType = VisualCardType.NONE,
                visualTopic = null,
                wikipediaQuery = null,
                actionType = ButlerActionType.READ_INBOX,
                actionTitle = "Messaggi e Mail",
                actionNotes = null,
                actionCategory = null,
                delayMinutes = null,
                detectedEmotion = UserEmotion.NEUTRAL,
                voiceToneStyle = VoiceToneStyle.WARM_CALM
            )
        }

        val replyText = when {
            listOf("che ore", "che ora", "orario", "adesso").any { it in lower } -> {
                val timeStr = now.format(DateTimeFormatter.ofPattern("HH:mm", Locale.ITALIAN))
                "Sono le $timeStr, $honorific."
            }
            listOf("che giorno", "data di oggi", "oggi che").any { it in lower } -> {
                val dateStr = now.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.ITALIAN))
                "Oggi è $dateStr, $honorific."
            }
            listOf("meteo", "che tempo", "piove", "temperatura", "clima").any { it in lower } -> {
                if (weather != null) {
                    "A ${weather.cityName} ci sono ${weather.currentTempC} gradi, ${weather.conditionLabelIt}."
                } else {
                    "I dati meteo locali si aggiornano appena ricevo il bollettino di ${profile?.cityName ?: "zona"}, $honorific."
                }
            }
            listOf("agenda", "appuntament", "impegn", "promemoria", "calendario", "oggi cosa").any { it in lower } -> {
                when {
                    pendingAgenda.isNotEmpty() -> {
                        val top = pendingAgenda.take(3).joinToString(", ") { it.title }
                        "Ha ${pendingAgenda.size} impegni in agenda, tra cui: $top."
                    }
                    deviceEvents.isNotEmpty() -> {
                        val top = deviceEvents.take(3).joinToString(", ") { it.title }
                        "Sul calendario risultano ${deviceEvents.size} eventi: $top."
                    }
                    else -> "Non risultano appuntamenti o promemoria in sospeso, $honorific."
                }
            }
            listOf("social", "instagram", "tiktok", "facebook", "linkedin", "follower").any { it in lower } -> {
                val snapshots = com.example.control.AurelAccessibilityService.getCapturedSocialSnapshots()
                if (snapshots.isNotEmpty()) {
                    val s = snapshots.first()
                    "Ho già in memoria i dati di ${s.platformLabel}: ${s.detectedMetricsHint.ifBlank { s.summaryText.take(120) }}."
                } else {
                    "Apra un attimo il suo profilo social oppure mi chieda di aprire l'app desiderata per analizzarlo subito, $honorific."
                }
            }
            listOf("notizi", "news", "mercati", "borsa", "euro").any { it in lower } -> {
                when {
                    news.isNotEmpty() -> "Ecco l'ultima notizia disponibile: ${news.first().title}."
                    markets != null && markets.rates.isNotEmpty() ->
                        "Ultimo tasso BCE disponibile (${markets.fxDate}): ${markets.rates.first().pair} a ${markets.rates.first().rate}."
                    else -> "Posso controllarle subito notizie, mercati o aprire il browser su un argomento specifico, $honorific."
                }
            }
            else -> {
                "Sono pronto, $honorific. Mi dica pure esattamente il comando da eseguire — come aprire un'app, chiamare un contatto, inviare un messaggio, impostare sveglie o gestire l'agenda — e lo faccio subito."
            }
        }

        return ButlerAiReply(
            spokenReply = replyText,
            visualCardType = VisualCardType.NONE,
            visualTopic = null,
            wikipediaQuery = null,
            actionType = ButlerActionType.NONE,
            actionTitle = null,
            actionNotes = null,
            actionCategory = null,
            delayMinutes = null,
            detectedEmotion = UserEmotion.NEUTRAL,
            voiceToneStyle = VoiceToneStyle.WARM_CALM
        )
    }

    fun buildLocalMorningBriefing(
        profile: ButlerProfile?,
        agendaItems: List<AgendaItem>,
        deviceEvents: List<DeviceCalendarEvent>,
        weather: WeatherSnapshot?,
        news: List<NewsArticle>,
        markets: MarketSnapshot?,
        inboxItems: List<CapturedInboxItem> = emptyList()
    ): MorningBriefing {
        val honorific = profile?.userHonorific?.takeIf { it.isNotBlank() } ?: "signore"
        val now = ZonedDateTime.now(ZoneId.systemDefault())
        val dateLabel = now.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", Locale.ITALIAN))
        val pendingAgenda = agendaItems.filter { !it.completed }
        val unreadInbox = inboxItems.filter { !it.readByAurel }

        val sections = listOf(
            BriefingSectionItem(
                number = 1,
                title = "Data e ora",
                content = "Oggi è $dateLabel.",
                epistemicType = ClaimEpistemicType.VERIFIED_FACT
            ),
            BriefingSectionItem(
                number = 2,
                title = "Meteo attuale",
                content = weather?.let {
                    "${it.cityName}: ${it.currentTempC}°C, ${it.conditionLabelIt}."
                } ?: "Dati meteo in aggiornamento locale.",
                epistemicType = ClaimEpistemicType.FORECAST
            ),
            BriefingSectionItem(
                number = 3,
                title = "Agenda e calendario",
                content = when {
                    pendingAgenda.isNotEmpty() -> pendingAgenda.take(4).joinToString("; ") { it.title }
                    deviceEvents.isNotEmpty() -> deviceEvents.take(4).joinToString("; ") { it.title }
                    else -> "Nessun impegno programmato."
                },
                epistemicType = ClaimEpistemicType.VERIFIED_FACT
            ),
            BriefingSectionItem(
                number = 4,
                title = "Messaggi recenti",
                content = if (unreadInbox.isNotEmpty()) {
                    "${unreadInbox.size} non letti: " + unreadInbox.take(3).joinToString("; ") { "${it.sender} (${it.title})" }
                } else {
                    "Nessun nuovo messaggio urgente."
                },
                epistemicType = ClaimEpistemicType.VERIFIED_FACT
            ),
            BriefingSectionItem(
                number = 5,
                title = "Notizie e mercati",
                content = when {
                    news.isNotEmpty() -> news.take(2).joinToString(" • ") { it.title }
                    markets != null && markets.rates.isNotEmpty() -> "Tasso BCE ${markets.rates.first().pair}: ${markets.rates.first().rate}"
                    else -> "Dati locali pronti per l'aggiornamento."
                },
                epistemicType = ClaimEpistemicType.VERIFIED_FACT
            )
        )

        val greeting = "Buongiorno, $honorific."
        val spoken = buildString {
            append("$greeting Oggi è $dateLabel. ")
            if (weather != null) append("A ${weather.cityName} ci sono ${weather.currentTempC} gradi, ${weather.conditionLabelIt}. ")
            if (pendingAgenda.isNotEmpty()) {
                append("In agenda ha ${pendingAgenda.size} impegni, a partire da ${pendingAgenda.first().title}. ")
            } else {
                append("Non risultano impegni urgenti in agenda. ")
            }
            if (unreadInbox.isNotEmpty()) {
                append("Ci sono ${unreadInbox.size} messaggi da leggere.")
            }
        }.trim()

        return MorningBriefing(
            dateKey = LocalDate.now().toString(),
            greeting = greeting,
            spokenScript = spoken,
            sections = sections,
            generatedAtEpochMs = System.currentTimeMillis()
        )
    }
}
