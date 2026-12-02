package it.liberafvg.dashcam70mai.data

import it.liberafvg.dashcam70mai.net.MaiSecretKey

/**
 * Credentials copied out of the official app's `DashCam_db` (table `device`
 * joined with `deviceInfo`), used to re-connect to the T800E locally without
 * a fresh BLE/cloud pairing. See ANALYSIS.md.
 */
data class ImportedPairing(
    val userId: String,
    val wifiPublicKey: String,
    val ssid: String,
    val wifiPassword: String,
    val btAesKey: String? = null,
    val btMac: String? = null
)

/** Pure validation/parsing helpers (JVM-testable, no Android dependencies). */
object ImportValidation {

    data class Result(val pairing: ImportedPairing?, val error: String?)

    /** USER_ID must be all digits (the official app stores it as a number). */
    fun isValidUserId(userId: String): Boolean =
        userId.isNotEmpty() && userId.all { it.isDigit() }

    /** The key must parse as a base64 X.509 RSA public key. */
    fun isValidPublicKey(key: String): Boolean =
        MaiSecretKey.isValidPublicKey(key)

    /**
     * Parses a single sqlite output line
     * `USER_ID|WIFI_PUBLIC_KEY|SSID|WIFI_PWD` (optionally with a trailing
     * `|BT_AES_KEY|BT_MAC`). Returns null when it is not a pipe line.
     */
    fun parsePipeLine(raw: String): ImportedPairing? {
        val line = raw.trim().lineSequence()
            .map { it.trim() }
            .firstOrNull { it.contains('|') && !it.startsWith("USER_ID|", ignoreCase = true) }
            ?: return null
        val parts = line.split('|').map { it.trim() }
        if (parts.size < 4) return null
        return ImportedPairing(
            userId = parts[0],
            wifiPublicKey = parts[1],
            ssid = parts[2],
            wifiPassword = parts[3],
            btAesKey = parts.getOrNull(4)?.takeIf { it.isNotEmpty() },
            btMac = parts.getOrNull(5)?.takeIf { it.isNotEmpty() }
        )
    }

    /** Validates a filled-in form, returning a clear Italian error if invalid. */
    fun validate(
        userId: String,
        wifiPublicKey: String,
        ssid: String,
        wifiPassword: String,
        btAesKey: String? = null,
        btMac: String? = null
    ): Result {
        val u = userId.trim()
        val k = wifiPublicKey.trim().replace("\\s".toRegex(), "")
        val s = ssid.trim()
        if (!isValidUserId(u)) {
            return Result(null, "USER_ID non valido: deve contenere solo cifre (di solito 7).")
        }
        if (k.isEmpty()) {
            return Result(null, "Manca la WIFI_PUBLIC_KEY.")
        }
        if (!isValidPublicKey(k)) {
            return Result(null, "WIFI_PUBLIC_KEY non valida: non è una chiave RSA X.509 in base64.")
        }
        if (s.isEmpty()) {
            return Result(null, "Manca il nome della rete Wi-Fi (SSID) della dashcam.")
        }
        val bt = btAesKey?.trim()?.takeIf { it.isNotEmpty() }
        if (bt != null && bt.length != 32) {
            return Result(null, "BT_AES_KEY non valida: devono essere 32 caratteri.")
        }
        return Result(
            ImportedPairing(
                userId = u,
                wifiPublicKey = k,
                ssid = s,
                wifiPassword = wifiPassword,
                btAesKey = bt,
                btMac = btMac?.trim()?.takeIf { it.isNotEmpty() }
            ),
            null
        )
    }
}
