package com.kirex.netwatch.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class LogStats(
    val totalConnections: Int = 0,
    val uniqueApps: Int = 0,
    val uniqueServers: Int = 0
)

@Dao
interface ConnectionLogDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(log: ConnectionLogEntity): Long

    @Query("SELECT * FROM connection_logs ORDER BY timestampMs DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int = 500): Flow<List<ConnectionLogEntity>>

    @Query(
        """
        SELECT * FROM connection_logs
        WHERE (:protocol = 'ALL' OR protocol = :protocol)
          AND (
              :query = ''
              OR LOWER(appName) LIKE '%' || LOWER(:query) || '%'
              OR LOWER(packageName) LIKE '%' || LOWER(:query) || '%'
              OR LOWER(COALESCE(domain, '')) LIKE '%' || LOWER(:query) || '%'
              OR destinationIp LIKE '%' || :query || '%'
          )
        ORDER BY timestampMs DESC, id DESC
        LIMIT :limit
        """
    )
    fun observeFiltered(
        query: String,
        protocol: String = "ALL",
        limit: Int = 500
    ): Flow<List<ConnectionLogEntity>>

    @Query(
        """
        SELECT
            COUNT(*) AS totalConnections,
            COUNT(DISTINCT packageName) AS uniqueApps,
            COUNT(DISTINCT COALESCE(domain, destinationIp)) AS uniqueServers
        FROM connection_logs
        """
    )
    fun observeStats(): Flow<LogStats>

    @Query("SELECT * FROM connection_logs ORDER BY timestampMs DESC, id DESC")
    suspend fun getAllForExport(): List<ConnectionLogEntity>

    @Query("DELETE FROM connection_logs")
    suspend fun clearAll()
}
