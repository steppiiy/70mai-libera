package it.liberafvg.dashcam70mai.util

data class WifiDiagnostic(
    val wifiFound: Boolean,
    val ssid: String? = null,
    val phoneIpv4: String? = null,
    val gateway: String? = null,
    val dns: List<String> = emptyList(),
    val hasInternet: Boolean? = null,
    val hasValidated: Boolean? = null,
    val mobileDataActive: Boolean = false,
    val networksCounted: Int = 0,
    val bindMethod: String? = null,
    val bound: Boolean = false,
    val networkPermissionLikelyBlocked: Boolean = false,
    val notes: List<String> = emptyList()
)

data class ProbeAttempt(
    val ip: String,
    val url: String,
    val bind: String,
    val outcome: String,
    val kind: ErrorKind? = null
)

object DiagnosticReport {

    fun format(
        appVersion: String,
        androidRelease: String,
        sdkInt: Int,
        wifi: WifiDiagnostic,
        triedIps: List<String>,
        attempts: List<ProbeAttempt>
    ): String {
        val lines = mutableListOf<String>()
        lines += "70mai Libera $appVersion"
        lines += "Android $androidRelease (SDK $sdkInt)"
        lines += ""
        lines += "Wi-Fi trovato: ${yesNo(wifi.wifiFound)}"
        lines += "SSID: ${wifi.ssid?.takeIf { it.isNotBlank() && it != "<unknown ssid>" } ?: "non disponibile (serve il permesso posizione/dispositivi vicini, non è obbligatorio)"}"
        lines += "IP del telefono: ${wifi.phoneIpv4 ?: "—"}"
        lines += "Gateway: ${wifi.gateway ?: "—"}"
        lines += "DNS: ${wifi.dns.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "—"}"
        lines += "Capacità INTERNET: ${flag(wifi.hasInternet)}"
        lines += "Capacità VALIDATED: ${flag(wifi.hasValidated)}"
        lines += "Dati mobili attivi: ${yesNo(wifi.mobileDataActive)}"
        lines += "Reti visibili: ${wifi.networksCounted}"
        lines += "Binding: ${wifi.bindMethod ?: "—"} (attivo: ${yesNo(wifi.bound)})"
        lines += "Permesso rete probabilmente bloccato: ${yesNo(wifi.networkPermissionLikelyBlocked)}"
        if (wifi.notes.isNotEmpty()) {
            lines += "Note:"
            wifi.notes.forEach { lines += "  - $it" }
        }
        lines += ""
        lines += "Indirizzi provati: ${triedIps.joinToString(", ").ifBlank { "—" }}"
        if (attempts.isEmpty()) {
            lines += "Nessun tentativo HTTP registrato."
        } else {
            lines += "Tentativi:"
            attempts.forEach { attempt ->
                val kind = attempt.kind?.name ?: "—"
                lines += "  - ${attempt.ip} via ${attempt.bind}: ${attempt.outcome} [$kind]"
                lines += "    ${attempt.url}"
            }
        }
        return lines.joinToString("\n")
    }

    fun userMessage(
        wifi: WifiDiagnostic,
        attempts: List<ProbeAttempt>,
        pairingException: String? = null
    ): String {
        if (wifi.networkPermissionLikelyBlocked || attempts.any { it.kind == ErrorKind.PERMISSION }) {
            return "Il sistema sta bloccando l'accesso alla rete per questa app. Su GrapheneOS apri Impostazioni > App > 70mai Libera > Autorizzazioni e attiva Rete."
        }
        if (!wifi.wifiFound) {
            return "Non vedo una rete Wi-Fi della dashcam. Collegati a 70mai_T800E_xxxx dalle impostazioni e lascia la connessione attiva anche se Android dice che è senza internet."
        }
        val raw = pairingException.orEmpty()
        if (raw.contains("timed out", ignoreCase = true) && attempts.any { it.kind == null || it.outcome.contains("HTTP", ignoreCase = true) && !it.outcome.contains("fallito", ignoreCase = true) }) {
            return "Tempo scaduto. Premi il tasto power entro 30 secondi e riprova."
        }
        val reached = attempts.any { it.kind == null && (it.outcome.startsWith("HTTP") || it.outcome.contains("ok", ignoreCase = true)) }
        if (reached && raw.isNotBlank() && (raw.contains("confirm", ignoreCase = true) || raw.contains("timed out", ignoreCase = true) || raw.contains("rejected", ignoreCase = true))) {
            return "La dashcam ha risposto, ma l'associazione non è andata a buon fine. Riprova e premi il tasto power entro 30 secondi."
        }
        if (attempts.any { it.kind == ErrorKind.TIMEOUT } && !reached) {
            return if (wifi.mobileDataActive) {
                "La dashcam non ha risposto in tempo. I dati mobili sono accesi: l'app ora forza il traffico sul Wi-Fi della camera. Resta collegato a 70mai_T800E_xxxx e riprova."
            } else {
                "La dashcam non ha risposto in tempo. Resta collegato al suo Wi-Fi e riprova."
            }
        }
        if (attempts.any { it.kind == ErrorKind.NO_ROUTE } && !reached) {
            return if (wifi.mobileDataActive) {
                "Non raggiungo la dashcam sulla rete Wi-Fi (i dati mobili sono accesi e Android potrebbe aver mandato il traffico sul 4G). L'app ora forza il passaggio sul Wi-Fi: riprova restando collegato a 70mai_T800E_xxxx."
            } else {
                "Non c'è un percorso verso la dashcam. Controlla di essere collegato a 70mai_T800E_xxxx e riprova."
            }
        }
        if (attempts.any { it.kind == ErrorKind.CONNECTION_REFUSED } && !reached) {
            return "La dashcam ha rifiutato la connessione. Spegnila e riaccendi il suo Wi-Fi, poi riprova."
        }
        if (raw.contains("BindByBanya", ignoreCase = true) || !reached) {
            return if (wifi.mobileDataActive) {
                "Non raggiungo la dashcam sul suo Wi-Fi (i dati mobili sono accesi). L'app ora forza il traffico sulla rete della camera: resta collegato a 70mai_T800E_xxxx e riprova. Se succede di nuovo, tocca Copia nella diagnostica e incolla il testo in chat."
            } else {
                "Non raggiungo la dashcam. Resta collegato a 70mai_T800E_xxxx e riprova. Se succede di nuovo, tocca Copia nella diagnostica e incolla il testo in chat."
            }
        }
        return "Associazione non riuscita. Copia la diagnostica e incollala in chat, così vedo cosa ha osservato l'app."
    }

    private fun yesNo(value: Boolean): String = if (value) "sì" else "no"

    private fun flag(value: Boolean?): String = when (value) {
        true -> "sì"
        false -> "no"
        null -> "—"
    }
}
