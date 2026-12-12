package com.example.model

enum class VoiceGender(val labelIt: String, val descriptionIt: String) {
    MALE("Voce Maschile", "Tono profondo, elegante e rassicurante"),
    FEMALE("Voce Femminile", "Tono naturale, caldo e raffinato");

    companion object {
        fun fromRaw(raw: String?): VoiceGender =
            entries.firstOrNull { it.name == raw } ?: MALE
    }
}

enum class MemoryCategory(val labelIt: String) {
    PREFERENCE("Preferenza"),
    ROUTINE("Abitudine"),
    FACT("Informazione"),
    INTEREST("Interesse"),
    CONTACT("Contatto"),
    PROJECT("Progetto"),
    DECISION("Decisione"),
    PROCEDURE("Procedura"),
    CLIENT_HISTORY("Storico Cliente");

    companion object {
        fun fromRaw(raw: String?): MemoryCategory =
            entries.firstOrNull { it.name == raw } ?: FACT
    }
}

enum class AgendaItemType(val labelIt: String) {
    APPOINTMENT("Appuntamento"),
    REMINDER("Promemoria"),
    TASK("Attività");

    companion object {
        fun fromRaw(raw: String?): AgendaItemType =
            entries.firstOrNull { it.name == raw } ?: TASK
    }
}

enum class PriorityLevel(val labelIt: String) {
    HIGH("Alta"),
    NORMAL("Normale"),
    LOW("Bassa");

    companion object {
        fun fromRaw(raw: String?): PriorityLevel =
            entries.firstOrNull { it.name == raw } ?: NORMAL
    }
}

enum class WakeMode(val labelIt: String, val subtitleIt: String) {
    FULL_BRIEFING("Briefing Completo", "Saluto vocale di Aurel e rassegna completa della giornata"),
    VOICE_AND_CHIME("Voce e Suono Delicato", "Segnale acustico soffuso seguito dal saluto di Aurel"),
    VOICE_ONLY("Solo Voce", "Risveglio discreto con la sola voce di Aurel");

    companion object {
        fun fromRaw(raw: String?): WakeMode =
            entries.firstOrNull { it.name == raw } ?: FULL_BRIEFING
    }
}

enum class ButlerCoreState(val labelIt: String) {
    IDLE("In attesa"),
    LISTENING("In ascolto"),
    THINKING("Elaborazione"),
    SPEAKING("Risposta vocale"),
    EXECUTING("Esecuzione azione"),
    ALARM_ACTIVE("Sveglia attiva"),
    WAKE_WORD_ARMED("In attesa di \"Aurel\"")
}

// --- Local Persisted Models ---

data class ButlerProfile(
    val id: String = "",
    val userId: String = "",
    val butlerId: String = "",
    val userHonorific: String = "signore",
    val voiceGender: String = VoiceGender.MALE.name,
    val continuousListening: Boolean = true,
    val wakeWordEnabled: Boolean = true,
    val wakeWord: String = "Aurel",
    val cityName: String = "Milano",
    val latitude: Double = 45.4642,
    val longitude: Double = 9.1900,
    val interests: List<String> = listOf("Tecnologia e AI", "Economia", "Italia e Mondo"),
    val externalPhoneProvider: String? = null,
    val externalPhoneNumber: String? = null,
    val memoryConsentGranted: Boolean = true,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
)

data class ButlerMemory(
    val id: String = "",
    val userId: String = "",
    val category: String = MemoryCategory.PREFERENCE.name,
    val content: String = "",
    val source: String = "USER",
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
)

data class AgendaItem(
    val id: String = "",
    val userId: String = "",
    val title: String = "",
    val notes: String? = null,
    val itemType: String = AgendaItemType.TASK.name,
    val scheduledAtEpochMs: Long = 0L,
    val completed: Boolean = false,
    val priority: String = PriorityLevel.NORMAL.name,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
)

data class WakeAlarm(
    val id: String = "",
    val userId: String = "",
    val label: String = "Risveglio Mattutino Aurel",
    val hour: Int = 7,
    val minute: Int = 0,
    val daysOfWeek: List<String> = listOf("MON", "TUE", "WED", "THU", "FRI"),
    val enabled: Boolean = false,
    val voiceGender: String = VoiceGender.MALE.name,
    val volumePercent: Int = 85,
    val wakeMode: String = WakeMode.FULL_BRIEFING.name,
    val autoBriefing: Boolean = true,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
)

data class ConversationMessage(
    val id: String = "",
    val userId: String = "",
    val role: String = "AUREL",
    val text: String = "",
    val visualTopic: String? = null,
    val visualCategory: String? = null,
    val createdAtEpochMs: Long = 0L
)

data class DailyBriefingRecord(
    val id: String = "",
    val userId: String = "",
    val dateKey: String = "",
    val greeting: String = "",
    val summaryText: String = "",
    val createdAtEpochMs: Long = 0L
)

// --- Live Real-Time External Data Models ---

data class HourlyTemp(
    val hourLabel: String,
    val tempC: Double,
    val weatherCode: Int
)

data class DailyForecast(
    val dateLabel: String,
    val maxTempC: Double,
    val minTempC: Double,
    val weatherCode: Int,
    val precipitationProb: Int
)

data class WeatherSnapshot(
    val cityName: String,
    val latitude: Double,
    val longitude: Double,
    val currentTempC: Double,
    val apparentTempC: Double,
    val humidityPercent: Int,
    val windSpeedKmh: Double,
    val weatherCode: Int,
    val conditionLabelIt: String,
    val hourly: List<HourlyTemp>,
    val daily: List<DailyForecast>,
    val fetchedAtEpochMs: Long,
    val sourceLabel: String = "Open-Meteo API"
)

data class NewsArticle(
    val title: String,
    val summary: String,
    val sourceName: String,
    val sourceUrl: String,
    val imageUrl: String?,
    val category: String,
    val publishedAt: String
)

data class CurrencyRate(
    val pair: String,
    val rate: Double,
    val history: List<Double>
)

data class CryptoQuote(
    val symbol: String,
    val name: String,
    val priceEur: Double,
    val change24hPercent: Double
)

data class MarketSnapshot(
    val baseCurrency: String = "EUR",
    val fxDate: String,
    val rates: List<CurrencyRate>,
    val cryptos: List<CryptoQuote>,
    val fetchedAtEpochMs: Long,
    val sourceLabel: String = "BCE (Frankfurter) & CoinGecko"
)

data class WikipediaVisual(
    val title: String,
    val extract: String,
    val imageUrl: String?,
    val sourceUrl: String,
    val isAuthenticPhoto: Boolean = true
)

data class DeviceCalendarEvent(
    val id: Long,
    val title: String,
    val startEpochMs: Long,
    val endEpochMs: Long,
    val location: String?
)

// --- Structured Briefing & Visual Companion Models ---

enum class ClaimEpistemicType(val labelIt: String) {
    VERIFIED_FACT("Fatto verificato"),
    UNCONFIRMED("Non confermato"),
    FORECAST("Previsione"),
    OPINION_ADVICE("Suggerimento")
}

data class BriefingSectionItem(
    val number: Int,
    val title: String,
    val content: String,
    val epistemicType: ClaimEpistemicType,
    val sourceName: String? = null,
    val sourceUrl: String? = null
)

data class MorningBriefing(
    val dateKey: String,
    val greeting: String,
    val spokenScript: String,
    val sections: List<BriefingSectionItem>,
    val generatedAtEpochMs: Long
)

enum class VisualCardType {
    NONE,
    WEATHER,
    NEWS,
    FINANCE,
    AGENDA,
    TOPIC_PHOTO,
    BRIEFING
}

data class ButlerVisualStage(
    val cardType: VisualCardType = VisualCardType.NONE,
    val title: String = "",
    val subtitle: String = "",
    val wikipediaVisual: WikipediaVisual? = null,
    val highlightedNews: List<NewsArticle> = emptyList(),
    val showConceptualFinanceArt: Boolean = false
)

enum class ButlerActionType {
    NONE,
    ADD_REMINDER,
    ADD_APPOINTMENT,
    ADD_TASK,
    SAVE_MEMORY,
    GENERATE_BRIEFING,
    OPEN_APP,
    CALL_CONTACT,
    SEND_SMS,
    SEND_WHATSAPP,
    SEND_EMAIL,
    SET_SYSTEM_TIMER,
    SET_SYSTEM_ALARM,
    TORCH_ON,
    TORCH_OFF,
    VOLUME_UP,
    VOLUME_DOWN,
    VOLUME_MUTE,
    VOLUME_MAX,
    DND_ON,
    DND_OFF,
    BRIGHTNESS_SET,
    OPEN_SETTINGS_PANEL,
    NAVIGATE_TO,
    WEB_SEARCH,
    PLAY_MEDIA,
    GLOBAL_NAV,
    SCROLL_SCREEN,
    TAP_SCREEN_ELEMENT,
    TYPE_ON_SCREEN,
    READ_SCREEN,
    READ_INBOX,
    REPLY_INBOX,
    ORGANIZE_FOLDER,
    CREATE_PRESENTATION,
    CREATE_DOCUMENT,
    RUN_AUTOPILOT,
    START_AUTONOMOUS_GOAL,
    PROACTIVE_CHECK,
    CREATE_SOCIAL_DRAFT,
    ANALYZE_SOCIAL
}

data class ButlerAiReply(
    val spokenReply: String,
    val visualCardType: VisualCardType,
    val visualTopic: String?,
    val wikipediaQuery: String?,
    val actionType: ButlerActionType,
    val actionTitle: String?,
    val actionNotes: String?,
    val actionCategory: String?,
    val delayMinutes: Int?,
    val detectedEmotion: UserEmotion = UserEmotion.NEUTRAL,
    val voiceToneStyle: VoiceToneStyle = VoiceToneStyle.WARM_CALM,
    val autonomousGoal: String? = null
)
