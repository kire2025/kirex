package com.kirex.netwatch.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ConnectionLogEntity::class, ResearchEventEntity::class],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun connectionLogDao(): ConnectionLogDao
    abstract fun researchEventDao(): ResearchEventDao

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

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "kirex_netwatch.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
