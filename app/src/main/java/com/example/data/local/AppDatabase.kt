package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        ButlerProfileEntity::class,
        ButlerMemoryEntity::class,
        AgendaItemEntity::class,
        WakeAlarmEntity::class,
        ConversationMessageEntity::class,
        DailyBriefingEntity::class,
        MarkCompanyLeadEntity::class,
        MarkContactEntity::class,
        MarkDealOfferEntity::class,
        MarkOutreachCampaignEntity::class,
        MarkAgentTaskLogEntity::class,
        MarkStrategyInsightEntity::class,
        AutonomousTaskEntity::class,
        PendingApprovalEntity::class,
        WorkDocumentEntity::class,
        VideoProjectEntity::class,
        SocialPostEntity::class,
        ProactiveSuggestionEntity::class,
        EmployeeAuditLogEntity::class,
        CapturedInboxItemEntity::class
    ],
    version = 3,
    exportSchema = false
)
@TypeConverters(AppDatabaseConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun butlerDao(): ButlerLocalDao
    abstract fun markDao(): MarkLocalDao
    abstract fun employeeDao(): EmployeeLocalDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "aurel_mark_local.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
