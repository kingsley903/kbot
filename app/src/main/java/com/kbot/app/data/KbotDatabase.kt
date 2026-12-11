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
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt") fun observeMessages(conversationId: String): Flow<List<MessageEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertConversation(item: ConversationEntity)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertMessage(item: MessageEntity): Long
    @Query("SELECT * FROM contacts ORDER BY displayName") fun observeContacts(): Flow<List<ContactEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertContact(item: ContactEntity)
    @Query("UPDATE contacts SET ignored = :ignored WHERE id = :id") suspend fun setIgnored(id: String, ignored: Boolean)
    @Query("SELECT * FROM memories ORDER BY createdAt DESC") fun observeMemories(): Flow<List<MemoryEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertMemory(item: MemoryEntity)
    @Query("DELETE FROM memories WHERE id = :id") suspend fun deleteMemory(id: String)
    @Query("SELECT * FROM approvals WHERE state = 'pending' ORDER BY createdAt DESC") fun observeApprovals(): Flow<List<ApprovalEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertApproval(item: ApprovalEntity)
    @Query("UPDATE approvals SET state = :state WHERE id = :id") suspend fun updateApproval(id: String, state: String)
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
