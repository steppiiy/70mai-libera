package it.liberafvg.dashcam70mai.net

import com.github.trunone.mai70protocol.Mai70Protocol
import com.github.trunone.mai70protocol.models.Authority
import com.github.trunone.mai70protocol.models.Category
import com.github.trunone.mai70protocol.models.FileEntry

/**
 * Elenca i file di tutte le ottiche interrogando `getfilelist.cgi` con i
 * tipi per ottica della T800E (vedi [T800EListing]), più i tipi «vecchi»
 * 0..3/5, e unisce i risultati senza duplicati. Ogni richiesta finisce nel
 * log diagnostico con il numero di file e un estratto della risposta.
 */
class T800EFileLister(
    private val exchange: suspend (url: String, readMs: Int) -> Pair<Int?, String?>,
    private val log: (String) -> Unit
) {
    data class Node(val entry: FileEntry, val cabin: String?, val rear: String?)

    data class Result(
        val byCategory: Map<Category, List<FileEntry>>,
        val rawCounts: Map<String, Int>
    )


    suspend fun listAll(authority: Authority): Result {
        val merged = LinkedHashMap<Category, LinkedHashMap<String, FileEntry>>()
        val counts = LinkedHashMap<String, Int>()

        fun add(cat: Category, e: FileEntry) {
            merged.getOrPut(cat) { LinkedHashMap() }.putIfAbsent(e.path.trim('/') + "/" + e.name, e)
        }

        // 1) directory per ottica
        for (d in T800EListing.DIR_TYPES) {
            val nodes = listType(authority, d.type, d.category, d.label)
            counts["type=${d.type} (${d.label})"] = nodes.size
            for (n in nodes) add(d.category, n.entry)
            // 2) copie interna/retro ricavate dai flag della voce frontale
            if (d.camera == it.liberafvg.dashcam70mai.util.CameraAngle.FRONT) {
                var derived = 0
                for (n in nodes) {
                    for (s in T800EListing.siblingsOf(n.entry, n.cabin, n.rear)) {
                        add(d.category, s); derived++
                    }
                }
                if (derived > 0) log("  da flag cabin/rear di ${d.label}: $derived file derivati")
            }
        }
        // 3) tipi della libreria (0..3, 5), se la camera li usa
        for ((type, cat) in T800EListing.LEGACY_TYPES) {
            val nodes = listType(authority, type, cat, "tipo libreria")
            counts["type=$type (libreria)"] = nodes.size
            for (n in nodes) {
                add(cat, n.entry)
                for (s in T800EListing.siblingsOf(n.entry, n.cabin, n.rear)) add(cat, s)
            }
        }
        return Result(merged.mapValues { it.value.values.toList() }, counts)
    }

    private suspend fun listType(authority: Authority, type: Int, category: Category, label: String): List<Node> {
        val out = mutableListOf<Node>()
        var start = 1   // l'app ufficiale parte da start=1
        val page = 100
        var pages = 0
        while (pages < 60) {
            pages++
            val ts = System.currentTimeMillis() / 1000L
            val url = Mai70Protocol.buildCgiUrl(
                authority, "getfilelist.cgi?",
                "-start=$start&-end=${start + page - 1}&-type=$type&-timestamp=$ts"
            )
            val (code, body) = exchange(url, 20_000)
            var nodes = parse(body, category)
            if (nodes == null && start == 1) {
                // prova start=0 se start=1 non è accettato
                val ts0 = System.currentTimeMillis() / 1000L
                val url0 = Mai70Protocol.buildCgiUrl(
                    authority, "getfilelist.cgi?",
                    "-start=0&-end=${page - 1}&-type=$type&-timestamp=$ts0"
                )
                val (c0, b0) = exchange(url0, 20_000)
                nodes = parse(b0, category)
                log("getfilelist type=$type ($label) start=1: HTTP ${code ?: "—"} non valido; start=0: HTTP ${c0 ?: "—"} → ${nodes?.size ?: "non valido"}")
                if (nodes == null) return out
                start = 0
            } else if (pages == 1) {
                log("getfilelist type=$type ($label): HTTP ${code ?: "—"}, ${nodes?.size ?: 0} file" +
                    if (nodes.isNullOrEmpty() && !body.isNullOrBlank()) " — risposta: " + body.replace("\n", " ").take(160) else "")
            }
            if (nodes.isNullOrEmpty()) break
            out += nodes
            if (nodes.size < page) break
            start += page
        }
        return out
    }

    /** null = risposta non interpretabile; lista vuota = nessun file. */
    private fun parse(body: String?, category: Category): List<Node>? {
        if (body.isNullOrBlank()) return null
        return try {
            val root = org.json.JSONObject(Mai70Protocol.sanitizeJsonResponse(body).trim())
            val arr = root.optJSONArray("Result")
                ?: return if (root.has("ResultCode")) emptyList() else null
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                fun s(k: String): String? = if (o.has(k) && !o.isNull(k)) o.opt(k)?.toString() else null
                val name = s("name").orEmpty()
                if (name.isEmpty()) return@mapNotNull null
                var size = s("size")?.toLongOrNull() ?: 0L
                if (size < 0) size += 4L * 1024 * 1024 * 1024
                Node(FileEntry(path = s("path").orEmpty(), name = name, size = size, category = category), s("cabin"), s("rear"))
            }
        } catch (_: Exception) {
            null
        }
    }
}
