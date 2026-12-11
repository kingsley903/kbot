package com.kbot.app.messaging

enum class MessagingPlatform(val packageNames: Set<String>) {
    WHATSAPP(setOf("com.whatsapp")), WHATSAPP_BUSINESS(setOf("com.whatsapp.w4b")),
    TELEGRAM(setOf("org.telegram.messenger")), TIKTOK(setOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")), UNKNOWN(emptySet());
    companion object { fun fromPackage(packageName: String): MessagingPlatform = entries.firstOrNull { packageName in it.packageNames } ?: UNKNOWN }
}

data class IncomingMessage(val platform: MessagingPlatform, val packageName: String, val sender: String, val conversationKey: String, val text: String, val receivedAt: Long, val canReply: Boolean)
interface MessagingAdapter {
    val platform: MessagingPlatform
    fun canReply(message: IncomingMessage): Boolean
    suspend fun sendReply(message: IncomingMessage, text: String): Result<Unit>
}
