package it.liberafvg.dashcam70mai.net

import it.liberafvg.dashcam70mai.util.ConnectionErrors
import it.liberafvg.dashcam70mai.util.ErrorKind
import it.liberafvg.dashcam70mai.util.ProbeAttempt
import it.liberafvg.dashcam70mai.util.RtspSdp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.SocketFactory

/**
 * Minimal RTSP 1.0 client (RFC 2326), spoken in plain text over a TCP
 * socket bound to the dashcam Wi-Fi. No external libraries.
 *
 * Only a diagnostic: it sends OPTIONS once, then DESCRIBE (Accept:
 * application/sdp) on a list of paths used by 70mai / HiSilicon / Novatek
 * cameras, and records the status line, the useful headers and a slice of
 * the SDP for each. It stops sending DESCRIBE after the first 200 but
 * keeps whatever it already logged.
 *
 * The official 70mai app plays live preview from
 * rtsp://192.168.0.1:554/livestream/12 (main) or /livestream/13 (sub),
 * with no token in the URL (decompiled app: constants/c.w2()).
 */
class CameraRtsp(
    private val socketFactoryProvider: () -> SocketFactory?,
    private val note: (ProbeAttempt) -> Unit,
    private val onPhase: (String) -> Unit = {}
) {

    data class RtspResult(
        val reachable: Boolean,
        val describeOk: Boolean,
        val okPath: String? = null,
        val okSdp: String? = null
    )

    suspend fun probe(
        ip: String,
        port: Int = 554,
        paths: List<String> = DEFAULT_PATHS
    ): RtspResult = withContext(Dispatchers.IO) {
        onPhase("provo il video RTSP su $ip:$port…")
        var cseq = 1
        var reachable = false

        // OPTIONS once: tells us the server banner and the methods it allows.
        runCatching {
            openSocket(ip, port).use { socket ->
                reachable = true
                val out = socket.getOutputStream()
                val input = BufferedInputStream(socket.getInputStream())
                val req = "OPTIONS rtsp://$ip:$port/ RTSP/1.0\r\nCSeq: $cseq\r\n$UA\r\n\r\n"
                val started = System.nanoTime()
                send(out, req)
                val resp = readMessage(input)
                record(ip, "OPTIONS", "rtsp://$ip:$port/", resp, started)
            }
        }.onFailure { e ->
            recordException(ip, "OPTIONS", "rtsp://$ip:$port/", e)
        }
        cseq++

        var describeOk = false
        var okPath: String? = null
        var okSdp: String? = null

        for (path in paths) {
            if (describeOk) break
            val normalized = if (path.startsWith("/")) path else "/$path"
            val url = "rtsp://$ip:$port$normalized"
            onPhase("RTSP DESCRIBE $normalized…")
            val started = System.nanoTime()
            runCatching {
                openSocket(ip, port).use { socket ->
                    reachable = true
                    val out = socket.getOutputStream()
                    val input = BufferedInputStream(socket.getInputStream())
                    val req = "DESCRIBE $url RTSP/1.0\r\nCSeq: $cseq\r\nAccept: application/sdp\r\n$UA\r\n\r\n"
                    send(out, req)
                    val resp = readMessage(input, wantBody = true)
                    record(ip, "DESCRIBE", url, resp, started)
                    if (resp.statusCode == 200) {
                        describeOk = true
                        okPath = url
                        okSdp = resp.body
                    }
                }
            }.onFailure { e ->
                recordException(ip, "DESCRIBE", url, e)
            }
            cseq++
        }
        RtspResult(reachable, describeOk, okPath, okSdp)
    }

    /**
     * Sonda completa della diretta (0.1.9), solo per la diagnostica:
     * OPTIONS → DESCRIBE (SDP intero) → SETUP via TCP interleaved + PLAY
     * (conta i byte '$' ricevuti) → SETUP via UDP + PLAY (conta i
     * pacchetti RTP che arrivano su una DatagramSocket). Ogni passo finisce
     * nel testo restituito, con riga di stato e intestazioni rilevanti.
     */
    suspend fun liveProbe(ip: String, port: Int = 554, path: String = "/livestream/12"): String =
        withContext(Dispatchers.IO) {
            val log = StringBuilder()
            fun line(t: String) { log.append(t).append('\n') }
            val url = "rtsp://$ip:$port$path"
            line("Sonda RTSP diretta: $url")
            var sdp: String? = null
            var base = url
            var cseq = 1
            // OPTIONS + DESCRIBE sulla stessa connessione
            runCatching {
                openSocket(ip, port).use { s ->
                    val out = s.getOutputStream(); val inp = BufferedInputStream(s.getInputStream())
                    send(out, "OPTIONS $url RTSP/1.0\r\nCSeq: ${cseq++}\r\n$UA\r\n\r\n")
                    val o = readMessage(inp)
                    line("OPTIONS → ${o.statusLine.ifBlank { "nessuna risposta" }}; Public: ${o.headers["public"] ?: "—"}; Server: ${o.headers["server"] ?: "—"}")
                    send(out, "DESCRIBE $url RTSP/1.0\r\nCSeq: ${cseq++}\r\nAccept: application/sdp\r\n$UA\r\n\r\n")
                    val d = readMessage(inp, wantBody = true, maxBody = 8_000)
                    line("DESCRIBE → ${d.statusLine.ifBlank { "nessuna risposta" }}; Content-Base: ${d.headers["content-base"] ?: "—"}")
                    sdp = d.body
                    d.headers["content-base"]?.let { base = it }
                }
            }.onFailure { line("OPTIONS/DESCRIBE: ${ConnectionErrors.formatException(it)}") }
            val sdpText = sdp
            if (sdpText == null) {
                line("Nessun SDP: mi fermo qui.")
                return@withContext log.toString()
            }
            line("SDP completo:")
            sdpText.lines().forEach { if (it.isNotBlank()) line("  " + it.trim()) }
            val video = RtspSdp.firstVideo(sdpText)
            line("Video: codec ${video?.codec ?: "?"}, control ${video?.control ?: "?"}")
            val track = RtspSdp.trackUrl(base, url, video?.control)
            line("URL traccia per SETUP: $track")

            // SETUP via TCP interleaved + PLAY
            runCatching {
                openSocket(ip, port).use { s ->
                    s.soTimeout = 4_000
                    val out = s.getOutputStream(); val inp = BufferedInputStream(s.getInputStream())
                    send(out, "SETUP $track RTSP/1.0\r\nCSeq: ${cseq++}\r\nTransport: RTP/AVP/TCP;unicast;interleaved=0-1\r\n$UA\r\n\r\n")
                    val r = readMessage(inp)
                    line("SETUP TCP → ${r.statusLine.ifBlank { "nessuna risposta" }}; Transport: ${r.headers["transport"] ?: "—"}; Session: ${r.headers["session"] ?: "—"}")
                    val session = r.headers["session"]?.substringBefore(';')?.trim()
                    if (r.statusCode == 200 && session != null) {
                        send(out, "PLAY $url RTSP/1.0\r\nCSeq: ${cseq++}\r\nSession: $session\r\nRange: npt=0.000-\r\n$UA\r\n\r\n")
                        val pl = readMessage(inp)
                        line("PLAY TCP → ${pl.statusLine.ifBlank { "nessuna risposta" }}")
                        var bytes = 0; var dollars = 0
                        val buf = ByteArray(4096)
                        val end = System.currentTimeMillis() + 2_500
                        try {
                            while (System.currentTimeMillis() < end) {
                                val n = inp.read(buf); if (n <= 0) break
                                bytes += n; for (i in 0 until n) if (buf[i] == '$'.code.toByte()) dollars++
                                if (bytes > 200_000) break
                            }
                        } catch (_: Exception) {}
                        line("Dati TCP ricevuti in 2,5 s: $bytes byte (marcatori '$': $dollars)")
                        runCatching { send(out, "TEARDOWN $url RTSP/1.0\r\nCSeq: ${cseq++}\r\nSession: $session\r\n$UA\r\n\r\n") }
                    }
                }
            }.onFailure { line("SETUP/PLAY TCP: ${ConnectionErrors.formatException(it)}") }

            // SETUP via UDP + PLAY
            runCatching {
                val rtp = java.net.DatagramSocket(0)
                rtp.soTimeout = 500
                rtp.use { ds ->
                    val cp = ds.localPort
                    openSocket(ip, port).use { s ->
                        val out = s.getOutputStream(); val inp = BufferedInputStream(s.getInputStream())
                        send(out, "SETUP $track RTSP/1.0\r\nCSeq: ${cseq++}\r\nTransport: RTP/AVP;unicast;client_port=$cp-${cp + 1}\r\n$UA\r\n\r\n")
                        val r = readMessage(inp)
                        line("SETUP UDP (porta $cp) → ${r.statusLine.ifBlank { "nessuna risposta" }}; Transport: ${r.headers["transport"] ?: "—"}; Session: ${r.headers["session"] ?: "—"}")
                        val session = r.headers["session"]?.substringBefore(';')?.trim()
                        if (r.statusCode == 200 && session != null) {
                            send(out, "PLAY $url RTSP/1.0\r\nCSeq: ${cseq++}\r\nSession: $session\r\nRange: npt=0.000-\r\n$UA\r\n\r\n")
                            val pl = readMessage(inp)
                            line("PLAY UDP → ${pl.statusLine.ifBlank { "nessuna risposta" }}")
                            var packets = 0; var bytes = 0
                            val pkt = java.net.DatagramPacket(ByteArray(2048), 2048)
                            val end = System.currentTimeMillis() + 2_500
                            while (System.currentTimeMillis() < end) {
                                try { ds.receive(pkt); packets++; bytes += pkt.length } catch (_: java.net.SocketTimeoutException) {}
                            }
                            line("Pacchetti RTP UDP ricevuti in 2,5 s: $packets ($bytes byte)")
                            runCatching { send(out, "TEARDOWN $url RTSP/1.0\r\nCSeq: ${cseq++}\r\nSession: $session\r\n$UA\r\n\r\n") }
                        }
                    }
                }
            }.onFailure { line("SETUP/PLAY UDP: ${ConnectionErrors.formatException(it)}") }
            log.toString()
        }

    private fun openSocket(ip: String, port: Int): Socket {
        val factory = socketFactoryProvider()
        val socket = factory?.createSocket() ?: Socket()
        socket.connect(InetSocketAddress(ip, port), CONNECT_MS)
        socket.soTimeout = READ_MS
        return socket
    }

    private fun send(out: OutputStream, text: String) {
        out.write(text.toByteArray(Charsets.US_ASCII))
        out.flush()
    }

    /**
     * Reads one RTSP response: the status line, headers, and (when asked and
     * a Content-Length is present) up to [MAX_SDP] bytes of the SDP body.
     */
    private fun readMessage(input: BufferedInputStream, wantBody: Boolean = false, maxBody: Int = MAX_SDP): RtspResponse {
        val headerText = StringBuilder()
        var last4 = 0
        // Read until CRLFCRLF (end of headers).
        while (true) {
            val b = input.read()
            if (b == -1) break
            headerText.append(b.toChar())
            last4 = ((last4 shl 8) or b) and 0xFFFFFFFF.toInt()
            if (last4 == 0x0D0A0D0A) break
            if (headerText.length > 8_192) break
        }
        val lines = headerText.toString().split("\r\n")
        val statusLine = lines.firstOrNull()?.trim().orEmpty()
        val statusCode = Regex("""RTSP/1\.0\s+(\d{3})""").find(statusLine)?.groupValues?.get(1)?.toIntOrNull()
        val headers = linkedMapOf<String, String>()
        for (line in lines.drop(1)) {
            val idx = line.indexOf(':')
            if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
        }
        var body: String? = null
        if (wantBody) {
            val len = headers["content-length"]?.toIntOrNull()
            if (len != null && len > 0) {
                val cap = minOf(len, maxBody)
                val buf = ByteArray(cap)
                var read = 0
                try {
                    while (read < cap) {
                        val n = input.read(buf, read, cap - read)
                        if (n <= 0) break
                        read += n
                    }
                } catch (_: Exception) {
                }
                body = String(buf, 0, read, Charsets.UTF_8)
            }
        }
        return RtspResponse(statusLine, statusCode, headers, body)
    }

    private fun record(ip: String, method: String, url: String, resp: RtspResponse, startedNanos: Long) {
        val elapsed = (System.nanoTime() - startedNanos) / 1_000_000L
        val parts = mutableListOf<String>()
        parts += if (resp.statusLine.isBlank()) "nessuna riga di stato" else resp.statusLine
        RELEVANT.forEach { h -> resp.headers[h]?.let { parts += "$h: $it" } }
        resp.body?.let { parts += "SDP (${it.length} caratteri): " + it.replace("\r", " ").replace("\n", " ").trim().take(MAX_SDP) }
        val kind = when {
            resp.statusCode == null -> ErrorKind.OTHER
            resp.statusCode == 200 -> null
            resp.statusCode == 401 || resp.statusCode == 403 -> ErrorKind.PERMISSION
            else -> ErrorKind.HTTP
        }
        note(
            ProbeAttempt(
                ip = ip,
                url = url,
                bind = "RTSP socketFactory",
                outcome = parts.joinToString(" | "),
                kind = kind,
                method = "RTSP $method",
                network = null,
                durationMs = elapsed,
                atMillis = System.currentTimeMillis()
            )
        )
    }

    private fun recordException(ip: String, method: String, url: String, e: Throwable) {
        note(
            ProbeAttempt(
                ip = ip,
                url = url,
                bind = "RTSP socketFactory",
                outcome = ConnectionErrors.formatException(e),
                kind = ConnectionErrors.classify(e),
                method = "RTSP $method",
                atMillis = System.currentTimeMillis()
            )
        )
    }

    private data class RtspResponse(
        val statusLine: String,
        val statusCode: Int?,
        val headers: Map<String, String>,
        val body: String?
    )

    companion object {
        private const val CONNECT_MS = 3_000
        private const val READ_MS = 5_000
        private const val MAX_SDP = 1_500
        private const val UA = "User-Agent: 70maiLibera"

        private val RELEVANT = listOf("server", "public", "www-authenticate", "content-base", "content-type", "content-length")

        /** Paths used by 70mai and common HiSilicon/Novatek dashcam firmwares. */
        val DEFAULT_PATHS: List<String> = listOf(
            "/livestream/12",   // 70mai main (decompiled official app)
            "/livestream/13",   // 70mai sub
            "/livestream/11",
            "/liveRTSP/av4",    // 70mai Pro / M300 (geo-chen)
            "/",
            "/live",
            "/stream",
            "/main",
            "/sub",
            "/ch0",
            "/cam1/h264",
            "/h264",
            "/media/stream1"
        )
    }
}
