package local.health;

import java.net.URI;
import java.util.Locale;

/**
 * Which server addresses the phone may use. https anywhere; plain http only to private network
 * addresses (home network, WireGuard, Tailscale), so the token never crosses the internet unencrypted.
 */
final class Addr {
    private Addr() {}

    /** The address without a trailing slash, or throws with a message for the person. */
    static String check(String url) {
        URI u;
        try {
            u = new URI(url.trim());
        } catch (Exception e) {
            throw new IllegalArgumentException("Not an address: " + url);
        }
        String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
        String host = u.getHost();
        if (host == null || !(scheme.equals("http") || scheme.equals("https")))
            throw new IllegalArgumentException("Not an http(s) address: " + url);
        if (u.getPath() != null && !u.getPath().isEmpty() && !u.getPath().equals("/"))
            throw new IllegalArgumentException("The address shouldn't have a path: " + url);
        if (scheme.equals("http") && !isPrivate(host))
            throw new IllegalArgumentException("Plain http is only for the home network; use https for " + host);
        String s = url.trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    static boolean isPrivate(String host) {
        String h = host.toLowerCase(Locale.ROOT);
        if (h.startsWith("[") && h.endsWith("]")) h = h.substring(1, h.length() - 1);
        if (h.equals("localhost") || h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".home.arpa")
                || h.endsWith(".internal")) return true;
        if (h.contains(":")) { // IPv6 literal: unique local fc00::/7, link-local fe80::/10, loopback
            return h.startsWith("fc") || h.startsWith("fd") || h.startsWith("fe8") || h.startsWith("fe9")
                    || h.startsWith("fea") || h.startsWith("feb") || h.equals("::1");
        }
        String[] p = h.split("\\.");
        if (p.length != 4) return false;
        int[] o = new int[4];
        for (int i = 0; i < 4; i++) {
            try {
                o[i] = Integer.parseInt(p[i]);
            } catch (NumberFormatException e) {
                return false;
            }
            if (o[i] < 0 || o[i] > 255) return false;
        }
        return o[0] == 10 || o[0] == 127
                || (o[0] == 172 && o[1] >= 16 && o[1] <= 31)
                || (o[0] == 192 && o[1] == 168)
                || (o[0] == 169 && o[1] == 254)
                || (o[0] == 100 && o[1] >= 64 && o[1] <= 127); // carrier-grade NAT: Tailscale
    }
}
