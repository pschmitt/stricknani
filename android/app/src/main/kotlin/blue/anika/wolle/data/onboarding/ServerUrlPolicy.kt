package blue.anika.wolle.data.onboarding

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** How safe it is to talk to a server address; see [ServerUrlPolicy]. */
enum class ServerUrlSecurity {
    /** `https://`. */
    Secure,

    /** `http://` to this phone or a home network: allowed after an explicit warning. */
    LocalCleartext,

    /** `http://` to a host on the internet: refused. */
    PublicCleartext,

    /** Not an http(s) address. */
    Invalid,
}

/**
 * Plain `http://` is only meant for servers at home. The manifest cannot express IP ranges, so the
 * app permits cleartext traffic globally (a self-hosted server on a LAN address is a core use) and
 * this policy draws the line at connect time instead: loopback, private and link-local addresses,
 * single-label names and the usual home-network suffixes are "local"; everything else is public and
 * must use https.
 */
object ServerUrlPolicy {
    private val LOCAL_SUFFIXES =
        listOf(".local", ".lan", ".home.arpa", ".internal", ".localdomain", ".home", ".intranet")

    fun classify(url: String): ServerUrlSecurity {
        val parsed = url.trim().trimEnd('/').toHttpUrlOrNull() ?: return ServerUrlSecurity.Invalid
        return when {
            parsed.isHttps -> ServerUrlSecurity.Secure
            isLocalHost(parsed.host) -> ServerUrlSecurity.LocalCleartext
            else -> ServerUrlSecurity.PublicCleartext
        }
    }

    internal fun isLocalHost(rawHost: String): Boolean {
        val host = rawHost.lowercase().trimEnd('.')
        if (host == "localhost" || host == "10.0.2.2") return true
        if (host.contains(':')) return isLocalIpv6(host)
        ipv4(host)?.let { (a, b) ->
            return a == 10 ||
                a == 127 ||
                (a == 192 && b == 168) ||
                (a == 172 && b in 16..31) ||
                (a == 169 && b == 254) ||
                (a == 100 && b in 64..127)
        }
        if (!host.contains('.')) return true
        return LOCAL_SUFFIXES.any { host.endsWith(it) }
    }

    private fun ipv4(host: String): Pair<Int, Int>? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val numbers = parts.map { it.toIntOrNull() ?: return null }
        if (numbers.any { it !in 0..255 }) return null
        return numbers[0] to numbers[1]
    }

    private fun isLocalIpv6(host: String): Boolean =
        host == "::1" ||
            host.startsWith("fe8") ||
            host.startsWith("fe9") ||
            host.startsWith("fea") ||
            host.startsWith("feb") ||
            host.startsWith("fc") ||
            host.startsWith("fd")
}
