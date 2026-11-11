package kz.optibuy.shared.ratelimit;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * The address of the client as a rate-limit subject.
 * <p>
 * The connection's own address is the client unless it belongs to a trusted proxy
 * ({@code optibuy.rate-limit.trusted-proxies}). Only then is {@code X-Forwarded-For} read, from the right: each
 * trusted hop is skipped, and the first address that is not a trusted proxy is the client. Everything left of it
 * was written by the client and is never believed. A malformed entry ends the walk at the nearest address already
 * known, never at something the client wrote. {@code X-Real-IP} and {@code Forwarded} are ignored.
 * <p>
 * IPv6 clients are grouped by their {@code /64}: one subscriber usually gets a whole {@code /64}, and per-address
 * counting would let them rotate addresses without end.
 * <p>
 * Tomcat's {@code RemoteIpValve} is deliberately not used ({@code server.forward-headers-strategy: none}): its
 * default list of internal proxies trusts every private network, and it would also rewrite the scheme and the
 * {@code Secure} cookie decision for the whole application.
 */
@Component
public class ClientAddress {

    static final String FORWARDED_FOR = "X-Forwarded-For";
    /** More hops than any real path has; the rest of a longer header is not read. */
    static final int MAX_HOPS = 20;

    private final List<AddressBlock> trustedProxies;

    @Autowired
    ClientAddress(RateLimitProperties properties) {
        this(properties.trustedProxies());
    }

    ClientAddress(List<String> trustedProxies) {
        this.trustedProxies = trustedProxies.stream().map(AddressBlock::parse).toList();
    }

    /** The subject text for the client of this request, for example {@code 203.0.113.7} or {@code 2001:db8:1:2::/64}. */
    public String of(HttpServletRequest request) {
        return subject(resolve(request.getRemoteAddr(), Collections.list(request.getHeaders(FORWARDED_FOR))));
    }

    /**
     * @return the client address, or empty if not even the connection's address is a literal (cannot happen with
     *         Tomcat, but then all such requests share one subject rather than escape the limit)
     */
    Optional<InetAddress> resolve(String remoteAddress, List<String> forwardedFor) {
        Optional<InetAddress> nearest = AddressBlock.literal(remoteAddress);
        if (nearest.isEmpty() || !trusted(nearest.get())) {
            return nearest;
        }
        List<String> hops = new ArrayList<>();
        for (String header : forwardedFor) {
            for (String hop : header.split(",", -1)) {
                hops.add(hop);
            }
        }
        int examined = 0;
        for (int i = hops.size() - 1; i >= 0 && examined < MAX_HOPS; i--, examined++) {
            Optional<InetAddress> hop = AddressBlock.literal(hops.get(i));
            if (hop.isEmpty()) {
                return nearest;
            }
            nearest = hop;
            if (!trusted(hop.get())) {
                return nearest;
            }
        }
        return nearest;
    }

    static String subject(Optional<InetAddress> address) {
        if (address.isEmpty()) {
            return "unknown";
        }
        InetAddress client = address.get();
        if (!AddressBlock.isIpv6(client)) {
            return client.getHostAddress();
        }
        byte[] bytes = client.getAddress();
        StringBuilder prefix = new StringBuilder();
        for (int i = 0; i < 8; i += 2) {
            prefix.append(Integer.toHexString((bytes[i] & 0xFF) << 8 | bytes[i + 1] & 0xFF)).append(':');
        }
        return prefix.append(":/64").toString();
    }

    private boolean trusted(InetAddress address) {
        for (AddressBlock block : trustedProxies) {
            if (block.contains(address)) {
                return true;
            }
        }
        return false;
    }
}
