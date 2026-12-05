package it.liberafvg.dashcam70mai

import it.liberafvg.dashcam70mai.util.ErrorChain
import it.liberafvg.dashcam70mai.util.LiveAttempt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePlanTest {
    @Test fun chainStartsWithUdpLikeOfficialApp() {
        assertFalse(LiveAttempt.chain.first().forceTcp)
        assertTrue(LiveAttempt.chain.drop(1).all { it.forceTcp })
        assertEquals(3, LiveAttempt.chain.size)
    }

    @Test fun errorChainListsCauses() {
        val e = RuntimeException("top", java.io.IOException("mid", java.net.SocketTimeoutException("low")))
        val lines = ErrorChain.format(e).lines()
        assertEquals(3, lines.size)
        assertTrue(lines[0].startsWith("java.lang.RuntimeException: top"))
        assertTrue(lines[2].contains("SocketTimeoutException: low"))
    }
}
