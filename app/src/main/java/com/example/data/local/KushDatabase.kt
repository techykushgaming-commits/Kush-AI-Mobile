package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

enum class ModelSourceType {
    IMPORTED_URI,
    DOWNLOADED_FILE
}

enum class ChatTemplateType(val label: String) {
    AUTO("Auto (GGUF)"),
    CHATML("ChatML (Qwen / SmolLM)"),
    LLAMA3("Llama 3"),
    GEMMA("Gemma"),
    PHI3("Phi-3"),
    ALPACA("Alpaca / TinyLlama"),
    RAW("Raw Prompt")
}

enum class MessageRole {
    USER,
    ASSISTANT,
    SYSTEM
}

@Entity(tableName = "local_models")
data class LocalModelEntity(
    @PrimaryKey val id: String,
    val name: String,
    val tag: String,
    val sourceType: String,
    val uriOrPath: String,
    val sizeBytes: Long,
    val architecture: String = "unknown",
    val quantization: String = "GGUF",
    val parameterLabel: String = "",
    val chatTemplate: String = ChatTemplateType.AUTO.name,
    val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
    val contextLength: Int = 2048,
    val maxTokens: Int = 512,
    val temperature: Double = 0.7,
    val topP: Double = 0.9,
    val topK: Int = 40,
    val repeatPenalty: Double = 1.1,
    val threads: Int = 4,
    val mmprojUriOrPath: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
    val lastUsedAt: Long = 0L
) {
    companion object {
        const val DEFAULT_SYSTEM_PROMPT =
            "You are Kush AI, a fast, private, helpful offline assistant running locally on-device."
    }
}

@Entity(tableName = "chat_sessions")
data class ChatSessionEntity(
    @PrimaryKey val id: String,
    val title: String,
    val modelId: String?,
    val modelDisplayName: String,
    val isRemoteOllama: Boolean = false,
    val systemPrompt: String = LocalModelEntity.DEFAULT_SYSTEM_PROMPT,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "chat_messages",
    foreignKeys = [
        ForeignKey(
            entity = ChatSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("sessionId")]
)
data class ChatMessageEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val role: String,
    val content: String,
    val tokensPerSec: Double = 0.0,
    val tokenCount: Int = 0,
    val durationMs: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface ModelDao {
    @Query("SELECT * FROM local_models ORDER BY lastUsedAt DESC, addedAt DESC")
    fun observeAllModels(): Flow<List<LocalModelEntity>>

    @Query("SELECT * FROM local_models WHERE id = :id LIMIT 1")
    suspend fun getModelById(id: String): LocalModelEntity?

    @Query("SELECT * FROM local_models WHERE uriOrPath = :uriOrPath LIMIT 1")
    suspend fun getModelByUriOrPath(uriOrPath: String): LocalModelEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertModel(model: LocalModelEntity)

    @Update
    suspend fun updateModel(model: LocalModelEntity)

    @Query("DELETE FROM local_models WHERE id = :id")
    suspend fun deleteModelById(id: String)

    @Query("UPDATE local_models SET lastUsedAt = :timestamp WHERE id = :id")
    suspend fun updateLastUsed(id: String, timestamp: Long)
}

@Dao
interface ChatDao {
    @Query("SELECT * FROM chat_sessions ORDER BY updatedAt DESC")
    fun observeSessions(): Flow<List<ChatSessionEntity>>

    @Query("SELECT * FROM chat_sessions WHERE id = :sessionId LIMIT 1")
    suspend fun getSessionById(sessionId: String): ChatSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(session: ChatSessionEntity)

    @Query("UPDATE chat_sessions SET title = :title, updatedAt = :updatedAt WHERE id = :sessionId")
    suspend fun updateSessionTitle(sessionId: String, title: String, updatedAt: Long)

    @Query("UPDATE chat_sessions SET systemPrompt = :systemPrompt, updatedAt = :updatedAt WHERE id = :sessionId")
    suspend fun updateSessionSystemPrompt(sessionId: String, systemPrompt: String, updatedAt: Long)

    @Query(
        "UPDATE chat_sessions SET modelId = :modelId, modelDisplayName = :modelDisplayName, " +
            "isRemoteOllama = :isRemoteOllama, systemPrompt = :systemPrompt, updatedAt = :updatedAt " +
            "WHERE id = :sessionId"
    )
    suspend fun updateSessionModel(
        sessionId: String,
        modelId: String?,
        modelDisplayName: String,
        isRemoteOllama: Boolean,
        systemPrompt: String,
        updatedAt: Long
    )

    @Query("UPDATE chat_sessions SET updatedAt = :updatedAt WHERE id = :sessionId")
    suspend fun touchSession(sessionId: String, updatedAt: Long)

    @Query("DELETE FROM chat_sessions WHERE id = :sessionId")
    suspend fun deleteSessionById(sessionId: String)

    @Query("SELECT * FROM chat_messages WHERE sessionId = :sessionId ORDER BY createdAt ASC")
    fun observeMessagesForSession(sessionId: String): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE sessionId = :sessionId ORDER BY createdAt ASC")
    suspend fun getMessagesForSession(sessionId: String): List<ChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessage(message: ChatMessageEntity)

    @Query("DELETE FROM chat_messages WHERE sessionId = :sessionId")
    suspend fun clearMessagesForSession(sessionId: String)

    @Query("DELETE FROM chat_messages WHERE id IN (:ids)")
    suspend fun deleteMessagesByIds(ids: List<String>)
}

@Database(
    entities = [LocalModelEntity::class, ChatSessionEntity::class, ChatMessageEntity::class],
    version = 1,
    exportSchema = false
)
abstract class KushDatabase : RoomDatabase() {
    abstract fun modelDao(): ModelDao
    abstract fun chatDao(): ChatDao

    companion object {
        @Volatile
        private var INSTANCE: KushDatabase? = null

        fun getInstance(context: Context): KushDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    KushDatabase::class.java,
                    "kush_ai_db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
