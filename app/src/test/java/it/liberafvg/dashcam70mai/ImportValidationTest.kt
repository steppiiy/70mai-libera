package it.liberafvg.dashcam70mai

import it.liberafvg.dashcam70mai.data.ImportValidation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import java.security.KeyPairGenerator

class ImportValidationTest {

    private fun testPubKey(): String {
        val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
        return Base64.getEncoder().encodeToString(kp.public.encoded)
    }

    @Test
    fun userIdMustBeDigits() {
        assertTrue(ImportValidation.isValidUserId("1234567"))
        assertFalse(ImportValidation.isValidUserId(""))
        assertFalse(ImportValidation.isValidUserId("94a6477"))
    }

    @Test
    fun parsePipeLineWithFourFields() {
        val key = testPubKey()
        val parsed = ImportValidation.parsePipeLine("1234567|$key|70mai_T800E_abcd|12345678")
        assertNotNull(parsed)
        assertEquals("1234567", parsed!!.userId)
        assertEquals(key, parsed.wifiPublicKey)
        assertEquals("70mai_T800E_abcd", parsed.ssid)
        assertEquals("12345678", parsed.wifiPassword)
    }

    @Test
    fun parsePipeLineSkipsSqliteHeader() {
        val key = testPubKey()
        val raw = "USER_ID|WIFI_PUBLIC_KEY|SSID|WIFI_PWD\n1234567|$key|70mai_T800E_abcd|12345678\n"
        val parsed = ImportValidation.parsePipeLine(raw)
        assertNotNull(parsed)
        assertEquals("1234567", parsed!!.userId)
    }

    @Test
    fun parsePipeLineRejectsNonPipe() {
        assertNull(ImportValidation.parsePipeLine("just some text"))
        assertNull(ImportValidation.parsePipeLine("1234567|onlytwo"))
    }

    @Test
    fun validateAcceptsGoodInput() {
        val key = testPubKey()
        val r = ImportValidation.validate("1234567", key, "70mai_T800E_abcd", "12345678")
        assertNull(r.error)
        assertNotNull(r.pairing)
        assertEquals("1234567", r.pairing!!.userId)
    }

    @Test
    fun validateRejectsBadKey() {
        val r = ImportValidation.validate("1234567", "not-a-key", "ssid", "pwd")
        assertNull(r.pairing)
        assertNotNull(r.error)
    }

    @Test
    fun validateRejectsBadUserId() {
        val key = testPubKey()
        val r = ImportValidation.validate("abc", key, "ssid", "pwd")
        assertNull(r.pairing)
        assertNotNull(r.error)
    }

    @Test
    fun validateRejectsWrongBtAesKeyLength() {
        val key = testPubKey()
        val r = ImportValidation.validate("1234567", key, "ssid", "pwd", btAesKey = "tooshort")
        assertNull(r.pairing)
        assertNotNull(r.error)
    }
}
