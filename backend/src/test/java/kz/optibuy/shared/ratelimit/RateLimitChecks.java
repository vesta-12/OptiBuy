package kz.optibuy.shared.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import org.springframework.mock.web.MockHttpServletRequest;

/**
 * The checks the rate limit tests rely on, kept apart so that {@link RateLimitEffectivenessTests} can show each of
 * them failing against a deliberately broken implementation. A check that passes against the broken one would
 * prove nothing.
 */
final class RateLimitChecks {

    private RateLimitChecks() {
    }

    /** The first {@code limit} requests pass, the next ones do not. */
    static void boundary(BooleanSupplier request, int limit) {
        for (int i = 1; i <= limit; i++) {
            assertThat(request.getAsBoolean()).as("request %d of %d", i, limit).isTrue();
        }
        assertThat(request.getAsBoolean()).as("request %d over a limit of %d", limit + 1, limit).isFalse();
        assertThat(request.getAsBoolean()).as("request %d over a limit of %d", limit + 2, limit).isFalse();
    }

    /** Of the concurrent requests exactly as many passed as there were free places. */
    static void admittedExactly(int admitted, int freePlaces) {
        assertThat(admitted).as("requests admitted for %d free places", freePlaces).isEqualTo(freePlaces);
    }

    /**
     * {@code Retry-After} is whole non-negative seconds (RFC 9110), never shorter than what is left of the window
     * after the request and never longer than the window.
     */
    static void retryAfter(String header, long windowSeconds, long remainingMillisAfterTheRequest) {
        assertThat(header).as("Retry-After").isNotNull().matches("\\d{1,10}");
        long seconds = Long.parseLong(header);
        assertThat(seconds).as("Retry-After").isLessThanOrEqualTo(windowSeconds)
                .isGreaterThanOrEqualTo(Math.max(0, Math.floorDiv(remainingMillisAfterTheRequest, 1000)));
        // the rest of the window shrinks after the answer, so a value rounded up always covers it; one rounded down
        // falls short unless more than a second passed in between
        assertThat(seconds * 1000).as("Retry-After must not promise an earlier retry")
                .isGreaterThanOrEqualTo(remainingMillisAfterTheRequest);
    }

    /**
     * Whatever a client writes into forwarding headers, it cannot pick its subject: directly connected it is its
     * connection's address, behind the trusted proxy {@code 172.30.0.10} it is the address the proxy saw.
     */
    static void forwardingHeadersCannotBeForged(Function<MockHttpServletRequest, String> resolver) {
        assertThat(resolver.apply(request("203.0.113.7", "198.51.100.1"))).isEqualTo("203.0.113.7");
        assertThat(resolver.apply(request("203.0.113.7", "198.51.100.2"))).isEqualTo("203.0.113.7");
        assertThat(resolver.apply(request("203.0.113.7", "172.30.0.10"))).isEqualTo("203.0.113.7");
        assertThat(resolver.apply(request("172.30.0.10", "6.6.6.6, 198.51.100.1"))).isEqualTo("198.51.100.1");
        assertThat(resolver.apply(request("172.30.0.10", "7.7.7.7, 198.51.100.1"))).isEqualTo("198.51.100.1");
    }

    /** A refused request leaves the protected operation unrun. */
    static void refusedRequestDoesNotRun(AtomicInteger operationRuns, BooleanSupplier request) {
        int before = operationRuns.get();
        assertThat(request.getAsBoolean()).as("the request is refused").isFalse();
        assertThat(operationRuns.get()).as("runs of the protected operation").isEqualTo(before);
    }

    private static MockHttpServletRequest request(String remote, String forwardedFor) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(remote);
        request.addHeader(ClientAddress.FORWARDED_FOR, forwardedFor);
        request.addHeader("X-Real-IP", "6.6.6.6");
        return request;
    }
}
