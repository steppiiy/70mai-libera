package it.liberafvg.dashcam70mai

import it.liberafvg.dashcam70mai.util.CameraIps
import it.liberafvg.dashcam70mai.util.ConnectionErrors
import it.liberafvg.dashcam70mai.util.DiagnosticReport
import it.liberafvg.dashcam70mai.util.ErrorKind
import it.liberafvg.dashcam70mai.util.ProbeAttempt
import it.liberafvg.dashcam70mai.util.WifiDiagnostic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException

class CameraIpsTest {

    @Test
    fun normalizeAndValidate() {
        assertTrue(CameraIps.isIpv4("192.168.0.1"))
        assertTrue(CameraIps.isIpv4("10.0.0.1"))
        assertFalse(CameraIps.isIpv4("192.168.0"))
        assertFalse(CameraIps.isIpv4("192.168.0.256"))
        assertFalse(CameraIps.isIpv4("example.com"))
        assertEquals("192.168.0.1", CameraIps.normalize(" 192.168.0.1 "))
        assertEquals(null, CameraIps.normalize("abc"))
    }

    @Test
    fun candidatesPreferManualThenGatewayThenSameSubnet() {
        val list = CameraIps.candidates(
            manual = "192.168.0.50",
            gateway = "192.168.0.1",
            phoneIpv4 = "192.168.0.2"
        )
        assertEquals("192.168.0.50", list.first())
        assertEquals("192.168.0.1", list[1])
        assertTrue(list.contains("192.168.1.1"))
        assertFalse(list.contains("192.168.169.1"))
        assertEquals(list.toSet().size, list.size)
    }

    @Test
    fun candidatesOnDifferentSubnetStillIncludeKnown() {
        val list = CameraIps.candidates(gateway = "10.0.0.1", phoneIpv4 = "10.0.0.5")
        assertEquals("10.0.0.1", list.first())
        assertTrue(list.contains("192.168.0.1"))
    }
}

class ConnectionErrorsTest {

    @Test
    fun timeout() {
        assertEquals(
            ErrorKind.TIMEOUT,
            ConnectionErrors.classify(SocketTimeoutException("timeout"))
        )
        assertEquals(
            ErrorKind.TIMEOUT,
            ConnectionErrors.classify("failed to connect to /192.168.0.1 (port 80) after 20000ms")
        )
    }

    @Test
    fun refusedAndNoRoute() {
        assertEquals(ErrorKind.CONNECTION_REFUSED, ConnectionErrors.classify(ConnectException("Connection refused")))
        assertEquals(ErrorKind.NO_ROUTE, ConnectionErrors.classify("No route to host"))
        assertEquals(ErrorKind.NO_ROUTE, ConnectionErrors.classify("Network is unreachable"))
    }

    @Test
    fun permissionAndCleartext() {
        assertEquals(ErrorKind.PERMISSION, ConnectionErrors.classify("socket failed: EPERM (Operation not permitted)"))
        assertEquals(ErrorKind.PERMISSION, ConnectionErrors.classify("Network is blocked"))
        assertEquals(
            ErrorKind.CLEARTEXT,
            ConnectionErrors.classify("Cleartext communication to 192.168.0.1 not permitted by network security policy")
        )
    }

    @Test
    fun formatExceptionIncludesClassAndMessage() {
        val text = ConnectionErrors.formatException(ConnectException("Connection refused"))
        assertTrue(text.contains("ConnectException"))
        assertTrue(text.contains("Connection refused"))
    }

    @Test
    fun snippetTrimsAndCuts() {
        assertEquals("hello world", ConnectionErrors.snippet("hello\n  world"))
        val long = "x".repeat(400)
        val cut = ConnectionErrors.snippet(long, maxChars = 300)
        assertEquals(301, cut.length)
        assertTrue(cut.endsWith("…"))
    }
}

class DiagnosticReportTest {

    private val wifiOn4g = WifiDiagnostic(
        wifiFound = true,
        ssid = "70mai_T800E_AB12",
        phoneIpv4 = "192.168.0.2",
        gateway = "192.168.0.1",
        dns = listOf("192.168.0.1"),
        hasInternet = false,
        hasValidated = false,
        mobileDataActive = true,
        networksCounted = 2,
        bindMethod = "bindProcessToNetwork + socketFactory",
        bound = true
    )

    @Test
    fun reportContainsKeyFacts() {
        val attempts = listOf(
            ProbeAttempt(
                ip = "192.168.0.1",
                url = "http://192.168.0.1/",
                bind = "okhttp+socketFactory",
                outcome = "java.net.SocketTimeoutException: timeout",
                kind = ErrorKind.TIMEOUT
            )
        )
        val text = DiagnosticReport.format(
            appVersion = "0.1.1-debug",
            androidRelease = "16",
            sdkInt = 36,
            wifi = wifiOn4g,
            triedIps = listOf("192.168.0.1"),
            attempts = attempts
        )
        assertTrue(text.contains("70mai Libera 0.1.1-debug"))
        assertTrue(text.contains("Android 16 (SDK 36)"))
        assertTrue(text.contains("Wi-Fi trovato: sì"))
        assertTrue(text.contains("70mai_T800E_AB12"))
        assertTrue(text.contains("192.168.0.2"))
        assertTrue(text.contains("Gateway: 192.168.0.1"))
        assertTrue(text.contains("Dati mobili attivi: sì"))
        assertTrue(text.contains("Capacità INTERNET: no"))
        assertTrue(text.contains("SocketTimeoutException"))
        assertTrue(text.contains("[TIMEOUT]"))
    }

    @Test
    fun messageWhenPermissionBlocked() {
        val wifi = wifiOn4g.copy(networkPermissionLikelyBlocked = true)
        val msg = DiagnosticReport.userMessage(wifi, emptyList())
        assertTrue(msg.contains("GrapheneOS"))
        assertTrue(msg.contains("Rete"))
    }

    @Test
    fun messageWhenWifiMissing() {
        val msg = DiagnosticReport.userMessage(WifiDiagnostic(wifiFound = false), emptyList())
        assertTrue(msg.contains("Non vedo una rete Wi-Fi"))
    }

    @Test
    fun messageWhenTrafficLikelyOnMobile() {
        val attempts = listOf(
            ProbeAttempt("192.168.0.1", "http://192.168.0.1/", "okhttp+socketFactory", "No route to host", ErrorKind.NO_ROUTE)
        )
        val msg = DiagnosticReport.userMessage(wifiOn4g, attempts)
        assertTrue(msg.contains("dati mobili"))
        assertTrue(msg.contains("4G") || msg.contains("Wi-Fi"))
    }

    @Test
    fun messageWhenCameraAnsweredButPairingFailed() {
        val attempts = listOf(
            ProbeAttempt("192.168.0.1", "http://192.168.0.1/cgi-bin/BindByBanya.cgi", "okhttp+socketFactory", "HTTP 200 OK", null)
        )
        val msg = DiagnosticReport.userMessage(wifiOn4g, attempts, "User button confirmation timed out after 30 attempts")
        assertTrue(msg.contains("ha risposto") || msg.contains("tasto power"))
    }

    @Test
    fun reportSeparatesCandidatesFromContactedAndShowsTiming() {
        val attempts = listOf(
            ProbeAttempt(
                ip = "192.168.0.1",
                url = "tcp://192.168.0.1:80",
                bind = "TCP socketFactory",
                outcome = "connesso (locale 192.168.0.22)",
                kind = null,
                method = "CONNECT",
                network = "Wi-Fi net 105, processo vincolato: sì",
                durationMs = 12,
                atMillis = 0L
            ),
            ProbeAttempt(
                ip = "192.168.0.1",
                url = "http://192.168.0.1/",
                bind = "okhttp+socketFactory",
                outcome = "java.net.SocketTimeoutException: timeout",
                kind = ErrorKind.TIMEOUT,
                method = "GET",
                network = "Wi-Fi net 105, processo vincolato: sì",
                durationMs = 5003,
                atMillis = 0L
            )
        )
        val text = DiagnosticReport.format(
            appVersion = "0.1.2-debug",
            androidRelease = "17",
            sdkInt = 37,
            wifi = wifiOn4g,
            triedIps = listOf("192.168.0.1", "192.168.1.1"),
            attempts = attempts,
            phase = "HTTP di prova su 192.168.0.1…",
            localNetworkPermission = "concesso"
        )
        assertTrue(text.contains("Fase: HTTP di prova"))
        assertTrue(text.contains("Indirizzi candidati: 192.168.0.1, 192.168.1.1"))
        assertTrue(text.contains("Indirizzi contattati: 192.168.0.1"))
        assertFalse(text.contains("Indirizzi contattati: 192.168.0.1, 192.168.1.1"))
        assertTrue(text.contains("CONNECT tcp://192.168.0.1:80"))
        assertTrue(text.contains("Wi-Fi net 105"))
        assertTrue(text.contains("(5003 ms) [TIMEOUT]"))
        assertTrue(text.contains("Permesso rete locale: concesso"))
    }

    @Test
    fun emptyAttemptsBeforePairingSayTapAssocia() {
        val text = DiagnosticReport.format("0.1.2", "17", 37, wifiOn4g, emptyList(), emptyList())
        assertTrue(text.contains("tocca Associa"))
    }

    @Test
    fun messageWhenTcpOpenButNoHttpAnswer() {
        val attempts = listOf(
            ProbeAttempt("192.168.0.1", "tcp://192.168.0.1:80", "TCP socketFactory", "connesso", null, method = "CONNECT"),
            ProbeAttempt("192.168.0.1", "http://192.168.0.1/", "okhttp+socketFactory", "java.net.SocketTimeoutException: timeout", ErrorKind.TIMEOUT)
        )
        val msg = DiagnosticReport.userMessage(wifiOn4g, attempts)
        assertTrue(msg.contains("accetta la connessione"))
    }

    @Test
    fun reachedCameraNeverBlamesMobileData() {
        val attempts = listOf(
            ProbeAttempt("192.168.0.1", "tcp://192.168.0.1:80", "TCP socketFactory", "connesso", null, method = "CONNECT"),
            ProbeAttempt("192.168.0.1", "http://192.168.0.1/cgi-bin/BindByBanya.cgi", "okhttp+socketFactory", "HTTP 200 OK | corpo vuoto (Server: thttpd)", null)
        )
        val msg = DiagnosticReport.userMessage(wifiOn4g, attempts, "Empty or failed response from BindByBanya across candidate URLs.")
        assertFalse(msg.contains("Non raggiungo"))
        assertFalse(msg.contains("dati mobili"))
        assertTrue(msg.contains("risponde"))
    }
}
