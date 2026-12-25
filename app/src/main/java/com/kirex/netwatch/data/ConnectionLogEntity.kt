package com.kirex.netwatch.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.kirex.netwatch.attribution.TrackerClassification

@Entity(
    tableName = "connection_logs",
    indices = [
        Index(value = ["timestampMs"]),
        Index(value = ["packageName"]),
        Index(value = ["domain"]),
        Index(value = ["trackerCategory"])
    ]
)
data class ConnectionLogEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val timestampMs: Long,
    val uid: Int,
    val appName: String,
    val packageName: String,
    val protocol: String,
    val domain: String?,
    val destinationIp: String,
    val destinationPort: Int,
    val sourcePort: Int,
    val detectionSource: String,
    val bytesSent: Long = 0L,
    val bytesReceived: Long = 0L,
    val durationMs: Long = 0L,
    val screenOn: Boolean = true,
    val deviceLocked: Boolean = false,
    val trackerCategory: String = TrackerClassification.CATEGORY_NORMAL,
    val trackerOwner: String? = null
)
