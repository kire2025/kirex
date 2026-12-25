package com.kirex.netwatch.data

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

object LogExporter {
    private val ISO_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ISO_OFFSET_DATE_TIME.withZone(ZoneOffset.UTC)

    /**
     * Produces a unified chronological CSV merging connection logs, microphone activation
     * events, and manual experiment markers so before/after correlation is effortless.
     */
    fun toCsv(
        logs: List<ConnectionLogEntity>,
        events: List<ResearchEventEntity> = emptyList()
    ): String {
        val sb = StringBuilder()
        sb.appendLine(
            "record_type,timestamp_utc,timestamp_ms,app_name,package_name,uid,protocol,domain,destination_ip,destination_port,source_port,detection_source,bytes_sent,bytes_received,duration_ms,screen_on,device_locked,tracker_category,tracker_owner,event_label,event_details"
        )

        val merged = mutableListOf<Pair<Long, String>>()
        for (log in logs) {
            val iso = ISO_FORMATTER.format(Instant.ofEpochMilli(log.timestampMs))
            val line = buildString {
                append("CONNECTION,")
                append(csvEscape(iso)).append(',')
                append(log.timestampMs).append(',')
                append(csvEscape(log.appName)).append(',')
                append(csvEscape(log.packageName)).append(',')
                append(log.uid).append(',')
                append(csvEscape(log.protocol)).append(',')
                append(csvEscape(log.domain.orEmpty())).append(',')
                append(csvEscape(log.destinationIp)).append(',')
                append(log.destinationPort).append(',')
                append(log.sourcePort).append(',')
                append(csvEscape(log.detectionSource)).append(',')
                append(log.bytesSent).append(',')
                append(log.bytesReceived).append(',')
                append(log.durationMs).append(',')
                append(log.screenOn).append(',')
                append(log.deviceLocked).append(',')
                append(csvEscape(log.trackerCategory)).append(',')
                append(csvEscape(log.trackerOwner.orEmpty())).append(',')
                append(',') // event_label
                // event_details empty
            }
            merged.add(log.timestampMs to line)
        }

        for (event in events) {
            val iso = ISO_FORMATTER.format(Instant.ofEpochMilli(event.timestampMs))
            val line = buildString {
                append(csvEscape(event.eventType)).append(',')
                append(csvEscape(iso)).append(',')
                append(event.timestampMs).append(',')
                append(",,,,,,,,,,,,") // app/network/bytes columns empty
                append(event.screenOn).append(',')
                append(event.deviceLocked).append(',')
                append(",,") // tracker columns empty
                append(csvEscape(event.label)).append(',')
                append(csvEscape(event.details))
            }
            merged.add(event.timestampMs to line)
        }

        merged.sortByDescending { it.first }
        for ((_, line) in merged) {
            sb.appendLine(line)
        }
        return sb.toString()
    }

    fun toJson(
        logs: List<ConnectionLogEntity>,
        events: List<ResearchEventEntity> = emptyList()
    ): String {
        val sb = StringBuilder()
        val nowIso = ISO_FORMATTER.format(Instant.now())
        sb.append("{\n")
        sb.append("  \"exported_at_utc\": \"").append(jsonEscape(nowIso)).append("\",\n")
        sb.append("  \"connection_count\": ").append(logs.size).append(",\n")
        sb.append("  \"research_event_count\": ").append(events.size).append(",\n")

        sb.append("  \"research_events\": [\n")
        events.forEachIndexed { idx, ev ->
            val iso = ISO_FORMATTER.format(Instant.ofEpochMilli(ev.timestampMs))
            sb.append("    {\n")
            sb.append("      \"timestamp_utc\": \"").append(jsonEscape(iso)).append("\",\n")
            sb.append("      \"timestamp_ms\": ").append(ev.timestampMs).append(",\n")
            sb.append("      \"event_type\": \"").append(jsonEscape(ev.eventType)).append("\",\n")
            sb.append("      \"label\": \"").append(jsonEscape(ev.label)).append("\",\n")
            sb.append("      \"details\": \"").append(jsonEscape(ev.details)).append("\",\n")
            sb.append("      \"screen_on\": ").append(ev.screenOn).append(",\n")
            sb.append("      \"device_locked\": ").append(ev.deviceLocked).append("\n")
            sb.append("    }")
            if (idx < events.lastIndex) sb.append(',')
            sb.append('\n')
        }
        sb.append("  ],\n")

        sb.append("  \"connections\": [\n")
        logs.forEachIndexed { index, log ->
            val iso = ISO_FORMATTER.format(Instant.ofEpochMilli(log.timestampMs))
            sb.append("    {\n")
            sb.append("      \"timestamp_utc\": \"").append(jsonEscape(iso)).append("\",\n")
            sb.append("      \"timestamp_ms\": ").append(log.timestampMs).append(",\n")
            sb.append("      \"app_name\": \"").append(jsonEscape(log.appName)).append("\",\n")
            sb.append("      \"package_name\": \"").append(jsonEscape(log.packageName)).append("\",\n")
            sb.append("      \"uid\": ").append(log.uid).append(",\n")
            sb.append("      \"protocol\": \"").append(jsonEscape(log.protocol)).append("\",\n")
            if (log.domain != null) {
                sb.append("      \"domain\": \"").append(jsonEscape(log.domain)).append("\",\n")
            } else {
                sb.append("      \"domain\": null,\n")
            }
            sb.append("      \"destination_ip\": \"").append(jsonEscape(log.destinationIp)).append("\",\n")
            sb.append("      \"destination_port\": ").append(log.destinationPort).append(",\n")
            sb.append("      \"source_port\": ").append(log.sourcePort).append(",\n")
            sb.append("      \"detection_source\": \"").append(jsonEscape(log.detectionSource)).append("\",\n")
            sb.append("      \"bytes_sent\": ").append(log.bytesSent).append(",\n")
            sb.append("      \"bytes_received\": ").append(log.bytesReceived).append(",\n")
            sb.append("      \"duration_ms\": ").append(log.durationMs).append(",\n")
            sb.append("      \"screen_on\": ").append(log.screenOn).append(",\n")
            sb.append("      \"device_locked\": ").append(log.deviceLocked).append(",\n")
            sb.append("      \"tracker_category\": \"").append(jsonEscape(log.trackerCategory)).append("\",\n")
            if (log.trackerOwner != null) {
                sb.append("      \"tracker_owner\": \"").append(jsonEscape(log.trackerOwner)).append("\"\n")
            } else {
                sb.append("      \"tracker_owner\": null\n")
            }
            sb.append("    }")
            if (index < logs.lastIndex) sb.append(',')
            sb.append('\n')
        }
        sb.append("  ]\n")
        sb.append("}\n")
        return sb.toString()
    }

    private fun csvEscape(value: String): String {
        val needsQuotes = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (!needsQuotes) {
            value
        } else {
            "\"${value.replace("\"", "\"\"")}\""
        }
    }

    private fun jsonEscape(value: String): String {
        val out = StringBuilder(value.length + 8)
        for (ch in value) {
            when (ch) {
                '\\' -> out.append("\\\\")
                '"' -> out.append("\\\"")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        out.append(String.format("\\u%04x", ch.code))
                    } else {
                        out.append(ch)
                    }
                }
            }
        }
        return out.toString()
    }
}
