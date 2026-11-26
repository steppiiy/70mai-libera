package it.liberafvg.dashcam70mai.util

/**
 * ResultCode values returned by the 70mai "Banya" CGI firmware, with the
 * meaning documented in public sources:
 *  - 0: success (all sources)
 *  - -6674: pairing requested, waiting for the power-button press
 *    (UserconfirmByBanya polling; alu.dog reverse-engineering post and
 *    XuZhen86/70MaiM300Toolbox issue #1)
 *  - -6677: authorisation failure, the signkey does not match (no valid
 *    session token, or wrong signature). Reported on dashcamtalk.com
 *    ("70mai Pro RTSP stream & photo capture" thread) for unsigned calls.
 */
object ResultCodes {

    private val CODE = Regex(""""ResultCode"\s*:\s*"?(-?\d+)"?""")

    fun extract(body: String?): String? =
        body?.let { CODE.find(it)?.groupValues?.get(1) }

    fun meaning(code: String): String = when (code) {
        "0" -> "operazione riuscita"
        "-6674" -> "in attesa della conferma con il tasto power sulla dashcam"
        "-6677" -> "richiesta non autorizzata: firma non valida o telefono non associato (normale per le richieste di prova senza chiave)"
        else -> "codice non documentato"
    }

    /** "ResultCode -6677: richiesta non autorizzata …" or null without a code. */
    fun describe(body: String?): String? {
        val code = extract(body) ?: return null
        return "ResultCode $code: ${meaning(code)}"
    }
}
