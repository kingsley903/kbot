package com.kbot.app.domain

/** Policy gates sending; the configured model generates the actual conversational content. */
object ReplyPolicy {
    enum class Mode { AUTOMATIC, ASK_ME_FIRST, MENTION_ONLY, IGNORE }
    enum class Decision { GENERATE, REQUIRE_APPROVAL, IGNORE }
    data class Input(
        val globallyPaused: Boolean,
        val ignored: Boolean,
        val manualTakeover: Boolean,
        val isGroup: Boolean,
        val mentionedOwner: Boolean,
        val mode: Mode,
        val containsSensitiveRequest: Boolean,
        val isPhysicalMeetingRequest: Boolean,
        val hasSpecificFutureDateAndTime: Boolean
    )

    fun modeFromString(value: String): Mode = when (value.lowercase()) {
        "ask_me_first", "askmefirst", "ask" -> Mode.ASK_ME_FIRST
        "mention_only", "mentiononly", "mention" -> Mode.MENTION_ONLY
        "ignore", "ignored", "never" -> Mode.IGNORE
        else -> Mode.AUTOMATIC
    }

    fun modeToString(mode: Mode): String = when (mode) {
        Mode.AUTOMATIC -> "automatic"
        Mode.ASK_ME_FIRST -> "ask_me_first"
        Mode.MENTION_ONLY -> "mention_only"
        Mode.IGNORE -> "ignore"
    }

    fun decide(input: Input): Decision {
        if (input.globallyPaused || input.ignored || input.manualTakeover || input.mode == Mode.IGNORE) return Decision.IGNORE
        if (input.containsSensitiveRequest) return Decision.REQUIRE_APPROVAL
        if (input.isPhysicalMeetingRequest && input.hasSpecificFutureDateAndTime) return Decision.REQUIRE_APPROVAL
        if (input.mode == Mode.ASK_ME_FIRST) return Decision.REQUIRE_APPROVAL
        if (input.mode == Mode.MENTION_ONLY && !input.mentionedOwner) return Decision.IGNORE
        // Incomplete meeting requests reach here only in AUTOMATIC/mentioned mode:
        // generating a clarifying reply is correct, pending an approval is not.
        return Decision.GENERATE
    }

    fun looksSensitive(text: String): Boolean {
        val t = text.lowercase()
        val patterns = listOf("one-time password", "verification code", "bank password", "send me your password", "bank details", "transfer money", "send money", "account password", "pin code", "cvv")
        if (patterns.any(t::contains)) return true
        return Regex("""\botp\b""").containsMatchIn(t)
    }

    fun looksLikePhysicalMeeting(text: String): Boolean {
        val t = text.lowercase()
        val keywords = listOf(
            "meet me", "meet at", "meeting", "visit", "come over", "come to my",
            "appointment", "see you in person", "in person", "drop by", "stop by",
            "have coffee", "have lunch", "have dinner", "call me over"
        )
        return keywords.any(t::contains)
    }

    /**
     * Conservative detector: requires both a calendar/relative day reference
     * and a clock time, e.g. "Friday at 3pm", "tomorrow at 10:30", "12/06 at 9 am".
     */
    fun hasSpecificDateTime(text: String): Boolean {
        val t = text.lowercase()
        val dayPattern = Regex(
            """\b(monday|tuesday|wednesday|thursday|friday|saturday|sunday|tomorrow|today|tonight|next week|\d{1,2}[/-]\d{1,2}|\d{4}-\d{2}-\d{2})\b"""
        )
        val timePattern = Regex("""\b\d{1,2}(:\d{2})?\s*(am|pm)\b|\b\d{1,2}:\d{2}\b|\bat\s+\d{1,2}\b""")
        return dayPattern.containsMatchIn(t) && timePattern.containsMatchIn(t)
    }

    fun mentionsOwner(text: String, ownerName: String): Boolean {
        if (text.contains("@")) return true
        val name = ownerName.trim()
        return name.isNotBlank() && text.contains(name, ignoreCase = true)
    }
}
