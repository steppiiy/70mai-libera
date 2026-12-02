package it.liberafvg.dashcam70mai.download

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import it.liberafvg.dashcam70mai.util.FilePresentation
import com.github.trunone.mai70protocol.models.FileEntry
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

data class DownloadTarget(
    val uri: Uri,
    val stream: OutputStream,
    val displayName: String,
    val isMediaStore: Boolean
)

object MediaStoreWriter {

    const val VIDEO_FOLDER = "Movies/70mai Libera"
    const val OTHER_FOLDER = "Download/70mai Libera"

    fun folderLabel(entry: FileEntry): String =
        if (FilePresentation.isVideo(entry)) VIDEO_FOLDER else OTHER_FOLDER

    fun createTarget(context: Context, entry: FileEntry): DownloadTarget {
        val name = entry.name.ifBlank { "file_70mai" }
        val mime = FilePresentation.mimeType(name)
        val video = FilePresentation.isVideo(entry)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            createMediaStoreTarget(context, name, mime, video)
        } else {
            createLegacyTarget(context, name, video)
        }
    }

    fun finalize(context: Context, target: DownloadTarget, success: Boolean) {
        if (target.isMediaStore && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            if (success) {
                context.contentResolver.update(target.uri, values, null, null)
            } else {
                context.contentResolver.delete(target.uri, null, null)
            }
        } else if (!success && target.uri.scheme == "file") {
            target.uri.path?.let { File(it).delete() }
        }
    }

    private fun createMediaStoreTarget(
        context: Context,
        name: String,
        mime: String,
        video: Boolean
    ): DownloadTarget {
        val collection = if (video) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Downloads.EXTERNAL_CONTENT_URI
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(
                MediaStore.MediaColumns.RELATIVE_PATH,
                if (video) VIDEO_FOLDER else OTHER_FOLDER
            )
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = context.contentResolver.insert(collection, values)
            ?: throw IllegalStateException("Impossibile creare il file in ${if (video) VIDEO_FOLDER else OTHER_FOLDER}")
        val stream = context.contentResolver.openOutputStream(uri)
            ?: run {
                context.contentResolver.delete(uri, null, null)
                throw IllegalStateException("Impossibile aprire il file di destinazione")
            }
        return DownloadTarget(uri, stream, name, isMediaStore = true)
    }

    private fun createLegacyTarget(
        context: Context,
        name: String,
        video: Boolean
    ): DownloadTarget {
        val type = if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_DOWNLOADS
        val dir = File(Environment.getExternalStoragePublicDirectory(type), "70mai")
        if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory) {
            throw IllegalStateException("Impossibile creare la cartella ${dir.absolutePath}")
        }
        var dest = File(dir, name)
        if (dest.exists()) {
            val base = name.substringBeforeLast('.', name)
            val ext = name.substringAfterLast('.', "")
            var i = 1
            while (dest.exists()) {
                dest = File(dir, if (ext.isEmpty()) "$base ($i)" else "$base ($i).$ext")
                i++
            }
        }
        return DownloadTarget(
            uri = Uri.fromFile(dest),
            stream = FileOutputStream(dest),
            displayName = dest.name,
            isMediaStore = false
        )
    }
}
