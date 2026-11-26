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
    val wifiNetwork: String? = null,
    val vpnActive: Boolean = false,
    val notes: List<String> = emptyList()
)

data class ProbeAttempt(
    val ip: String,
    val url: String,
    val bind: String,
    val outcome: String,
    val kind: ErrorKind? = null,
    val method: String = "GET",
    val network: String? = null,
    val durationMs: Long? = null,
    val atMillis: Long? = null
)

object DiagnosticReport {

    /**
     * @param triedIps candidate addresses for this run (in order). The
     *   addresses actually contacted are derived from [attempts].
     * @param phase what the app is doing right now (shown while pairing,
     *   so a report copied mid-way is not mistaken for a final one).
     */
    fun format(
        appVersion: String,
        androidRelease: String,
        sdkInt: Int,
        wifi: WifiDiagnostic,
        triedIps: List<String>,
        attempts: List<ProbeAttempt>,
        phase: String? = null,
        localNetworkPermission: String? = null,
        droppedAttempts: Int = 0
    ): String {
        val lines = mutableListOf<String>()
        lines += "70mai Libera $appVersion"
        lines += "Android $androidRelease (SDK $sdkInt)"
        if (!phase.isNullOrBlank()) lines += "Fase: $phase"
        lines += ""
        lines += "Wi-Fi trovato: ${yesNo(wifi.wifiFound)}"
        lines += "SSID: ${wifi.ssid?.takeIf { it.isNotBlank() && it != "<unknown ssid>" } ?: "non disponibile (serve il permesso posizione/dispositivi vicini, non è obbligatorio)"}"
        lines += "IP del telefono: ${wifi.phoneIpv4 ?: "—"}"
        lines += "Gateway: ${wifi.gateway ?: "—"}"
        lines += "DNS: ${wifi.dns.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "—"}"
        lines += "Capacità INTERNET: ${flag(wifi.hasInternet)}"
        lines += "Capacità VALIDATED: ${flag(wifi.hasValidated)}"
        lines += "Dati mobili attivi: ${yesNo(wifi.mobileDataActive)}"
        lines += "VPN attiva: ${yesNo(wifi.vpnActive)}"
        lines += "Reti visibili: ${wifi.networksCounted}"
        lines += "Rete Wi-Fi scelta: ${wifi.wifiNetwork ?: "—"}"
        lines += "Binding: ${wifi.bindMethod ?: "—"} (attivo: ${yesNo(wifi.bound)})"
        if (localNetworkPermission != null) lines += "Permesso rete locale: $localNetworkPermission"
        lines += "Permesso rete probabilmente bloccato: ${yesNo(wifi.networkPermissionLikelyBlocked)}"
        if (wifi.notes.isNotEmpty()) {
            lines += "Note:"
            wifi.notes.forEach { lines += "  - $it" }
        }
        lines += ""
        lines += "Indirizzi candidati: ${triedIps.joinToString(", ").ifBlank { "—" }}"
        val contacted = attempts.map { it.ip }.filter { CameraIps.isIpv4(it) }.distinct()
        lines += "Indirizzi contattati: ${contacted.joinToString(", ").ifBlank { "—" }}"
        if (attempts.isEmpty()) {
            lines += if (triedIps.isEmpty()) {
                "Nessun tentativo ancora: tocca Associa per provare la connessione."
            } else {
                "Nessun tentativo registrato finora."
            }
        } else {
            lines += "Tentativi (${attempts.size + droppedAttempts}):"
            attempts.forEachIndexed { index, attempt ->
                if (droppedAttempts > 0 && index == 40) {
                    lines += "  … $droppedAttempts tentativi intermedi omessi …"
                }
                val kind = attempt.kind?.name ?: "OK"
                val time = attempt.atMillis?.let { clock(it) + " " }.orEmpty()
                val took = attempt.durationMs?.let { " ($it ms)" }.orEmpty()
                if (attempt.method == "APP") {
                    lines += "  - ${time}APP: ${attempt.url}"
                    return@forEachIndexed
                }
                lines += "  - $time${attempt.method} ${attempt.url}"
                lines += "    via ${attempt.bind}${attempt.network?.let { ", $it" }.orEmpty()}"
                lines += "    → ${attempt.outcome}$took [$kind]"
            }
        }
        return lines.joinToString("\n")
    }

    private fun clock(millis: Long): String =
        java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.ITALY).format(java.util.Date(millis))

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
        val tcpOk = attempts.any { it.method == "CONNECT" && it.kind == null }
        val anyHttp = attempts.any { it.outcome.startsWith("HTTP") }
        if (tcpOk && !anyHttp) {
            return "La dashcam accetta la connessione ma non risponde alle richieste. Spegni e riaccendi il suo Wi-Fi, poi riprova. Se succede di nuovo, tocca Copia nella diagnostica e incolla il testo in chat."
        }
        val raw = pairingException.orEmpty()
        if (raw.contains("timed out", ignoreCase = true) && attempts.any { it.kind == null || it.outcome.contains("HTTP", ignoreCase = true) && !it.outcome.contains("fallito", ignoreCase = true) }) {
            return "Tempo scaduto. Premi il tasto power entro 30 secondi e riprova."
        }
        // Any HTTP status (even 403 or an empty 200) means the camera was
        // reached: from here on, never blame the network or mobile data.
        val reached = attempts.any { it.outcome.startsWith("HTTP") }
        if (reached) {
            return if (raw.contains("confirm", ignoreCase = true) || raw.contains("timed out", ignoreCase = true)) {
                "La dashcam risponde, ma la conferma con il tasto power non è arrivata. Riprova e premi il tasto power entro 30 secondi."
            } else {
                "La dashcam risponde, ma l'associazione non è riuscita. Copia la diagnostica e incollala in chat."
            }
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
        if (!reached) {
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
