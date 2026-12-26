package io.github.agaruppa.miniscrm.data

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import java.io.File

object AttachmentExporter {

    const val NOMEDIA_FILE = ".nomedia"

    /**
     * Создаёт маркер `.nomedia` в папке, чтобы Android MediaStore не индексировал
     * служебные фото крыш и бэкапы в общую галерею.
     */
    fun ensureNoMedia(dir: File) {
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            val marker = File(dir, NOMEDIA_FILE)
            if (!marker.exists()) {
                marker.createNewFile()
            }
        }
    }

    /**
     * Копирует файл вложения (фото крыши / PDF) в публичную папку устройства
     * (`Pictures/MinisCRM` для фото, `Downloads/MinisCRM` для остальных файлов),
     * сохраняя оригинал внутри приложения.
     */
    fun exportCopyToDevice(
        context: Context,
        sourceFile: File,
        fileName: String,
        mimeType: String,
        isImage: Boolean,
    ): String {
        require(sourceFile.isFile) { "Файл не найден локально: $fileName" }
        val cleanName = fileName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { sourceFile.name }
        val resolvedMime = mimeType.ifBlank { if (isImage) "image/jpeg" else "application/octet-stream" }

        val collection = if (isImage) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val relDir = if (isImage) {
            "${Environment.DIRECTORY_PICTURES}/MinisCRM"
        } else {
            "${Environment.DIRECTORY_DOWNLOADS}/MinisCRM"
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, cleanName)
            put(MediaStore.MediaColumns.MIME_TYPE, resolvedMime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relDir)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val resolver = context.contentResolver
        val uri = resolver.insert(collection, values)
            ?: error("Не удалось создать файл в $relDir")

        try {
            resolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { input -> input.copyTo(out) }
            } ?: error("Не удалось записать файл в $relDir")

            val doneValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(uri, doneValues, null, null)
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }

        return "$relDir/$cleanName"
    }
}
