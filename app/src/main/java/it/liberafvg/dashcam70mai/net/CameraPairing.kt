package it.liberafvg.dashcam70mai.net

import it.liberafvg.dashcam70mai.util.ResultCodes
import kotlinx.coroutines.delay
import java.math.BigInteger
import java.security.MessageDigest

/**
 * Pairing with a 70mai "Banya" firmware camera, one request at a time.
 *
 * Flow (alu.dog "Reverse engineering the 70mai app", confirmed by the
 * A500S packet capture in XuZhen86/70MaiM300Toolbox issue #1 and by that
 * project's generatetoken.py):
 *
 * 1. `GET /cgi-bin/BindByBanya.cgi?&-usr=<id>&-signkey=md5(<id> + SALT)`
 *    → `{"ResultCode":"0","Result":{"Token":"<32 hex>","timestamp":"<unix>"}}`
 *    and the camera asks for confirmation (beep / prompt).
 * 2. Poll `GET /cgi-bin/UserconfirmByBanya.cgi?&-timestamp=<ts>&-signkey=md5(<ts> + SALT)`
 *    → `{"ResultCode":"-6674"}` until the power button is pressed, then
 *    `{"ResultCode":"0"}`. Some models (M300) keep the request open until
 *    the press instead, so the read timeout covers the whole window.
 * 3. The Token from step 1 signs all later calls (client.cgi register …).
 *
 * The vendored library tried five signature variants in a burst and read
 * the Token at the top level of the JSON, while the camera nests it under
 * "Result". Only variant 2 of 5 had the documented signature.
 */
class CameraPairing(
    private val host: String,
    private val userId: String,
    private val exchange: suspend (url: String, readTimeoutMs: Int) -> Pair<Int?, String?>,
    private val note: (String) -> Unit = {},
    private val onPhase: (String) -> Unit = {},
    private val onCountdown: (Int?) -> Unit = {},
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val now: () -> Long = { System.currentTimeMillis() },
    private val port: Int = 80,
    private val windowSeconds: Int = 30
) {

    enum class Failure {
        NO_ANSWER, EMPTY_BIND, BIND_REJECTED, UNRECOGNIZED, CONFIRM_TIMEOUT,
        // SecretKeyConfirm (T800E re-connect) failures:
        SECRET_RSA, SECRET_NO_ANSWER, SECRET_REJECTED, SECRET_NO_TOKEN, SECRET_DECRYPT
    }

    sealed class Outcome {
        data class Success(val token: String) : Outcome()
        data class Failed(val reason: Failure, val resultCode: String? = null, val body: String? = null) : Outcome()
    }

    fun bindUrl(): String =
        "http://$host:$port/cgi-bin/BindByBanya.cgi?&-usr=$userId&-signkey=${md5(userId + SALT)}"

    fun confirmUrl(timestamp: String): String =
        "http://$host:$port/cgi-bin/UserconfirmByBanya.cgi?&-timestamp=$timestamp&-signkey=${md5(timestamp + SALT)}"

    suspend fun run(): Outcome {
        // Step 1: one BindByBanya. If the body is empty, repeat the SAME
        // request every few seconds inside the window (no format variants).
        val bindDeadline = now() + windowSeconds * 1_000L
        var token = ""
        var timestamp = ""
        var round = 0
        while (true) {
            round++
            onPhase("associazione: BindByBanya (tentativo $round)…")
            val (code, body) = exchange(bindUrl(), 15_000)
            if (code == null) {
                note("BindByBanya senza risposta HTTP: interrompo")
                return Outcome.Failed(Failure.NO_ANSWER)
            }
            val resultCode = ResultCodes.extract(body)
            val t = extractToken(body)
            val ts = extractTimestamp(body)
            if (resultCode == "0" && t != null && ts != null) {
                note("BindByBanya accettato: Token ricevuto (${t.take(4)}…), timestamp $ts. Passo alla conferma con il tasto power.")
                token = t
                timestamp = ts
                break
            }
            if (resultCode != null && resultCode != "0") {
                note("BindByBanya rifiutato con ResultCode $resultCode (${ResultCodes.meaning(resultCode)}): interrompo")
                return Outcome.Failed(Failure.BIND_REJECTED, resultCode, body)
            }
            if (!body.isNullOrBlank()) {
                note("BindByBanya: risposta non riconosciuta (manca ResultCode 0 con Token e timestamp): interrompo")
                return Outcome.Failed(Failure.UNRECOGNIZED, resultCode, body)
            }
            val left = ((bindDeadline - now()) / 1000L).toInt()
            if (left <= 0) {
                note("BindByBanya: corpo vuoto a ogni tentativo per $windowSeconds s, nessun Token: interrompo")
                return Outcome.Failed(Failure.EMPTY_BIND, null, body)
            }
            note("BindByBanya: HTTP $code con corpo vuoto, nessun Token. Ripeto la stessa richiesta tra ${BIND_RETRY_MS / 1000} s (restano $left s).")
            onCountdown(left)
            sleep(BIND_RETRY_MS)
        }

        // Step 2: wait for the power button.
        val confirmDeadline = now() + windowSeconds * 1_000L
        var lastCode: String? = null
        var lastBody: String? = null
        while (true) {
            val left = ((confirmDeadline - now()) / 1000L).toInt().coerceAtLeast(0)
            onCountdown(left)
            onPhase("premi il tasto power sulla dashcam (UserconfirmByBanya, restano $left s)…")
            val remainingMs = (confirmDeadline - now()).coerceAtLeast(1_000L)
            val (code, body) = exchange(confirmUrl(timestamp), (remainingMs + 5_000L).toInt())
            lastBody = body
            val rc = ResultCodes.extract(body)
            lastCode = rc
            if (code != null && rc == "0") {
                val confirmed = extractToken(body) ?: token
                note("UserconfirmByBanya: ResultCode 0, associazione confermata")
                onCountdown(null)
                return Outcome.Success(confirmed)
            }
            if (now() >= confirmDeadline) break
            sleep(CONFIRM_POLL_MS)
            if (now() >= confirmDeadline) break
        }
        onCountdown(null)
        note("UserconfirmByBanya: nessuna conferma entro $windowSeconds s (ultimo ResultCode ${lastCode ?: "—"})")
        return Outcome.Failed(Failure.CONFIRM_TIMEOUT, lastCode, lastBody)
    }

    // ------------------------------------------------------------------
    // T800E re-connect: SecretKeyConfirm (local, no cloud, no BindByBanya).
    //
    // Replaces the BindByBanya/UserconfirmByBanya handshake for the T800E,
    // which ignores it (first pairing is done once via BLE+cloud in the
    // official app). Every Wi-Fi session generates a fresh AES key, asks the
    // camera to confirm it with the device RSA public key (WIFI_PUBLIC_KEY),
    // and derives the session connectKey from the encrypted Token.
    // See net/MaiSecretKey.kt and ANALYSIS.md.
    // ------------------------------------------------------------------

    /** The (unsigned) SecretKeyConfirm URL for a given AES key / timestamp. */
    fun secretKeyUrl(publicKeyB64: String, aesKeyHex: String, tsMillis: Long): String {
        val plaintext = MaiSecretKey.buildPlaintext(userId, aesKeyHex, tsMillis)
        val secretBody = MaiSecretKey.rsaEncryptBase64(plaintext, publicKeyB64)
        return MaiSecretKey.buildSecretKeyConfirmUrl(host, port, secretBody)
    }

    /**
     * Runs one SecretKeyConfirm exchange and returns the derived connectKey
     * (as [Outcome.Success.token]) or a typed failure.
     */
    suspend fun secretKeyConnect(publicKeyB64: String): Outcome {
        onPhase("connessione: SecretKeyConfirm (chiave di sessione)…")
        val aesKeyHex = MaiSecretKey.randomAesKeyHex()
        val url = try {
            secretKeyUrl(publicKeyB64, aesKeyHex, now())
        } catch (e: Exception) {
            note("SecretKeyConfirm: la WIFI_PUBLIC_KEY non è utilizzabile (${e.javaClass.simpleName}).")
            return Outcome.Failed(Failure.SECRET_RSA)
        }
        val (code, body) = exchange(url, 15_000)
        if (code == null) {
            note("SecretKeyConfirm: nessuna risposta HTTP dalla dashcam.")
            return Outcome.Failed(Failure.SECRET_NO_ANSWER)
        }
        val rc = MaiSecretKey.extractResultCode(body)
        if (rc != null && rc != "0") {
            note("SecretKeyConfirm rifiutato dalla dashcam con ResultCode $rc.")
            return Outcome.Failed(Failure.SECRET_REJECTED, rc, body)
        }
        val token = MaiSecretKey.extractToken(body)
        if (token == null) {
            note("SecretKeyConfirm: HTTP $code ma nessun Token nella risposta (ResultCode ${rc ?: "—"}).")
            return Outcome.Failed(Failure.SECRET_NO_TOKEN, rc, body)
        }
        val connectKey = try {
            MaiSecretKey.decryptToken(aesKeyHex, token)
        } catch (e: Exception) {
            note("SecretKeyConfirm: Token ricevuto ma la decifratura AES è fallita (${e.javaClass.simpleName}).")
            return Outcome.Failed(Failure.SECRET_DECRYPT, rc, body)
        }
        if (connectKey.isBlank()) {
            return Outcome.Failed(Failure.SECRET_DECRYPT, rc, body)
        }
        note("SecretKeyConfirm riuscito: chiave di sessione ricavata (${connectKey.length} caratteri).")
        return Outcome.Success(connectKey)
    }

    companion object {
        /** Salt from libbanyackey.so, id -1 (alu.dog; XuZhen86 MAGIC_STRING). */
        const val SALT = "73VpsAfdety8FDd0"
        const val BIND_RETRY_MS = 3_000L
        const val CONFIRM_POLL_MS = 1_000L

        private val TOKEN = Regex(""""Token"\s*:\s*"([0-9A-Za-z]+)"""")
        private val TIMESTAMP = Regex(""""timestamp"\s*:\s*"?(\d+)"?""")

        fun extractToken(body: String?): String? = body?.let { TOKEN.find(it)?.groupValues?.get(1) }
        fun extractTimestamp(body: String?): String? = body?.let { TIMESTAMP.find(it)?.groupValues?.get(1) }

        fun md5(input: String): String {
            val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
            return BigInteger(1, digest).toString(16).padStart(32, '0')
        }
    }
}
