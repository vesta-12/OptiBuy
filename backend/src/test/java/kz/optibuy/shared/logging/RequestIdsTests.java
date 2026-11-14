package kz.optibuy.shared.logging;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;

/** Which client-supplied request ids are taken as they are and which are replaced. */
class RequestIdsTests {

    static Stream<String> accepted() {
        return Stream.of("abc", "A.b_c-1", UUID.randomUUID().toString(), "x".repeat(64));
    }

    static Stream<String> rejected() {
        return Stream.of("x".repeat(65), "a b", "line\nbreak", "a\r\nX-Evil: 1", "ид", "a/b", "\"q\"");
    }

    @ParameterizedTest
    @MethodSource("accepted")
    void aPlainTokenIsTakenAsItIs(String id) {
        assertThat(RequestIds.acceptOrGenerate(id)).isEqualTo(id);
        assertThat(RequestIds.isValid(id)).isTrue();
    }

    @ParameterizedTest
    @MethodSource("rejected")
    void anythingElseIsReplacedByAFreshUuid(String id) {
        String first = RequestIds.acceptOrGenerate(id);
        String second = RequestIds.acceptOrGenerate(id);

        assertThat(UUID.fromString(first)).isNotNull();
        assertThat(UUID.fromString(second)).isNotNull();
        assertThat(first).isNotEqualTo(id).isNotEqualTo(second);
        assertThat(RequestIds.isValid(id)).isFalse();
    }

    @ParameterizedTest
    @NullAndEmptySource
    void missingOrEmptyGetsAFreshUuid(String id) {
        String first = RequestIds.acceptOrGenerate(id);
        String second = RequestIds.acceptOrGenerate(id);

        assertThat(UUID.fromString(first)).isNotNull();
        assertThat(first).isNotEqualTo(second);
        assertThat(RequestIds.isValid(id)).isFalse();
    }

    @Test
    void aGeneratedIdIsValid() {
        assertThat(RequestIds.isValid(RequestIds.acceptOrGenerate(null))).isTrue();
    }
}
