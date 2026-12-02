package it.liberafvg.dashcam70mai.util

import com.github.trunone.mai70protocol.models.Category
import com.github.trunone.mai70protocol.models.FileEntry
import java.time.LocalDateTime
import java.util.Locale

/**
 * Una registrazione = tutti i file della stessa ripresa (stesso istante),
 * con una voce per ciascuna ottica disponibile (Fronte/Interno/Retro).
 */
data class Recording(
    val key: String,
    val category: Category,
    val dateTime: LocalDateTime?,
    val files: Map<CameraAngle, FileEntry>
) {
    val isEvent: Boolean get() = category == Category.EVENT
    val cameras: List<CameraAngle> get() = CameraAngle.displayOrder.filter { files.containsKey(it) }
    /** Un file rappresentativo (frontale se c'è) per data/dimensione. */
    val primary: FileEntry? get() = (files[CameraAngle.FRONT] ?: files.values.firstOrNull())
}

/**
 * Raggruppa i file piatti restituiti dalla camera in registrazioni con le
 * tre ottiche. L'ottica si deduce dal suffisso del nome (F/C/R/B prima
 * dell'estensione) o, in mancanza, dalla cartella (Front/Cabin/Rear/Back).
 */
object ClipGrouping {

    private val CAMERA_SUFFIX = setOf('F', 'C', 'R', 'B')

    /** Deduce l'ottica dal nome file e, in subordine, dal path. */
    fun cameraOf(name: String, path: String = ""): CameraAngle? {
        val base = name.substringBeforeLast('.', name)
        val last = base.lastOrNull()?.uppercaseChar()
        when (last) {
            'F' -> return CameraAngle.FRONT
            'C' -> return CameraAngle.INSIDE
            'R' -> return CameraAngle.REAR
            'B' -> return CameraAngle.REAR
        }
        val p = path.lowercase(Locale.ROOT)
        return when {
            p.contains("front") -> CameraAngle.FRONT
            p.contains("cabin") -> CameraAngle.INSIDE
            p.contains("rear") || p.contains("back") -> CameraAngle.REAR
            else -> null
        }
    }

    /**
     * Chiave di raggruppamento: il nome senza il suffisso d'ottica e senza
     * estensione, così i file F/C/R/B della stessa ripresa condividono la
     * chiave (come fa l'app ufficiale sostituendo F.MP4→R.MP4, vedi c.x2).
     */
    fun clipKey(name: String): String {
        val ext = name.substringAfterLast('.', "")
        var base = name.substringBeforeLast('.', name)
        val last = base.lastOrNull()?.uppercaseChar()
        if (last != null && last in CAMERA_SUFFIX) {
            base = base.dropLast(1)
        }
        return if (ext.isEmpty()) base else "$base.$ext"
    }

    /**
     * Raggruppa [entries] (di una singola categoria) in registrazioni,
     * ordinate per data decrescente (le più recenti prima).
     */
    fun groupRecordings(entries: List<FileEntry>): List<Recording> {
        val byKey = LinkedHashMap<String, MutableList<FileEntry>>()
        for (e in entries) {
            byKey.getOrPut(clipKey(e.name)) { mutableListOf() }.add(e)
        }
        val recordings = byKey.map { (key, files) ->
            val category = files.first().category
            val map = LinkedHashMap<CameraAngle, FileEntry>()
            for (f in files) {
                val cam = cameraOf(f.name, f.path) ?: CameraAngle.FRONT
                // se collidono due file sulla stessa ottica, tiene il primo
                if (!map.containsKey(cam)) map[cam] = f
            }
            val date = files.firstNotNullOfOrNull { FilePresentation.parseDate(it.name) }
            Recording(key = key, category = category, dateTime = date, files = map)
        }
        return recordings.sortedWith(
            compareByDescending<Recording> { it.dateTime ?: LocalDateTime.MIN }.thenBy { it.key }
        )
    }
}
