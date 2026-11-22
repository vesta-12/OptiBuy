package kz.optibuy.sourcing.service.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import kz.optibuy.sourcing.service.source.UrlGuard.BlockedUrlException;

/** The SSRF guard of D-36: what may never be fetched, whatever the page or the search hit asks for. */
class UrlGuardTests {

    /** A resolver that must not be asked: a literal address is judged without a lookup. */
    private final UrlGuard literalsOnly = new UrlGuard(host -> {
        throw new AssertionError("a literal address must not be resolved: " + host);
    });

    @ParameterizedTest
    @ValueSource(strings = {
        "http://127.0.0.1/", "http://127.255.255.254/", "http://10.0.0.1/", "http://10.255.255.255/", "http://172.16.0.1/",
        "http://172.31.255.255/", "http://192.168.0.1/", "http://169.254.169.254/latest/meta-data/", "http://100.64.0.1/",
        "http://100.127.255.255/", "http://0.0.0.0/", "http://0.1.2.3/", "http://224.0.0.1/", "http://239.255.255.250/",
        "http://255.255.255.255/", "http://240.0.0.1/", "http://192.0.2.1/", "http://198.18.0.1/", "http://203.0.113.5/",
        "https://[::1]/", "http://[::]/", "http://[::ffff:127.0.0.1]/", "http://[::ffff:10.0.0.1]/", "http://[::ffff:7f00:1]/",
        "http://[fd00::1]/", "http://[fc00::1]/", "http://[fe80::1]/", "http://[ff02::1]/", "http://[::127.0.0.1]/",
        "http://[64:ff9b::7f00:1]/", "http://[2002:7f00:1::]/", "http://[2001:db8::1]/"})
    void aLiteralAddressThatIsNotPublicIsRefused(String url) {
        assertThatThrownBy(() -> literalsOnly.check(URI.create(url))).isInstanceOf(BlockedUrlException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://2130706433/", "http://0x7f000001/", "http://0177.0.0.1/", "http://127.1/", "http://017700000001/",
        "http://0x7f.0.0.1/", "http://1.1.1.256/", "http://08.8.8.8/"})
    void aHostThatIsANumberInAnyOtherFormIsRefusedWithoutAskingTheResolver(String url) {
        assertThatThrownBy(() -> literalsOnly.check(URI.create(url))).isInstanceOf(BlockedUrlException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://localhost/", "http://LOCALHOST/", "http://localhost./", "http://api.localhost/", "http://printer.local/",
        "http://db.internal/", "http://host.localdomain/"})
    void localNamesAreRefused(String url) {
        assertThatThrownBy(() -> literalsOnly.check(URI.create(url))).isInstanceOf(BlockedUrlException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ftp://example.com/", "file:///etc/passwd", "gopher://example.com/", "jar:http://example.com/!/", "data:text/html,x"})
    void onlyHttpAndHttpsAreFetched(String url) {
        assertThatThrownBy(() -> new UrlGuard(host -> new InetAddress[] {address("93.184.216.34")}).check(URI.create(url)))
                .isInstanceOf(BlockedUrlException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://example.com:8080/", "https://example.com:22/", "http://example.com:81/", "https://example.com:8443/"})
    void onlyPorts80And443Are(String url) {
        assertThatThrownBy(() -> new UrlGuard(host -> new InetAddress[] {address("93.184.216.34")}).check(URI.create(url)))
                .isInstanceOf(BlockedUrlException.class);
    }

    @Test
    void userInfoIsRefused() {
        assertThatThrownBy(() -> new UrlGuard(host -> new InetAddress[] {address("93.184.216.34")}).check(URI.create("http://good.example.com@evil.example/")))
                .isInstanceOf(BlockedUrlException.class);
    }

    @Test
    void aPublicNameIsAllowedAndTheCallerGetsTheAddressToConnectTo() throws Exception {
        UrlGuard guard = new UrlGuard(host -> new InetAddress[] {address("93.184.216.34"), address("93.184.216.35")});

        UrlGuard.Target target = guard.check(URI.create("https://shop.example.kz/catalog?x=1"));

        assertThat(target.address().getHostAddress()).isEqualTo("93.184.216.34");
        assertThat(target.port()).isEqualTo(443);
        assertThat(target.https()).isTrue();
        assertThat(target.host()).isEqualTo("shop.example.kz");
        assertThat(guard.check(URI.create("http://shop.example.kz:80/")).port()).isEqualTo(80);
    }

    @Test
    void aNameWithOneNonPublicAddressAmongPublicOnesIsRefused() {
        UrlGuard guard = new UrlGuard(host -> new InetAddress[] {address("93.184.216.34"), address("10.0.0.5")});

        assertThatThrownBy(() -> guard.check(URI.create("http://rebind.example.com/"))).isInstanceOf(BlockedUrlException.class);
    }

    @Test
    void aNameThatPointsToAPrivateAddressIsRefused() {
        UrlGuard guard = new UrlGuard(host -> new InetAddress[] {address("192.168.1.10")});

        assertThatThrownBy(() -> guard.check(URI.create("http://intranet.example.com/"))).isInstanceOf(BlockedUrlException.class);
    }

    @Test
    void anUnknownNameIsRefused() {
        UrlGuard guard = new UrlGuard(host -> {
            throw new UnknownHostException(host);
        });

        assertThatThrownBy(() -> guard.check(URI.create("http://nowhere.example/"))).isInstanceOf(BlockedUrlException.class);
    }

    @Test
    void aPublicLiteralIsAllowed() throws Exception {
        assertThat(literalsOnly.check(URI.create("http://93.184.216.34/")).address().getHostAddress()).isEqualTo("93.184.216.34");
        assertThat(literalsOnly.check(URI.create("https://[2606:2800:220:1::1]/")).address()).isNotNull();
    }

    @Test
    void theErrorTextNeverRepeatsTheUrl() {
        assertThatThrownBy(() -> literalsOnly.check(URI.create("http://10.1.2.3/secret?key=abc")))
                .hasMessageNotContaining("10.1.2.3").hasMessageNotContaining("secret");
    }

    private static InetAddress address(String literal) throws UnknownHostException {
        return InetAddress.getByName(literal);
    }
}
