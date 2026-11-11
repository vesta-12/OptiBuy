package kz.optibuy.shared.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

/** The trust rules of {@link ClientAddress} and the strict parsing of {@link AddressBlock}; no Spring, no database. */
class ClientAddressTests {

    private static final ClientAddress NO_PROXY = new ClientAddress(List.of());
    /** The Nitro proxy of the stand, and a load balancer in front of it. */
    private static final ClientAddress BEHIND_PROXY = new ClientAddress(List.of("172.30.0.10", "10.0.0.0/8"));

    private static String client(ClientAddress resolver, String remote, String... forwardedFor) {
        return ClientAddress.subject(resolver.resolve(remote, List.of(forwardedFor)));
    }

    @Test
    void withoutTrustedProxiesTheHeaderIsNeverRead() {
        assertThat(client(NO_PROXY, "203.0.113.7", "198.51.100.1")).isEqualTo("203.0.113.7");
        assertThat(client(NO_PROXY, "203.0.113.7", "198.51.100.1, 172.30.0.10")).isEqualTo("203.0.113.7");
    }

    @Test
    void anUntrustedConnectionCannotNameAnotherClient() {
        // a client talking to the backend directly, pretending to be someone behind the proxy
        assertThat(client(BEHIND_PROXY, "203.0.113.7", "198.51.100.1")).isEqualTo("203.0.113.7");
    }

    @Test
    void theTrustedProxyNamesTheClient() {
        assertThat(client(BEHIND_PROXY, "172.30.0.10", "198.51.100.1")).isEqualTo("198.51.100.1");
    }

    @Test
    void whatTheClientWroteLeftOfTheTrustedHopIsIgnored() {
        // h3 would pass the client's own header on; the proxy replaces it, but a proxy that appends is handled too
        assertThat(client(BEHIND_PROXY, "172.30.0.10", "6.6.6.6, 7.7.7.7, 198.51.100.1")).isEqualTo("198.51.100.1");
    }

    @Test
    void trustedHopsAreSkippedFromTheRight() {
        assertThat(client(BEHIND_PROXY, "10.1.2.3", "6.6.6.6, 198.51.100.1, 172.30.0.10")).isEqualTo("198.51.100.1");
    }

    @Test
    void severalHeaderLinesAreOneList() {
        assertThat(BEHIND_PROXY.resolve("172.30.0.10", List.of("6.6.6.6", "198.51.100.1")).orElseThrow().getHostAddress())
                .isEqualTo("198.51.100.1");
    }

    @Test
    void aMissingOrEmptyHeaderLeavesTheProxyAsTheClient() {
        assertThat(client(BEHIND_PROXY, "172.30.0.10")).isEqualTo("172.30.0.10");
        assertThat(client(BEHIND_PROXY, "172.30.0.10", "")).isEqualTo("172.30.0.10");
    }

    @ParameterizedTest
    @ValueSource(strings = {"unknown", "1", "1.2.3", "999.1.1.1", "1.2.3.4:5678", "[2001:db8::1]", "2001:db8::1%eth0",
            "example.com", "1.2.3.4 5.6.7.8", "0x7f.0.0.1", "١.2.3.4"})
    void aMalformedHopStopsAtTheNearestKnownAddressNotAtWhatTheClientWrote(String malformed) {
        assertThat(client(BEHIND_PROXY, "172.30.0.10", "6.6.6.6, " + malformed)).isEqualTo("172.30.0.10");
        assertThat(client(BEHIND_PROXY, "10.0.0.1", "6.6.6.6, " + malformed + ", 172.30.0.10")).isEqualTo("172.30.0.10");
    }

    @Test
    void ifEveryHopIsTrustedTheFarthestIsTheClient() {
        assertThat(client(BEHIND_PROXY, "172.30.0.10", "10.0.0.5, 10.0.0.6")).isEqualTo("10.0.0.5");
    }

    @Test
    void onlyTheLastTwentyHopsAreRead() {
        String trustedHops = String.join(", ", Collections.nCopies(30, "10.0.0.9"));
        assertThat(client(BEHIND_PROXY, "172.30.0.10", "198.51.100.1, " + trustedHops)).isEqualTo("10.0.0.9");
    }

    @Test
    void ipv6ClientsAreCountedByTheirSlash64() {
        assertThat(client(NO_PROXY, "2001:db8:1:2:aaaa::1")).isEqualTo("2001:db8:1:2::/64");
        assertThat(client(NO_PROXY, "2001:db8:1:2:ffff:ffff:ffff:ffff")).isEqualTo("2001:db8:1:2::/64");
        assertThat(client(NO_PROXY, "2001:db8:1:3::1")).isEqualTo("2001:db8:1:3::/64");
        assertThat(client(BEHIND_PROXY, "172.30.0.10", "2001:DB8:1:2::7")).isEqualTo("2001:db8:1:2::/64");
    }

    @Test
    void anIpv4MappedAddressIsTheSameClientAsItsIpv4() {
        assertThat(client(NO_PROXY, "::ffff:203.0.113.7")).isEqualTo("203.0.113.7");
        assertThat(client(BEHIND_PROXY, "::ffff:172.30.0.10", "198.51.100.1")).isEqualTo("198.51.100.1");
    }

    @Test
    void aConnectionWithoutALiteralAddressIsOneSharedSubject() {
        assertThat(client(NO_PROXY, null)).isEqualTo("unknown");
        assertThat(client(NO_PROXY, "localhost")).isEqualTo("unknown");
    }

    @Test
    void readsTheServletRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("172.30.0.10");
        request.addHeader("X-Forwarded-For", "198.51.100.1");
        request.addHeader("X-Real-IP", "6.6.6.6");
        request.addHeader("Forwarded", "for=6.6.6.6");
        assertThat(BEHIND_PROXY.of(request)).isEqualTo("198.51.100.1");
        request.setRemoteAddr("203.0.113.7");
        assertThat(BEHIND_PROXY.of(request)).isEqualTo("203.0.113.7");
    }

    @Test
    void cidrBlocks() {
        assertThat(AddressBlock.parse("10.0.0.0/8").contains(AddressBlock.literal("10.255.1.1").orElseThrow())).isTrue();
        assertThat(AddressBlock.parse("10.0.0.0/8").contains(AddressBlock.literal("11.0.0.1").orElseThrow())).isFalse();
        assertThat(AddressBlock.parse("172.16.0.0/12").contains(AddressBlock.literal("172.31.255.255").orElseThrow())).isTrue();
        assertThat(AddressBlock.parse("172.16.0.0/12").contains(AddressBlock.literal("172.32.0.0").orElseThrow())).isFalse();
        assertThat(AddressBlock.parse("0.0.0.0/0").contains(AddressBlock.literal("8.8.8.8").orElseThrow())).isTrue();
        assertThat(AddressBlock.parse("fd00::/8").contains(AddressBlock.literal("fd12::1").orElseThrow())).isTrue();
        assertThat(AddressBlock.parse("fd00::/8").contains(AddressBlock.literal("10.0.0.1").orElseThrow())).isFalse();
        assertThat(AddressBlock.parse("172.30.0.10").contains(AddressBlock.literal("172.30.0.11").orElseThrow())).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "10.0.0.0/33", "::/129", "10.0.0.0/-1", "10.0.0.0/x", "proxy.local", "10.0.0/8"})
    void aBadTrustedProxyStopsTheStart(String block) {
        assertThatThrownBy(() -> new ClientAddress(List.of(block))).isInstanceOf(IllegalArgumentException.class);
    }
}
