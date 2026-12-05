package it.liberafvg.dashcam70mai.util

/** Lettura minima di un SDP RTSP (solo per diagnostica e test). */
object RtspSdp {

    data class Media(val type: String, val codec: String?, val control: String?)

    /** Prima sezione m=video: codec da a=rtpmap e URL di controllo da a=control. */
    fun firstVideo(sdp: String): Media? {
        var current: MutableMap<String, String?>? = null
        var found: Media? = null
        fun close() {
            val c = current ?: return
            if (found == null && c["type"] == "video") found = Media("video", c["codec"], c["control"])
        }
        for (raw in sdp.lines()) {
            val l = raw.trim()
            if (l.startsWith("m=")) {
                close()
                current = mutableMapOf("type" to l.removePrefix("m=").substringBefore(' '))
            } else if (current != null) {
                if (l.startsWith("a=rtpmap:")) {
                    current["codec"] = l.substringAfter(' ').substringBefore('/').trim()
                } else if (l.startsWith("a=control:")) {
                    current["control"] = l.removePrefix("a=control:").trim()
                }
            }
        }
        close()
        return found
    }

    /** URL per SETUP: control assoluto, oppure relativo a Content-Base (o all'URL richiesto). */
    fun trackUrl(contentBase: String?, requestUrl: String, control: String?): String {
        if (control.isNullOrBlank() || control == "*") return requestUrl
        if (control.startsWith("rtsp://", ignoreCase = true)) return control
        val base = (contentBase?.takeIf { it.isNotBlank() } ?: requestUrl).trimEnd('/')
        return "$base/${control.trimStart('/')}"
    }
}
