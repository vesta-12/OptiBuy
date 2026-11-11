package kz.optibuy.shared.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/** A missing or out-of-range setting stops the start instead of turning a limit off. */
class RateLimitPropertiesTests {

    static final String SECRET = "test-only-rate-limit-secret-0123456789abcdef";
    private static final RateLimitProperties.Cleanup CLEANUP = new RateLimitProperties.Cleanup(false, Duration.ofMinutes(15), 1000);
    private static final RateLimitProperties.Policy POLICY = new RateLimitProperties.Policy(10, Duration.ofMinutes(15));

    private static RateLimitProperties properties(String secret, List<String> proxies, Duration lockTimeout,
            Map<String, RateLimitProperties.Policy> policies) {
        return new RateLimitProperties(secret, proxies, lockTimeout, policies, CLEANUP);
    }

    @Test
    void theSecretIsRequiredAndLongEnough() {
        assertThatThrownBy(() -> properties(null, List.of(), Duration.ofSeconds(2), Map.of()))
                .hasMessageContaining("RATE_LIMIT_SECRET");
        assertThatThrownBy(() -> properties("  ", List.of(), Duration.ofSeconds(2), Map.of()))
                .hasMessageContaining("RATE_LIMIT_SECRET");
        assertThatThrownBy(() -> properties("x".repeat(31), List.of(), Duration.ofSeconds(2), Map.of()))
                .hasMessageContaining("32 bytes");
        assertThat(properties("x".repeat(32), List.of(), Duration.ofSeconds(2), Map.of()).secret()).hasSize(32);
    }

    @Test
    void theSecretNeverReachesToString() {
        assertThat(properties(SECRET, List.of(), Duration.ofSeconds(2), Map.of()).toString()).doesNotContain(SECRET).contains("***");
    }

    @Test
    void trustedProxiesAreParsedAndBlanksDropped() {
        assertThat(properties(SECRET, List.of(" 172.30.0.10 ", "", "10.0.0.0/8"), Duration.ofSeconds(2), Map.of()).trustedProxies())
                .containsExactly("172.30.0.10", "10.0.0.0/8");
        assertThat(properties(SECRET, null, Duration.ofSeconds(2), Map.of()).trustedProxies()).isEmpty();
        assertThatThrownBy(() -> properties(SECRET, List.of("*"), Duration.ofSeconds(2), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void lockTimeoutIsBounded() {
        assertThatThrownBy(() -> properties(SECRET, List.of(), Duration.ZERO, Map.of())).hasMessageContaining("lock-timeout");
        assertThatThrownBy(() -> properties(SECRET, List.of(), Duration.ofSeconds(11), Map.of())).hasMessageContaining("lock-timeout");
        assertThatThrownBy(() -> properties(SECRET, List.of(), null, Map.of())).isInstanceOf(NullPointerException.class);
    }

    @Test
    void policyNamesAreCheckedBecauseTheDatabaseChecksThemToo() {
        assertThatThrownBy(() -> properties(SECRET, List.of(), Duration.ofSeconds(2), Map.of("Auth Login", POLICY)))
                .hasMessageContaining("bad policy name");
        assertThatThrownBy(() -> properties(SECRET, List.of(), Duration.ofSeconds(2), Map.of("a".repeat(65), POLICY)))
                .hasMessageContaining("bad policy name");
        assertThat(properties(SECRET, List.of(), Duration.ofSeconds(2), Map.of("auth-login-ip", POLICY)).policies())
                .containsKey("auth-login-ip");
    }

    @Test
    void limitsAndWindowsAreBounded() {
        assertThatThrownBy(() -> new RateLimitProperties.Policy(0, Duration.ofMinutes(1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RateLimitProperties.Policy(1_000_001, Duration.ofMinutes(1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RateLimitProperties.Policy(1, Duration.ofMillis(999))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RateLimitProperties.Policy(1, Duration.ofDays(1).plusMillis(1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RateLimitProperties.Policy(1, Duration.ofSeconds(1).plusNanos(1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RateLimitProperties.Policy(1, null)).isInstanceOf(NullPointerException.class);
        assertThat(new RateLimitProperties.Policy(1_000_000, Duration.ofDays(1)).limit()).isEqualTo(1_000_000);
    }

    @Test
    void cleanupIsBounded() {
        assertThatThrownBy(() -> new RateLimitProperties.Cleanup(true, Duration.ofMillis(999), 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RateLimitProperties.Cleanup(true, Duration.ofMinutes(1), 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RateLimitProperties.Cleanup(true, Duration.ofMinutes(1), 10_001)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theApplicationDefaultsBindAndAMissingSecretStopsTheStart() {
        ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Bind.class)
                .withPropertyValues("optibuy.rate-limit.lock-timeout=PT2S", "optibuy.rate-limit.cleanup.interval=PT15M",
                        "optibuy.rate-limit.cleanup.batch-size=1000",
                        "optibuy.rate-limit.policies.auth-login-ip.limit=50", "optibuy.rate-limit.policies.auth-login-ip.window=PT15M");
        runner.run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues("optibuy.rate-limit.secret=" + SECRET).run(context -> {
            assertThat(context).hasNotFailed();
            RateLimitProperties bound = context.getBean(RateLimitProperties.class);
            assertThat(bound.policies().get("auth-login-ip")).isEqualTo(new RateLimitProperties.Policy(50, Duration.ofMinutes(15)));
        });
        runner.withPropertyValues("optibuy.rate-limit.secret=" + SECRET, "optibuy.rate-limit.policies.auth-login-ip.limit=0")
                .run(context -> assertThat(context).hasFailed());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(RateLimitProperties.class)
    static class Bind {
    }
}
