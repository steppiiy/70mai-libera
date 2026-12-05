package it.liberafvg.dashcam70mai

import it.liberafvg.dashcam70mai.util.RtspSdp
import org.junit.Assert.assertEquals
import org.junit.Test

class RtspSdpTest {
    private val sdp = """
        v=0
        o=- 0 0 IN IP4 192.168.0.1
        s=Live
        t=0 0
        m=video 0 RTP/AVP 96
        a=rtpmap:96 H265/90000
        a=control:trackID=0
        m=audio 0 RTP/AVP 97
        a=rtpmap:97 MPEG4-GENERIC/16000/1
        a=control:trackID=1
    """.trimIndent()

    @Test fun parsesVideoCodecAndControl() {
        val v = RtspSdp.firstVideo(sdp)!!
        assertEquals("H265", v.codec)
        assertEquals("trackID=0", v.control)
    }

    @Test fun relativeControlUsesContentBase() {
        assertEquals("rtsp://192.168.0.1:554/livestream/12/trackID=0",
            RtspSdp.trackUrl("rtsp://192.168.0.1:554/livestream/12/", "rtsp://x/y", "trackID=0"))
        assertEquals("rtsp://h/p/trackID=0", RtspSdp.trackUrl(null, "rtsp://h/p", "trackID=0"))
    }

    @Test fun absoluteOrStarControl() {
        assertEquals("rtsp://a/b", RtspSdp.trackUrl("rtsp://base", "rtsp://r", "rtsp://a/b"))
        assertEquals("rtsp://r", RtspSdp.trackUrl("rtsp://base", "rtsp://r", "*"))
    }
}
