package com.kirex.netwatch.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "research_events",
    indices = [Index(value = ["timestampMs"])]
)
data class ResearchEventEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val timestampMs: Long,
    val eventType: String, // "MIC_START", "MIC_STOP", "MARKER"
    val label: String,
    val details: String = "",
    val screenOn: Boolean = true,
    val deviceLocked: Boolean = false
)
