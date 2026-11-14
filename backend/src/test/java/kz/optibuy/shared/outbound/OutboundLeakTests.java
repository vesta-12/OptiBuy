package kz.optibuy.shared.outbound;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import kz.optibuy.shared.i18n.ApiLanguages;

/**
 * Nothing secret in the clear: not in any column of the table, not in the logs of a whole life of messages
 * (queued, sent, retried, rejected, unreadable, taken over), not in what a provider's exception said.
 */
@ExtendWith(OutputCaptureExtension.class)
class OutboundLeakTests extends OutboundTestSupport {

    private static final String RECIPIENT = "secret-recipient@example.test";
    private static final String PHONE = "+77017654321";
    private static final String SUBJECT = "Секретная тема 7f3a";
    private static final String BODY = "Секретный код 918273";

    @Test
    void theDatabaseHoldsNoPlaintext() {
        Instance app = local();
        UUID email = app.enqueueCommitted(OutboundMessage.email(RECIPIENT, SUBJECT, BODY, ApiLanguages.RU, "test.leak", null));
        UUID sms = app.enqueueCommitted(OutboundMessage.sms(PHONE, BODY, ApiLanguages.KK, "test.leak", null));
        for (UUID id : List.of(email, sms)) {
            Map<String, Object> row = row(id);
            String everyColumn = jdbc.queryForObject("select t::text from outbound_message t where id = ?", String.class, id);
            byte[] payload = (byte[]) row.get("payload");
            for (String secret : List.of(RECIPIENT, "secret-recipient", PHONE, "7017654321", SUBJECT, BODY, "918273")) {
                assertThat(everyColumn).as(secret).doesNotContain(secret);
                assertThat(OutboundCipherTests.indexOf(payload, secret.getBytes(StandardCharsets.UTF_8))).as(secret).isNegative();
                assertThat(OutboundCipherTests.indexOf(payload, secret.getBytes(StandardCharsets.UTF_16BE))).as(secret).isNegative();
            }
        }
    }

    /** Audit F6: what an operator must fix is an error in the log, not one more info line. */
    @Test
    void operatorProblemsAreLoggedAsErrors(CapturedOutput output) {
        Instance app = local();
        app.sender().answer(new SendResult.Retry("PROVIDER_AUTH", null), new SendResult.Retry("TIMEOUT", null));
        UUID auth = app.enqueueCommitted(email("auth"));
        UUID busy = app.enqueueCommitted(email("busy"));
        for (ClaimedMessage claimed : app.claim(10)) {
            app.processor().deliver(claimed);
        }
        String logs = output.getAll();
        assertThat(logs.lines().filter(line -> line.contains(auth.toString())))
                .anySatisfy(line -> assertThat(line).contains("ERROR").contains("PROVIDER_AUTH"));
        assertThat(logs.lines().filter(line -> line.contains(busy.toString())))
                .allSatisfy(line -> assertThat(line).doesNotContain("ERROR"));
    }

    @Test
    void theLogsHoldNoPlaintext(CapturedOutput output) {
        Instance app = local();
        app.sender().answer(new SendResult.Retry("TIMEOUT", null),
                new IllegalStateException("provider said: unknown user " + RECIPIENT + " text " + BODY),
                new SendResult.Reject("RECIPIENT_REJECTED"));
        UUID first = app.enqueueCommitted(OutboundMessage.email(RECIPIENT, SUBJECT, BODY, ApiLanguages.RU, "test.leak", null));
        UUID second = app.enqueueCommitted(OutboundMessage.sms(PHONE, BODY, ApiLanguages.KK, "test.leak", null));
        UUID third = app.enqueueCommitted(OutboundMessage.email(RECIPIENT, SUBJECT, BODY, ApiLanguages.RU, "test.leak", null));
        for (ClaimedMessage claimed : app.claim(10)) {
            app.processor().deliver(claimed);
        }
        makeDue(first);
        makeDue(second);
        // a stale result and an unreadable message log too
        ClaimedMessage stale = app.claim(10).getFirst();
        expireLease(stale.id());
        app.claim(10);
        app.processor().deliver(stale);
        Instance withoutKeys = local(enabled(properties("test-b:ZmVkY2JhOTg3NjU0MzIxMGZlZGNiYTk4NzY1NDMyMTA=", "test-b",
                java.time.Duration.ofMinutes(2), RETRY)));
        expireLease(stale.id());
        withoutKeys.claim(10).forEach(withoutKeys.processor()::deliver);

        String logs = output.getAll();
        assertThat(logs).contains(first.toString()).contains(third.toString());
        for (String secret : List.of(RECIPIENT, "secret-recipient", PHONE, "7017654321", SUBJECT, BODY, "918273")) {
            assertThat(logs).as(secret).doesNotContain(secret);
        }
    }
}
