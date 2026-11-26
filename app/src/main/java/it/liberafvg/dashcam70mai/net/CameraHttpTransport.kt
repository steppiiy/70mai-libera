package it.liberafvg.dashcam70mai.net

import com.github.trunone.mai70protocol.http.HttpTransport
import it.liberafvg.dashcam70mai.util.ConnectionErrors
import it.liberafvg.dashcam70mai.util.ErrorKind
import it.liberafvg.dashcam70mai.util.ProbeAttempt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList

/**
 * HTTP transport that talks to the dashcam only through the bound Wi-Fi
 * network. It never falls back to the default client, which would often
 * send the request over mobile data.
 */
class CameraHttpTransport(
    private val cameraNetwork: CameraNetwork
) : HttpTransport {

    val attempts: MutableList<ProbeAttempt> = CopyOnWriteArrayList()

    fun clearAttempts() {
        attempts.clear()
    }

    override suspend fun get(url: String): String? = withContext(Dispatchers.IO) {
        val result = request(url, method = "GET", asStream = false)
        result.body
    }

    override suspend fun openStream(url: String): InputStream? = withContext(Dispatchers.IO) {
        request(url, method = "GET", asStream = true).stream
    }

    override suspend fun probe(url: String): Pair<Long, String?>? = withContext(Dispatchers.IO) {
        val head = request(url, method = "HEAD", asStream = false)
        if (head.success) {
            return@withContext Pair(head.contentLength, head.lastModified)
        }
        val rangeClient = cameraNetwork.okHttp()
        val network = cameraNetwork.network()
        if (rangeClient != null) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "70mai")
                    .header("Range", "bytes=0-0")
                    .build()
                rangeClient.newCall(request).execute().use { response ->
                    record(
                        url,
                        "okhttp+socketFactory",
                        "HTTP ${response.code} ${response.message}",
                        kind = if (response.isSuccessful || response.code == 416) null else ErrorKind.HTTP
                    )
                    if (response.isSuccessful || response.code == 416) {
                        val contentRange = response.header("Content-Range")
                        val size = if (contentRange != null && contentRange.contains("/")) {
                            contentRange.substringAfter("/").toLongOrNull() ?: 0L
                        } else {
                            response.header("Content-Length")?.toLongOrNull() ?: 0L
                        }
                        return@withContext Pair(size, response.header("Last-Modified"))
                    }
                }
            } catch (e: Exception) {
                record(url, "okhttp+socketFactory RANGE", ConnectionErrors.formatException(e), ConnectionErrors.classify(e))
            }
        }
        if (network != null) {
            try {
                val conn = network.openConnection(URL(url)) as HttpURLConnection
                conn.connectTimeout = 20_000
                conn.readTimeout = 20_000
                conn.setRequestProperty("User-Agent", "70mai")
                conn.setRequestProperty("Range", "bytes=0-0")
                conn.connect()
                try {
                    val code = conn.responseCode
                    record(url, "network.openConnection RANGE", "HTTP $code ${conn.responseMessage}", if (code in 200..299 || code == 416) null else ErrorKind.HTTP)
                    if (code in 200..299 || code == 416) {
                        val contentRange = conn.getHeaderField("Content-Range")
                        val size = if (contentRange != null && contentRange.contains("/")) {
                            contentRange.substringAfter("/").toLongOrNull() ?: 0L
                        } else {
                            conn.getHeaderField("Content-Length")?.toLongOrNull() ?: 0L
                        }
                        return@withContext Pair(size, conn.getHeaderField("Last-Modified"))
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                record(url, "network.openConnection RANGE", ConnectionErrors.formatException(e), ConnectionErrors.classify(e))
            }
        }
        null
    }

    /**
     * Probes a candidate camera IP with a short unauthenticated GET.
     * Any HTTP response means the host is reachable on the bound Wi-Fi.
     */
    suspend fun probeReachable(ip: String): Boolean = withContext(Dispatchers.IO) {
        val url = "http://$ip/"
        val result = request(url, method = "GET", asStream = false, connectTimeoutMs = 8_000)
        result.httpCode != null
    }

    suspend fun probeReachableCgi(ip: String): Boolean = withContext(Dispatchers.IO) {
        val url = "http://$ip/cgi-bin/BindByBanya.cgi"
        val result = request(url, method = "GET", asStream = false, connectTimeoutMs = 8_000)
        result.httpCode != null
    }

    private fun request(
        url: String,
        method: String,
        asStream: Boolean,
        connectTimeoutMs: Int? = null
    ): RequestResult {
        val client = cameraNetwork.okHttp()
        val network = cameraNetwork.network()
        if (client == null && network == null) {
            record(url, "nessun binding", "Nessuna rete Wi-Fi associata", ErrorKind.NO_ROUTE)
            return RequestResult()
        }

        if (client != null) {
            val outcome = requestWithOkHttp(client, url, method, asStream, connectTimeoutMs)
            if (outcome.success || outcome.stream != null) return outcome
        }
        if (network != null) {
            return requestWithOpenConnection(network, url, method, asStream, connectTimeoutMs)
        }
        return RequestResult()
    }

    private fun requestWithOkHttp(
        client: OkHttpClient,
        url: String,
        method: String,
        asStream: Boolean,
        connectTimeoutMs: Int?
    ): RequestResult {
        val active = if (connectTimeoutMs != null) {
            client.newBuilder().connectTimeout(connectTimeoutMs.toLong(), java.util.concurrent.TimeUnit.MILLISECONDS).build()
        } else client
        return try {
            val request = Request.Builder()
                .url(url)
                .method(method, null)
                .header("User-Agent", "70mai")
                .build()
            val response = active.newCall(request).execute()
            val code = response.code
            if (!asStream) {
                response.use {
                    val body = it.body?.string()
                    val ok = it.isSuccessful
                    val kind = if (ok) null else ErrorKind.HTTP
                    record(url, "okhttp+socketFactory", "HTTP $code ${it.message}${suffix(body)}", kind)
                    RequestResult(
                        success = ok,
                        body = if (ok) body else null,
                        httpCode = code,
                        contentLength = it.header("Content-Length")?.toLongOrNull() ?: 0L,
                        lastModified = it.header("Last-Modified")
                    )
                }
            } else {
                if (!response.isSuccessful || response.body == null) {
                    val body = try { response.body?.string() } catch (_: Exception) { null }
                    record(url, "okhttp+socketFactory", "HTTP $code ${response.message}${suffix(body)}", ErrorKind.HTTP)
                    response.close()
                    RequestResult(httpCode = code)
                } else {
                    record(url, "okhttp+socketFactory", "HTTP $code ${response.message} (stream)", null)
                    RequestResult(success = true, stream = response.body!!.byteStream(), httpCode = code)
                }
            }
        } catch (e: Exception) {
            record(url, "okhttp+socketFactory", ConnectionErrors.formatException(e), ConnectionErrors.classify(e))
            RequestResult()
        }
    }

    private fun requestWithOpenConnection(
        network: android.net.Network,
        url: String,
        method: String,
        asStream: Boolean,
        connectTimeoutMs: Int?
    ): RequestResult {
        return try {
            val conn = network.openConnection(URL(url)) as HttpURLConnection
            conn.connectTimeout = connectTimeoutMs ?: 20_000
            conn.readTimeout = if (asStream) 300_000 else 30_000
            conn.requestMethod = method
            conn.setRequestProperty("User-Agent", "70mai")
            conn.instanceFollowRedirects = false
            conn.connect()
            val code = conn.responseCode
            val ok = code in 200..299
            if (!asStream) {
                val stream = if (ok) conn.inputStream else conn.errorStream
                val body = try { stream?.bufferedReader()?.readText() } catch (_: Exception) { null }
                conn.disconnect()
                val kind = if (ok) null else ErrorKind.HTTP
                record(url, "network.openConnection", "HTTP $code ${conn.responseMessage}${suffix(body)}", kind)
                RequestResult(
                    success = ok,
                    body = if (ok) body else null,
                    httpCode = code,
                    contentLength = conn.contentLengthLong.coerceAtLeast(0L),
                    lastModified = conn.getHeaderField("Last-Modified")
                )
            } else if (!ok) {
                val body = try { conn.errorStream?.bufferedReader()?.readText() } catch (_: Exception) { null }
                record(url, "network.openConnection", "HTTP $code ${conn.responseMessage}${suffix(body)}", ErrorKind.HTTP)
                conn.disconnect()
                RequestResult(httpCode = code)
            } else {
                record(url, "network.openConnection", "HTTP $code ${conn.responseMessage} (stream)", null)
                RequestResult(success = true, stream = conn.inputStream, httpCode = code)
            }
        } catch (e: Exception) {
            record(url, "network.openConnection", ConnectionErrors.formatException(e), ConnectionErrors.classify(e))
            RequestResult()
        }
    }

    private fun suffix(body: String?): String {
        val snippet = ConnectionErrors.snippet(body)
        return if (snippet.isEmpty()) "" else " | $snippet"
    }

    private fun record(url: String, bind: String, outcome: String, kind: ErrorKind?) {
        val host = try {
            URL(url).host
        } catch (_: Exception) {
            url
        }
        attempts += ProbeAttempt(ip = host, url = url, bind = bind, outcome = outcome, kind = kind)
    }

    private data class RequestResult(
        val success: Boolean = false,
        val body: String? = null,
        val stream: InputStream? = null,
        val httpCode: Int? = null,
        val contentLength: Long = 0L,
        val lastModified: String? = null
    )
}
