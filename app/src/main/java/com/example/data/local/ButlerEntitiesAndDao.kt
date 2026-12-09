package com.example.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.example.model.AgendaItem
import com.example.model.ButlerMemory
import com.example.model.ButlerProfile
import com.example.model.ConversationMessage
import com.example.model.DailyBriefingRecord
import com.example.model.WakeAlarm
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "butler_profiles")
data class ButlerProfileEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val butlerId: String,
    val userHonorific: String,
    val voiceGender: String,
    val continuousListening: Boolean,
    val wakeWordEnabled: Boolean,
    val wakeWord: String,
    val cityName: String,
    val latitude: Double,
    val longitude: Double,
    val interests: List<String>,
    val externalPhoneProvider: String?,
    val externalPhoneNumber: String?,
    val memoryConsentGranted: Boolean,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
) {
    fun toDomain(): ButlerProfile = ButlerProfile(
        id = id,
        userId = userId,
        butlerId = butlerId,
        userHonorific = userHonorific,
        voiceGender = voiceGender,
        continuousListening = continuousListening,
        wakeWordEnabled = wakeWordEnabled,
        wakeWord = wakeWord,
        cityName = cityName,
        latitude = latitude,
        longitude = longitude,
        interests = interests,
        externalPhoneProvider = externalPhoneProvider,
        externalPhoneNumber = externalPhoneNumber,
        memoryConsentGranted = memoryConsentGranted,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs
    )
}

@Entity(tableName = "butler_memories")
data class ButlerMemoryEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val category: String,
    val content: String,
    val source: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
) {
    fun toDomain(): ButlerMemory = ButlerMemory(
        id = id,
        userId = userId,
        category = category,
        content = content,
        source = source,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs
    )
}

@Entity(tableName = "agenda_items")
data class AgendaItemEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val title: String,
    val notes: String?,
    val itemType: String,
    val scheduledAtEpochMs: Long,
    val completed: Boolean,
    val priority: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
) {
    fun toDomain(): AgendaItem = AgendaItem(
        id = id,
        userId = userId,
        title = title,
        notes = notes,
        itemType = itemType,
        scheduledAtEpochMs = scheduledAtEpochMs,
        completed = completed,
        priority = priority,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs
    )
}

@Entity(tableName = "wake_alarms")
data class WakeAlarmEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val label: String,
    val hour: Int,
    val minute: Int,
    val daysOfWeek: List<String>,
    val enabled: Boolean,
    val voiceGender: String,
    val volumePercent: Int,
    val wakeMode: String,
    val autoBriefing: Boolean,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
) {
    fun toDomain(): WakeAlarm = WakeAlarm(
        id = id,
        userId = userId,
        label = label,
        hour = hour,
        minute = minute,
        daysOfWeek = daysOfWeek,
        enabled = enabled,
        voiceGender = voiceGender,
        volumePercent = volumePercent,
        wakeMode = wakeMode,
        autoBriefing = autoBriefing,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs
    )
}

@Entity(tableName = "conversation_messages")
data class ConversationMessageEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val role: String,
    val text: String,
    val visualTopic: String?,
    val visualCategory: String?,
    val createdAtEpochMs: Long
) {
    fun toDomain(): ConversationMessage = ConversationMessage(
        id = id,
        userId = userId,
        role = role,
        text = text,
        visualTopic = visualTopic,
        visualCategory = visualCategory,
        createdAtEpochMs = createdAtEpochMs
    )
}

@Entity(tableName = "daily_briefings")
data class DailyBriefingEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val dateKey: String,
    val greeting: String,
    val summaryText: String,
    val createdAtEpochMs: Long
) {
    fun toDomain(): DailyBriefingRecord = DailyBriefingRecord(
        id = id,
        userId = userId,
        dateKey = dateKey,
        greeting = greeting,
        summaryText = summaryText,
        createdAtEpochMs = createdAtEpochMs
    )
}

@Dao
interface ButlerLocalDao {
    @Query("SELECT * FROM butler_profiles WHERE userId = :userId LIMIT 1")
    fun observeProfile(userId: String): Flow<ButlerProfileEntity?>

    @Query("SELECT * FROM butler_profiles WHERE userId = :userId LIMIT 1")
    suspend fun getProfileOnce(userId: String): ButlerProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: ButlerProfileEntity)

    @Query("SELECT * FROM butler_memories WHERE userId = :userId ORDER BY createdAtEpochMs DESC")
    fun observeMemories(userId: String): Flow<List<ButlerMemoryEntity>>

    @Query("SELECT * FROM butler_memories WHERE userId = :userId AND (content LIKE '%' || :query || '%' OR category LIKE '%' || :query || '%') ORDER BY updatedAtEpochMs DESC")
    suspend fun searchMemories(userId: String, query: String): List<ButlerMemoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMemory(memory: ButlerMemoryEntity)

    @Query("UPDATE butler_memories SET category = :category, content = :content, updatedAtEpochMs = :updatedAt WHERE id = :id AND userId = :userId")
    suspend fun updateMemory(userId: String, id: String, category: String, content: String, updatedAt: Long)

    @Query("DELETE FROM butler_memories WHERE id = :id AND userId = :userId")
    suspend fun deleteMemory(userId: String, id: String)

    @Query("SELECT * FROM agenda_items WHERE userId = :userId ORDER BY scheduledAtEpochMs ASC")
    fun observeAgendaItems(userId: String): Flow<List<AgendaItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAgendaItem(item: AgendaItemEntity)

    @Query("UPDATE agenda_items SET completed = :completed, updatedAtEpochMs = :updatedAt WHERE id = :id AND userId = :userId")
    suspend fun updateAgendaCompleted(userId: String, id: String, completed: Boolean, updatedAt: Long)

    @Query("DELETE FROM agenda_items WHERE id = :id AND userId = :userId")
    suspend fun deleteAgendaItem(userId: String, id: String)

    @Query("SELECT * FROM wake_alarms WHERE userId = :userId ORDER BY updatedAtEpochMs DESC")
    fun observeWakeAlarms(userId: String): Flow<List<WakeAlarmEntity>>

    @Query("SELECT * FROM wake_alarms WHERE id = :id LIMIT 1")
    suspend fun getWakeAlarmOnce(id: String): WakeAlarmEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWakeAlarm(alarm: WakeAlarmEntity)

    @Query("SELECT * FROM (SELECT * FROM conversation_messages WHERE userId = :userId ORDER BY createdAtEpochMs DESC LIMIT 60) ORDER BY createdAtEpochMs ASC")
    fun observeConversations(userId: String): Flow<List<ConversationMessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConversationMessage(message: ConversationMessageEntity)

    @Query("DELETE FROM conversation_messages WHERE userId = :userId")
    suspend fun clearConversationHistory(userId: String)

    @Query("SELECT * FROM daily_briefings WHERE userId = :userId ORDER BY createdAtEpochMs DESC LIMIT 7")
    fun observeBriefings(userId: String): Flow<List<DailyBriefingEntity>>

    @Query("SELECT * FROM daily_briefings WHERE id = :id LIMIT 1")
    suspend fun getBriefingOnce(id: String): DailyBriefingEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBriefingIfMissing(record: DailyBriefingEntity)
}
