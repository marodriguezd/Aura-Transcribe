package com.marodriguezd.auratranscribe

import java.util.Locale

/**
 * Decides whether a post-processing base URL points at the user's own
 * local network. Android 17 (API 37) blocks connections to LAN addresses
 * unless the app holds `ACCESS_LOCAL_NETWORK`, a runtime permission;
 * loopback is exempt, and public endpoints never need it. Pure string
 * inspection — no DNS resolution, so it is safe on any thread and in JVM
 * tests. Only literal IP hosts and `.local` (mDNS) names classify; any
 * other host name is treated as public, because resolving it just to
 * decide would itself be a network operation.
 */
object LanEndpointPolicy {

    /** First API level that gates LAN connections behind the permission. */
    const val LOCAL_NETWORK_PERMISSION_API = 37

    @JvmStatic
    fun isLocalNetworkUrl(url: String?): Boolean {
        val host = hostOf(url)
        if (host.isEmpty() || isLoopbackHost(host)) return false
        if (host.endsWith(".local")) return true
        val ipv4 = parseIpv4(host)
        if (ipv4 != null) return isPrivateIpv4(ipv4)
        if (host.indexOf(':') >= 0) return isPrivateIpv6(host)
        return false
    }

    @JvmStatic
    fun isLoopbackHost(host: String?): Boolean {
        if (host == null) return false
        val normalized = host.trim().lowercase(Locale.ROOT)
        if (normalized == "localhost" || normalized.endsWith(".localhost")) {
            return true
        }
        val ipv4 = parseIpv4(normalized)
        if (ipv4 != null) return ipv4[0] == 127
        return normalized == "::1" || normalized == "0:0:0:0:0:0:0:1"
    }

    /** Extracts the lower-cased host from a URL-ish string, without DNS. */
    @JvmStatic
    fun hostOf(url: String?): String {
        if (url == null) return ""
        var rest = url.trim()
        val schemeEnd = rest.indexOf("://")
        if (schemeEnd >= 0) rest = rest.substring(schemeEnd + 3)
        var end = rest.length
        for (i in rest.indices) {
            val c = rest[i]
            if (c == '/' || c == '?' || c == '#') {
                end = i
                break
            }
        }
        rest = rest.substring(0, end)
        val at = rest.lastIndexOf('@')
        if (at >= 0) rest = rest.substring(at + 1)
        if (rest.startsWith("[")) {
            val close = rest.indexOf(']')
            return if (close > 0) rest.substring(1, close).lowercase(Locale.ROOT) else ""
        }
        val colon = rest.indexOf(':')
        if (colon >= 0) rest = rest.substring(0, colon)
        return rest.lowercase(Locale.ROOT)
    }

    private fun isPrivateIpv4(octets: IntArray): Boolean {
        if (octets[0] == 10) return true
        if (octets[0] == 172 && octets[1] >= 16 && octets[1] <= 31) return true
        if (octets[0] == 192 && octets[1] == 168) return true
        // Link-local (169.254.0.0/16): ad-hoc and directly attached networks.
        return octets[0] == 169 && octets[1] == 254
    }

    private fun isPrivateIpv6(host: String): Boolean {
        val dot = host.lastIndexOf('.')
        if (dot >= 0) {
            // IPv4-mapped/embedded form, e.g. ::ffff:192.168.0.10.
            val embedded = parseIpv4(host.substring(host.lastIndexOf(':') + 1))
            return embedded != null && isPrivateIpv4(embedded)
        }
        val colon = host.indexOf(':')
        val first = if (colon >= 0) host.substring(0, colon) else host
        if (first.isEmpty()) return false // "::…" — unspecified/loopback range.
        val hextet = try {
            first.toInt(16)
        } catch (e: NumberFormatException) {
            return false
        }
        if ((hextet and 0xfe00) == 0xfc00) return true // fc00::/7 unique local.
        return (hextet and 0xffc0) == 0xfe80 // fe80::/10 link-local.
    }

    /** Parses a dotted-quad into 4 octets, or null when not an IPv4 literal. */
    private fun parseIpv4(host: String): IntArray? {
        val parts = host.split("\\.".toRegex(), 0)
        if (parts.size != 4) return null
        val octets = IntArray(4)
        for (i in 0..3) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3) return null
            for (j in part.indices) {
                if (!Character.isDigit(part[j])) return null
            }
            val value = part.toInt()
            if (value > 255) return null
            octets[i] = value
        }
        return octets
    }
}
