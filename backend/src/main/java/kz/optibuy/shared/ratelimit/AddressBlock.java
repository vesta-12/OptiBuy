package kz.optibuy.shared.ratelimit;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * An address or a CIDR block ({@code 10.0.0.0/8}, {@code 172.30.0.10}, {@code fd00::/8}), and the strict parsing of
 * address literals shared with {@link ClientAddress}. Parsing never asks DNS.
 */
record AddressBlock(InetAddress network, int prefixLength) {

    /** Only the plain dotted form: {@code InetAddress.ofLiteral} would also take {@code "1"} or {@code "1.2"}. */
    private static final Pattern IPV4 = Pattern.compile("^\\d{1,3}(\\.\\d{1,3}){3}$");
    /** Hex digits, colons and an optional trailing dotted IPv4 part; no zone, no brackets, no port. */
    private static final Pattern IPV6 = Pattern.compile("^[0-9A-Fa-f:]*:[0-9A-Fa-f:.]*$");

    static AddressBlock parse(String text) {
        String value = text.strip();
        int slash = value.indexOf('/');
        InetAddress address = literal(slash < 0 ? value : value.substring(0, slash))
                .orElseThrow(() -> new IllegalArgumentException("Not an IP address or CIDR block: '" + text + "'"));
        int bits = address.getAddress().length * 8;
        int prefix = bits;
        if (slash >= 0) {
            String length = value.substring(slash + 1);
            if (!length.matches("\\d{1,3}") || Integer.parseInt(length) > bits) {
                throw new IllegalArgumentException("Bad prefix length in '" + text + "'");
            }
            prefix = Integer.parseInt(length);
        }
        return new AddressBlock(address, prefix);
    }

    /**
     * A strictly written IPv4 or IPv6 literal. An IPv4-mapped IPv6 address comes back as IPv4, so one client is
     * one subject whichever way the socket reports it.
     */
    static Optional<InetAddress> literal(String text) {
        if (text == null) {
            return Optional.empty();
        }
        String value = text.strip();
        if (value.isEmpty() || value.length() > 45) {
            return Optional.empty();
        }
        try {
            if (IPV4.matcher(value).matches()) {
                return Optional.of(Inet4Address.ofLiteral(value));
            }
            if (IPV6.matcher(value).matches()) {
                return Optional.of(InetAddress.ofLiteral(value));
            }
        } catch (IllegalArgumentException e) {
            // not a literal
        }
        return Optional.empty();
    }

    boolean contains(InetAddress address) {
        byte[] candidate = address.getAddress();
        byte[] own = network.getAddress();
        if (candidate.length != own.length) {
            return false;
        }
        int full = prefixLength / 8;
        for (int i = 0; i < full; i++) {
            if (candidate[i] != own[i]) {
                return false;
            }
        }
        int rest = prefixLength % 8;
        if (rest == 0) {
            return true;
        }
        int mask = 0xFF << (8 - rest) & 0xFF;
        return (candidate[full] & mask) == (own[full] & mask);
    }

    static boolean isIpv6(InetAddress address) {
        return address instanceof Inet6Address;
    }
}
