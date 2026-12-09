package com.example.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.example.data.local.AgendaItemEntity
import com.example.data.local.AppDatabase
import com.example.data.local.ButlerLocalDao
import com.example.data.local.ButlerMemoryEntity
import com.example.data.local.ButlerProfileEntity
import com.example.data.local.ConversationMessageEntity
import com.example.data.local.DailyBriefingEntity
import com.example.data.local.WakeAlarmEntity
import com.example.model.AgendaItem
import com.example.model.AgendaItemType
import com.example.model.ButlerMemory
import com.example.model.ButlerProfile
import com.example.model.ConversationMessage
import com.example.model.DailyBriefingRecord
import com.example.model.DeviceCalendarEvent
import com.example.model.MemoryCategory
import com.example.model.PriorityLevel
import com.example.model.VoiceGender
import com.example.model.WakeAlarm
import com.example.model.WakeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.UUID

class ButlerRepository(
    private val dao: ButlerLocalDao
) {
    constructor(db: AppDatabase) : this(db.butlerDao())
    constructor(context: Context) : this(AppDatabase.getInstance(context))

    fun generateDeterministicButlerId(uid: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(uid.toByteArray())
        val part1 = ((digest[0].toInt() and 0xFF) * 10 + (digest[1].toInt() and 0xFF)) % 900 + 100
        val part2 = (((digest[2].toInt() and 0xFF) shl 8) or (digest[3].toInt() and 0xFF)) % 9000 + 1000
        return "AUR-$part1-$part2-IT"
    }

    fun observeProfile(userId: String): Flow<ButlerProfile?> =
        dao.observeProfile(userId).map { it?.toDomain() }

    fun observeMemories(userId: String): Flow<List<ButlerMemory>> =
        dao.observeMemories(userId).map { list -> list.map { it.toDomain() } }

    suspend fun searchMemories(userId: String, query: String): List<ButlerMemory> =
        dao.searchMemories(userId, query.trim()).map { it.toDomain() }

    fun observeAgendaItems(userId: String): Flow<List<AgendaItem>> =
        dao.observeAgendaItems(userId).map { list -> list.map { it.toDomain() } }

    fun observeWakeAlarms(userId: String): Flow<List<WakeAlarm>> =
        dao.observeWakeAlarms(userId).map { list -> list.map { it.toDomain() } }

    fun observeConversations(userId: String): Flow<List<ConversationMessage>> =
        dao.observeConversations(userId).map { list -> list.map { it.toDomain() } }

    fun observeBriefings(userId: String): Flow<List<DailyBriefingRecord>> =
        dao.observeBriefings(userId).map { list -> list.map { it.toDomain() } }

    suspend fun ensureDefaultsInitialized(userId: String, displayName: String?): Result<Unit> {
        return try {
            val now = System.currentTimeMillis()
            val existingProfile = dao.getProfileOnce(userId)
            if (existingProfile == null) {
                val honorific = displayName?.trim()?.takeIf { it.isNotBlank() }?.take(40) ?: "signore"
                dao.upsertProfile(
                    ButlerProfileEntity(
                        id = "${userId}_config",
                        userId = userId,
                        butlerId = generateDeterministicButlerId(userId),
                        userHonorific = honorific,
                        voiceGender = VoiceGender.MALE.name,
                        continuousListening = false,
                        wakeWordEnabled = false,
                        wakeWord = "Aurel",
                        cityName = "Milano",
                        latitude = 45.4642,
                        longitude = 9.1900,
                        interests = listOf("Tecnologia e AI", "Economia e Mercati", "Italia e Mondo"),
                        externalPhoneProvider = null,
                        externalPhoneNumber = null,
                        memoryConsentGranted = true,
                        createdAtEpochMs = now,
                        updatedAtEpochMs = now
                    )
                )
            }

            val morningAlarmId = "${userId}_morning"
            if (dao.getWakeAlarmOnce(morningAlarmId) == null) {
                dao.upsertWakeAlarm(
                    WakeAlarmEntity(
                        id = morningAlarmId,
                        userId = userId,
                        label = "Risveglio Mattutino Aurel",
                        hour = 7,
                        minute = 0,
                        daysOfWeek = listOf("MON", "TUE", "WED", "THU", "FRI"),
                        enabled = false,
                        voiceGender = VoiceGender.MALE.name,
                        volumePercent = 85,
                        wakeMode = WakeMode.FULL_BRIEFING.name,
                        autoBriefing = true,
                        createdAtEpochMs = now,
                        updatedAtEpochMs = now
                    )
                )
            }

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateProfile(
        userId: String,
        userHonorific: String,
        voiceGender: VoiceGender,
        continuousListening: Boolean,
        wakeWordEnabled: Boolean,
        wakeWord: String,
        cityName: String,
        latitude: Double,
        longitude: Double,
        interests: List<String>,
        externalPhoneProvider: String?,
        externalPhoneNumber: String?,
        memoryConsentGranted: Boolean
    ): Result<Unit> {
        return try {
            val now = System.currentTimeMillis()
            val existing = dao.getProfileOnce(userId)
            val updated = ButlerProfileEntity(
                id = existing?.id ?: "${userId}_config",
                userId = userId,
                butlerId = existing?.butlerId ?: generateDeterministicButlerId(userId),
                userHonorific = userHonorific.trim().ifBlank { "signore" }.take(40),
                voiceGender = voiceGender.name,
                continuousListening = continuousListening,
                wakeWordEnabled = wakeWordEnabled,
                wakeWord = wakeWord.trim().ifBlank { "Aurel" }.take(30),
                cityName = cityName.trim().ifBlank { "Milano" }.take(80),
                latitude = latitude.coerceIn(-90.0, 90.0),
                longitude = longitude.coerceIn(-180.0, 180.0),
                interests = interests.map { it.trim() }.filter { it.isNotBlank() }.take(12),
                externalPhoneProvider = externalPhoneProvider?.trim()?.takeIf { it.isNotBlank() }?.take(120),
                externalPhoneNumber = externalPhoneNumber?.trim()?.takeIf { it.isNotBlank() }?.take(40),
                memoryConsentGranted = memoryConsentGranted,
                createdAtEpochMs = existing?.createdAtEpochMs ?: now,
                updatedAtEpochMs = now
            )
            dao.upsertProfile(updated)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun addMemory(
        userId: String,
        category: MemoryCategory,
        content: String,
        source: String = "USER"
    ): Result<Unit> {
        return try {
            val clean = content.trim().take(500)
            require(clean.isNotEmpty()) { "Il contenuto della memoria non può essere vuoto." }
            val now = System.currentTimeMillis()
            dao.insertMemory(
                ButlerMemoryEntity(
                    id = UUID.randomUUID().toString(),
                    userId = userId,
                    category = category.name,
                    content = clean,
                    source = if (source == "AUREL_CONSENTED") "AUREL_CONSENTED" else "USER",
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now
                )
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateMemory(
        userId: String,
        memoryId: String,
        category: MemoryCategory,
        content: String
    ): Result<Unit> {
        return try {
            require(memoryId.isNotBlank())
            val clean = content.trim().take(500)
            require(clean.isNotEmpty()) { "Il contenuto della memoria non può essere vuoto." }
            dao.updateMemory(userId, memoryId, category.name, clean, System.currentTimeMillis())
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteMemory(userId: String, memoryId: String): Result<Unit> {
        return try {
            dao.deleteMemory(userId, memoryId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun addAgendaItem(
        userId: String,
        title: String,
        notes: String?,
        itemType: AgendaItemType,
        scheduledAtEpochMs: Long,
        priority: PriorityLevel
    ): Result<Unit> {
        return try {
            val cleanTitle = title.trim().take(160)
            require(cleanTitle.isNotEmpty()) { "Il titolo non può essere vuoto." }
            val now = System.currentTimeMillis()
            dao.insertAgendaItem(
                AgendaItemEntity(
                    id = UUID.randomUUID().toString(),
                    userId = userId,
                    title = cleanTitle,
                    notes = notes?.trim()?.takeIf { it.isNotEmpty() }?.take(500),
                    itemType = itemType.name,
                    scheduledAtEpochMs = scheduledAtEpochMs.coerceAtLeast(0L),
                    completed = false,
                    priority = priority.name,
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now
                )
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun toggleAgendaItemCompleted(
        userId: String,
        itemId: String,
        completed: Boolean
    ): Result<Unit> {
        return try {
            dao.updateAgendaCompleted(userId, itemId, completed, System.currentTimeMillis())
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteAgendaItem(userId: String, itemId: String): Result<Unit> {
        return try {
            dao.deleteAgendaItem(userId, itemId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveWakeAlarm(
        userId: String,
        alarmId: String = "morning",
        label: String,
        hour: Int,
        minute: Int,
        daysOfWeek: List<String>,
        enabled: Boolean,
        voiceGender: VoiceGender,
        volumePercent: Int,
        wakeMode: WakeMode,
        autoBriefing: Boolean
    ): Result<Unit> {
        return try {
            val now = System.currentTimeMillis()
            val key = "${userId}_$alarmId"
            val existing = dao.getWakeAlarmOnce(key)
            dao.upsertWakeAlarm(
                WakeAlarmEntity(
                    id = key,
                    userId = userId,
                    label = label.trim().ifBlank { "Risveglio Mattutino Aurel" }.take(80),
                    hour = hour.coerceIn(0, 23),
                    minute = minute.coerceIn(0, 59),
                    daysOfWeek = daysOfWeek.distinct().take(7),
                    enabled = enabled,
                    voiceGender = voiceGender.name,
                    volumePercent = volumePercent.coerceIn(10, 100),
                    wakeMode = wakeMode.name,
                    autoBriefing = autoBriefing,
                    createdAtEpochMs = existing?.createdAtEpochMs ?: now,
                    updatedAtEpochMs = now
                )
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun appendConversationMessage(
        userId: String,
        role: String,
        text: String,
        visualTopic: String? = null,
        visualCategory: String? = null
    ): Result<Unit> {
        return try {
            val cleanText = text.trim().take(4000)
            if (cleanText.isEmpty()) return Result.success(Unit)
            dao.insertConversationMessage(
                ConversationMessageEntity(
                    id = UUID.randomUUID().toString(),
                    userId = userId,
                    role = if (role == "USER") "USER" else "AUREL",
                    text = cleanText,
                    visualTopic = visualTopic?.trim()?.takeIf { it.isNotEmpty() }?.take(120),
                    visualCategory = visualCategory?.trim()?.takeIf { it.isNotEmpty() }?.take(40),
                    createdAtEpochMs = System.currentTimeMillis()
                )
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun clearConversationHistory(userId: String): Result<Unit> {
        return try {
            dao.clearConversationHistory(userId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveBriefingRecord(
        userId: String,
        dateKey: String,
        greeting: String,
        summaryText: String
    ): Result<Unit> {
        val cleanDateKey = dateKey.replace(Regex("[^a-zA-Z0-9_\\-]"), "-").take(20)
        return try {
            val key = "${userId}_$cleanDateKey"
            if (dao.getBriefingOnce(key) == null) {
                dao.insertBriefingIfMissing(
                    DailyBriefingEntity(
                        id = key,
                        userId = userId,
                        dateKey = cleanDateKey,
                        greeting = greeting.trim().ifBlank { "Buongiorno, signore." }.take(300),
                        summaryText = summaryText.trim().ifBlank { "Riepilogo." }.take(8000),
                        createdAtEpochMs = System.currentTimeMillis()
                    )
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

object DeviceCalendarReader {
    suspend fun readUpcomingEvents(context: Context): List<DeviceCalendarEvent> =
        withContext(Dispatchers.IO) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CALENDAR
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return@withContext emptyList()

            val events = mutableListOf<DeviceCalendarEvent>()
            val now = System.currentTimeMillis()
            val horizon = now + 7L * 24L * 60L * 60L * 1000L
            val projection = arrayOf(
                CalendarContract.Events._ID,
                CalendarContract.Events.TITLE,
                CalendarContract.Events.DTSTART,
                CalendarContract.Events.DTEND,
                CalendarContract.Events.EVENT_LOCATION
            )
            val selection = "${CalendarContract.Events.DTSTART} >= ? AND ${CalendarContract.Events.DTSTART} <= ?"
            val args = arrayOf(now.toString(), horizon.toString())
            val sortOrder = "${CalendarContract.Events.DTSTART} ASC"

            try {
                context.contentResolver.query(
                    CalendarContract.Events.CONTENT_URI,
                    projection,
                    selection,
                    args,
                    sortOrder
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndexOrThrow(CalendarContract.Events._ID)
                    val titleIdx = cursor.getColumnIndexOrThrow(CalendarContract.Events.TITLE)
                    val startIdx = cursor.getColumnIndexOrThrow(CalendarContract.Events.DTSTART)
                    val endIdx = cursor.getColumnIndexOrThrow(CalendarContract.Events.DTEND)
                    val locIdx = cursor.getColumnIndexOrThrow(CalendarContract.Events.EVENT_LOCATION)
                    while (cursor.moveToNext() && events.size < 15) {
                        val title = cursor.getString(titleIdx)?.trim().orEmpty()
                        if (title.isNotEmpty()) {
                            events.add(
                                DeviceCalendarEvent(
                                    id = cursor.getLong(idIdx),
                                    title = title,
                                    startEpochMs = cursor.getLong(startIdx),
                                    endEpochMs = cursor.getLong(endIdx),
                                    location = cursor.getString(locIdx)?.takeIf { it.isNotBlank() }
                                )
                            )
                        }
                    }
                }
            } catch (_: Exception) {
                return@withContext emptyList()
            }
            events
        }
}
