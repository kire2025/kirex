package com.kirex.netwatch.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class LogStats(
    val totalConnections: Int = 0,
    val uniqueApps: Int = 0,
    val uniqueServers: Int = 0,
    val trackerConnections: Int = 0,
    val totalBytesSent: Long = 0L
)

data class AppSummary(
    val appName: String,
    val packageName: String,
    val connectionCount: Int,
    val trackerCount: Int,
    val uniqueServers: Int,
    val totalBytesSent: Long,
    val screenOffBytesSent: Long,
    val lastSeenMs: Long
)

@Dao
interface ConnectionLogDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(log: ConnectionLogEntity): Long

    @Query(
        """
        UPDATE connection_logs
        SET bytesSent = :bytesSent,
            bytesReceived = :bytesReceived,
            durationMs = :durationMs
        WHERE id = :id
        """
    )
    suspend fun updateMetrics(
        id: Long,
        bytesSent: Long,
        bytesReceived: Long,
        durationMs: Long
    )

    @Query(
        """
        SELECT * FROM connection_logs
        WHERE (:protocol = 'ALL' OR protocol = :protocol)
          AND (:trackersOnly = 0 OR trackerCategory != 'NORMAL')
          AND (:screenOffOnly = 0 OR screenOn = 0 OR deviceLocked = 1)
          AND (
              :query = ''
              OR LOWER(appName) LIKE '%' || LOWER(:query) || '%'
              OR LOWER(packageName) LIKE '%' || LOWER(:query) || '%'
              OR LOWER(COALESCE(domain, '')) LIKE '%' || LOWER(:query) || '%'
              OR LOWER(COALESCE(trackerOwner, '')) LIKE '%' || LOWER(:query) || '%'
              OR destinationIp LIKE '%' || :query || '%'
          )
        ORDER BY timestampMs DESC, id DESC
        LIMIT :limit
        """
    )
    fun observeFiltered(
        query: String,
        protocol: String = "ALL",
        trackersOnly: Boolean = false,
        screenOffOnly: Boolean = false,
        limit: Int = 500
    ): Flow<List<ConnectionLogEntity>>

    @Query(
        """
        SELECT
            COUNT(*) AS totalConnections,
            COUNT(DISTINCT packageName) AS uniqueApps,
            COUNT(DISTINCT COALESCE(domain, destinationIp)) AS uniqueServers,
            COALESCE(SUM(CASE WHEN trackerCategory != 'NORMAL' THEN 1 ELSE 0 END), 0) AS trackerConnections,
            COALESCE(SUM(bytesSent), 0) AS totalBytesSent
        FROM connection_logs
        """
    )
    fun observeStats(): Flow<LogStats>

    @Query(
        """
        SELECT
            appName,
            packageName,
            COUNT(*) AS connectionCount,
            SUM(CASE WHEN trackerCategory != 'NORMAL' THEN 1 ELSE 0 END) AS trackerCount,
            COUNT(DISTINCT COALESCE(domain, destinationIp)) AS uniqueServers,
            COALESCE(SUM(bytesSent), 0) AS totalBytesSent,
            COALESCE(SUM(CASE WHEN screenOn = 0 OR deviceLocked = 1 THEN bytesSent ELSE 0 END), 0) AS screenOffBytesSent,
            MAX(timestampMs) AS lastSeenMs
        FROM connection_logs
        GROUP BY packageName
        ORDER BY screenOffBytesSent DESC, trackerCount DESC, totalBytesSent DESC, connectionCount DESC
        """
    )
    fun observeAppSummaries(): Flow<List<AppSummary>>

    @Query("SELECT * FROM connection_logs ORDER BY timestampMs DESC, id DESC")
    suspend fun getAllForExport(): List<ConnectionLogEntity>

    @Query("DELETE FROM connection_logs")
    suspend fun clearAll()
}
