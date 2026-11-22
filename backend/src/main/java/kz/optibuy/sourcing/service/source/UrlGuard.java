package kz.optibuy.sourcing.service.source;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The guard against server-side request forgery ({@code SSRF}) for the pages of found suppliers. The address of a page is
 * chosen by whoever wrote the page or the search hit, so nothing about it is trusted:
 * <ul>
 *   <li>only {@code http} and {@code https}, only ports 80 and 443, no user info;</li>
 *   <li>a host that looks like a number in any other form than four plain decimal octets ({@code 2130706433},
 *       {@code 0x7f.1}, {@code 0177.0.0.1}) is refused outright, so the answer does not depend on how a resolver reads it;</li>
 *   <li>the name is resolved here, <em>every</em> address must be public, and the caller connects to the address chosen
 *       here ({@link Target#address()}), not to the name: there is no second resolution that could answer differently;</li>
 *   <li>public means not loopback, any-local, link-local, site-local (10/8, 172.16/12, 192.168/16), carrier-grade NAT
 *       (100.64/10), multicast, IPv6 unique local (fc00::/7), the other special ranges of IPv4 (0/8, 192.0.0/24, 198.18/15,
 *       documentation nets, 240/4) and IPv6 forms that carry an IPv4 address (mapped, compatible, NAT64, 6to4), which are
 *       judged by the address inside.</li>
 * </ul>
 */
public final class UrlGuard {

    /** Resolves a name; the tests replace it so that they need no network. */
    @FunctionalInterface
    public interface Resolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    /** A URL that passed the guard and the address to connect to. */
    public record Target(URI uri, String host, int port, boolean https, InetAddress address) {
    }

    /** The URL is not allowed. The text does not repeat it. */
    public static final class BlockedUrlException extends IOException {

        private static final long serialVersionUID = 1L;

        public BlockedUrlException(String reason) {
            super(reason);
        }
    }

    private static final Pattern DOTTED_QUAD = Pattern.compile("(?:0|[1-9]\\d{0,2})(?:\\.(?:0|[1-9]\\d{0,2})){3}");
    private static final Pattern LOOKS_NUMERIC = Pattern.compile("(?i)(?:0x[0-9a-f]*|\\d+)");

    private final Resolver resolver;

    public UrlGuard() {
        this(InetAddress::getAllByName);
    }

    public UrlGuard(Resolver resolver) {
        this.resolver = resolver;
    }

    /** @throws BlockedUrlException the URL may not be fetched */
    public Target check(URI uri) throws BlockedUrlException {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new BlockedUrlException("scheme not allowed");
        }
        if (uri.getRawUserInfo() != null) {
            throw new BlockedUrlException("user info not allowed");
        }
        boolean https = scheme.equals("https");
        int port = uri.getPort() == -1 ? (https ? 443 : 80) : uri.getPort();
        if (port != 80 && port != 443) {
            throw new BlockedUrlException("port not allowed");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new BlockedUrlException("no host");
        }
        InetAddress[] addresses = addressesOf(host);
        for (InetAddress address : addresses) {
            if (!isPublic(address)) {
                throw new BlockedUrlException("address not public");
            }
        }
        return new Target(uri, host, port, https, addresses[0]);
    }

    private InetAddress[] addressesOf(String rawHost) throws BlockedUrlException {
        String host = rawHost.toLowerCase(Locale.ROOT);
        if (host.startsWith("[") && host.endsWith("]")) {
            return new InetAddress[] {literalV6(host.substring(1, host.length() - 1))};
        }
        if (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        if (host.isEmpty() || host.equals("localhost") || host.endsWith(".localhost") || host.endsWith(".local")
                || host.endsWith(".internal") || host.endsWith(".localdomain") || host.endsWith(".lan")) {
            throw new BlockedUrlException("local name");
        }
        String lastLabel = host.substring(host.lastIndexOf('.') + 1);
        if (LOOKS_NUMERIC.matcher(lastLabel).matches()) {
            if (!DOTTED_QUAD.matcher(host).matches()) {
                throw new BlockedUrlException("numeric host");
            }
            return new InetAddress[] {literalV4(host)};
        }
        if (host.indexOf(':') >= 0) {
            throw new BlockedUrlException("bad host");
        }
        try {
            InetAddress[] found = resolver.resolve(host);
            if (found == null || found.length == 0) {
                throw new BlockedUrlException("no address");
            }
            return found;
        } catch (UnknownHostException e) {
            throw new BlockedUrlException("unknown host");
        }
    }

    private static InetAddress literalV4(String text) throws BlockedUrlException {
        String[] parts = text.split("\\.");
        byte[] bytes = new byte[4];
        for (int i = 0; i < 4; i++) {
            int octet = Integer.parseInt(parts[i]);
            if (octet > 255) {
                throw new BlockedUrlException("bad address");
            }
            bytes[i] = (byte) octet;
        }
        return byAddress(bytes);
    }

    private static InetAddress literalV6(String text) throws BlockedUrlException {
        if (text.indexOf('%') >= 0 || !text.matches("[0-9a-fA-F:.]+") || text.indexOf(':') < 0) {
            throw new BlockedUrlException("bad address");
        }
        try {
            // a literal with a colon is parsed by the JDK without any lookup
            return InetAddress.getByName(text);
        } catch (UnknownHostException e) {
            throw new BlockedUrlException("bad address");
        }
    }

    private static InetAddress byAddress(byte[] bytes) throws BlockedUrlException {
        try {
            return InetAddress.getByAddress(bytes);
        } catch (UnknownHostException e) {
            throw new BlockedUrlException("bad address");
        }
    }

    /** Whether the address is one the public internet may have; anything special is not. */
    public static boolean isPublic(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return false;
        }
        byte[] b = address.getAddress();
        if (address instanceof Inet4Address) {
            return publicV4(b[0] & 0xff, b[1] & 0xff, b[2] & 0xff);
        }
        if (address instanceof Inet6Address && b.length == 16) {
            return publicV6(b);
        }
        return false;
    }

    private static boolean publicV4(int a, int b, int c) {
        return !(a == 0 || a == 127 || a >= 224
                || a == 10
                || (a == 100 && b >= 64 && b <= 127)
                || (a == 169 && b == 254)
                || (a == 172 && b >= 16 && b <= 31)
                || (a == 192 && b == 168)
                || (a == 192 && b == 0 && (c == 0 || c == 2))
                || (a == 198 && (b == 18 || b == 19))
                || (a == 198 && b == 51 && c == 100)
                || (a == 203 && b == 0 && c == 113));
    }

    private static boolean publicV6(byte[] b) {
        int first = b[0] & 0xff;
        int second = b[1] & 0xff;
        if ((first & 0xfe) == 0xfc || first == 0xff || (first == 0xfe && (second & 0xc0) == 0x80)) {
            return false; // unique local, multicast, link-local
        }
        boolean zeros80 = true;
        for (int i = 0; i < 10; i++) {
            zeros80 &= b[i] == 0;
        }
        boolean mapped = zeros80 && (b[10] & 0xff) == 0xff && (b[11] & 0xff) == 0xff;
        boolean compatible = zeros80 && b[10] == 0 && b[11] == 0; // ::a.b.c.d, also :: and ::1
        if (mapped || compatible) {
            return publicV4(b[12] & 0xff, b[13] & 0xff, b[14] & 0xff) && !(b[12] == 0 && b[13] == 0 && b[14] == 0 && b[15] == 0);
        }
        // NAT64 64:ff9b::/96 carries an IPv4 address in the last four bytes
        if (first == 0x00 && second == 0x64 && (b[2] & 0xff) == 0xff && (b[3] & 0xff) == 0x9b) {
            return publicV4(b[12] & 0xff, b[13] & 0xff, b[14] & 0xff);
        }
        // 6to4 2002::/16 carries it in bytes 2..5
        if (first == 0x20 && second == 0x02) {
            return publicV4(b[2] & 0xff, b[3] & 0xff, b[4] & 0xff);
        }
        // documentation 2001:db8::/32
        return !(first == 0x20 && second == 0x01 && (b[2] & 0xff) == 0x0d && (b[3] & 0xff) == 0xb8);
    }
}
