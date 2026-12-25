package com.kirex.netwatch.data

import java.io.File
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object LogExporter {
    private val ISO_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

    fun toCsv(
        logs: List<ConnectionLogEntity>,
        events: List<ResearchEventEntity> = emptyList()
    ): String {
        val sb = StringBuilder()
        sb.appendLine(
            "record_type,connection_id,session_id,timestamp_utc,timestamp_ms,end_timestamp_utc,end_timestamp_ms,app_name,package_name,app_version,uid,protocol,domain,domain_inferred,destination_ip,destination_port,source_port,detection_source,connection_result,bytes_sent,bytes_received,duration_ms,network_type,screen_on,device_locked,foreground_app,battery_pct,tracker_category,tracker_owner,event_label,event_details"
        )

        val merged = mutableListOf<Pair<Long, String>>()
        for (log in logs) {
            val startIso = ISO_FORMATTER.format(Instant.ofEpochMilli(log.timestampMs))
            val endMs = if (log.endTimestampMs > 0L) log.endTimestampMs else log.timestampMs
            val endIso = ISO_FORMATTER.format(Instant.ofEpochMilli(endMs))
            val line = buildString {
                append("CONNECTION,")
                append(csvEscape(log.connectionId)).append(',')
                append(csvEscape(log.sessionId)).append(',')
                append(csvEscape(startIso)).append(',')
                append(log.timestampMs).append(',')
                append(csvEscape(endIso)).append(',')
                append(endMs).append(',')
                append(csvEscape(log.appName)).append(',')
                append(csvEscape(log.packageName)).append(',')
                append(csvEscape(log.appVersion)).append(',')
                append(log.uid).append(',')
                append(csvEscape(log.protocol)).append(',')
                append(csvEscape(log.domain.orEmpty())).append(',')
                append(log.domainInferred).append(',')
                append(csvEscape(log.destinationIp)).append(',')
                append(log.destinationPort).append(',')
                append(log.sourcePort).append(',')
                append(csvEscape(log.detectionSource)).append(',')
                append(csvEscape(log.connectionResult)).append(',')
                append(log.bytesSent).append(',')
                append(log.bytesReceived).append(',')
                append(log.durationMs).append(',')
                append(csvEscape(log.networkType)).append(',')
                append(log.screenOn).append(',')
                append(log.deviceLocked).append(',')
                append(csvEscape(log.foregroundApp.orEmpty())).append(',')
                append(log.batteryPct).append(',')
                append(csvEscape(log.trackerCategory)).append(',')
                append(csvEscape(log.trackerOwner.orEmpty())).append(',')
                append(',') // event_label, event_details
            }
            merged.add(log.timestampMs to line)
        }

        for (event in events) {
            val iso = ISO_FORMATTER.format(Instant.ofEpochMilli(event.timestampMs))
            val line = buildString {
                append(csvEscape(event.eventType)).append(',')
                append(',') // connection_id
                append(',') // session_id
                append(csvEscape(iso)).append(',')
                append(event.timestampMs).append(',')
                append(',') // end_timestamp_utc
                append(',') // end_timestamp_ms
                append(",,,,,,,,,,,,,,,,,") // 17 empty connection-specific columns
                append(event.screenOn).append(',')
                append(event.deviceLocked).append(',')
                append(",,,,") // foreground_app, battery_pct, tracker_category, tracker_owner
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

    fun toExperimentTrialsCsv(trials: List<ExperimentTrialEntity>): String {
        val sb = StringBuilder()
        sb.appendLine(
            "timestamp_utc,timestamp_ms,session_id,trial_code,treatment,phase,ad_platform,notes,screenshot_file,screenshot_sha256,screen_on,network_type,battery_pct"
        )
        for (t in trials) {
            val iso = ISO_FORMATTER.format(Instant.ofEpochMilli(t.timestampMs))
            val fileName = t.screenshotPath?.let { File(it).name }.orEmpty()
            sb.append(csvEscape(iso)).append(',')
            sb.append(t.timestampMs).append(',')
            sb.append(csvEscape(t.sessionId)).append(',')
            sb.append(csvEscape(t.trialCode)).append(',')
            sb.append(csvEscape(t.treatment)).append(',')
            sb.append(csvEscape(t.phase)).append(',')
            sb.append(csvEscape(t.adPlatform)).append(',')
            sb.append(csvEscape(t.notes)).append(',')
            sb.append(csvEscape(fileName)).append(',')
            sb.append(csvEscape(t.screenshotSha256.orEmpty())).append(',')
            sb.append(t.screenOn).append(',')
            sb.append(csvEscape(t.networkType)).append(',')
            sb.appendLine(t.batteryPct)
        }
        return sb.toString()
    }

    fun toJson(
        logs: List<ConnectionLogEntity>,
        events: List<ResearchEventEntity> = emptyList(),
        trials: List<ExperimentTrialEntity> = emptyList()
    ): String {
        val sb = StringBuilder()
        val nowIso = ISO_FORMATTER.format(Instant.now())
        sb.append("{\n")
        sb.append("  \"exported_at_utc\": \"").append(jsonEscape(nowIso)).append("\",\n")
        sb.append("  \"connection_count\": ").append(logs.size).append(",\n")
        sb.append("  \"research_event_count\": ").append(events.size).append(",\n")
        sb.append("  \"experiment_trial_count\": ").append(trials.size).append(",\n")

        sb.append("  \"experiment_trials\": [\n")
        trials.forEachIndexed { idx, t ->
            val iso = ISO_FORMATTER.format(Instant.ofEpochMilli(t.timestampMs))
            val fileName = t.screenshotPath?.let { File(it).name }
            sb.append("    {\n")
            sb.append("      \"timestamp_utc\": \"").append(jsonEscape(iso)).append("\",\n")
            sb.append("      \"timestamp_ms\": ").append(t.timestampMs).append(",\n")
            sb.append("      \"session_id\": \"").append(jsonEscape(t.sessionId)).append("\",\n")
            sb.append("      \"trial_code\": \"").append(jsonEscape(t.trialCode)).append("\",\n")
            sb.append("      \"treatment\": \"").append(jsonEscape(t.treatment)).append("\",\n")
            sb.append("      \"phase\": \"").append(jsonEscape(t.phase)).append("\",\n")
            sb.append("      \"ad_platform\": \"").append(jsonEscape(t.adPlatform)).append("\",\n")
            sb.append("      \"notes\": \"").append(jsonEscape(t.notes)).append("\",\n")
            sb.append("      \"screenshot_file\": ").append(if (fileName != null) "\"${jsonEscape(fileName)}\"" else "null").append(",\n")
            sb.append("      \"screenshot_sha256\": ").append(if (t.screenshotSha256 != null) "\"${jsonEscape(t.screenshotSha256)}\"" else "null").append(",\n")
            sb.append("      \"screen_on\": ").append(t.screenOn).append(",\n")
            sb.append("      \"network_type\": \"").append(jsonEscape(t.networkType)).append("\",\n")
            sb.append("      \"battery_pct\": ").append(t.batteryPct).append("\n")
            sb.append("    }")
            if (idx < trials.lastIndex) sb.append(',')
            sb.append('\n')
        }
        sb.append("  ],\n")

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
            val startIso = ISO_FORMATTER.format(Instant.ofEpochMilli(log.timestampMs))
            val endMs = if (log.endTimestampMs > 0L) log.endTimestampMs else log.timestampMs
            val endIso = ISO_FORMATTER.format(Instant.ofEpochMilli(endMs))
            sb.append("    {\n")
            sb.append("      \"connection_id\": \"").append(jsonEscape(log.connectionId)).append("\",\n")
            sb.append("      \"session_id\": \"").append(jsonEscape(log.sessionId)).append("\",\n")
            sb.append("      \"timestamp_utc\": \"").append(jsonEscape(startIso)).append("\",\n")
            sb.append("      \"timestamp_ms\": ").append(log.timestampMs).append(",\n")
            sb.append("      \"end_timestamp_utc\": \"").append(jsonEscape(endIso)).append("\",\n")
            sb.append("      \"end_timestamp_ms\": ").append(endMs).append(",\n")
            sb.append("      \"app_name\": \"").append(jsonEscape(log.appName)).append("\",\n")
            sb.append("      \"package_name\": \"").append(jsonEscape(log.packageName)).append("\",\n")
            sb.append("      \"app_version\": \"").append(jsonEscape(log.appVersion)).append("\",\n")
            sb.append("      \"uid\": ").append(log.uid).append(",\n")
            sb.append("      \"protocol\": \"").append(jsonEscape(log.protocol)).append("\",\n")
            sb.append("      \"domain\": ").append(if (log.domain != null) "\"${jsonEscape(log.domain)}\"" else "null").append(",\n")
            sb.append("      \"domain_inferred\": ").append(log.domainInferred).append(",\n")
            sb.append("      \"destination_ip\": \"").append(jsonEscape(log.destinationIp)).append("\",\n")
            sb.append("      \"destination_port\": ").append(log.destinationPort).append(",\n")
            sb.append("      \"source_port\": ").append(log.sourcePort).append(",\n")
            sb.append("      \"detection_source\": \"").append(jsonEscape(log.detectionSource)).append("\",\n")
            sb.append("      \"connection_result\": \"").append(jsonEscape(log.connectionResult)).append("\",\n")
            sb.append("      \"bytes_sent\": ").append(log.bytesSent).append(",\n")
            sb.append("      \"bytes_received\": ").append(log.bytesReceived).append(",\n")
            sb.append("      \"duration_ms\": ").append(log.durationMs).append(",\n")
            sb.append("      \"network_type\": \"").append(jsonEscape(log.networkType)).append("\",\n")
            sb.append("      \"screen_on\": ").append(log.screenOn).append(",\n")
            sb.append("      \"device_locked\": ").append(log.deviceLocked).append(",\n")
            sb.append("      \"foreground_app\": ").append(if (log.foregroundApp != null) "\"${jsonEscape(log.foregroundApp)}\"" else "null").append(",\n")
            sb.append("      \"battery_pct\": ").append(log.batteryPct).append(",\n")
            sb.append("      \"tracker_category\": \"").append(jsonEscape(log.trackerCategory)).append("\",\n")
            sb.append("      \"tracker_owner\": ").append(if (log.trackerOwner != null) "\"${jsonEscape(log.trackerOwner)}\"" else "null").append("\n")
            sb.append("    }")
            if (index < logs.lastIndex) sb.append(',')
            sb.append('\n')
        }
        sb.append("  ]\n")
        sb.append("}\n")
        return sb.toString()
    }

    fun writeExperimentZipBundle(
        outputStream: OutputStream,
        logs: List<ConnectionLogEntity>,
        events: List<ResearchEventEntity>,
        trials: List<ExperimentTrialEntity>
    ) {
        ZipOutputStream(outputStream).use { zip ->
            zip.putNextEntry(ZipEntry("connections_and_events.csv"))
            zip.write(toCsv(logs, events).toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("experiment_trials.csv"))
            zip.write(toExperimentTrialsCsv(trials).toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("full_bundle.json"))
            zip.write(toJson(logs, events, trials).toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            val addedScreenshots = HashSet<String>()
            for (trial in trials) {
                val path = trial.screenshotPath ?: continue
                val file = File(path)
                if (!file.exists() || !addedScreenshots.add(file.name)) continue
                zip.putNextEntry(ZipEntry("screenshots/${file.name}"))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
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
