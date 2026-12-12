package com.kbot.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyPolicyTest {
    private fun input(
        paused: Boolean = false, ignored: Boolean = false, takeover: Boolean = false,
        mode: ReplyPolicy.Mode = ReplyPolicy.Mode.AUTOMATIC, group: Boolean = false,
        mentioned: Boolean = false, sensitive: Boolean = false, meeting: Boolean = false,
        specified: Boolean = false
    ) = ReplyPolicy.Input(paused, ignored, takeover, group, mentioned, mode, sensitive, meeting, specified)

    @Test fun pauseIgnoreAndTakeoverAlwaysBlock() {
        assertEquals(ReplyPolicy.Decision.IGNORE, ReplyPolicy.decide(input(paused = true)))
        assertEquals(ReplyPolicy.Decision.IGNORE, ReplyPolicy.decide(input(ignored = true)))
        assertEquals(ReplyPolicy.Decision.IGNORE, ReplyPolicy.decide(input(takeover = true)))
        assertEquals(ReplyPolicy.Decision.IGNORE, ReplyPolicy.decide(input(mode = ReplyPolicy.Mode.IGNORE)))
    }
    @Test fun sensitiveRequestRequiresOwnerApproval() {
        assertEquals(ReplyPolicy.Decision.REQUIRE_APPROVAL, ReplyPolicy.decide(input(sensitive = true)))
        // Sensitive beats even a fully specified meeting and Ask-Me-First.
        assertEquals(ReplyPolicy.Decision.REQUIRE_APPROVAL, ReplyPolicy.decide(input(sensitive = true, meeting = true, specified = true)))
    }
    @Test fun onlyFullySpecifiedPhysicalMeetingIsQueued() {
        assertEquals(ReplyPolicy.Decision.GENERATE, ReplyPolicy.decide(input(meeting = true, specified = false)))
        assertEquals(ReplyPolicy.Decision.REQUIRE_APPROVAL, ReplyPolicy.decide(input(meeting = true, specified = true)))
    }
    @Test fun incompleteMeetingDoesNotBypassAskMeFirst() {
        assertEquals(
            ReplyPolicy.Decision.REQUIRE_APPROVAL,
            ReplyPolicy.decide(input(mode = ReplyPolicy.Mode.ASK_ME_FIRST, meeting = true, specified = false))
        )
    }
    @Test fun mentionOnlyGroupsIgnoreUnmentionedMessages() {
        assertEquals(ReplyPolicy.Decision.IGNORE, ReplyPolicy.decide(input(mode = ReplyPolicy.Mode.MENTION_ONLY, group = true, mentioned = false)))
        assertEquals(ReplyPolicy.Decision.GENERATE, ReplyPolicy.decide(input(mode = ReplyPolicy.Mode.MENTION_ONLY, group = true, mentioned = true)))
    }
    @Test fun mentionOnlyIgnoresUnmentionedEvenOutsideGroups() {
        assertEquals(ReplyPolicy.Decision.IGNORE, ReplyPolicy.decide(input(mode = ReplyPolicy.Mode.MENTION_ONLY, group = false, mentioned = false)))
    }
    @Test fun askMeFirstRequiresApproval() {
        assertEquals(ReplyPolicy.Decision.REQUIRE_APPROVAL, ReplyPolicy.decide(input(mode = ReplyPolicy.Mode.ASK_ME_FIRST)))
    }
    @Test fun modeStringRoundTrip() {
        assertEquals(ReplyPolicy.Mode.AUTOMATIC, ReplyPolicy.modeFromString("automatic"))
        assertEquals(ReplyPolicy.Mode.ASK_ME_FIRST, ReplyPolicy.modeFromString("Ask_Me_First"))
        assertEquals(ReplyPolicy.Mode.MENTION_ONLY, ReplyPolicy.modeFromString("mention_only"))
        assertEquals(ReplyPolicy.Mode.IGNORE, ReplyPolicy.modeFromString("ignore"))
        assertEquals(ReplyPolicy.Mode.AUTOMATIC, ReplyPolicy.modeFromString("something-else"))
        assertEquals("ask_me_first", ReplyPolicy.modeToString(ReplyPolicy.Mode.ASK_ME_FIRST))
    }
    @Test fun sensitiveDetectors() {
        assertTrue(ReplyPolicy.looksSensitive("please send me the OTP"))
        assertTrue(ReplyPolicy.looksSensitive("Send money to my account"))
        assertTrue(ReplyPolicy.looksSensitive("what is your bank password?"))
        assertFalse(ReplyPolicy.looksSensitive("the rooftop cafe is nice"))
        assertFalse(ReplyPolicy.looksSensitive("hello, how are you?"))
    }
    @Test fun physicalMeetingDetectors() {
        assertTrue(ReplyPolicy.looksLikePhysicalMeeting("can we meet at the office?"))
        assertTrue(ReplyPolicy.looksLikePhysicalMeeting("please book an appointment"))
        assertFalse(ReplyPolicy.looksLikePhysicalMeeting("let's jump on a call"))
        assertTrue(ReplyPolicy.hasSpecificDateTime("Friday at 3pm"))
        assertTrue(ReplyPolicy.hasSpecificDateTime("tomorrow at 10:30"))
        assertTrue(ReplyPolicy.hasSpecificDateTime("12/06 at 9 am"))
        assertFalse(ReplyPolicy.hasSpecificDateTime("sometime soon"))
        assertFalse(ReplyPolicy.hasSpecificDateTime("at 3pm")) // time without a day is not specific enough
        assertFalse(ReplyPolicy.hasSpecificDateTime("next Friday")) // day without a time is not specific enough
    }
    @Test fun ownerMentionDetector() {
        assertTrue(ReplyPolicy.mentionsOwner("@Sam are you there?", "Sam"))
        assertTrue(ReplyPolicy.mentionsOwner("hi sam, quick question", "Sam"))
        assertFalse(ReplyPolicy.mentionsOwner("hi there, quick question", "Sam"))
        assertFalse(ReplyPolicy.mentionsOwner("hi there", ""))
    }
}
