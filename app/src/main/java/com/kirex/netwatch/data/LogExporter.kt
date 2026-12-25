package com.kirex.netwatch.data

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

object LogExporter {
    private val ISO_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ISO_OFFSET_DATE_TIME.withZone(ZoneOffset.UTC)

    fun toCsv(logs: List<ConnectionLogEntity>): String {
        val sb = StringBuilder()
        sb.appendLine(
            "timestamp_utc,timestamp_ms,app_name,package_name,uid,protocol,domain,destination_ip,destination_port,source_port,detection_source"
        )
        for (log in logs) {
            val iso = ISO_FORMATTER.format(Instant.ofEpochMilli(log.timestampMs))
            sb.append(csvEscape(iso)).append(',')
            sb.append(log.timestampMs).append(',')
            sb.append(csvEscape(log.appName)).append(',')
            sb.append(csvEscape(log.packageName)).append(',')
            sb.append(log.uid).append(',')
            sb.append(csvEscape(log.protocol)).append(',')
            sb.append(csvEscape(log.domain.orEmpty())).append(',')
            sb.append(csvEscape(log.destinationIp)).append(',')
            sb.append(log.destinationPort).append(',')
            sb.append(log.sourcePort).append(',')
            sb.appendLine(csvEscape(log.detectionSource))
        }
        return sb.toString()
    }

    fun toJson(logs: List<ConnectionLogEntity>): String {
        val sb = StringBuilder()
        sb.append("[\n")
        logs.forEachIndexed { index, log ->
            val iso = ISO_FORMATTER.format(Instant.ofEpochMilli(log.timestampMs))
            sb.append("  {\n")
            sb.append("    \"timestamp_utc\": \"").append(jsonEscape(iso)).append("\",\n")
            sb.append("    \"timestamp_ms\": ").append(log.timestampMs).append(",\n")
            sb.append("    \"app_name\": \"").append(jsonEscape(log.appName)).append("\",\n")
            sb.append("    \"package_name\": \"").append(jsonEscape(log.packageName)).append("\",\n")
            sb.append("    \"uid\": ").append(log.uid).append(",\n")
            sb.append("    \"protocol\": \"").append(jsonEscape(log.protocol)).append("\",\n")
            if (log.domain != null) {
                sb.append("    \"domain\": \"").append(jsonEscape(log.domain)).append("\",\n")
            } else {
                sb.append("    \"domain\": null,\n")
            }
            sb.append("    \"destination_ip\": \"").append(jsonEscape(log.destinationIp)).append("\",\n")
            sb.append("    \"destination_port\": ").append(log.destinationPort).append(",\n")
            sb.append("    \"source_port\": ").append(log.sourcePort).append(",\n")
            sb.append("    \"detection_source\": \"").append(jsonEscape(log.detectionSource)).append("\"\n")
            sb.append("  }")
            if (index < logs.lastIndex) sb.append(',')
            sb.append('\n')
        }
        sb.append("]\n")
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
