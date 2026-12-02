package it.liberafvg.dashcam70mai

import com.github.trunone.mai70protocol.Mai70Protocol
import com.github.trunone.mai70protocol.models.Authority
import it.liberafvg.dashcam70mai.net.Mai70LiveStream
import it.liberafvg.dashcam70mai.net.Mai70LiveStream.CameraChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Mai70LiveStreamTest {

    @Test
    fun channelSensorMapping() {
        assertEquals(0, CameraChannel.FRONT.sensor)
        assertEquals(1, CameraChannel.REAR.sensor)
        assertEquals(2, CameraChannel.INSIDE.sensor)
    }

    @Test
    fun rtspUrlIsAlwaysLivestream12() {
        assertEquals("rtsp://192.168.0.1:554/livestream/12", Mai70LiveStream.rtspUrl("192.168.0.1"))
    }

    @Test
    fun switchUrlIsSignedWithSensorSourceAndTimestamp() {
        val authority = Authority(host = "192.168.0.1", port = 80, token = "CONNKEY")
        val url = Mai70LiveStream.switchCgiUrl(authority, CameraChannel.INSIDE, 1700000000L)
        assertTrue(url.startsWith("http://192.168.0.1:80/cgi-bin/setwifistream.cgi?"))
        assertTrue(url.contains("&-sensor=2&-source=wifi&-timestamp=1700000000&-signkey="))
        val sign = url.substringAfter("-signkey=")
        val expected = Mai70Protocol.calculateMD5(
            "setwifistream.cgi?&-sensor=2&-source=wifi&-timestamp=1700000000" + "CONNKEY"
        )
        assertEquals(expected, sign)
    }

    @Test
    fun switchUrlRearSensorIsOne() {
        val authority = Authority(host = "192.168.0.1", port = 80, token = "K")
        val url = Mai70LiveStream.switchCgiUrl(authority, CameraChannel.REAR, 1L)
        assertTrue(url.contains("&-sensor=1&-source=wifi&-timestamp=1&-signkey="))
    }
}
