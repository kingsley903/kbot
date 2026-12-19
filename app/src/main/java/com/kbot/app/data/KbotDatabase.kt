package com.kbot.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Dao interface KbotDao {
    @Query("SELECT * FROM conversations ORDER BY updatedAt DESC") fun observeConversations(): Flow<List<ConversationEntity>>
    @Query("SELECT * FROM conversations ORDER BY updatedAt DESC") suspend fun getConversationsList(): List<ConversationEntity>
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt") fun observeMessages(conversationId: String): Flow<List<MessageEntity>>
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt DESC LIMIT :limit") suspend fun getRecentMessages(conversationId: String, limit: Int): List<MessageEntity>
    @Query("SELECT * FROM messages ORDER BY createdAt") suspend fun getAllMessages(): List<MessageEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertConversation(item: ConversationEntity)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertMessage(item: MessageEntity): Long
    @Query("SELECT * FROM contacts ORDER BY displayName") fun observeContacts(): Flow<List<ContactEntity>>
    @Query("SELECT * FROM contacts ORDER BY displayName") suspend fun getContactsList(): List<ContactEntity>
    @Query("SELECT * FROM contacts WHERE id = :id LIMIT 1") suspend fun getContact(id: String): ContactEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertContact(item: ContactEntity)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertContact(item: ContactEntity): Long
    @Query("UPDATE contacts SET ignored = :ignored WHERE id = :id") suspend fun setIgnored(id: String, ignored: Boolean)
    @Query("UPDATE contacts SET replyMode = :mode WHERE id = :id") suspend fun setContactMode(id: String, mode: String)
    @Query("SELECT * FROM memories ORDER BY createdAt DESC") fun observeMemories(): Flow<List<MemoryEntity>>
    @Query("SELECT * FROM memories ORDER BY createdAt DESC") suspend fun getMemoriesList(): List<MemoryEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertMemory(item: MemoryEntity)
    @Query("DELETE FROM memories WHERE id = :id") suspend fun deleteMemory(id: String)
    @Query("SELECT * FROM approvals WHERE state = 'pending' ORDER BY createdAt DESC") fun observeApprovals(): Flow<List<ApprovalEntity>>
    @Query("SELECT * FROM approvals ORDER BY createdAt DESC") suspend fun getApprovalsList(): List<ApprovalEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertApproval(item: ApprovalEntity)
    @Query("UPDATE approvals SET state = :state WHERE id = :id") suspend fun updateApproval(id: String, state: String)
    @Query("SELECT * FROM owner_profile WHERE id = 1 LIMIT 1") fun observeOwnerProfile(): Flow<OwnerProfileEntity?>
    @Query("SELECT * FROM owner_profile WHERE id = 1 LIMIT 1") suspend fun getOwnerProfile(): OwnerProfileEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertOwnerProfile(item: OwnerProfileEntity)
    @Query("SELECT * FROM circles ORDER BY createdAt") fun observeCircles(): Flow<List<CircleEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertCircle(item: CircleEntity)
    @Query("DELETE FROM circles WHERE id = :id") suspend fun deleteCircle(id: String)
    @Query("SELECT * FROM circle_members") fun observeCircleMembers(): Flow<List<CircleMemberEntity>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addCircleMember(item: CircleMemberEntity): Long
    @Query("DELETE FROM circle_members WHERE circleId = :circleId AND contactId = :contactId") suspend fun removeCircleMember(circleId: String, contactId: String)
    @Query("DELETE FROM circle_members WHERE circleId = :circleId") suspend fun deleteCircleMembers(circleId: String)
    @Query(
        "SELECT circles.* FROM circles INNER JOIN circle_members ON circles.id = circle_members.circleId " +
            "WHERE circle_members.contactId = :contactId LIMIT 1"
    ) suspend fun getCircleForContact(contactId: String): CircleEntity?
    @Query("SELECT * FROM group_chats ORDER BY displayName") fun observeGroups(): Flow<List<GroupChatEntity>>
    @Query("SELECT * FROM group_chats WHERE platform = :platform AND displayName = :displayName LIMIT 1") suspend fun getGroup(platform: String, displayName: String): GroupChatEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertGroup(item: GroupChatEntity)
    @Query("DELETE FROM group_chats WHERE id = :id") suspend fun deleteGroup(id: String)
    @Query("UPDATE group_chats SET enabled = :enabled WHERE id = :id") suspend fun setGroupEnabled(id: String, enabled: Boolean)
    @Query("UPDATE group_chats SET replyMode = :mode WHERE id = :id") suspend fun setGroupMode(id: String, mode: String)
    @Query("SELECT * FROM manual_takeovers WHERE conversationId = :conversationId LIMIT 1") suspend fun getTakeover(conversationId: String): ManualTakeoverEntity?
    @Query("SELECT * FROM manual_takeovers") fun observeTakeovers(): Flow<List<ManualTakeoverEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertTakeover(item: ManualTakeoverEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertProcessingRecord(item: MessageProcessingRecordEntity)
    @Query("SELECT * FROM message_processing_records ORDER BY createdAt DESC LIMIT 50") fun observeProcessingRecords(): Flow<List<MessageProcessingRecordEntity>>
    @Query("SELECT COUNT(*) FROM message_processing_records") fun observeProcessingCount(): Flow<Int>
    @Query("DELETE FROM message_processing_records WHERE id NOT IN (SELECT id FROM message_processing_records ORDER BY createdAt DESC LIMIT 1000)") suspend fun cleanupProcessingRecords()
    @Query("SELECT * FROM automation_rules ORDER BY scopeType, scopeId") fun observeAutomationRules(): Flow<List<AutomationRuleEntity>>
    @Query("SELECT * FROM automation_rules ORDER BY scopeType, scopeId") suspend fun getAutomationRulesList(): List<AutomationRuleEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertAutomationRule(item: AutomationRuleEntity)
    @Query("DELETE FROM automation_rules WHERE id = :id") suspend fun deleteAutomationRule(id: String)
    @Query(
        "SELECT c.*, co.ignored as contact_ignored, co.replyMode as contact_replyMode, co.platform as contact_platform, co.externalKey as contact_externalKey, co.displayName as contact_displayName, co.id as contact_id " +
        "FROM conversations c LEFT JOIN contacts co ON c.contactKey = co.id " +
        "ORDER BY c.updatedAt DESC"
    ) fun observeConversationsWithContacts(): Flow<List<ConversationWithContact>>
    @Query(
        "SELECT c.*, co.ignored as contact_ignored, co.replyMode as contact_replyMode, co.platform as contact_platform, co.externalKey as contact_externalKey, co.displayName as contact_displayName, co.id as contact_id " +
        "FROM conversations c LEFT JOIN contacts co ON c.contactKey = co.id " +
        "ORDER BY c.updatedAt DESC"
    ) suspend fun getConversationsWithContactsList(): List<ConversationWithContact>
    @Query("DELETE FROM conversations") suspend fun deleteAllConversations()
    @Query("DELETE FROM messages") suspend fun deleteAllMessages()
    @Query("DELETE FROM contacts") suspend fun deleteAllContacts()
    @Query("DELETE FROM memories") suspend fun deleteAllMemories()
    @Query("DELETE FROM approvals") suspend fun deleteAllApprovals()
    @Query("DELETE FROM circles") suspend fun deleteAllCircles()
    @Query("DELETE FROM circle_members") suspend fun deleteAllCircleMembers()
    @Query("DELETE FROM group_chats") suspend fun deleteAllGroups()
    @Query("DELETE FROM automation_rules") suspend fun deleteAllAutomationRules()
    @Query("DELETE FROM platform_configurations") suspend fun deleteAllPlatformConfigurations()
    @Query("DELETE FROM message_processing_records") suspend fun deleteAllProcessingRecords()
    @Query("DELETE FROM manual_takeovers") suspend fun deleteAllTakeovers()
    @Query("DELETE FROM owner_profile") suspend fun deleteAllOwnerProfiles()
}

@Database(entities = [ConversationEntity::class, MessageEntity::class, MemoryEntity::class, ApprovalEntity::class, ContactEntity::class, OwnerProfileEntity::class, CircleEntity::class, CircleMemberEntity::class, GroupChatEntity::class, AutomationRuleEntity::class, PlatformConfigurationEntity::class, MessageProcessingRecordEntity::class, ManualTakeoverEntity::class], version = 1, exportSchema = true)
abstract class KbotDatabase : RoomDatabase() {
    abstract fun dao(): KbotDao
    companion object {
        @Volatile private var INSTANCE: KbotDatabase? = null
        fun get(context: Context): KbotDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(context.applicationContext, KbotDatabase::class.java, "kbot.db").build().also { INSTANCE = it }
        }
    }
}
