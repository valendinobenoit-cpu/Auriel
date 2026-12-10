package com.example.voice

import java.util.Locale

data class WakeMatchResult(
    val matchedWakeWord: String,
    val inlineCommand: String?
)

/**
 * Parses single-word wake phrases ("Aurel", "Jarvis") as well as one-shot inline commands
 * ("Aurel accendi la torcia", "Ehi Jarvis che ore sono") while tolerating common
 * Italian SpeechRecognizer phonetic variants ("aurel", "auriel", "ariel", "jarvis", etc.).
 */
object WakeWordParser {

    private val DEFAULT_VARIANTS = listOf(
        "aurel",
        "auriel",
        "ariel",
        "jarvis",
        "gervis",
        "jarvi",
        "aurelio",
        "aureliano",
        "aurelia",
        "auriele",
        "uriel",
        "oriel",
        "orel"
    )
    private val FILLER_PREFIX_WORDS = setOf("ehi", "hey", "ok", "okay", "ciao", "salve", "scusa", "dimmi")

    fun extractCommandAfterWakeWord(
        transcript: String,
        configuredWakeWord: String = "Aurel"
    ): WakeMatchResult? {
        val raw = transcript.trim()
        if (raw.isEmpty()) return null

        val normalizedCustom = configuredWakeWord.trim().lowercase(Locale.ITALIAN)
        val candidates = buildList {
            if (normalizedCustom.isNotBlank()) add(normalizedCustom)
            DEFAULT_VARIANTS.forEach { v -> if (v !in this) add(v) }
        }

        // Match the wake word as a standalone token anywhere in the phrase
        for (candidate in candidates) {
            val pattern = Regex("(?i)(?:^|\\b)(${Regex.escape(candidate)})(?:\\b|$)[\\s,.:;!?-]*")
            val match = pattern.find(raw)
            if (match != null) {
                val before = raw.substring(0, match.range.first).trim()
                val after = raw.substring(match.range.last + 1).trim()
                    .trimStart(',', '.', ':', ';', '!', '?', '-', ' ')
                    .trim()

                // Keep trailing command if it's meaningful (>= 2 chars), otherwise check if
                // the user spoke a filler before wake word + nothing after -> wake-only.
                val command = when {
                    after.length >= 2 -> after
                    before.isNotBlank() -> {
                        val meaningfulBefore = before.split(Regex("\\s+"))
                            .filter { it.lowercase(Locale.ITALIAN).trim(',', '.', '!', '?') !in FILLER_PREFIX_WORDS }
                        if (meaningfulBefore.size >= 2) raw else null
                    }
                    else -> null
                }

                return WakeMatchResult(
                    matchedWakeWord = match.groupValues.getOrNull(1)?.ifBlank { candidate } ?: candidate,
                    inlineCommand = command
                )
            }
        }
        return null
    }

    fun pickBestWakeMatch(
        hypotheses: List<String>,
        configuredWakeWord: String = "Aurel"
    ): WakeMatchResult? {
        val cleaned = hypotheses.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) return null
        val parsed = cleaned.mapNotNull { extractCommandAfterWakeWord(it, configuredWakeWord) }
        // Prefer a hypothesis that already carries a direct inline command
        return parsed.firstOrNull { !it.inlineCommand.isNullOrBlank() } ?: parsed.firstOrNull()
    }
}
