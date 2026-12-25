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
    val appVersion: String,
    val connectionCount: Int,
    val failedCount: Int,
    val trackerCount: Int,
    val uniqueServers: Int,
    val totalBytesSent: Long,
    val screenOffBytesSent: Long,
    val lastSeenMs: Long
)

data class RepeatedConnectionAlert(
    val appName: String,
    val packageName: String,
    val target: String,
    val connectionResult: String,
    val attemptCount: Int,
    val totalBytesSent: Long,
    val lastSeenMs: Long
)

data class SessionSummary(
    val sessionId: String,
    val startedAtMs: Long,
    val endedAtMs: Long,
    val totalConnections: Int,
    val failedConnections: Int,
    val trackerConnections: Int,
    val uniqueApps: Int,
    val uniqueServers: Int,
    val totalBytesSent: Long,
    val screenOffBytesSent: Long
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
            durationMs = :durationMs,
            endTimestampMs = :endTimestampMs,
            connectionResult = :connectionResult
        WHERE id = :id
        """
    )
    suspend fun updateMetrics(
        id: Long,
        bytesSent: Long,
        bytesReceived: Long,
        durationMs: Long,
        endTimestampMs: Long,
        connectionResult: String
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
            MAX(appVersion) AS appVersion,
            COUNT(*) AS connectionCount,
            SUM(CASE WHEN connectionResult IN ('CONNECT_FAILED', 'RST_BY_PEER', 'WRITE_ERROR', 'READ_ERROR', 'TIMEOUT_IDLE') THEN 1 ELSE 0 END) AS failedCount,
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

    @Query(
        """
        SELECT
            appName,
            packageName,
            COALESCE(domain, destinationIp) AS target,
            connectionResult,
            COUNT(*) AS attemptCount,
            COALESCE(SUM(bytesSent), 0) AS totalBytesSent,
            MAX(timestampMs) AS lastSeenMs
        FROM connection_logs
        WHERE protocol != 'DNS'
        GROUP BY packageName, COALESCE(domain, destinationIp), connectionResult
        HAVING COUNT(*) >= :minAttempts
        ORDER BY
            CASE WHEN connectionResult IN ('CONNECT_FAILED', 'RST_BY_PEER', 'WRITE_ERROR', 'READ_ERROR', 'TIMEOUT_IDLE') THEN 0 ELSE 1 END,
            attemptCount DESC
        LIMIT 50
        """
    )
    fun observeRepeatedConnectionAlerts(minAttempts: Int = 4): Flow<List<RepeatedConnectionAlert>>

    @Query(
        """
        SELECT
            sessionId,
            MIN(timestampMs) AS startedAtMs,
            MAX(CASE WHEN endTimestampMs > 0 THEN endTimestampMs ELSE timestampMs END) AS endedAtMs,
            COUNT(*) AS totalConnections,
            SUM(CASE WHEN connectionResult IN ('CONNECT_FAILED', 'RST_BY_PEER', 'WRITE_ERROR', 'READ_ERROR', 'TIMEOUT_IDLE') THEN 1 ELSE 0 END) AS failedConnections,
            SUM(CASE WHEN trackerCategory != 'NORMAL' THEN 1 ELSE 0 END) AS trackerConnections,
            COUNT(DISTINCT packageName) AS uniqueApps,
            COUNT(DISTINCT COALESCE(domain, destinationIp)) AS uniqueServers,
            COALESCE(SUM(bytesSent), 0) AS totalBytesSent,
            COALESCE(SUM(CASE WHEN screenOn = 0 OR deviceLocked = 1 THEN bytesSent ELSE 0 END), 0) AS screenOffBytesSent
        FROM connection_logs
        WHERE sessionId != ''
        GROUP BY sessionId
        ORDER BY startedAtMs DESC
        LIMIT 20
        """
    )
    fun observeSessions(): Flow<List<SessionSummary>>

    @Query("SELECT DISTINCT COALESCE(domain, destinationIp) FROM connection_logs WHERE sessionId = :sessionId")
    suspend fun getTargetsForSession(sessionId: String): List<String>

    @Query("SELECT * FROM connection_logs ORDER BY timestampMs DESC, id DESC")
    suspend fun getAllForExport(): List<ConnectionLogEntity>

    @Query("DELETE FROM connection_logs")
    suspend fun clearAll()
}
