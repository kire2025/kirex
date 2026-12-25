package com.kirex.netwatch.packet

import com.kirex.netwatch.data.DnsMappingEntity
import java.util.concurrent.ConcurrentHashMap

data class DnsLookupResult(
    val domain: String,
    val inferred: Boolean,
    val detectionSource: String
)

class DnsCache(
    private val maxEntries: Int = 4096,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private data class LiveEntry(val domain: String, val expiresAtMs: Long)
    private data class PersistentEntry(val domain: String, val lastSeenMs: Long)

    private val liveMap = ConcurrentHashMap<String, LiveEntry>()
    private val persistentMap = ConcurrentHashMap<String, PersistentEntry>()

    fun preload(mappings: List<DnsMappingEntity>) {
        for (m in mappings) {
            persistentMap[m.ip] = PersistentEntry(domain = m.domain.lowercase(), lastSeenMs = m.lastSeenMs)
        }
    }

    fun put(ip: String, domain: String, ttlSeconds: Long) {
        val cleanDomain = domain.lowercase()
        if (liveMap.size >= maxEntries) {
            evictExpiredOrTrim(liveMap)
        }
        val clampedTtlMs = ttlSeconds.coerceIn(60L, 3600L) * 1000L
        val now = clockMs()
        liveMap[ip] = LiveEntry(domain = cleanDomain, expiresAtMs = now + clampedTtlMs)
        putPersistent(ip, cleanDomain, now)
    }

    fun putPersistent(ip: String, domain: String, timestampMs: Long = clockMs()) {
        if (persistentMap.size >= maxEntries * 2) {
            var toRemove = maxEntries / 2
            val iter = persistentMap.entries.iterator()
            while (iter.hasNext() && toRemove > 0) {
                iter.next()
                iter.remove()
                toRemove--
            }
        }
        persistentMap[ip] = PersistentEntry(domain = domain.lowercase(), lastSeenMs = timestampMs)
    }

    fun get(ip: String): String? {
        val entry = liveMap[ip] ?: return null
        if (clockMs() > entry.expiresAtMs) {
            liveMap.remove(ip)
            return null
        }
        return entry.domain
    }

    /**
     * Resolves an IP using live TTL cache first, then falls back to the persistent DNS history table.
     * Both are marked inferred=true because a single CDN IP can host multiple domains.
     */
    fun lookupInferred(ip: String): DnsLookupResult? {
        val live = get(ip)
        if (live != null) {
            return DnsLookupResult(
                domain = live,
                inferred = true,
                detectionSource = "DNS_CACHE_INFERRED"
            )
        }
        val historical = persistentMap[ip] ?: return null
        return DnsLookupResult(
            domain = historical.domain,
            inferred = true,
            detectionSource = "DNS_HISTORY_INFERRED"
        )
    }

    fun clear() {
        liveMap.clear()
        persistentMap.clear()
    }

    private fun evictExpiredOrTrim(map: ConcurrentHashMap<String, LiveEntry>) {
        val now = clockMs()
        val iterator = map.entries.iterator()
        while (iterator.hasNext()) {
            if (now > iterator.next().value.expiresAtMs) {
                iterator.remove()
            }
        }
        if (map.size >= maxEntries) {
            var toRemove = maxEntries / 4
            val trimIter = map.entries.iterator()
            while (trimIter.hasNext() && toRemove > 0) {
                trimIter.next()
                trimIter.remove()
                toRemove--
            }
        }
    }
}
