package com.tk.dosyoneticisi

import android.content.Context
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal object FileDates {
    private val formatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", Locale("tr", "TR"))

    fun format(millis: Long): String =
        if (millis <= 0) "Bilinmiyor"
        else runCatching { formatter.withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(millis)) }.getOrDefault("Bilinmiyor")

    fun summary(file: File, added: Long?): String =
        if (added != null && added > 0) "Eklenme: ${format(added)}"
        else "Değiştirilme: ${format(file.lastModified())}"

    @Suppress("DEPRECATION")
    suspend fun downloadAdded(context: Context, files: List<File>): Map<String, Long> {
        if (Build.VERSION.SDK_INT < 29 || files.isEmpty()) return emptyMap()
        val paths = files.asSequence().filter { it.isFile }.map { it.absolutePath }.distinct().toList()
        if (paths.isEmpty()) return emptyMap()
        val result = mutableMapOf<String, Long>()
        val columns = arrayOf(MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.DATE_ADDED)
        for (chunk in paths.chunked(200)) {
            currentCoroutineContext().ensureActive()
            val selection = MediaStore.MediaColumns.DATA + " IN (" + chunk.joinToString(",") { "?" } + ")"
            try {
                context.contentResolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, columns,
                    selection, chunk.toTypedArray(), null)?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val path = cursor.getString(0) ?: continue
                        val seconds = cursor.getLong(1)
                        if (seconds in 1L..253402300799L) result[path] = seconds * 1000L
                    }
                }
            } catch (_: SecurityException) {
                // The provider may restrict other apps' download records.
                break
            } catch (_: IllegalArgumentException) {
                // Some OEM media databases don't expose this column.
                break
            }
        }
        return result
    }
}
