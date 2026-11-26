package it.liberafvg.dashcam70mai.util

enum class ErrorKind {
    TIMEOUT,
    CONNECTION_REFUSED,
    NO_ROUTE,
    CLEARTEXT,
    PERMISSION,
    HTTP,
    OTHER
}

object ConnectionErrors {

    fun classify(throwable: Throwable): ErrorKind {
        val chain = generateSequence(throwable) { it.cause }
            .joinToString(" | ") { "${it.javaClass.simpleName}: ${it.message.orEmpty()}" }
        return classify(chain)
    }

    fun classify(raw: String): ErrorKind {
        val text = raw.lowercase()
        return when {
            isPermission(text) -> ErrorKind.PERMISSION
            isCleartext(text) -> ErrorKind.CLEARTEXT
            isTimeout(text) -> ErrorKind.TIMEOUT
            isRefused(text) -> ErrorKind.CONNECTION_REFUSED
            isNoRoute(text) -> ErrorKind.NO_ROUTE
            isHttp(text) -> ErrorKind.HTTP
            else -> ErrorKind.OTHER
        }
    }

    fun formatException(throwable: Throwable): String {
        val parts = generateSequence(throwable) { it.cause }
            .map { e ->
                val cls = e.javaClass.name
                val msg = e.message?.trim().orEmpty()
                if (msg.isEmpty()) cls else "$cls: $msg"
            }
            .toList()
        return parts.joinToString(" caused by ")
    }

    fun snippet(body: String?, maxChars: Int = 300): String {
        if (body.isNullOrBlank()) return ""
        val collapsed = body.replace(Regex("\\s+"), " ").trim()
        return if (collapsed.length <= maxChars) collapsed
        else collapsed.take(maxChars) + "…"
    }

    private fun isPermission(text: String): Boolean {
        if (text.contains("cleartext")) return false
        return text.contains("eperm") ||
            text.contains("network is blocked") ||
            text.contains("socket failed: eperm") ||
            text.contains("operation not permitted") ||
            text.contains("access_network") ||
            text.contains("network permission")
    }

    private fun isCleartext(text: String): Boolean =
        text.contains("cleartext") || text.contains("cleartexttraffispermitted") ||
            text.contains("err_cleartext")

    private fun isTimeout(text: String): Boolean =
        text.contains("timeout") ||
            text.contains("timed out") ||
            text.contains("etimedout") ||
            text.contains("failed to connect") && text.contains("after")

    private fun isRefused(text: String): Boolean =
        text.contains("connection refused") || text.contains("econnrefused")

    private fun isNoRoute(text: String): Boolean =
        text.contains("no route to host") ||
            text.contains("network is unreachable") ||
            text.contains("enetunreach") ||
            text.contains("ehostunreach") ||
            text.contains("enonet") ||
            text.contains("failed to connect") && !text.contains("after")

    private fun isHttp(text: String): Boolean =
        Regex("""\bhttp(?: status)?(?: code)?[: ]+\d{3}\b""").containsMatchIn(text) ||
            text.contains("http 4") || text.contains("http 5")
}
