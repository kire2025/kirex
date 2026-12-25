package com.kirex.netwatch.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

@Entity(tableName = "dns_mappings")
data class DnsMappingEntity(
    @PrimaryKey
    val ip: String,
    val domain: String,
    val source: String, // "DNS_ANSWER", "TLS_SNI", "QUIC_SNI", "HTTP_HOST"
    val lastSeenMs: Long,
    val hitCount: Int = 1
)

@Dao
interface DnsMappingDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(mapping: DnsMappingEntity)

    @Query("SELECT * FROM dns_mappings ORDER BY lastSeenMs DESC LIMIT :limit")
    suspend fun getRecentMappings(limit: Int = 4096): List<DnsMappingEntity>

    @Query("DELETE FROM dns_mappings")
    suspend fun clearAll()
}
