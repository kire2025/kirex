package com.kirex.netwatch.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "experiment_trials",
    indices = [Index(value = ["timestampMs"]), Index(value = ["trialCode"])]
)
data class ExperimentTrialEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val timestampMs: Long,
    val sessionId: String = "",
    val trialCode: String, // Neutral code (e.g. "T-001") so spoken product names are never typed on the test phone
    val treatment: String, // Randomly assigned: "SPOKEN_ONLY", "CONTROL_SILENT", "CO_LOCATION"
    val phase: String, // "ASSIGNED", "TRIGGER_LOGGED", "AD_SIGHTING"
    val adPlatform: String = "", // e.g., "TikTok", "YouTube", "Meta", "X"
    val notes: String = "", // Optional non-contaminating note
    val screenshotPath: String? = null,
    val screenshotSha256: String? = null,
    val screenOn: Boolean = true,
    val networkType: String = "UNKNOWN",
    val batteryPct: Int = -1
)

@Dao
interface ExperimentTrialDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(trial: ExperimentTrialEntity): Long

    @Query("SELECT * FROM experiment_trials ORDER BY timestampMs DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int = 200): Flow<List<ExperimentTrialEntity>>

    @Query("SELECT * FROM experiment_trials ORDER BY timestampMs DESC, id DESC")
    suspend fun getAllForExport(): List<ExperimentTrialEntity>

    @Query("DELETE FROM experiment_trials")
    suspend fun clearAll()
}
