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

    fun decide(input: Input): Decision {
        if (input.globallyPaused || input.ignored || input.manualTakeover || input.mode == Mode.IGNORE) return Decision.IGNORE
        if (input.containsSensitiveRequest) return Decision.REQUIRE_APPROVAL
        if (input.isPhysicalMeetingRequest && input.hasSpecificFutureDateAndTime) return Decision.REQUIRE_APPROVAL
        if (input.isPhysicalMeetingRequest) return Decision.GENERATE // ask a follow-up; incomplete requests do not pend
        if (input.mode == Mode.ASK_ME_FIRST) return Decision.REQUIRE_APPROVAL
        if (input.isGroup && input.mode == Mode.MENTION_ONLY && !input.mentionedOwner) return Decision.IGNORE
        if (input.mode == Mode.MENTION_ONLY && !input.mentionedOwner) return Decision.IGNORE
        return Decision.GENERATE
    }

    fun looksSensitive(text: String): Boolean {
        val t = text.lowercase()
        val patterns = listOf("otp", "one-time password", "verification code", "bank password", "send me your password", "bank details", "transfer money", "send money")
        return patterns.any(t::contains)
    }
}
