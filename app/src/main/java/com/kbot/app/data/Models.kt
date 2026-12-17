package com.kbot.app.data

import androidx.room.Entity
import androidx.room.Embedded
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "conversations", indices = [Index("platform"), Index("contactKey")])
data class ConversationEntity(
    @PrimaryKey val id: String,
    val contactKey: String,
    val displayName: String,
    val platform: String,
    val isGroup: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "messages", indices = [Index("conversationId"), Index(value = ["externalId"], unique = true)])
data class MessageEntity(
    @PrimaryKey val id: String,
    val externalId: String,
    val conversationId: String,
    val body: String,
    val direction: String,
    val status: String = "stored",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "memories", indices = [Index("scopeKey")])
data class MemoryEntity(
    @PrimaryKey val id: String,
    val scopeKey: String,
    val content: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "approvals")
data class ApprovalEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val incomingText: String,
    val suggestedReply: String,
    val reason: String,
    val createdAt: Long = System.currentTimeMillis(),
    val state: String = "pending"
)

@Entity(tableName = "contacts")
data class ContactEntity(
    @PrimaryKey val id: String,
    val platform: String,
    val externalKey: String,
    val displayName: String,
    val ignored: Boolean = false,
    val replyMode: String = "automatic"
)

@Entity(tableName = "owner_profile")
data class OwnerProfileEntity(
    @PrimaryKey val id: Int = 1,
    val fullName: String = "",
    val preferredName: String = "",
    val occupation: String = "",
    val businessDescription: String = "",
    val servicesAndPrices: String = "",
    val availability: String = "",
    val preferredLanguage: String = "",
    val preferredTone: String = "",
    val instructions: String = "",
    val boundaries: String = ""
)

@Entity(tableName = "circles")
data class CircleEntity(
    @PrimaryKey val id: String,
    val name: String,
    val instructions: String = "",
    val replyMode: String = "automatic",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "circle_members", primaryKeys = ["circleId", "contactId"])
data class CircleMemberEntity(val circleId: String, val contactId: String)

@Entity(tableName = "group_chats")
data class GroupChatEntity(
    @PrimaryKey val id: String,
    val platform: String,
    val displayName: String,
    val replyMode: String = "mention_only",
    val instructions: String = "",
    val enabled: Boolean = true
)

@Entity(tableName = "automation_rules")
data class AutomationRuleEntity(
    @PrimaryKey val id: String,
    val scopeType: String,
    val scopeId: String,
    val replyMode: String,
    val enabled: Boolean = true
)

@Entity(tableName = "platform_configurations")
data class PlatformConfigurationEntity(
    @PrimaryKey val platform: String,
    val enabled: Boolean = false,
    val lastCapabilityCheck: Long = 0L,
    val capabilitySummary: String = "Not verified"
)

@Entity(tableName = "message_processing_records")
data class MessageProcessingRecordEntity(
    @PrimaryKey val id: String,
    val externalMessageId: String,
    val decision: String,
    val detail: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "manual_takeovers")
data class ManualTakeoverEntity(
    @PrimaryKey val conversationId: String,
    val enabled: Boolean,
    val expiresAt: Long? = null
)

data class ConversationWithContact(
    @Embedded val conversation: ConversationEntity,
    @Embedded(prefix = "contact_") val contact: ContactEntity?
) {
    val isIgnored: Boolean get() = contact?.ignored == true
    val replyMode: String get() = contact?.replyMode ?: "automatic"
    val contactPlatform: String get() = contact?.platform ?: conversation.platform
    val externalKey: String get() = contact?.externalKey ?: ""
}
