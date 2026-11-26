package it.liberafvg.dashcam70mai.net

import com.github.trunone.mai70protocol.http.HttpTransport
import it.liberafvg.dashcam70mai.util.ConnectionErrors
import it.liberafvg.dashcam70mai.util.ErrorKind
import it.liberafvg.dashcam70mai.util.ProbeAttempt
import it.liberafvg.dashcam70mai.util.ResultCodes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * HTTP transport that talks to the dashcam only through the bound Wi-Fi
 * network. It never falls back to the default client, which would often
 * send the request over mobile data.
 *
 * Every attempt (HTTP and TCP) is recorded with URL, network, outcome and
 * timing, and published as a flow so the diagnostics update live.
 *
 * Timeouts are short on purpose: the 0.1.1 probe used the download client
 * (5-minute read timeout), so a camera that accepts the TCP connection but
 * never answers `GET /` kept the app waiting for minutes and nothing was
 * logged in the meantime.
 */
class CameraHttpTransport(
    private val cameraNetwork: CameraNetwork
) : HttpTransport {

    private val _attempts = MutableStateFlow<List<ProbeAttempt>>(emptyList())
    val attemptsFlow: StateFlow<List<ProbeAttempt>> = _attempts.asStateFlow()
    val attempts: List<ProbeAttempt> get() = _attempts.value

    fun clearAttempts() {
        droppedAttempts = 0
        _attempts.value = emptyList()
    }

    /** Short timeouts for CGI calls; the camera answers these in well under a second. */
    private val cgiTimeouts = Timeouts(connectMs = 8_000, readMs = 15_000)
    private val streamTimeouts = Timeouts(connectMs = 10_000, readMs = 300_000)
    val probeTimeouts = Timeouts(connectMs = 4_000, readMs = 5_000)

    override suspend fun get(url: String): String? = withContext(Dispatchers.IO) {
        request(url, method = "GET", asStream = false, timeouts = cgiTimeouts).body
    }

    override suspend fun openStream(url: String): InputStream? = withContext(Dispatchers.IO) {
        request(url, method = "GET", asStream = true, timeouts = streamTimeouts).stream
    }

    override suspend fun probe(url: String): Pair<Long, String?>? = withContext(Dispatchers.IO) {
        val head = request(url, method = "HEAD", asStream = false, timeouts = cgiTimeouts)
        if (head.success) {
            return@withContext Pair(head.contentLength, head.lastModified)
        }
        val range = request(
            url,
            method = "GET",
            asStream = false,
            timeouts = cgiTimeouts,
            extraHeaders = mapOf("Range" to "bytes=0-0"),
            discardBody = true
        )
        if (range.success || range.httpCode == 416) {
            val contentRange = range.contentRange
            val size = if (contentRange != null && contentRange.contains("/")) {
                contentRange.substringAfter("/").toLongOrNull() ?: 0L
            } else {
                range.contentLength
            }
            return@withContext Pair(size, range.lastModified)
        }
        null
    }

    /**
     * Plain TCP connect to [ip]:[port] through the camera Wi-Fi.
     * Answers "is something listening there, on this network?".
     */
    suspend fun tcpProbe(ip: String, port: Int = 80, timeoutMs: Int = 3_000): Boolean =
        withContext(Dispatchers.IO) {
            val network = cameraNetwork.network()
            val via = if (network != null) "TCP socketFactory" else "TCP senza binding"
            val target = "tcp://$ip:$port"
            val started = System.nanoTime()
            var socket: Socket? = null
            try {
                socket = network?.socketFactory?.createSocket() ?: Socket()
                val address = CameraNetwork.LiteralDns.lookup(ip).first()
                socket.connect(InetSocketAddress(address, port), timeoutMs)
                val local = socket.localAddress?.hostAddress
                record(ip, target, "CONNECT", via, network, "connesso (locale $local)", null, started)
                true
            } catch (e: Throwable) {
                record(ip, target, "CONNECT", via, network, ConnectionErrors.formatException(e), ConnectionErrors.classify(e), started)
                false
            } finally {
                try {
                    socket?.close()
                } catch (_: Exception) {
                }
            }
        }

    /** One GET for the pairing flow: HTTP code (null = no answer) and raw body. */
    suspend fun exchange(url: String, readTimeoutMs: Int = 15_000): Pair<Int?, String?> = withContext(Dispatchers.IO) {
        val r = request(url, method = "GET", asStream = false, timeouts = Timeouts(8_000, readTimeoutMs), rawBody = true)
        Pair(r.httpCode, r.body)
    }

    /** Short unauthenticated GET; returns the HTTP code, or null without a response. */
    suspend fun probeHttp(url: String): Int? = withContext(Dispatchers.IO) {
        request(url, method = "GET", asStream = false, timeouts = probeTimeouts).httpCode
    }

    private fun request(
        url: String,
        method: String,
        asStream: Boolean,
        timeouts: Timeouts,
        extraHeaders: Map<String, String> = emptyMap(),
        discardBody: Boolean = false,
        rawBody: Boolean = false
    ): RequestResult {
        val client = cameraNetwork.okHttp()
        val network = cameraNetwork.network()
        if (client == null && network == null) {
            record(hostOf(url), url, method, "nessun binding", null, "Nessuna rete Wi-Fi associata: richiesta non inviata", ErrorKind.NO_ROUTE, System.nanoTime())
            return RequestResult()
        }

        if (client != null) {
            val outcome = requestWithOkHttp(client, network, url, method, asStream, timeouts, extraHeaders, discardBody)
            // An HTTP answer (even 4xx/5xx) means the camera was reached:
            // repeating it on another path only doubles the wait.
            if (outcome.httpCode != null || network == null) return outcome.withRaw(rawBody)
        }
        return requestWithOpenConnection(network!!, url, method, asStream, timeouts, extraHeaders, discardBody).withRaw(rawBody)
    }

    private fun requestWithOkHttp(
        client: OkHttpClient,
        network: android.net.Network?,
        url: String,
        method: String,
        asStream: Boolean,
        timeouts: Timeouts,
        extraHeaders: Map<String, String>,
        discardBody: Boolean
    ): RequestResult {
        val via = "okhttp+socketFactory"
        val host = hostOf(url)
        val started = System.nanoTime()
        return try {
            val active = client.newBuilder()
                .connectTimeout(timeouts.connectMs.toLong(), TimeUnit.MILLISECONDS)
                .readTimeout(timeouts.readMs.toLong(), TimeUnit.MILLISECONDS)
                .retryOnConnectionFailure(false)
                .build()
            val builder = Request.Builder()
                .url(url)
                .method(method, null)
            APP_HEADERS.forEach { (k, v) -> builder.header(k, v) }
            extraHeaders.forEach { (k, v) -> builder.header(k, v) }
            val response = active.newCall(builder.build()).execute()
            val code = response.code
            val ok = response.isSuccessful
            if (!asStream || !ok) {
                response.use {
                    val body = if (discardBody) null else try { it.body?.string() } catch (_: Exception) { null }
                    val kind = if (ok || code == 416) null else ErrorKind.HTTP
                        record(host, url, method, via, network, describeResponse(code, it.message, body, discardBody) { name -> it.header(name) }, kind, started)
                    RequestResult(
                        success = ok,
                        body = if (ok) body else null,
                        rawBody = body,
                        httpCode = code,
                        contentLength = it.header("Content-Length")?.toLongOrNull() ?: 0L,
                        lastModified = it.header("Last-Modified"),
                        contentRange = it.header("Content-Range")
                    )
                }
            } else {
                val body = response.body
                if (body == null) {
                    response.close()
                    record(host, url, method, via, network, "HTTP $code senza corpo", ErrorKind.HTTP, started)
                    RequestResult(httpCode = code)
                } else {
                    record(host, url, method, via, network, "HTTP $code ${response.message} (stream)", null, started)
                    RequestResult(success = true, stream = body.byteStream(), httpCode = code)
                }
            }
        } catch (e: Throwable) {
            record(host, url, method, via, network, ConnectionErrors.formatException(e), ConnectionErrors.classify(e), started)
            RequestResult()
        }
    }

    private fun requestWithOpenConnection(
        network: android.net.Network,
        url: String,
        method: String,
        asStream: Boolean,
        timeouts: Timeouts,
        extraHeaders: Map<String, String>,
        discardBody: Boolean
    ): RequestResult {
        val via = "network.openConnection"
        val host = hostOf(url)
        val started = System.nanoTime()
        return try {
            val conn = network.openConnection(URL(url)) as HttpURLConnection
            conn.connectTimeout = timeouts.connectMs
            conn.readTimeout = timeouts.readMs
            conn.requestMethod = method
            APP_HEADERS.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            extraHeaders.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            conn.instanceFollowRedirects = false
            conn.connect()
            val code = conn.responseCode
            val ok = code in 200..299
            if (!asStream || !ok) {
                val stream = if (ok) conn.inputStream else conn.errorStream
                val body = if (discardBody) null else try { stream?.bufferedReader()?.readText() } catch (_: Exception) { null }
                val result = RequestResult(
                    success = ok,
                    body = if (ok) body else null,
                    rawBody = body,
                    httpCode = code,
                    contentLength = conn.contentLengthLong.coerceAtLeast(0L),
                    lastModified = conn.getHeaderField("Last-Modified"),
                    contentRange = conn.getHeaderField("Content-Range")
                )
                val message = conn.responseMessage
                val described = describeResponse(code, message, body, discardBody) { name -> conn.getHeaderField(name) }
                conn.disconnect()
                record(host, url, method, via, network, described, if (ok || code == 416) null else ErrorKind.HTTP, started)
                result
            } else {
                record(host, url, method, via, network, "HTTP $code ${conn.responseMessage} (stream)", null, started)
                RequestResult(success = true, stream = conn.inputStream, httpCode = code)
            }
        } catch (e: Throwable) {
            record(host, url, method, via, network, ConnectionErrors.formatException(e), ConnectionErrors.classify(e), started)
            RequestResult()
        }
    }

    /**
     * "HTTP 200 OK | corpo vuoto (Content-Length: 0, …)" or
     * "HTTP 200 OK | corpo: {…} | ResultCode -6677: …". The body is always
     * reported, also when empty, with the headers that help tell why.
     */
    private fun describeResponse(
        code: Int,
        message: String?,
        body: String?,
        discarded: Boolean,
        header: (String) -> String?
    ): String {
        val head = "HTTP $code ${message.orEmpty()}".trimEnd()
        val headers = RELEVANT_HEADERS.mapNotNull { name -> header(name)?.let { "$name: $it" } }
        val headerText = if (headers.isEmpty()) "nessuna intestazione utile" else headers.joinToString(", ")
        if (discarded) return "$head | corpo non letto ($headerText)"
        if (body.isNullOrEmpty()) return "$head | corpo vuoto ($headerText)"
        val snippet = ConnectionErrors.snippet(body)
        val meaning = ResultCodes.describe(body)?.let { " | $it" }.orEmpty()
        return "$head | corpo (${body.length} caratteri): $snippet$meaning ($headerText)"
    }

    private fun hostOf(url: String): String = try {
        URL(url).host
    } catch (_: Exception) {
        url
    }

    /** Adds an externally built entry (e.g. an exception escaping the client). */
    fun note(attempt: ProbeAttempt) {
        append(attempt)
    }

    private fun record(
        ip: String,
        url: String,
        method: String,
        via: String,
        network: android.net.Network?,
        outcome: String,
        kind: ErrorKind?,
        startedNanos: Long
    ) {
        val elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000L
        append(
            ProbeAttempt(
                ip = ip,
                url = url,
                bind = via,
                outcome = outcome,
                kind = kind,
                method = method,
                network = cameraNetwork.describe(network),
                durationMs = elapsedMs,
                atMillis = System.currentTimeMillis()
            )
        )
    }

    /** Entries dropped from the middle of a very long log (pairing polls). */
    @Volatile
    var droppedAttempts: Int = 0
        private set

    private fun append(attempt: ProbeAttempt) {
        _attempts.update { current ->
            val next = current + attempt
            if (next.size > MAX_ATTEMPTS) {
                droppedAttempts += 1
                // Keep the first probes (most telling) and the latest calls.
                next.take(KEEP_FIRST) + next.drop(KEEP_FIRST + 1)
            } else next
        }
    }

    data class Timeouts(val connectMs: Int, val readMs: Int)

    private data class RequestResult(
        val success: Boolean = false,
        val body: String? = null,
        val rawBody: String? = null,
        val stream: InputStream? = null,
        val httpCode: Int? = null,
        val contentLength: Long = 0L,
        val lastModified: String? = null,
        val contentRange: String? = null
    ) {
        fun withRaw(raw: Boolean): RequestResult = if (raw) copy(body = rawBody) else this
    }

    companion object {
        const val MAX_ATTEMPTS = 150

        /**
         * Headers sent by the official 70mai Android app (Volley), as seen
         * in a public packet capture of the pairing on an A500S:
         * https://github.com/XuZhen86/70MaiM300Toolbox/issues/1
         */
        val APP_HEADERS: Map<String, String> = linkedMapOf(
            "_os_" to "Android",
            "_ver_" to "3.5.4",
            "_product_" to "70mai",
            "User-Agent" to "volley/0"
        )

        private val RELEVANT_HEADERS = listOf(
            "Content-Length", "Content-Type", "Transfer-Encoding", "Server", "Connection"
        )
        private const val KEEP_FIRST = 40
    }
}
