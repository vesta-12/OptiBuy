package kz.optibuy.shared.logging;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** What {@link LogMasking} hides and, as important, what it leaves alone; no Spring, no database. */
class LogMaskingTests {

    static Stream<Arguments> emails() {
        return Stream.of(
                Arguments.of("anna@mail.kz", "a***@mail.kz"),
                Arguments.of("Key (email)=(anna.k+x@sub.example.com) already exists",
                        "Key (email)=(a***@sub.example.com) already exists"),
                Arguments.of("anna@mail.kz, boris@corp.example.org", "a***@mail.kz, b***@corp.example.org"),
                Arguments.of("Anna@MAIL.KZ", "A***@MAIL.KZ"));
    }

    @ParameterizedTest
    @MethodSource("emails")
    void anEmailKeepsItsFirstLetterAndDomain(String text, String expected) {
        assertThat(LogMasking.mask(text)).isEqualTo(expected);
    }

    static Stream<Arguments> phones() {
        return Stream.of(
                Arguments.of("+77011234567", "+7********67"),
                Arguments.of("+7 701 123 45 67", "+7********67"),
                Arguments.of("8 (701) 123-45-67", "8********67"),
                Arguments.of("87011234567", "8********67"),
                Arguments.of("+491701234567", "+4*********67"),
                Arguments.of("call +77011234567 failed", "call +7********67 failed"));
    }

    @ParameterizedTest
    @MethodSource("phones")
    void aPhoneKeepsItsFirstAndLastTwoDigits(String text, String expected) {
        assertThat(LogMasking.mask(text)).isEqualTo(expected);
    }

    static Stream<Arguments> secrets() {
        return Stream.of(
                Arguments.of("password=hunter2", "password=***"),
                Arguments.of("newPassword: s3cret", "newPassword: ***"),
                Arguments.of("rate-limit.secret=0123456789abcdef0123456789abcdef", "rate-limit.secret=***"),
                Arguments.of("otp=123456", "otp=***"),
                Arguments.of("verification_code=4321", "verification_code=***"),
                Arguments.of("Bearer abc.def.ghi", "Bearer ***"),
                Arguments.of("eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.sig_Value-1", "***"));
    }

    @ParameterizedTest
    @MethodSource("secrets")
    void aSecretValueIsReplaced(String text, String expected) {
        assertThat(LogMasking.mask(text)).isEqualTo(expected);
    }

    @Test
    void aJsonBodyHidesThePasswordAndTheEmail() {
        String masked = LogMasking.mask("{\"password\":\"hunter2\",\"email\":\"a@b.kz\"}");

        assertThat(masked).isEqualTo("{\"password\":\"***\",\"email\":\"a***@b.kz\"}");
        assertThat(masked).doesNotContain("hunter2");
    }

    @Test
    void aCookieHeaderLosesTheSessionAndTheXsrfToken() {
        String masked = LogMasking.mask("Cookie: OPTIBUY_SESSION=abc123; XSRF-TOKEN=def");

        assertThat(masked).doesNotContain("abc123").doesNotContain("def");
    }

    @Test
    void anAuthorizationHeaderWithAnOpaqueBearerTokenLosesTheToken() {
        assertThat(LogMasking.mask("Authorization: Bearer abc.def.ghi")).doesNotContain("abc.def.ghi");
    }

    @Test
    void anAuthorizationHeaderWithAJwtLosesTheToken() {
        String jwt = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.sig_Value-1";

        assertThat(LogMasking.mask("Authorization: Bearer " + jwt)).doesNotContain(jwt);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "0f8e2c1a-9a43-4c1e-8f43-2a4c8c1d7e55",
            "81234567-1234-4123-8123-123456789012",
            "2026-11-14T03:37:22.644031500Z",
            "GET /api/organizations/{orgId} 200 12 ms",
            "1349 runs, 0 failures",
            "outbound message 3b9c7d52-6f4e-4a1b-9d2c-5e8a7f6b1c34 attempt 2/6: ACCEPTED -> SENT",
            "203.0.113.7",
            "1731555442644",
            "8731555442644",
            "92278900",
            "70112345678901",
            "id 7011234567-ab",
            "x7011234567",
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            "status code 404",
            "session timeout 12h",
            "the token was rejected"})
    void anInnocentTextIsLeftAlone(String text) {
        assertThat(LogMasking.mask(text)).isEqualTo(text);
    }

    @Test
    void nullAndEmptyStayAsTheyAre() {
        assertThat(LogMasking.mask(null)).isNull();
        assertThat(LogMasking.mask("")).isEmpty();
    }

    // ---------------------------------------------------------------- formats found by the audit (A2, A3, A5)

    static Stream<Arguments> auditFormats() {
        return Stream.of(
                Arguments.of("77011234567", "7********67"),
                Arguments.of("7 701 123 45 67", "7********67"),
                Arguments.of("https://wa.me/77011234567?text=hi", "https://wa.me/7********67?text=hi"),
                Arguments.of("/api/x?email=anna%40mail.kz&y=1", "/api/x?email=a***@mail.kz&y=1"),
                Arguments.of("_anna@mail.kz", "_***@mail.kz"),
                Arguments.of("анна@почта.рф", "а***@почта.рф"),
                Arguments.of("aigerim@mail.қаз", "a***@mail.қаз"),
                Arguments.of("anna@mail.xn--p1ai", "a***@mail.xn--p1ai"),
                Arguments.of("Key (email)=(aigerim@mail.XN--80AO21A) already exists",
                        "Key (email)=(a***@mail.XN--80AO21A) already exists"),
                Arguments.of("o'brien@mail.kz", "o***@mail.kz"),
                Arguments.of("'anna@mail.kz'", "'a***@mail.kz'"),
                Arguments.of("where email='anna@mail.kz'", "where email='a***@mail.kz'"),
                Arguments.of("Invalid value 'anna@mail.kz' for", "Invalid value 'a***@mail.kz' for"),
                Arguments.of("to: 'aigerim@mail.xn--p1ai'", "to: 'a***@mail.xn--p1ai'"),
                Arguments.of("Key (contact_phone)=(7011234567) already exists",
                        "Key (contact_phone)=(7*******67) already exists"),
                Arguments.of("phone 7011234567.", "phone 7*******67."),
                Arguments.of("{\"password\": \"correct horse battery\"}", "{\"password\": \"***\"}"),
                Arguments.of("token='abc def'", "token='***'"));
    }

    @ParameterizedTest
    @MethodSource("auditFormats")
    void formatsSeenInRealLogsAreMaskedToo(String text, String expected) {
        assertThat(LogMasking.mask(text)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"password", "newPassword", "session.id", "X-XSRF-TOKEN", "apiKey", "rate-limit.secret", "otp"})
    void aSecretNameMasksTheWholeValue(String name) {
        assertThat(LogMasking.isSecretName(name)).isTrue();
        assertThat(LogMasking.maskField(name, "plain words")).isEqualTo(LogMasking.MASK);
    }

    @ParameterizedTest
    @ValueSource(strings = {"http.request.id", "user.id", "optibuy.job", "optibuy.outbound.message_id", "message",
            "http.route", "error.stack_trace", "footprint"})
    void anOrdinaryNameKeepsItsValue(String name) {
        assertThat(LogMasking.isSecretName(name)).as(name).isFalse();
        assertThat(LogMasking.maskField(name, "value-1")).isEqualTo("value-1");
    }

    @Test
    void aFieldThatIsNotTextIsMaskedByWhatItPrints() {
        Object contact = new Object() {
            @Override
            public String toString() {
                return "contact anna@mail.kz";
            }
        };
        assertThat(LogMasking.maskField("note", contact)).isEqualTo("contact a***@mail.kz");
        assertThat(LogMasking.maskField("http.response.status_code", 404)).isEqualTo(404);
        assertThat(LogMasking.maskField("flag", true)).isEqualTo(true);
        assertThat(LogMasking.maskField("password", 12345678)).as("a number stays a number").isEqualTo(12345678);
        assertThat(LogMasking.maskField("anything", null)).isNull();
    }

    /** Audit A5: a long run of letters, as in a request target Tomcat quotes, must not cost a quadratic search. */
    @Test
    void aLongTextIsMaskedQuickly() {
        String target = "/api/" + "a".repeat(200_000) + "?q=anna@mail.kz";
        long started = System.nanoTime();
        String masked = LogMasking.mask(target);
        long millis = (System.nanoTime() - started) / 1_000_000;

        assertThat(masked).endsWith("?q=a***@mail.kz");
        assertThat(millis).as("milliseconds").isLessThan(10_000);
    }
}
