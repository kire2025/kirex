package com.kirex.netwatch.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ConnectionLogEntity::class,
        ResearchEventEntity::class,
        DnsMappingEntity::class,
        ExperimentTrialEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun connectionLogDao(): ConnectionLogDao
    abstract fun researchEventDao(): ResearchEventDao
    abstract fun dnsMappingDao(): DnsMappingDao
    abstract fun experimentTrialDao(): ExperimentTrialDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE connection_logs ADD COLUMN bytesSent INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE connection_logs ADD COLUMN bytesReceived INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE connection_logs ADD COLUMN durationMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE connection_logs ADD COLUMN screenOn INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE connection_logs ADD COLUMN deviceLocked INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE connection_logs ADD COLUMN trackerCategory TEXT NOT NULL DEFAULT 'NORMAL'")
                db.execSQL("ALTER TABLE connection_logs ADD COLUMN trackerOwner TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_connection_logs_trackerCategory ON connection_logs(trackerCategory)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS research_events (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        timestampMs INTEGER NOT NULL,
                        eventType TEXT NOT NULL,
                        label TEXT NOT NULL,
                        details TEXT NOT NULL,
                        screenOn INTEGER NOT NULL,
                        deviceLocked INTEGER NOT NULL
                    )
                    """
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_research_events_timestampMs ON research_events(timestampMs)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE connection_logs ADD COLUMN appVersion TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE connection_logs ADD COLUMN connectionResult TEXT NOT NULL DEFAULT 'ACTIVE'")
                db.execSQL("ALTER TABLE connection_logs ADD COLUMN networkType TEXT NOT NULL DEFAULT 'UNKNOWN'")
                db.execSQL("ALTER TABLE connection_logs ADD COLUMN foregroundApp TEXT")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE connection_logs ADD COLUMN connectionId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE connection_logs ADD COLUMN sessionId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE connection_logs ADD COLUMN endTimestampMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE connection_logs ADD COLUMN domainInferred INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE connection_logs ADD COLUMN batteryPct INTEGER NOT NULL DEFAULT -1")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_connection_logs_sessionId ON connection_logs(sessionId)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS dns_mappings (
                        ip TEXT PRIMARY KEY NOT NULL,
                        domain TEXT NOT NULL,
                        source TEXT NOT NULL,
                        lastSeenMs INTEGER NOT NULL,
                        hitCount INTEGER NOT NULL
                    )
                    """
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS experiment_trials (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        timestampMs INTEGER NOT NULL,
                        sessionId TEXT NOT NULL,
                        trialCode TEXT NOT NULL,
                        treatment TEXT NOT NULL,
                        phase TEXT NOT NULL,
                        adPlatform TEXT NOT NULL,
                        notes TEXT NOT NULL,
                        screenshotPath TEXT,
                        screenshotSha256 TEXT,
                        screenOn INTEGER NOT NULL,
                        networkType TEXT NOT NULL,
                        batteryPct INTEGER NOT NULL
                    )
                    """
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_experiment_trials_timestampMs ON experiment_trials(timestampMs)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_experiment_trials_trialCode ON experiment_trials(trialCode)")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "kirex_netwatch.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
