package it.liberafvg.dashcam70mai.util

import com.github.trunone.mai70protocol.models.Category
import com.github.trunone.mai70protocol.models.FileEntry
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

object FilePresentation {

    private val FILE_DATE: Regex =
        Regex("""(20\d{2})(\d{2})(\d{2})-(\d{2})(\d{2})(\d{2})""")

    private val DISPLAY_DATE: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ITALY)

    fun parseDate(fileName: String): LocalDateTime? {
        val match = FILE_DATE.find(fileName) ?: return null
        return try {
            val (y, mo, d, h, mi, s) = match.destructured
            LocalDateTime.of(y.toInt(), mo.toInt(), d.toInt(), h.toInt(), mi.toInt(), s.toInt())
        } catch (_: Exception) {
            null
        }
    }

    fun formatDate(fileName: String): String {
        val date = parseDate(fileName) ?: return "Data non nel nome"
        return date.format(DISPLAY_DATE)
    }

    fun formatSize(bytes: Long): String {
        if (bytes < 0L) return "—"
        val kb = 1024.0
        val mb = kb * 1024
        val gb = mb * 1024
        val (value, unit) = when {
            bytes >= gb -> bytes / gb to "GB"
            bytes >= mb -> bytes / mb to "MB"
            bytes >= kb -> bytes / kb to "kB"
            else -> bytes.toDouble() to "B"
        }
        val formatted = if (unit == "B") {
            value.toInt().toString()
        } else {
            String.format(Locale.ITALY, "%,.1f", value)
        }
        return "$formatted $unit"
    }

    fun categoryLabel(category: Category): String = when (category) {
        Category.NORMAL -> "Normali"
        Category.EVENT -> "Eventi"
        Category.PARKING -> "Parcheggio"
        Category.PHOTO -> "Foto"
        Category.TIME_LAPSE -> "Time-lapse"
        Category.UNKNOWN -> "Altri"
    }

    fun isVideo(entry: FileEntry): Boolean {
        val ext = entry.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in setOf("mp4", "mov", "avi", "mkv", "ts", "m4v")
    }

    fun mimeType(fileName: String): String {
        return when (fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
            "mp4" -> "video/mp4"
            "mov" -> "video/quicktime"
            "avi" -> "video/x-msvideo"
            "mkv" -> "video/x-matroska"
            "ts" -> "video/mp2t"
            "m4v" -> "video/x-m4v"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "thm" -> "image/jpeg"
            else -> "application/octet-stream"
        }
    }
}
