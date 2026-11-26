package it.liberafvg.dashcam70mai.util

/**
 * IPv4 helpers and camera address candidates.
 *
 * Known addresses come only from the upstream library / its sample
 * (default 192.168.0.1, plus 192.168.1.1, 192.168.43.1 and 10.0.0.1
 * listed in the sample network_security_config). 192.168.169.1 is not
 * documented there and is not included.
 */
object CameraIps {

    const val DEFAULT = "192.168.0.1"

    val KNOWN: List<String> = listOf(
        "192.168.0.1",
        "192.168.1.1",
        "192.168.43.1",
        "10.0.0.1"
    )

    private val IPV4 = Regex(
        """^(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)\.(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)\.(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)\.(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)$"""
    )

    fun isIpv4(value: String): Boolean = IPV4.matches(value.trim())

    fun normalize(value: String?): String? {
        val trimmed = value?.trim().orEmpty()
        return trimmed.takeIf { isIpv4(it) }
    }

    fun subnetPrefix(ipv4: String): String? {
        val parts = ipv4.trim().split('.')
        if (parts.size != 4) return null
        return parts.take(3).joinToString(".") + "."
    }

    /**
     * Manual override first, then the detected gateway, then known
     * addresses on the same subnet, then the remaining documented IPs.
     */
    fun candidates(
        manual: String? = null,
        gateway: String? = null,
        phoneIpv4: String? = null,
        known: List<String> = KNOWN
    ): List<String> {
        val out = LinkedHashSet<String>()
        normalize(manual)?.let { out.add(it) }
        normalize(gateway)?.let { out.add(it) }
        val prefix = normalize(gateway)?.let { subnetPrefix(it) }
            ?: normalize(phoneIpv4)?.let { subnetPrefix(it) }
        if (prefix != null) {
            known.filter { it.startsWith(prefix) }.forEach { out.add(it) }
        }
        known.forEach { out.add(it) }
        return out.toList()
    }
}
