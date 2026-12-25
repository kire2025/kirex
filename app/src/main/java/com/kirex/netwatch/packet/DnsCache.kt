package com.kirex.netwatch.packet

import java.util.concurrent.ConcurrentHashMap

class DnsCache(
    private val maxEntries: Int = 4096,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private data class Entry(val domain: String, val expiresAtMs: Long)

    private val map = ConcurrentHashMap<String, Entry>()

    fun put(ip: String, domain: String, ttlSeconds: Long) {
        if (map.size >= maxEntries) {
            evictExpiredOrTrim()
        }
        val clampedTtlMs = ttlSeconds.coerceIn(60L, 3600L) * 1000L
        map[ip] = Entry(domain = domain.lowercase(), expiresAtMs = clockMs() + clampedTtlMs)
    }

    fun get(ip: String): String? {
        val entry = map[ip] ?: return null
        if (clockMs() > entry.expiresAtMs) {
            map.remove(ip)
            return null
        }
        return entry.domain
    }

    fun clear() = map.clear()

    private fun evictExpiredOrTrim() {
        val now = clockMs()
        val iterator = map.entries.iterator()
        while (iterator.hasNext()) {
            if (now > iterator.next().value.expiresAtMs) {
                iterator.remove()
            }
        }
        if (map.size >= maxEntries) {
            // Drop oldest arbitrary quarter if still full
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
