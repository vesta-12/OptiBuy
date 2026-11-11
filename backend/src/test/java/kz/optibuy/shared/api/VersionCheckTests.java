package kz.optibuy.shared.api;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;

class VersionCheckTests {

    @Test
    void theSameVersionPasses() {
        assertThatCode(() -> VersionCheck.require(3, 3)).doesNotThrowAnyException();
        assertThatCode(() -> VersionCheck.require(0, 0)).doesNotThrowAnyException();
    }

    @ParameterizedTest(name = "client {0}, current {1}")
    @CsvSource({"3, 4", "0, 1", "5, 4", "-1, 0", "0, 9223372036854775807"})
    void anyDifferenceIsAConflict(long client, long current) {
        assertThatThrownBy(() -> VersionCheck.require(client, current))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    org.assertj.core.api.Assertions.assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    org.assertj.core.api.Assertions.assertThat(e.getCode()).isEqualTo("CONCURRENT_MODIFICATION");
                });
    }
}
