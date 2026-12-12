package com.kbot.app.messaging

import com.kbot.app.ai.ChatMessage
import com.kbot.app.ai.ChatResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformAdapterTest {
    @Test fun knownPackagesMapToPlatforms() {
        assertEquals(MessagingPlatform.WHATSAPP, MessagingPlatform.fromPackage("com.whatsapp"))
        assertEquals(MessagingPlatform.WHATSAPP_BUSINESS, MessagingPlatform.fromPackage("com.whatsapp.w4b"))
        assertEquals(MessagingPlatform.TELEGRAM, MessagingPlatform.fromPackage("org.telegram.messenger"))
        assertEquals(MessagingPlatform.TIKTOK, MessagingPlatform.fromPackage("com.zhiliaoapp.musically"))
        assertEquals(MessagingPlatform.UNKNOWN, MessagingPlatform.fromPackage("com.example.other"))
    }

    @Test fun chatResponseDefaultsAreSafeForGson() {
        // Gson bypasses Kotlin defaults/constructors, so the client must null-guard.
        val response = ChatResponse()
        assertTrue(response.choices.isNullOrEmpty())
        assertEquals("hi", ChatResponse(listOf(ChatResponse.Choice(ChatMessage("assistant", "hi")))).choices?.first()?.message?.content)
    }
}
