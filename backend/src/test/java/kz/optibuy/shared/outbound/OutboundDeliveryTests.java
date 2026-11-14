package kz.optibuy.shared.outbound;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import kz.optibuy.shared.i18n.ApiLanguages;

/**
 * One message through the processor: what the provider gets, how each answer is recorded, how retries are paced,
 * when a message ends. Retry pauses are checked against the database clock, then skipped by making the message due.
 * The retry policy here: 3 attempts, 30 s doubling, jitter fixed at the middle (exactly 30 s, 60 s).
 */
class OutboundDeliveryTests extends OutboundTestSupport {

    private ClaimedMessage claimOne(Instance app, UUID id) {
        List<ClaimedMessage> claimed = app.claim(10);
        assertThat(claimed).extracting(ClaimedMessage::id).containsExactly(id);
        return claimed.getFirst();
    }

    @Test
    void theFirstAttemptSucceeds() {
        Instance app = local();
        OutboundMessage message = email("first");
        UUID id = app.enqueueCommitted(message);
        ClaimedMessage claimed = claimOne(app, id);
        assertThat(claimed.attempt()).isEqualTo(1);
        assertThat(row(id)).containsEntry("status", "PROCESSING").containsEntry("attempts", 1);

        assertThat(app.processor().deliver(claimed)).isEqualTo("SENT");
        EmailSender.Email sent = app.sender().emails.peek();
        assertThat(sent.messageId()).isEqualTo(id);
        assertThat(sent.to()).isEqualTo(message.recipient());
        assertThat(sent.subject()).isEqualTo(message.subject());
        assertThat(sent.body()).isEqualTo(message.body());
        assertThat(sent.language()).isEqualTo(ApiLanguages.RU);
        Map<String, Object> row = row(id);
        assertThat(row).containsEntry("status", "SENT").containsEntry("attempts", 1).containsEntry("failure", null)
                .containsEntry("payload", null).containsEntry("key_id", null).containsEntry("lease_token", null)
                .containsEntry("due_at", null);
        assertThat((String) row.get("provider_reference")).startsWith("ref-");
        assertThat(row.get("finished_at")).isNotNull();
        assertThat(app.claim(10)).as("a sent message is never claimed again").isEmpty();
    }

    @Test
    void anSmsReachesTheSmsSender() {
        Instance app = local();
        OutboundMessage message = sms("first");
        UUID id = app.enqueueCommitted(message);
        assertThat(app.processor().deliver(claimOne(app, id))).isEqualTo("SENT");
        SmsSender.Sms sent = app.sender().texts.peek();
        assertThat(sent.messageId()).isEqualTo(id);
        assertThat(sent.to()).isEqualTo(message.recipient());
        assertThat(sent.body()).isEqualTo(message.body());
        assertThat(sent.language()).isEqualTo(ApiLanguages.KK);
        assertThat(app.sender().emails).isEmpty();
    }

    @Test
    void aTemporaryFailureIsRetriedAfterThePauseAndThenSucceeds() {
        Instance app = local();
        app.sender().answer(new SendResult.Retry("TIMEOUT", null));
        UUID id = app.enqueueCommitted(email("retry"));
        assertThat(app.processor().deliver(claimOne(app, id))).isEqualTo("PENDING");
        assertThat(row(id)).containsEntry("status", "PENDING").containsEntry("failure", "TIMEOUT").containsEntry("attempts", 1)
                .containsEntry("lease_token", null);
        assertThat(row(id).get("payload")).as("kept for the next attempt").isNotNull();
        assertThat(millisUntilDue(id)).isBetween(28_000L, 34_000L);
        assertThat(app.claim(10)).as("not before the pause is over").isEmpty();

        makeDue(id);
        ClaimedMessage second = claimOne(app, id);
        assertThat(second.attempt()).isEqualTo(2);
        assertThat(app.processor().deliver(second)).isEqualTo("SENT");
        assertThat(app.sender().emails).extracting(EmailSender.Email::messageId).containsExactly(id, id);
        assertThat(row(id)).containsEntry("status", "SENT").containsEntry("attempts", 2);
    }

    @Test
    void persistentFailuresEndAfterTheLastAttempt() {
        Instance app = local();
        app.sender().answer(new SendResult.Retry("PROVIDER_BUSY", null), new SendResult.Retry("PROVIDER_BUSY", null),
                new SendResult.Retry("CONNECTION", null));
        UUID id = app.enqueueCommitted(email("persistent"));
        assertThat(app.processor().deliver(claimOne(app, id))).isEqualTo("PENDING");
        assertThat(millisUntilDue(id)).isBetween(28_000L, 34_000L);
        makeDue(id);
        assertThat(app.processor().deliver(claimOne(app, id))).isEqualTo("PENDING");
        assertThat(millisUntilDue(id)).as("doubled").isBetween(58_000L, 64_000L);
        makeDue(id);
        assertThat(app.processor().deliver(claimOne(app, id))).isEqualTo("FAILED");
        assertThat(row(id)).containsEntry("status", "FAILED").containsEntry("failure", "CONNECTION").containsEntry("attempts", 3)
                .containsEntry("payload", null).containsEntry("key_id", null).containsEntry("due_at", null);
        assertThat(app.sender().sends()).isEqualTo(3);
        assertThat(app.claim(10)).isEmpty();
    }

    @Test
    void aRejectionIsFinalAtOnce() {
        Instance app = local();
        app.sender().answer(new SendResult.Reject("RECIPIENT_REJECTED"));
        UUID id = app.enqueueCommitted(email("rejected"));
        assertThat(app.processor().deliver(claimOne(app, id))).isEqualTo("FAILED");
        assertThat(row(id)).containsEntry("status", "FAILED").containsEntry("failure", "RECIPIENT_REJECTED")
                .containsEntry("attempts", 1).containsEntry("payload", null);
        assertThat(app.sender().sends()).isEqualTo(1);
    }

    @Test
    void aProvidersRetryAfterDelaysTheNextAttempt() {
        Instance app = local();
        app.sender().answer(new SendResult.Retry("PROVIDER_BUSY", Duration.ofMinutes(10)));
        UUID id = app.enqueueCommitted(sms("429"));
        assertThat(app.processor().deliver(claimOne(app, id))).isEqualTo("PENDING");
        assertThat(millisUntilDue(id)).isBetween(598_000L, 606_000L);
    }

    @Test
    void aRetryThatWouldComeAfterTheTimeToLiveEndsTheMessage() {
        Instance app = local();
        app.sender().answer(new SendResult.Retry("TIMEOUT", null));
        UUID id = app.enqueueCommitted(OutboundMessage.sms("+77011234567", "Код", ApiLanguages.RU, "test.short", Duration.ofSeconds(20)));
        assertThat(app.processor().deliver(claimOne(app, id))).isEqualTo("EXPIRED");
        assertThat(row(id)).containsEntry("status", "EXPIRED").containsEntry("failure", "TIMEOUT").containsEntry("payload", null);
    }

    @Test
    void aMessageWaitingPastItsTimeToLiveExpiresWithoutBeingSent() {
        Instance app = local();
        UUID id = app.enqueueCommitted(email("stale"));
        jdbc.update("update outbound_message set created_at = now() - interval '2 hours', expires_at = now() - interval '1 hour' where id = ?", id);
        assertThat(app.claim(10)).isEmpty();
        assertThat(row(id)).containsEntry("status", "EXPIRED").containsEntry("failure", "EXPIRED").containsEntry("payload", null)
                .containsEntry("attempts", 0);
        assertThat(app.sender().sends()).isZero();
    }

    @Test
    void aMessageThatExpiresWhileWaitingForARetryKeepsTheLastFailure() {
        Instance app = local();
        app.sender().answer(new SendResult.Retry("PROVIDER_AUTH", null));
        UUID id = app.enqueueCommitted(email("waiting"));
        assertThat(app.processor().deliver(claimOne(app, id))).isEqualTo("PENDING");
        jdbc.update("update outbound_message set created_at = now() - interval '2 hours', expires_at = now() - interval '1 hour', due_at = now() - interval '1 second' where id = ?", id);
        assertThat(app.claim(10)).isEmpty();
        assertThat(row(id)).containsEntry("status", "EXPIRED").containsEntry("failure", "PROVIDER_AUTH").containsEntry("payload", null);
    }

    @Test
    void anUnreadableMessageFailsWithoutBeingSent() {
        Instance old = local(enabled(properties("test-a", Duration.ofMinutes(2), RETRY)));
        UUID id = old.enqueueCommitted(email("unreadable"));
        // the key was dropped from the configuration while the message was waiting
        Instance withoutKey = local(enabled(properties("test-b:ZmVkY2JhOTg3NjU0MzIxMGZlZGNiYTk4NzY1NDMyMTA=", "test-b",
                Duration.ofMinutes(2), RETRY)));
        assertThat(withoutKey.processor().deliver(claimOne(withoutKey, id))).isEqualTo("FAILED");
        assertThat(row(id)).containsEntry("status", "FAILED").containsEntry("failure", "UNREADABLE").containsEntry("payload", null);
        assertThat(withoutKey.sender().sends()).isZero();
    }

    @Test
    void aSenderThatThrowsIsRetried() {
        Instance app = local();
        app.sender().answer(new IllegalStateException("provider client bug quoting buyer@example.test"));
        UUID id = app.enqueueCommitted(email("throws"));
        assertThat(app.processor().deliver(claimOne(app, id))).isEqualTo("PENDING");
        assertThat(row(id)).containsEntry("failure", "SENDER_ERROR");
    }

    /** Audit F5: an instance claims only what it can send; the message waits, its attempts untouched. */
    @Test
    void anInstanceWithTheChannelOffLeavesTheMessageToOthers() {
        Instance on = local();
        UUID id = on.enqueueCommitted(sms("switched-off"));
        Instance off = local(properties("test-a", Duration.ofMinutes(2), RETRY));
        assertThat(off.claim(10)).isEmpty();
        assertThat(row(id)).containsEntry("status", "PENDING").containsEntry("attempts", 0);
        OutboundProperties base = properties("test-a", Duration.ofMinutes(2), RETRY);
        Instance emailOnly = local(new OutboundProperties(base.keys(), base.activeKey(), base.defaultTtl(), base.maxTtl(),
                new OutboundProperties.Mail(true, "noreply@optibuy.test", Duration.ofSeconds(1)), base.sms(), base.worker(),
                base.retry(), base.cleanup()));
        UUID mail = on.enqueueCommitted(email("email-only"));
        assertThat(emailOnly.claim(10)).extracting(ClaimedMessage::id).containsExactly(mail);
        assertThat(on.claim(10)).extracting(ClaimedMessage::id).containsExactly(id);
    }

    /** The channel was switched off between the claim and the send: wait, within the attempts. */
    @Test
    void aChannelSwitchedOffAfterTheClaimWaitsWithinItsAttempts() {
        Instance on = local();
        UUID id = on.enqueueCommitted(sms("switched-off-late"));
        ClaimedMessage claimed = claimOne(on, id);
        Instance off = local(properties("test-a", Duration.ofMinutes(2), RETRY));
        assertThat(off.processor().deliver(claimed)).isEqualTo("PENDING");
        assertThat(row(id)).containsEntry("failure", "CHANNEL_DISABLED");
        assertThat(off.sender().sends()).isZero();
    }

    @Test
    void theLastAttemptWhoseWorkerDiedEndsAsFailed() {
        Instance app = local();
        app.sender().answer(new SendResult.Retry("TIMEOUT", null), new SendResult.Retry("TIMEOUT", null));
        UUID id = app.enqueueCommitted(email("last-lease"));
        app.processor().deliver(claimOne(app, id));
        makeDue(id);
        app.processor().deliver(claimOne(app, id));
        makeDue(id);
        claimOne(app, id); // third and last attempt: the worker dies without a result
        expireLease(id);
        assertThat(app.claim(10)).isEmpty();
        assertThat(row(id)).containsEntry("status", "FAILED").containsEntry("failure", "LEASE_EXPIRED").containsEntry("attempts", 3)
                .containsEntry("payload", null);
    }

    @Test
    void retriesNeverLoop() {
        Instance app = local();
        for (int i = 0; i < 10; i++) {
            app.sender().answer(new SendResult.Retry("TIMEOUT", null));
        }
        UUID id = app.enqueueCommitted(email("loop"));
        for (int round = 0; round < 10; round++) {
            for (ClaimedMessage claimed : app.claim(10)) {
                app.processor().deliver(claimed);
            }
        }
        assertThat(app.sender().sends()).as("one attempt, then the pause; repeated polling sends nothing").isEqualTo(1);
        assertThat(status(id)).isEqualTo("PENDING");
    }

    @Test
    void finishedMessagesAreDeletedAfterTheRetentionOnly() {
        Instance app = local();
        UUID old = app.enqueueCommitted(email("old"));
        UUID recent = app.enqueueCommitted(email("recent"));
        UUID waiting = app.enqueueCommitted(email("waiting"));
        for (ClaimedMessage claimed : app.claim(2)) {
            app.processor().deliver(claimed);
        }
        jdbc.update("update outbound_message set finished_at = now() - interval '31 days', created_at = now() - interval '32 days', "
                + "expires_at = now() - interval '31 days' + interval '1 second' where id = ?", old);
        jdbc.update("update outbound_message set created_at = now() - interval '40 days' where id = ?", waiting);
        OutboundCleanup cleanup = new OutboundCleanup(app.store(), defaults());
        assertThat(cleanup.removeFinished()).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from outbound_message where id = ?", Integer.class, old)).isZero();
        assertThat(status(recent)).isEqualTo("SENT");
        assertThat(status(waiting)).as("an old but unfinished message is never deleted").isEqualTo("PENDING");
    }
}
