package it.liberafvg.dashcam70mai.download

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import it.liberafvg.dashcam70mai.util.FilePresentation
import com.github.trunone.mai70protocol.models.FileEntry
import java.io.File

/** Trova un file già scaricato da 70mai Libera (Movies/Download «70mai Libera»). */
object LocalMedia {

    fun find(context: Context, name: String): Uri? {
        if (name.isBlank()) return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val video = FilePresentation.isVideo(FileEntry(path = "", name = name, size = 0))
            val collection = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val folder = if (video) MediaStoreWriter.VIDEO_FOLDER else MediaStoreWriter.OTHER_FOLDER
            // MediaStore può rinominare i doppioni in «nome (1).ext»
            val base = name.substringBeforeLast('.', name)
            val ext = name.substringAfterLast('.', "")
            val like = if (ext.isEmpty()) "$base%" else "$base%$ext"
            runCatching {
                context.contentResolver.query(
                    collection,
                    arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE),
                    "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                    arrayOf(like, "$folder%"),
                    "${MediaStore.MediaColumns._ID} ASC"
                )?.use { c ->
                    while (c.moveToNext()) {
                        val dn = c.getString(1) ?: continue
                        val size = c.getLong(2)
                        val same = dn == name || (dn.startsWith("$base (") && (ext.isEmpty() || dn.endsWith(".$ext")))
                        if (same && size > 0) return ContentUris.withAppendedId(collection, c.getLong(0))
                    }
                }
            }
            // anche la cartella della 0.1.6 (Movies/70mai)
            return null
        } else {
            val type = if (FilePresentation.isVideo(FileEntry(path = "", name = name, size = 0))) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_DOWNLOADS
            for (dir in listOf("70mai Libera", "70mai")) {
                val f = File(File(Environment.getExternalStoragePublicDirectory(type), dir), name)
                if (f.isFile && f.length() > 0) return Uri.fromFile(f)
            }
            return null
        }
    }
}
