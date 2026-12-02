package it.liberafvg.dashcam70mai

import com.github.trunone.mai70protocol.Mai70Protocol
import com.github.trunone.mai70protocol.models.Authority
import it.liberafvg.dashcam70mai.net.MaiSecretKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import javax.crypto.Cipher
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateKey

class MaiSecretKeyTest {

    private fun generateKeyPair(bits: Int = 1024) =
        KeyPairGenerator.getInstance("RSA").apply { initialize(bits) }.generateKeyPair()

    @Test
    fun hexRoundTrip() {
        val bytes = byteArrayOf(0, 1, 15, 16, -1, 127, -128)
        val hex = MaiSecretKey.bytesToHex(bytes)
        assertEquals("00010F10FF7F80", hex)
        assertTrue(bytes.contentEquals(MaiSecretKey.hexToBytes(hex)))
    }

    @Test
    fun aesKeyIs32UpperHex() {
        val key = MaiSecretKey.randomAesKeyHex()
        assertEquals(32, key.length)
        assertTrue(key.all { it.isDigit() || it in 'A'..'F' })
    }

    @Test
    fun plaintextFormatMatchesOfficialApp() {
        val pt = MaiSecretKey.buildPlaintext("1234567", "ABCDEF0123456789ABCDEF0123456789", 1700000000000L)
        assertEquals("user=1234567,source=wifi,aeskey=ABCDEF0123456789ABCDEF0123456789,ts=1700000000000", pt)
    }

    @Test
    fun rsaChunkEncryptRoundTrip() {
        val kp = generateKeyPair(1024)
        val pubB64 = Base64.getEncoder().encodeToString(kp.public.encoded)
        // A plaintext longer than one 117-byte block to exercise chunking.
        val plaintext = "user=1234567,source=wifi,aeskey=ABCDEF0123456789ABCDEF0123456789,ts=1700000000000" +
            "-PADDING-".repeat(10)
        assertTrue(plaintext.toByteArray().size > 117)

        val cipherB64 = MaiSecretKey.rsaEncryptBase64(plaintext, pubB64)

        // Decrypt block by block with the matching private key (1024-bit -> 128-byte blocks).
        val cipherBytes = Base64.getDecoder().decode(cipherB64)
        val dec = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        dec.init(Cipher.DECRYPT_MODE, kp.private as RSAPrivateKey)
        val out = java.io.ByteArrayOutputStream()
        var off = 0
        while (off < cipherBytes.size) {
            val len = minOf(128, cipherBytes.size - off)
            out.write(dec.doFinal(cipherBytes, off, len))
            off += 128
        }
        assertEquals(plaintext, String(out.toByteArray(), Charsets.UTF_8))
    }

    @Test
    fun aesTokenDecryptRoundTrip() {
        val aesKey = MaiSecretKey.randomAesKeyHex()
        val connectKey = "sessionConnectKey-0123456789abcdef"
        val tokenB64 = MaiSecretKey.encryptTokenForTest(aesKey, connectKey)
        assertEquals(connectKey, MaiSecretKey.decryptToken(aesKey, tokenB64))
    }

    @Test
    fun extractTokenFromNestedResult() {
        val body = """{"ResultCode":"0","Result":{"Token":"aGVsbG8="}}"""
        assertEquals("0", MaiSecretKey.extractResultCode(body))
        assertEquals("aGVsbG8=", MaiSecretKey.extractToken(body))
    }

    @Test
    fun extractResultCodeOnError() {
        val body = """{"ResultCode":"-6677"}"""
        assertEquals("-6677", MaiSecretKey.extractResultCode(body))
        assertEquals(null, MaiSecretKey.extractToken(body))
    }

    @Test
    fun publicKeyValidation() {
        val kp = generateKeyPair(1024)
        val pubB64 = Base64.getEncoder().encodeToString(kp.public.encoded)
        assertTrue(MaiSecretKey.isValidPublicKey(pubB64))
        assertFalse(MaiSecretKey.isValidPublicKey("not-a-key"))
    }

    @Test
    fun secretKeyConfirmUrlEncodesPlus() {
        val url = MaiSecretKey.buildSecretKeyConfirmUrl("192.168.0.1", 80, "a+b/c=")
        assertTrue(url.startsWith("http://192.168.0.1:80/cgi-bin/SecretKeyConfirm.cgi?&-secretbody="))
        assertFalse(url.contains("+"))
        assertTrue(url.contains("%20") || url.contains("%2B"))
    }

    @Test
    fun signingInjectsSourceWifiBeforeTimestamp() {
        // getfilecount.cgi style: only a timestamp.
        val injected = Mai70Protocol.injectSourceWifi("-timestamp=1700000000")
        assertEquals("-source=wifi&-timestamp=1700000000", injected)

        // params before timestamp.
        val injected2 = Mai70Protocol.injectSourceWifi("&-start=0&-end=99&-type=1&-timestamp=1700000000")
        assertEquals("&-start=0&-end=99&-type=1&-source=wifi&-timestamp=1700000000", injected2)

        // no timestamp -> unchanged.
        assertEquals("&-operation=register", Mai70Protocol.injectSourceWifi("&-operation=register"))
    }

    @Test
    fun buildCgiUrlSignsWithSourceWifi() {
        val authority = Authority(host = "192.168.0.1", port = 80, token = "CONNKEY")
        val url = Mai70Protocol.buildCgiUrl(authority, "getfilecount.cgi?", "-timestamp=1700000000")
        assertTrue(url.contains("getfilecount.cgi?-source=wifi&-timestamp=1700000000&-signkey="))
        val sign = url.substringAfter("-signkey=")
        val expected = Mai70Protocol.calculateMD5("getfilecount.cgi?-source=wifi&-timestamp=1700000000" + "CONNKEY")
        assertEquals(expected, sign)
    }
}
