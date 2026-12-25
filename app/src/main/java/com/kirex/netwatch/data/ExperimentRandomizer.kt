package com.kirex.netwatch.data

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.security.SecureRandom

object ExperimentRandomizer {
    private val secureRandom = SecureRandom()
    val TREATMENTS = listOf("SPOKEN_ONLY", "CONTROL_SILENT", "CO_LOCATION")

    fun assignRandomTreatment(includeCoLocation: Boolean = false): String {
        val pool = if (includeCoLocation) TREATMENTS else listOf("SPOKEN_ONLY", "CONTROL_SILENT")
        return pool[secureRandom.nextInt(pool.size)]
    }

    fun nextTrialCode(existingCount: Int): String {
        return "T-%03d".format(existingCount + 1)
    }

    /**
     * Copies a picked screenshot into app-private storage and computes its SHA-256 hash
     * so experiment bundles remain tamper-evident and self-contained.
     */
    fun copyScreenshotToAppStorage(
        context: Context,
        sourceUri: Uri,
        trialCode: String
    ): Pair<String, String>? {
        return try {
            val dir = File(context.filesDir, "experiment_screenshots").apply { mkdirs() }
            val fileName = "${trialCode}_${System.currentTimeMillis()}.jpg"
            val destFile = File(dir, fileName)
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(16 * 1024)

            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                    }
                }
            } ?: return null

            val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
            destFile.absolutePath to sha256
        } catch (_: Exception) {
            null
        }
    }
}
