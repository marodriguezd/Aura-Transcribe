package com.marodriguezd.auratranscribe;

import java.util.Locale;

/**
 * Decides whether a post-processing base URL points at the user's own
 * local network. Android 17 (API 37) blocks connections to LAN addresses
 * unless the app holds {@code ACCESS_LOCAL_NETWORK}, a runtime permission;
 * loopback is exempt, and public endpoints never need it. Pure string
 * inspection — no DNS resolution, so it is safe on any thread and in JVM
 * tests. Only literal IP hosts and {@code .local} (mDNS) names classify;
 * any other host name is treated as public, because resolving it just to
 * decide would itself be a network operation.
 */
final class LanEndpointPolicy {

    /** First API level that gates LAN connections behind the permission. */
    static final int LOCAL_NETWORK_PERMISSION_API = 37;

    private LanEndpointPolicy() {
    }

    static boolean isLocalNetworkUrl(String url) {
        String host = hostOf(url);
        if (host.isEmpty() || isLoopbackHost(host)) return false;
        if (host.endsWith(".local")) return true;
        int[] ipv4 = parseIpv4(host);
        if (ipv4 != null) return isPrivateIpv4(ipv4);
        if (host.indexOf(':') >= 0) return isPrivateIpv6(host);
        return false;
    }

    static boolean isLoopbackHost(String host) {
        if (host == null) return false;
        String normalized = host.trim().toLowerCase(Locale.ROOT);
        if (normalized.equals("localhost") || normalized.endsWith(".localhost")) {
            return true;
        }
        int[] ipv4 = parseIpv4(normalized);
        if (ipv4 != null) return ipv4[0] == 127;
        return normalized.equals("::1") || normalized.equals("0:0:0:0:0:0:0:1");
    }

    /** Extracts the lower-cased host from a URL-ish string, without DNS. */
    static String hostOf(String url) {
        if (url == null) return "";
        String rest = url.trim();
        int schemeEnd = rest.indexOf("://");
        if (schemeEnd >= 0) rest = rest.substring(schemeEnd + 3);
        int end = rest.length();
        for (int i = 0; i < rest.length(); i++) {
            char c = rest.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                end = i;
                break;
            }
        }
        rest = rest.substring(0, end);
        int at = rest.lastIndexOf('@');
        if (at >= 0) rest = rest.substring(at + 1);
        if (rest.startsWith("[")) {
            int close = rest.indexOf(']');
            return close > 0 ? rest.substring(1, close).toLowerCase(Locale.ROOT) : "";
        }
        int colon = rest.indexOf(':');
        if (colon >= 0) rest = rest.substring(0, colon);
        return rest.toLowerCase(Locale.ROOT);
    }

    private static boolean isPrivateIpv4(int[] octets) {
        if (octets[0] == 10) return true;
        if (octets[0] == 172 && octets[1] >= 16 && octets[1] <= 31) return true;
        if (octets[0] == 192 && octets[1] == 168) return true;
        // Link-local (169.254.0.0/16): ad-hoc and directly attached networks.
        return octets[0] == 169 && octets[1] == 254;
    }

    private static boolean isPrivateIpv6(String host) {
        int dot = host.lastIndexOf('.');
        if (dot >= 0) {
            // IPv4-mapped/embedded form, e.g. ::ffff:192.168.0.10.
            int[] embedded = parseIpv4(host.substring(host.lastIndexOf(':') + 1));
            return embedded != null && isPrivateIpv4(embedded);
        }
        int colon = host.indexOf(':');
        String first = colon >= 0 ? host.substring(0, colon) : host;
        if (first.isEmpty()) return false; // "::…" — unspecified/loopback range.
        final int hextet;
        try {
            hextet = Integer.parseInt(first, 16);
        } catch (NumberFormatException e) {
            return false;
        }
        if ((hextet & 0xfe00) == 0xfc00) return true; // fc00::/7 unique local.
        return (hextet & 0xffc0) == 0xfe80; // fe80::/10 link-local.
    }

    /** Parses a dotted-quad into 4 octets, or null when not an IPv4 literal. */
    private static int[] parseIpv4(String host) {
        String[] parts = host.split("\\.", -1);
        if (parts.length != 4) return null;
        int[] octets = new int[4];
        for (int i = 0; i < 4; i++) {
            String part = parts[i];
            if (part.isEmpty() || part.length() > 3) return null;
            for (int j = 0; j < part.length(); j++) {
                if (!Character.isDigit(part.charAt(j))) return null;
            }
            int value = Integer.parseInt(part);
            if (value > 255) return null;
            octets[i] = value;
        }
        return octets;
    }
}
