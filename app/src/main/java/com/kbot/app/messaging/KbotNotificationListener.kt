package com.kbot.app.messaging

import android.app.Notification
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.kbot.app.ai.ChatMessage
import com.kbot.app.ai.OpenAiCompatibleClient
import com.kbot.app.ai.ProviderConfigStore
import com.kbot.app.data.AutomationState
import com.kbot.app.data.ContactEntity
import com.kbot.app.data.ConversationEntity
import com.kbot.app.data.KbotDatabase
import com.kbot.app.data.MessageEntity
import com.kbot.app.data.MessageProcessingRecordEntity
import com.kbot.app.domain.PromptBuilder
import com.kbot.app.domain.ReplyPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Opt-in notification ingestion + gated reply pipeline:
 * store -> dedup -> contact/group/circle policy lookup -> AI draft (when allowed)
 * -> owner approval when required -> send only via a live RemoteInput action,
 * and only when the owner enabled automatic replies and configured a provider.
 */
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
        // String literals for the API-28 notification extras: inlined constants are
        // safe on API 26-27 via the literal key (getBoolean/containsKey just miss).
        val isGroup = extras.getBoolean("android.isGroupConversation", false) ||
            extras.containsKey("android.conversationTitle")
        serviceScope.launch {
            try {
                process(sbn, platform, sender, text, conversationId, externalId, canReply, isGroup)
            } catch (e: Exception) {
                runCatching {
                    KbotDatabase.get(applicationContext).dao().insertProcessingRecord(
                        MessageProcessingRecordEntity(UUID.randomUUID().toString(), externalId, "failed", e.message ?: "processing failed")
                    )
                }
            }
        }
    }

    private suspend fun process(
        sbn: StatusBarNotification,
        platform: MessagingPlatform,
        sender: String,
        text: String,
        conversationId: String,
        externalId: String,
        canReply: Boolean,
        isGroup: Boolean
    ) {
        val dao = KbotDatabase.get(applicationContext).dao()
        val contactId = "${platform.name}:${sender.lowercase()}"

        // Dedup first: externalId is uniquely indexed; IGNORE returns -1L for a repeat post.
        val insertedRow = dao.insertMessage(
            MessageEntity(
                UUID.randomUUID().toString(), externalId, conversationId, text, "incoming",
                if (canReply) "reply_action_available" else "read_only"
            )
        )
        if (insertedRow == -1L) return

        // IGNORE (not REPLACE) on contacts so an existing ignore switch / reply mode survives reposts.
        dao.insertContact(ContactEntity(contactId, platform.name, sender.lowercase(), sender))
        dao.upsertConversation(ConversationEntity(conversationId, contactId, sender, platform.name, isGroup))

        val automation = AutomationState(applicationContext)
        val provider = ProviderConfigStore(applicationContext)
        val contact = dao.getContact(contactId)
        val group = if (isGroup) dao.getGroup(platform.name, sender) else null
        val circle = dao.getCircleForContact(contactId)
        val ownerProfile = dao.getOwnerProfile()
        val takeover = dao.getTakeover(conversationId)
        val takeoverActive = takeover?.enabled == true && (takeover.expiresAt == null || takeover.expiresAt > System.currentTimeMillis())

        val modeString = when {
            group != null -> group.replyMode
            contact != null && contact.replyMode != "automatic" -> contact.replyMode
            circle != null -> circle.replyMode
            else -> contact?.replyMode ?: "automatic"
        }
        val ownerName = ownerProfile?.preferredName?.takeIf { it.isNotBlank() }
            ?: ownerProfile?.fullName?.takeIf { it.isNotBlank() } ?: "the account owner"

        val input = ReplyPolicy.Input(
            globallyPaused = automation.paused,
            ignored = contact?.ignored == true || group?.enabled == false,
            manualTakeover = takeoverActive,
            isGroup = isGroup,
            mentionedOwner = ReplyPolicy.mentionsOwner(text, ownerName),
            mode = ReplyPolicy.modeFromString(modeString),
            containsSensitiveRequest = ReplyPolicy.looksSensitive(text),
            isPhysicalMeetingRequest = ReplyPolicy.looksLikePhysicalMeeting(text),
            hasSpecificFutureDateAndTime = ReplyPolicy.hasSpecificDateTime(text)
        )

        when (ReplyPolicy.decide(input)) {
            ReplyPolicy.Decision.IGNORE -> record(dao, externalId, "ignore", "policy=$modeString paused=${automation.paused} ignored=${contact?.ignored == true} takeover=$takeoverActive")
            ReplyPolicy.Decision.REQUIRE_APPROVAL -> {
                val reason = when {
                    input.containsSensitiveRequest -> "Sensitive request needs owner review"
                    input.isPhysicalMeetingRequest && input.hasSpecificFutureDateAndTime -> "Specific physical meeting needs owner approval"
                    else -> "Ask Me First mode needs owner approval"
                }
                val suggestion = if (input.containsSensitiveRequest) {
                    "Review manually — no AI draft was generated for a sensitive request."
                } else {
                    generateDraft(dao, provider, ownerProfile, ownerName, group?.instructions ?: circle?.instructions.orEmpty(), contactId, conversationId)
                        ?: "No draft available. Configure a provider in Settings, or reply manually."
                }
                dao.upsertApproval(
                    com.kbot.app.data.ApprovalEntity(
                        UUID.randomUUID().toString(), conversationId, text, suggestion, reason
                    )
                )
                record(dao, externalId, "require_approval", reason)
            }
            ReplyPolicy.Decision.GENERATE -> {
                if (!canReply) { record(dao, externalId, "read_only", "source notification exposes no reply action"); return }
                if (!automation.autoReplyEnabled) { record(dao, externalId, "blocked_auto_reply_disabled", "enable automatic replies in Settings to send"); return }
                if (!provider.configured()) { record(dao, externalId, "blocked_provider_not_configured", "configure provider in Settings"); return }
                val reply = generateDraft(dao, provider, ownerProfile, ownerName, group?.instructions ?: circle?.instructions.orEmpty(), contactId, conversationId)
                if (reply.isNullOrBlank()) { record(dao, externalId, "generate_failed", "provider returned no draft"); return }
                if (replyToNotification(sbn.notification, reply)) {
                    dao.insertMessage(MessageEntity(UUID.randomUUID().toString(), UUID.randomUUID().toString(), conversationId, reply, "outgoing", "sent_via_remote_input"))
                    record(dao, externalId, "sent", "sent via source app RemoteInput action")
                } else {
                    record(dao, externalId, "send_failed", "RemoteInput send was rejected by the source app")
                }
            }
        }
    }

    private suspend fun generateDraft(
        dao: com.kbot.app.data.KbotDao,
        provider: ProviderConfigStore,
        ownerProfile: com.kbot.app.data.OwnerProfileEntity?,
        ownerName: String,
        contactInstructions: String,
        contactId: String,
        conversationId: String
    ): String? {
        if (!provider.configured()) return null
        val profileText = ownerProfile?.let { p ->
            listOf(p.fullName, p.occupation, p.businessDescription, p.servicesAndPrices, p.availability, p.preferredLanguage, p.preferredTone, p.instructions, p.boundaries)
                .filter { it.isNotBlank() }.joinToString("\n")
        }.orEmpty()
        val rawHistory = dao.getRecentMessages(conversationId, 50).reversed().map {
            ChatMessage(if (it.direction == "outgoing") "assistant" else "user", it.body)
        }
        // Skip Kbot's most recent outgoing message (last item after reverse) so AI doesn't reply to its own message
        val history = if (rawHistory.isNotEmpty() && rawHistory.last().role == "assistant") rawHistory.dropLast(1) else rawHistory
        val system = PromptBuilder.build(ownerName, profileText, contactInstructions, dao.getMemoriesList().map { it.content })
        return runCatching { OpenAiCompatibleClient(provider).reply(system, history) }.getOrNull()
    }

    private suspend fun record(dao: com.kbot.app.data.KbotDao, externalId: String, decision: String, detail: String) {
        dao.insertProcessingRecord(MessageProcessingRecordEntity(UUID.randomUUID().toString(), externalId, decision, detail))
        dao.cleanupProcessingRecords()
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
