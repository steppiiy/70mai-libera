package it.liberafvg.dashcam70mai

import it.liberafvg.dashcam70mai.net.CameraRtsp
import it.liberafvg.dashcam70mai.util.ErrorKind
import it.liberafvg.dashcam70mai.util.ProbeAttempt
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.Socket
import javax.net.SocketFactory

/**
 * Drives CameraRtsp against an in-memory fake RTSP server (one Socket per
 * request, which matches how CameraRtsp opens a socket per message).
 */
class CameraRtspTest {

    private class ScriptedSocket(response: String) : Socket() {
        val sent = ByteArrayOutputStream()
        private val input = ByteArrayInputStream(response.toByteArray(Charsets.UTF_8))
        override fun getOutputStream() = sent
        override fun getInputStream() = input
        override fun connect(endpoint: java.net.SocketAddress?, timeout: Int) {}
        override fun close() {}
        override fun getInetAddress(): InetAddress = InetAddress.getByName("192.168.0.1")
    }

    private class ScriptedFactory(private val responses: MutableList<String>) : SocketFactory() {
        val created = mutableListOf<ScriptedSocket>()
        private fun next(): ScriptedSocket {
            val r = if (responses.isNotEmpty()) responses.removeAt(0) else ""
            return ScriptedSocket(r).also { created += it }
        }
        override fun createSocket() = next()
        override fun createSocket(host: String?, port: Int) = next()
        override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int) = next()
        override fun createSocket(host: InetAddress?, port: Int) = next()
        override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int) = next()
    }

    @Test
    fun describeOkStopsAndCapturesSdp() = runBlocking {
        val sdp = "v=0\r\no=- 0 0 IN IP4 192.168.0.1\r\ns=Media\r\nm=video 0 RTP/AVP 96\r\na=rtpmap:96 H264/90000\r\n"
        val options = "RTSP/1.0 200 OK\r\nCSeq: 1\r\nServer: HiLinkRtsp/1.0\r\nPublic: OPTIONS, DESCRIBE, SETUP, PLAY\r\n\r\n"
        // First DESCRIBE (/livestream/12) -> 404, second (/livestream/13) -> 200 with SDP.
        val notFound = "RTSP/1.0 404 Not Found\r\nCSeq: 2\r\n\r\n"
        val ok = "RTSP/1.0 200 OK\r\nCSeq: 3\r\nContent-Type: application/sdp\r\nContent-Base: rtsp://192.168.0.1:554/livestream/13/\r\nContent-Length: ${sdp.toByteArray().size}\r\n\r\n$sdp"
        val factory = ScriptedFactory(mutableListOf(options, notFound, ok))
        val log = mutableListOf<ProbeAttempt>()
        val result = CameraRtsp({ factory }, { log += it }).probe("192.168.0.1")
        assertTrue(result.reachable)
        assertTrue(result.describeOk)
        assertEquals("rtsp://192.168.0.1:554/livestream/13", result.okPath)
        assertTrue(result.okSdp!!.contains("H264"))
        // OPTIONS + 2 DESCRIBE, then it stops (does not try the remaining paths).
        assertEquals(3, log.size)
        assertTrue(log[0].outcome.contains("HiLinkRtsp"))
        assertTrue(log.last().outcome.contains("SDP"))
        assertTrue(log.last().outcome.contains("H264"))
    }

    @Test
    fun authRequiredIsFlaggedAsPermission() = runBlocking {
        val options = "RTSP/1.0 200 OK\r\nCSeq: 1\r\nServer: thttpd\r\n\r\n"
        val unauthorized = "RTSP/1.0 401 Unauthorized\r\nCSeq: 2\r\nWWW-Authenticate: Digest realm=\"70mai\"\r\n\r\n"
        // Give enough 401s for all DESCRIBE paths.
        val responses = mutableListOf(options)
        repeat(CameraRtsp.DEFAULT_PATHS.size) { responses += unauthorized }
        val factory = ScriptedFactory(responses)
        val log = mutableListOf<ProbeAttempt>()
        val result = CameraRtsp({ factory }, { log += it }).probe("192.168.0.1")
        assertTrue(result.reachable)
        assertFalse(result.describeOk)
        val describe = log.first { it.method == "RTSP DESCRIBE" }
        assertEquals(ErrorKind.PERMISSION, describe.kind)
        assertTrue(describe.outcome.contains("WWW-Authenticate") || describe.outcome.contains("www-authenticate", true))
    }
}
