package it.liberafvg.dashcam70mai.util

/**
 * Catena di tentativi del lettore in diretta (0.1.9).
 *
 * L'app ufficiale usa IJKPlayer con il trasporto predefinito di FFmpeg
 * (UDP) e forza TCP solo su alcuni telefoni vivo (`utils/f0.o2()`), quindi
 * si parte da UDP. I socket seguono la rete Wi-Fi della camera grazie a
 * bindProcessToNetwork; il socketFactory esplicito resta come variante.
 */
enum class LiveAttempt(val label: String, val forceTcp: Boolean, val customSocketFactory: Boolean) {
    UDP_BOUND("UDP (come l'app ufficiale)", false, false),
    TCP_BOUND("RTP su TCP", true, false),
    TCP_SOCKET_FACTORY("RTP su TCP con socketFactory della camera", true, true);

    companion object {
        val chain: List<LiveAttempt> = entries.toList()
    }
}

object ErrorChain {
    /** «Classe: messaggio» per l'eccezione e tutte le sue cause, una per riga. */
    fun format(t: Throwable?, maxDepth: Int = 8): String {
        val out = mutableListOf<String>()
        var cur = t
        var depth = 0
        val seen = HashSet<Throwable>()
        while (cur != null && depth < maxDepth && seen.add(cur)) {
            out += (if (depth == 0) "" else "causa: ") + cur.javaClass.name + (cur.message?.let { ": $it" } ?: "")
            cur = cur.cause
            depth++
        }
        return out.joinToString("\n")
    }
}
