package it.liberafvg.dashcam70mai.net

import com.github.trunone.mai70protocol.models.Category
import com.github.trunone.mai70protocol.models.FileEntry
import it.liberafvg.dashcam70mai.util.CameraAngle
import java.util.Locale

/**
 * Elenco file della T800E per ottica.
 *
 * Prove dai sorgenti dell'app ufficiale (jadx):
 * - `ui/presenter/impl/k3.j()`: per le dashcam Hisi SENZA `supportMultiCam`
 *   (la Mai5400/T800E non lo sovrascrive → `getfilelist.cgi`, non
 *   `newgetfilelist.cgi`) e con `supportRearCamera && supportInsideCamera`
 *   (entrambi true in `Mai5400HisiDashCamIntl`, righe 249 e 289), ogni
 *   cartella è divisa in tre directory `type`:
 *     Normali   4 (fronte), 18 (interno), 8  (retro)
 *     Eventi    1,         16,           6
 *     Parcheggio 2,        17,           7
 *     Time-lapse 5,        19,           9
 *     Foto      3,         21,           14
 *     «Tutti»   10,        15,           11
 *   L'ordine fronte/interno/retro segue le schede di `BrowserActivity.l3()`
 *   (0 = frontale, 1 = interna, 2 = posteriore).
 * - `interactor/hisicardvapi/r.H()` chiama
 *   `getfilelist.cgi?-start=<n>&-end=<m>&-type=<type>` a pagine di 100,
 *   partendo da start=1.
 * - Ogni voce è un `HisiFileNode` del file FRONTALE; se `cabin`/`rear`
 *   valgono "1" esistono le copie interna/posteriore, ricavate sostituendo
 *   nel percorso `Front`→`Cabin`/`Rear` (o `Back` se non c'è la camera
 *   interna) e nel nome `F.MP4`→`C.MP4`/`R.MP4` (o `B.MP4`):
 *   `constants/c.B2()` e `c.x2(node, supportInsideCamera)`.
 * - URL di riproduzione/scaricamento: `http://<host>/<path>/<name>`
 *   (`constants/c.I2()`; per la riproduzione a volte la versione ridotta
 *   `/.s_Front/`, `c.F2()`).
 */
object T800EListing {

    data class DirType(val type: Int, val category: Category, val camera: CameraAngle, val label: String)

    /** Directory per ottica, nell'ordine fronte, interno, retro. */
    val DIR_TYPES: List<DirType> = listOf(
        DirType(4, Category.NORMAL, CameraAngle.FRONT, "Normali fronte"),
        DirType(18, Category.NORMAL, CameraAngle.INSIDE, "Normali interno"),
        DirType(8, Category.NORMAL, CameraAngle.REAR, "Normali retro"),
        DirType(1, Category.EVENT, CameraAngle.FRONT, "Eventi fronte"),
        DirType(16, Category.EVENT, CameraAngle.INSIDE, "Eventi interno"),
        DirType(6, Category.EVENT, CameraAngle.REAR, "Eventi retro"),
        DirType(2, Category.PARKING, CameraAngle.FRONT, "Parcheggio fronte"),
        DirType(17, Category.PARKING, CameraAngle.INSIDE, "Parcheggio interno"),
        DirType(7, Category.PARKING, CameraAngle.REAR, "Parcheggio retro"),
        DirType(5, Category.TIME_LAPSE, CameraAngle.FRONT, "Time-lapse fronte"),
        DirType(19, Category.TIME_LAPSE, CameraAngle.INSIDE, "Time-lapse interno"),
        DirType(9, Category.TIME_LAPSE, CameraAngle.REAR, "Time-lapse retro"),
        DirType(3, Category.PHOTO, CameraAngle.FRONT, "Foto fronte"),
        DirType(21, Category.PHOTO, CameraAngle.INSIDE, "Foto interno"),
        DirType(14, Category.PHOTO, CameraAngle.REAR, "Foto retro")
    )

    /** Tipi usati finora dalla libreria (0..3, 5): se restituiscono file, vengono uniti. */
    val LEGACY_TYPES: Map<Int, Category> = mapOf(
        0 to Category.NORMAL, 1 to Category.EVENT, 2 to Category.PARKING,
        3 to Category.PHOTO, 5 to Category.TIME_LAPSE
    )

    private fun flag(v: String?): Boolean = v?.trim() == "1"

    private fun replaceLastSegment(path: String, from: String, to: String): String {
        val idx = path.lastIndexOf(from, ignoreCase = true)
        if (idx < 0) return path
        return path.substring(0, idx) + to + path.substring(idx + from.length)
    }

    private fun swapSuffix(name: String, letter: Char): String {
        val dot = name.lastIndexOf('.')
        if (dot <= 0) return name
        val base = name.substring(0, dot)
        val ext = name.substring(dot)
        val last = base.last()
        return if (last.uppercaseChar() in setOf('F', 'C', 'R', 'B')) base.dropLast(1) + letter + ext
        else base + letter + ext
    }

    /**
     * File delle altre ottiche ricavati da una voce frontale con i flag
     * `cabin`/`rear` (come fa l'app ufficiale).
     */
    fun siblingsOf(front: FileEntry, cabin: String?, rear: String?, insideCamera: Boolean = true): List<FileEntry> {
        val out = mutableListOf<FileEntry>()
        if (flag(cabin)) {
            out += front.copy(
                path = replaceLastSegment(front.path, "Front", "Cabin"),
                name = swapSuffix(front.name, 'C')
            )
        }
        if (flag(rear)) {
            out += front.copy(
                path = replaceLastSegment(front.path, "Front", if (insideCamera) "Rear" else "Back"),
                name = swapSuffix(front.name, if (insideCamera) 'R' else 'B')
            )
        }
        return out
    }

    /** URL HTTP del file come lo costruisce l'app ufficiale (c.I2). */
    fun httpUrl(host: String, entry: FileEntry): String =
        "http://$host/" + entry.path.trim('/').let { if (it.isEmpty()) "" else "$it/" } + entry.name

    /** Candidati URL per riproduzione/download: percorso indicato, varianti, quelli della libreria. */
    fun urlCandidates(host: String, entry: FileEntry, library: List<String>): List<String> {
        val p = entry.path.trim('/')
        val list = mutableListOf<String>()
        if (p.isNotEmpty()) {
            list += "http://$host/$p/${entry.name}"
            list += "http://$host/sd/$p/${entry.name}"
        }
        list += library
        return list.distinct()
    }

    fun lower(s: String) = s.lowercase(Locale.ROOT)
}
