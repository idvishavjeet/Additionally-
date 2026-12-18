package com.example.database

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

enum class ProcessingState {
    RECEIVED,
    PROCESSING,
    REPLY_READY,
    SENT,
    FAILED,
    IGNORED
}

@Entity(tableName = "message_processing")
data class MessageProcessingEntity(
    @PrimaryKey val fingerprint: String,
    val sourcePackage: String,
    val notificationKey: String,
    val senderIdentifier: String,
    val state: String,
    val generatedReplies: String = "",
    val bubbleCount: Int = 0,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
)

@Entity(tableName = "reply_history")
data class ReplyHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val eventId: String = "",
    val userId: String,
    val applicationType: String,
    val sourcePackage: String,
    val senderDisplayName: String,
    val senderPhoneNumber: String = "",
    val senderIdentifier: String,
    val incomingPreview: String,
    val aiResponsePreview: String,
    val bubbleCount: Int = 1,
    val conditionResult: String,
    val attemptStatus: String,
    val failureReason: String?,
    val processedAtMillis: Long,
    val isSimulation: Boolean = false
)

@Dao
interface MessageProcessingDao {
    @Query("SELECT * FROM message_processing WHERE fingerprint = :fingerprint LIMIT 1")
    suspend fun getByFingerprint(fingerprint: String): MessageProcessingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: MessageProcessingEntity)

    @Query("UPDATE message_processing SET state = :state, updatedAtMillis = :updatedAt WHERE fingerprint = :fingerprint")
    suspend fun updateState(fingerprint: String, state: String, updatedAt: Long)

    @Query("UPDATE message_processing SET state = :state, generatedReplies = :generatedReplies, bubbleCount = :bubbleCount, updatedAtMillis = :updatedAt WHERE fingerprint = :fingerprint")
    suspend fun updateReplyPayload(
        fingerprint: String,
        state: String,
        generatedReplies: String,
        bubbleCount: Int,
        updatedAt: Long
    )

    @Query("DELETE FROM message_processing WHERE updatedAtMillis < :cutoffMillis")
    suspend fun pruneOlderThan(cutoffMillis: Long)
}

@Dao
interface ReplyHistoryDao {
    @Query("SELECT * FROM reply_history WHERE userId = :userId ORDER BY processedAtMillis DESC LIMIT 250")
    fun observeAllForUser(userId: String): Flow<List<ReplyHistoryEntity>>

    @Query("SELECT * FROM reply_history WHERE userId = :userId AND applicationType = :appType ORDER BY processedAtMillis DESC LIMIT 250")
    fun observeByAppType(userId: String, appType: String): Flow<List<ReplyHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ReplyHistoryEntity): Long

    @Query("DELETE FROM reply_history WHERE userId = :userId AND id = :id")
    suspend fun deleteById(userId: String, id: Long)

    @Query("DELETE FROM reply_history WHERE userId = :userId AND eventId = :eventId")
    suspend fun deleteByEventId(userId: String, eventId: String)

    @Query("DELETE FROM reply_history WHERE userId = :userId")
    suspend fun clearForUser(userId: String)

    @Query("DELETE FROM reply_history WHERE userId = :userId AND applicationType = :appType")
    suspend fun clearForAppType(userId: String, appType: String)
}

@Database(
    entities = [
        MessageProcessingEntity::class,
        ReplyHistoryEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class AssistAutoDatabase : RoomDatabase() {
    abstract fun messageProcessingDao(): MessageProcessingDao
    abstract fun replyHistoryDao(): ReplyHistoryDao

    companion object {
        @Volatile
        private var INSTANCE: AssistAutoDatabase? = null

        fun getInstance(context: Context): AssistAutoDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AssistAutoDatabase::class.java,
                    "assist_auto_local.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
