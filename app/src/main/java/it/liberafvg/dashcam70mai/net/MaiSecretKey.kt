package it.liberafvg.dashcam70mai.net

import java.net.URLEncoder
import java.security.KeyFactory
import java.security.SecureRandom
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Local re-connection crypto for the 70mai T800E (SecretKeyConfirm), ported
 * one-to-one from the official app so it can run with no Google/Tink code,
 * only `java.security`/`javax.crypto`.
 *
 * Sources (decompiled official app):
 *  - `interactor/hisicardvapi/w0.java` (class `w0`): builds the plaintext
 *    `user=<USER_ID>,source=wifi,aeskey=<HEX>,ts=<millis>`, RSA-encrypts it
 *    with the device public key and, on success, AES-decrypts the returned
 *    `Token` into the session connectKey.
 *  - `constants/c.java#h0(...)`: wraps it as
 *    `GET /cgi-bin/SecretKeyConfirm.cgi?&-secretbody=<urlenc(base64)>`
 *    (no signature, no timestamp, no `-source`).
 *  - `com/xiaomi/common/util/DeviceAesCrypt.java`: `AES/CBC/PKCS5Padding`,
 *    key = hex(aeskey) -> 16 bytes, IV = 00 01 .. 0F.
 *  - `com/xiaomi/common/util/ByteUtil.java`: `byteToString` = upper-hex
 *    `%02X`, `stringToBytes` = hex pairs -> bytes.
 *
 * All Base64 uses the no-wrap alphabet (the app passes flag 2 = NO_WRAP).
 */
object MaiSecretKey {

    private const val RSA_TRANSFORM = "RSA/ECB/PKCS1Padding"
    private const val AES_TRANSFORM = "AES/CBC/PKCS5Padding"
    private const val RSA_CHUNK = 117 // 1024-bit key, PKCS#1 v1.5 max input
    private val AES_IV = byteArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15)

    private val b64Encoder: Base64.Encoder = Base64.getEncoder()
    private val b64Decoder: Base64.Decoder = Base64.getMimeDecoder()

    /** Upper-case hex of [bytes] (`%02X`), matching `ByteUtil.byteToString`. */
    fun bytesToHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) sb.append("%02X".format(b.toInt() and 0xFF))
        return sb.toString()
    }

    /** Hex string -> bytes, matching `ByteUtil.stringToBytes`. */
    fun hexToBytes(hex: String): ByteArray {
        val out = ByteArray((hex.length + 1) / 2)
        var i = 0
        while (i < hex.length) {
            val end = minOf(2, hex.length - i) + i
            out[i / 2] = hex.substring(i, end).toInt(16).toByte()
            i += 2
        }
        return out
    }

    /** 16 random bytes -> 32 upper-hex chars (the AES-128 session key). */
    fun randomAesKeyHex(random: SecureRandom = SecureRandom()): String {
        val raw = ByteArray(16)
        random.nextBytes(raw)
        return bytesToHex(raw)
    }

    /** `user=<id>,source=<source>,aeskey=<hex>,ts=<millis>` (w0.G). */
    fun buildPlaintext(userId: String, aesKeyHex: String, tsMillis: Long, source: String = "wifi"): String =
        "user=$userId,source=$source,aeskey=$aesKeyHex,ts=$tsMillis"

    /** Parses a base64 X.509 (SubjectPublicKeyInfo) RSA public key. */
    fun parsePublicKey(publicKeyB64: String): RSAPublicKey {
        val der = b64Decoder.decode(publicKeyB64.trim())
        val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(der))
        return key as RSAPublicKey
    }

    /** `true` if [publicKeyB64] parses as an RSA X.509 public key. */
    fun isValidPublicKey(publicKeyB64: String): Boolean =
        runCatching { parsePublicKey(publicKeyB64) }.isSuccess

    /**
     * RSA-encrypts [plaintext] in 117-byte chunks (PKCS#1), concatenates the
     * ciphertext blocks and returns no-wrap Base64 (w0.H).
     */
    fun rsaEncryptBase64(plaintext: String, publicKeyB64: String): String {
        val key = parsePublicKey(publicKeyB64)
        val cipher = Cipher.getInstance(RSA_TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val data = plaintext.toByteArray(Charsets.UTF_8)
        val out = java.io.ByteArrayOutputStream()
        var offset = 0
        while (offset < data.size) {
            val len = minOf(RSA_CHUNK, data.size - offset)
            out.write(cipher.doFinal(data, offset, len))
            offset += RSA_CHUNK
        }
        return b64Encoder.encodeToString(out.toByteArray())
    }

    /**
     * Builds the (unsigned) SecretKeyConfirm URL. The secretbody is URL
     * encoded with `+` replaced by `%20`, as the app's `d.a()` does.
     */
    fun buildSecretKeyConfirmUrl(host: String, port: Int, secretBodyB64: String): String {
        val encoded = URLEncoder.encode(secretBodyB64, "UTF-8").replace("+", "%20")
        return "http://$host:$port/cgi-bin/SecretKeyConfirm.cgi?&-secretbody=$encoded"
    }

    private val TOKEN = Regex("\"Token\"\\s*:\\s*\"([^\"]+)\"")
    private val RESULT_CODE = Regex("\"ResultCode\"\\s*:\\s*\"?(-?\\d+)\"?")

    fun extractResultCode(body: String?): String? =
        body?.let { RESULT_CODE.find(it)?.groupValues?.get(1) }

    /** Token is nested under `Result` in the real response; a flat regex finds it either way. */
    fun extractToken(body: String?): String? =
        body?.let { TOKEN.find(it)?.groupValues?.get(1)?.takeIf { t -> t.isNotBlank() } }

    /**
     * Decrypts the base64 [tokenB64] with AES-128-CBC (key = hex(aeskey),
     * IV = 00..0F) and returns the resulting connectKey string.
     */
    fun decryptToken(aesKeyHex: String, tokenB64: String): String {
        val cipher = Cipher.getInstance(AES_TRANSFORM)
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(hexToBytes(aesKeyHex), "AES"),
            IvParameterSpec(AES_IV)
        )
        val plain = cipher.doFinal(b64Decoder.decode(tokenB64))
        return String(plain, Charsets.UTF_8)
    }

    /** For tests: AES-encrypt a connectKey the way the camera would. */
    fun encryptTokenForTest(aesKeyHex: String, connectKey: String): String {
        val cipher = Cipher.getInstance(AES_TRANSFORM)
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(hexToBytes(aesKeyHex), "AES"),
            IvParameterSpec(AES_IV)
        )
        return b64Encoder.encodeToString(cipher.doFinal(connectKey.toByteArray(Charsets.UTF_8)))
    }
}
