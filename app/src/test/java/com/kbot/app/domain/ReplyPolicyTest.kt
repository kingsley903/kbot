package com.kbot.app.domain

import org.junit.Assert.assertEquals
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
    }
    @Test fun sensitiveRequestRequiresOwnerApproval() {
        assertEquals(ReplyPolicy.Decision.REQUIRE_APPROVAL, ReplyPolicy.decide(input(sensitive = true)))
    }
    @Test fun onlyFullySpecifiedPhysicalMeetingIsQueued() {
        assertEquals(ReplyPolicy.Decision.GENERATE, ReplyPolicy.decide(input(meeting = true, specified = false)))
        assertEquals(ReplyPolicy.Decision.REQUIRE_APPROVAL, ReplyPolicy.decide(input(meeting = true, specified = true)))
    }
    @Test fun mentionOnlyGroupsIgnoreUnmentionedMessages() {
        assertEquals(ReplyPolicy.Decision.IGNORE, ReplyPolicy.decide(input(mode = ReplyPolicy.Mode.MENTION_ONLY, group = true, mentioned = false)))
        assertEquals(ReplyPolicy.Decision.GENERATE, ReplyPolicy.decide(input(mode = ReplyPolicy.Mode.MENTION_ONLY, group = true, mentioned = true)))
    }
    @Test fun askMeFirstRequiresApproval() {
        assertEquals(ReplyPolicy.Decision.REQUIRE_APPROVAL, ReplyPolicy.decide(input(mode = ReplyPolicy.Mode.ASK_ME_FIRST)))
    }
}
