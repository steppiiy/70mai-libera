package it.liberafvg.dashcam70mai.download

import com.github.trunone.mai70protocol.models.FileEntry

/** Logica pura della selezione multipla e della coda di download (0.1.11). */
object SelectionLogic {

    fun key(e: FileEntry): String = e.path.trim('/') + "/" + e.name

    /** File selezionabili: quelli non ancora scaricati, senza duplicati, nell'ordine dato. */
    fun selectable(entries: List<FileEntry>, isDownloaded: (String) -> Boolean): List<FileEntry> =
        entries.distinctBy { key(it) }.filterNot { isDownloaded(it.name) }

    /** «Seleziona tutti»: se tutti i selezionabili sono già selezionati, deseleziona tutto. */
    fun toggleAll(selected: Set<String>, entries: List<FileEntry>, isDownloaded: (String) -> Boolean): Set<String> {
        val keys = selectable(entries, isDownloaded).map { key(it) }.toSet()
        return if (keys.isNotEmpty() && selected.containsAll(keys)) emptySet() else keys
    }

    fun toggle(selected: Set<String>, e: FileEntry): Set<String> {
        val k = key(e)
        return if (k in selected) selected - k else selected + k
    }

    /** Coda: i selezionati, nell'ordine della vista, saltando quelli già scaricati. */
    fun queue(selected: Set<String>, ordered: List<FileEntry>, isDownloaded: (String) -> Boolean): List<FileEntry> =
        ordered.distinctBy { key(it) }.filter { key(it) in selected && !isDownloaded(it.name) }
}
