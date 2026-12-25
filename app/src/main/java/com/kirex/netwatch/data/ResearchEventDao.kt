package com.kirex.netwatch.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ResearchEventDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(event: ResearchEventEntity): Long

    @Query("SELECT * FROM research_events ORDER BY timestampMs DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int = 200): Flow<List<ResearchEventEntity>>

    @Query("SELECT COUNT(*) FROM research_events WHERE eventType = 'MIC_START'")
    fun observeMicStartCount(): Flow<Int>

    @Query("SELECT * FROM research_events ORDER BY timestampMs DESC, id DESC")
    suspend fun getAllForExport(): List<ResearchEventEntity>

    @Query("DELETE FROM research_events")
    suspend fun clearAll()
}
