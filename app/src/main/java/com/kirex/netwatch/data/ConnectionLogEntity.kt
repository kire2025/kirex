package com.kirex.netwatch.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "connection_logs",
    indices = [
        Index(value = ["timestampMs"]),
        Index(value = ["packageName"]),
        Index(value = ["domain"])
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
    val detectionSource: String
)
