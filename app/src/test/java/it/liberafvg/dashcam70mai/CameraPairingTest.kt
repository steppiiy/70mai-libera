package it.liberafvg.dashcam70mai

import it.liberafvg.dashcam70mai.net.CameraPairing
import it.liberafvg.dashcam70mai.util.ResultCodes
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraPairingTest {

    private class FakeCamera(private val responder: (String) -> Pair<Int?, String?>) {
        val urls = mutableListOf<String>()
        var clock = 0L
        suspend fun exchange(url: String, @Suppress("UNUSED_PARAMETER") readMs: Int): Pair<Int?, String?> {
            urls += url
            clock += 50
            return responder(url)
        }
    }

    private fun pairing(cam: FakeCamera, countdowns: MutableList<Int?> = mutableListOf()) = CameraPairing(
        host = "192.168.0.1",
        userId = "1935132",
        exchange = cam::exchange,
        onCountdown = { countdowns += it },
        sleep = { cam.clock += it },
        now = { cam.clock },
        windowSeconds = 30
    )

    @Test
    fun signaturesMatchPublishedCapture() {
        // alu.dog: usr 1935132 -> b2426fa0…, timestamp 1609430587 -> 6a75e504…
        val p = pairing(FakeCamera { Pair(200, "") })
        assertTrue(p.bindUrl().endsWith("BindByBanya.cgi?&-usr=1935132&-signkey=b2426fa07ce70ff41695914749e2aa98"))
        assertTrue(p.confirmUrl("1609430587").endsWith("UserconfirmByBanya.cgi?&-timestamp=1609430587&-signkey=6a75e5041f9c63626c7df138aa20cdfd"))
    }

    @Test
    fun fullFlowWithNestedTokenAndWaitingCode() = runBlocking {
        var confirmCalls = 0
        val cam = FakeCamera { url ->
            if (url.contains("BindByBanya")) {
                Pair(200, """{"ResultCode":"0","Result":{"Token":"f8cfbe7b7c89f22753630bcf24ae37e4","timestamp":"1609430587"}}""")
            } else {
                confirmCalls++
                Pair(200, if (confirmCalls < 3) """{"ResultCode":"-6674"}""" else """{"ResultCode":"0"}""")
            }
        }
        val countdowns = mutableListOf<Int?>()
        val outcome = pairing(cam, countdowns).run()
        assertEquals(CameraPairing.Outcome.Success("f8cfbe7b7c89f22753630bcf24ae37e4"), outcome)
        assertEquals(1, cam.urls.count { it.contains("BindByBanya") })
        assertEquals(3, confirmCalls)
        assertEquals(30, countdowns.first())
    }

    @Test
    fun emptyBodyRepeatsSameRequestNoBurstOfVariants() = runBlocking {
        val cam = FakeCamera { Pair(200, "") }
        val outcome = pairing(cam).run() as CameraPairing.Outcome.Failed
        assertEquals(CameraPairing.Failure.EMPTY_BIND, outcome.reason)
        assertEquals(1, cam.urls.distinct().size)
        assertTrue(cam.urls.size in 9..12) // every 3 s for 30 s
    }

    @Test
    fun rejectedCodeStopsImmediately() = runBlocking {
        val cam = FakeCamera { Pair(200, """{"ResultCode":"-6677"}""") }
        val outcome = pairing(cam).run() as CameraPairing.Outcome.Failed
        assertEquals(CameraPairing.Failure.BIND_REJECTED, outcome.reason)
        assertEquals("-6677", outcome.resultCode)
        assertEquals(1, cam.urls.size)
    }

    @Test
    fun confirmTimeout() = runBlocking {
        val cam = FakeCamera { url ->
            if (url.contains("BindByBanya")) Pair(200, """{"ResultCode":"0","Result":{"Token":"abc","timestamp":"1"}}""")
            else Pair(200, """{"ResultCode":"-6674"}""")
        }
        val outcome = pairing(cam).run() as CameraPairing.Outcome.Failed
        assertEquals(CameraPairing.Failure.CONFIRM_TIMEOUT, outcome.reason)
        assertEquals("-6674", outcome.resultCode)
    }

    @Test
    fun resultCodeMeanings() {
        assertEquals("-6677", ResultCodes.extract("""{"ResultCode":"-6677"}"""))
        assertTrue(ResultCodes.describe("""{"ResultCode":"-6677"}""")!!.contains("non autorizzata"))
        assertTrue(ResultCodes.describe("""{"ResultCode":"-6674"}""")!!.contains("tasto power"))
        assertEquals(null, ResultCodes.describe(""))
    }
}
