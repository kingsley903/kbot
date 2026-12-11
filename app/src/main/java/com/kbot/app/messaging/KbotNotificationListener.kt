package com.kbot.app.messaging

import android.app.Notification
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.kbot.app.data.ContactEntity
import com.kbot.app.data.ConversationEntity
import com.kbot.app.data.KbotDatabase
import com.kbot.app.data.MessageEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.UUID

/** Opt-in notification ingestion. It stores only fields exposed by Android notifications. */
class KbotNotificationListener : NotificationListenerService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val platform = MessagingPlatform.fromPackage(sbn.packageName)
        if (platform == MessagingPlatform.UNKNOWN) return
        val extras = sbn.notification.extras ?: return
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
        if (text.isBlank()) return
        val sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty().ifBlank { "Unknown contact" }
        val conversationId = "${platform.name}:${sbn.tag ?: sbn.id}"
        val externalId = "${sbn.packageName}:${sbn.tag}:${sbn.id}:${sbn.postTime}"
        val canReply = findReplyAction(sbn.notification) != null
        serviceScope.launch {
            val dao = KbotDatabase.get(applicationContext).dao()
            val contactId = "${platform.name}:${sender.lowercase()}"
            dao.upsertContact(ContactEntity(contactId, platform.name, sender, sender))
            dao.upsertConversation(ConversationEntity(conversationId, contactId, sender, platform.name, false))
            dao.insertMessage(MessageEntity(UUID.randomUUID().toString(), externalId, conversationId, text, "incoming", if (canReply) "reply_action_available" else "read_only"))
        }
    }

    private fun findReplyAction(notification: Notification): Notification.Action? =
        notification.actions?.firstOrNull { action -> action.remoteInputs?.isNotEmpty() == true }

    /** Can only send through an explicit Android notification RemoteInput action supplied by the source app. */
    fun replyToNotification(notification: Notification, reply: String): Boolean {
        val action = findReplyAction(notification) ?: return false
        val remoteInput = action.remoteInputs?.firstOrNull() ?: return false
        val fillIn = Intent()
        val bundle = Bundle().apply { putCharSequence(remoteInput.resultKey, reply) }
        RemoteInput.addResultsToIntent(arrayOf(remoteInput), fillIn, bundle)
        return try { action.actionIntent.send(this, 0, fillIn); true } catch (_: Exception) { false }
    }

    override fun onDestroy() { serviceScope.cancel(); super.onDestroy() }
}
