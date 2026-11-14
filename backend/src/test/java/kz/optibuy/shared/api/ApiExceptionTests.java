package kz.optibuy.shared.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

class ApiExceptionTests {

    // ---------------------------------------------------------------- factories

    static Stream<Arguments> factories() {
        return Stream.of(
                Arguments.of(ApiException.badRequest("SOME_CODE", "m"), HttpStatus.BAD_REQUEST, "SOME_CODE", "m"),
                Arguments.of(ApiException.unauthenticated(), HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Authentication is required"),
                Arguments.of(ApiException.invalidCredentials(), HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Invalid e-mail or password"),
                Arguments.of(ApiException.accessDenied(), HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Access is denied"),
                Arguments.of(ApiException.notFound("m"), HttpStatus.NOT_FOUND, "NOT_FOUND", "m"),
                Arguments.of(ApiException.conflict("SOME_CODE", "m"), HttpStatus.CONFLICT, "SOME_CODE", "m"),
                Arguments.of(ApiException.gone("SOME_CODE", "m"), HttpStatus.GONE, "SOME_CODE", "m"),
                Arguments.of(ApiException.idempotencyKeyReused(), HttpStatus.UNPROCESSABLE_CONTENT, "IDEMPOTENCY_KEY_REUSED",
                        "This Idempotency-Key was already used with a different request"),
                Arguments.of(ApiException.rateLimited(Duration.ofSeconds(1)), HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED",
                        "Too many requests. Try again later"));
    }

    @ParameterizedTest
    @MethodSource("factories")
    void factoriesSetStatusCodeAndMessage(ApiException exception, HttpStatus status, String code, String message) {
        assertThat(exception.getStatus()).isEqualTo(status);
        assertThat(exception.getCode()).isEqualTo(code);
        assertThat(exception.getMessage()).isEqualTo(message);
        assertThat(exception.getProperties()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(HttpStatus.class)
    void anyErrorStatusExcept500IsAcceptedAndNothingElse(HttpStatus status) {
        if (status.isError() && status != HttpStatus.INTERNAL_SERVER_ERROR) {
            assertThat(ApiException.of(status, "SOME_CODE", "m").getStatus()).isEqualTo(status);
        } else {
            assertThatIllegalArgumentException().isThrownBy(() -> ApiException.of(status, "SOME_CODE", "m"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "lower", "Mixed_Case", "WITH-DASH", "WITH SPACE", "9STARTS_WITH_DIGIT", "_LEADING"})
    void aCodeMustBeUpperSnake(String code) {
        assertThatIllegalArgumentException().isThrownBy(() -> ApiException.of(HttpStatus.CONFLICT, code, "m"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void aMessageMustNotBeBlank(String message) {
        assertThatIllegalArgumentException().isThrownBy(() -> ApiException.conflict("SOME_CODE", message));
    }

    @Test
    void nullsAreRefused() {
        assertThatThrownBy(() -> ApiException.of(null, "SOME_CODE", "m")).isInstanceOf(NullPointerException.class);
        assertThatIllegalArgumentException().isThrownBy(() -> ApiException.of(HttpStatus.CONFLICT, null, "m"));
        assertThatIllegalArgumentException().isThrownBy(() -> ApiException.of(HttpStatus.CONFLICT, "SOME_CODE", null));
        assertThatThrownBy(() -> ApiException.rateLimited(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void itHasNoStackTrace() {
        assertThat(ApiException.conflict("SOME_CODE", "m").withProperty("id", 1).getStackTrace()).isEmpty();
    }

    // ---------------------------------------------------------------- Retry-After

    @ParameterizedTest
    @CsvSource({"PT30S, 30", "PT0S, 0", "PT1.5S, 2", "PT0.001S, 1", "PT1H, 3600"})
    void retryAfterIsInWholeSecondsRoundedUp(Duration delay, String header) {
        assertThat(ApiException.rateLimited(delay).getHeaders()).containsEntry("Retry-After", header);
    }

    @Test
    void aNegativeDelayIsRefused() {
        assertThatIllegalArgumentException().isThrownBy(() -> ApiException.rateLimited(Duration.ofSeconds(-1)));
    }

    @Test
    void aDelayThatDoesNotFitIsRefusedInsteadOfWrappingAround() {
        assertThatThrownBy(() -> ApiException.rateLimited(Duration.ofSeconds(Long.MAX_VALUE, 1)))
                .isInstanceOf(ArithmeticException.class);
    }

    // ---------------------------------------------------------------- properties

    enum Missing {
        BRANCH, ITEMS;

        @Override
        public String toString() {
            return "shown to people as " + name();
        }
    }

    @Test
    void propertiesOfTheContractKeepTheirTypes() {
        UUID id = UUID.randomUUID();

        ApiException exception = ApiException.conflict("SOME_CODE", "m")
                .withProperty("attemptsLeft", 0)
                .withProperty("purchaseId", id)
                .withProperty("missing", List.of(Missing.BRANCH, Missing.ITEMS))
                .withProperty("changedOfferIds", List.of(id))
                .withProperty("itemId", id.toString())
                .withProperty("id", id);

        assertThat(exception.getProperties()).containsOnlyKeys("attemptsLeft", "purchaseId", "missing", "changedOfferIds", "itemId", "id");
        assertThat(exception.getProperties().get("attemptsLeft")).isEqualTo(0);
        assertThat(exception.getProperties().get("missing")).as("the name, not toString").isEqualTo(List.of("BRANCH", "ITEMS"));
    }

    @Test
    void addingAPropertyDoesNotChangeTheOriginalOrLoseAnything() {
        ApiException original = ApiException.rateLimited(Duration.ofSeconds(5));

        ApiException extended = original.withProperty("id", 1);

        assertThat(original.getProperties()).isEmpty();
        assertThat(extended.getProperties()).containsEntry("id", 1);
        assertThat(extended.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(extended.getCode()).isEqualTo("RATE_LIMITED");
        assertThat(extended.getMessage()).isEqualTo(original.getMessage());
        assertThat(extended.getHeaders()).containsEntry("Retry-After", "5");
    }

    @Test
    void propertiesAndHeadersCannotBeChangedFromOutside() {
        List<UUID> ids = new ArrayList<>(List.of(UUID.randomUUID()));
        ApiException exception = ApiException.conflict("SOME_CODE", "m").withProperty("changedOfferIds", ids).withHeader("Retry-After", "1");

        ids.add(UUID.randomUUID());

        assertThat((List<?>) exception.getProperties().get("changedOfferIds")).hasSize(1);
        assertThatThrownBy(() -> exception.getProperties().put("code", "HACKED")).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exception.getHeaders().put("Set-Cookie", "a=b")).isInstanceOf(UnsupportedOperationException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"type", "title", "status", "detail", "instance", "code", "errors", "requestId"})
    void standardFieldsCannotBeOverwritten(String name) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ApiException.conflict("SOME_CODE", "m").withProperty(name, "x"))
                .withMessageContaining("reserved");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "UPPER", "with_snake", "with-dash", "with space", "1digit", "new\nline"})
    void aPropertyNameMustBeLowerCamelCase(String name) {
        assertThatIllegalArgumentException().isThrownBy(() -> ApiException.conflict("SOME_CODE", "m").withProperty(name, "x"));
    }

    static Stream<Object> unsafeValues() {
        return Stream.of(new IllegalStateException("secret"), new Object(), Map.of("a", "b"),
                new org.springframework.http.ResponseEntity<>(org.springframework.http.HttpStatus.OK),
                new BigDecimal("1.50"), Double.NaN, 1.5d, new AtomicInteger(1),
                List.of(new Object()), List.of(List.of("nested")), Arrays.asList("a", null));
    }

    @ParameterizedTest
    @MethodSource("unsafeValues")
    void onlySimpleValuesCanBeSent(Object value) {
        assertThatIllegalArgumentException().isThrownBy(() -> ApiException.conflict("SOME_CODE", "m").withProperty("id", value));
    }

    /** A value that is not there is not added, so an absent field and {@code null} cannot get mixed up. */
    @Test
    void nullIsNotAValue() {
        assertThatIllegalArgumentException().isThrownBy(() -> ApiException.conflict("SOME_CODE", "m").withProperty("id", null));
    }

    // ---------------------------------------------------------------- the text for the client

    @Test
    void theTextIsFoundByTheCodeUnlessAKeyIsGiven() {
        ApiException exception = ApiException.notFound("Membership not found");

        assertThat(exception.getMessageKey()).isEqualTo("NOT_FOUND");
        assertThat(exception.getMessageArgs()).isEmpty();
        assertThat(exception.withMessage("NOT_FOUND.membership").getMessageKey()).isEqualTo("NOT_FOUND.membership");
    }

    @Test
    void aMessageKeySurvivesFieldsAndHeadersAndTheOtherWayRound() {
        ApiException exception = ApiException.conflict("SOME_CODE", "m").withMessage("SOME_CODE.variant", "x").withProperty("id", 1);

        assertThat(exception.getMessageKey()).isEqualTo("SOME_CODE.variant");
        assertThat(exception.getMessageArgs()).containsExactly("x");
        assertThat(exception.withMessage("SOME_CODE").getProperties()).containsEntry("id", 1);
        assertThat(exception.getCode()).isEqualTo("SOME_CODE");
        assertThat(exception.getMessage()).isEqualTo("m");
    }

    /** What keeps text from a request or an exception from being used as a key. */
    @ParameterizedTest
    @ValueSource(strings = {"", "lower", "Sorting by 'x' is not supported", "CODE.", "CODE.Upper", "CODE.a.b", ".a", "CODE.with-dash"})
    void aMessageKeyMustBeACodeOrACodeWithAVariant(String key) {
        assertThatIllegalArgumentException().isThrownBy(() -> ApiException.conflict("SOME_CODE", "m").withMessage(key));
    }

    @Test
    void messageArgumentsAreLimitedToSimpleValues() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ApiException.conflict("SOME_CODE", "m").withMessage("SOME_CODE", new IllegalStateException("secret")));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ApiException.conflict("SOME_CODE", "m").withMessage("SOME_CODE", (Object) null));
        assertThat(ApiException.conflict("SOME_CODE", "m").withMessage("SOME_CODE", "a", 1, 2L).getMessageArgs()).containsExactly("a", 1, 2L);
    }

    @Test
    void messageArgumentsCannotBeChangedFromOutside() {
        Object[] args = {"a"};
        ApiException exception = ApiException.conflict("SOME_CODE", "m").withMessage("SOME_CODE", args);

        args[0] = "b";
        exception.getMessageArgs()[0] = "c";

        assertThat(exception.getMessageArgs()).containsExactly("a");
    }

    // ---------------------------------------------------------------- headers

    /** Each of these could change the framing, the cookies or the caching of the response. */
    @ParameterizedTest
    @ValueSource(strings = {"Content-Type", "content-length", "TRANSFER-ENCODING", "Set-Cookie", "Cache-Control",
        "Pragma", "Expires", "Location", "WWW-Authenticate", "Access-Control-Allow-Origin", "X-Some", "", "X-Some\r\nSet-Cookie: a=b"})
    void onlyAllowedHeadersCanBeSet(String name) {
        assertThatIllegalArgumentException().isThrownBy(() -> ApiException.conflict("SOME_CODE", "m").withHeader(name, "1"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "abc", "-1", "1.5", "1\r\nSet-Cookie: x=y", "1\n"})
    void aHeaderValueMustHaveItsForm(String value) {
        assertThatIllegalArgumentException().isThrownBy(() -> ApiException.conflict("SOME_CODE", "m").withHeader("Retry-After", value));
    }

    @Test
    void aHeaderSetTwiceKeepsTheLastValueWhateverTheCase() {
        ApiException exception = ApiException.rateLimited(Duration.ofSeconds(1)).withHeader("retry-after", "9");

        assertThat(exception.getHeaders()).hasSize(1).containsEntry("Retry-After", "9");
    }
}
