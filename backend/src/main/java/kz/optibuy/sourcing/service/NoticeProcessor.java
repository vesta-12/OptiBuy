package kz.optibuy.sourcing.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import kz.optibuy.shared.i18n.ApiLanguages;
import kz.optibuy.shared.outbound.Channel;
import kz.optibuy.shared.outbound.ChannelDisabledException;
import kz.optibuy.shared.outbound.OutboundMessage;
import kz.optibuy.shared.outbound.OutboundMessages;
import kz.optibuy.sourcing.persistence.SourcingStore;
import kz.optibuy.sourcing.persistence.SourcingStore.NoticeRow;

/**
 * Sends the planned invitations that are due. A short transaction takes the due rows ({@code FOR UPDATE SKIP LOCKED}) and
 * moves their time by a lease, so that no other instance sends the same one meanwhile; the sending itself is outside any
 * transaction. E-mail goes through the queue of {@code shared.outbound} (the row becomes {@code QUEUED} in the transaction
 * that queues the message, so one invitation is one message), WhatsApp through the Cloud API. No channel, no registration
 * link or a refusal for good: {@code NO_CHANNEL} or {@code FAILED}, and nothing goes out. The recipient is erased when the
 * row is finished.
 * <p>
 * The text names the product and the link and nothing else: no cafe, no quantity, no note. A failure here never touches a
 * request of a cafe.
 */
public final class NoticeProcessor {

    static final int BATCH = 20;
    static final Duration LEASE = Duration.ofMinutes(10);
    static final int MAX_ATTEMPTS = 3;
    private static final Duration MAIL_TIME_TO_LIVE = Duration.ofHours(6);
    private static final Logger log = LoggerFactory.getLogger(NoticeProcessor.class);

    private final SourcingStore store;
    private final OutboundMessages outbound;
    private final WhatsAppSender whatsapp;
    private final SourcingMessages texts;
    private final SourcingProperties properties;
    private final TransactionTemplate transaction;
    private final Clock clock;

    NoticeProcessor(SourcingStore store, OutboundMessages outbound, WhatsAppSender whatsapp, SourcingMessages texts,
            SourcingProperties properties, PlatformTransactionManager transactionManager, Clock clock) {
        this.store = store;
        this.outbound = outbound;
        this.whatsapp = whatsapp;
        this.texts = texts;
        this.properties = properties;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /** @return how many invitations were handled */
    public int processDue() {
        return processDue(clock.instant());
    }

    /** As {@link #processDue()} with the moment of "now" given: the tests move time instead of waiting for it. */
    public int processDue(Instant now) {
        List<NoticeRow> due = transaction.execute(status -> store.claimDueNotices(now, BATCH, LEASE));
        if (due == null) {
            return 0;
        }
        for (NoticeRow notice : due) {
            try {
                handle(notice, now);
            } catch (RuntimeException e) {
                // one broken row must not stop the others; it is tried again until the attempts are used up
                log.warn("An invitation could not be processed: {}", e.getClass().getSimpleName());
                retryOrFail(notice, now);
            }
        }
        return due.size();
    }

    private void handle(NoticeRow notice, Instant now) {
        if (properties.registerUrl().isEmpty() || notice.recipient() == null) {
            store.finishNotice(notice.id(), "NO_CHANNEL", now);
            return;
        }
        Locale language = "kk".equals(notice.language()) ? ApiLanguages.KK : ApiLanguages.RU;
        if (notice.channel().equals("EMAIL")) {
            email(notice, language, now);
        } else {
            whatsapp(notice, now);
        }
    }

    private void email(NoticeRow notice, Locale language, Instant now) {
        if (!outbound.enabled(Channel.EMAIL)) {
            store.finishNotice(notice.id(), "NO_CHANNEL", now);
            return;
        }
        try {
            transaction.executeWithoutResult(status -> {
                outbound.enqueue(OutboundMessage.email(notice.recipient(), texts.noticeSubject(language),
                        texts.noticeText(notice.query(), properties.registerUrl(), language), language, "sourcing.invitation",
                        MAIL_TIME_TO_LIVE));
                if (!store.finishNotice(notice.id(), "QUEUED", now)) {
                    status.setRollbackOnly(); // somebody else finished it: no second message
                }
            });
        } catch (ChannelDisabledException e) {
            store.finishNotice(notice.id(), "NO_CHANNEL", now);
        } catch (IllegalArgumentException e) {
            // an address the queue refuses: it will not become valid
            store.finishNotice(notice.id(), "FAILED", now);
        }
    }

    private void whatsapp(NoticeRow notice, Instant now) {
        if (!whatsapp.enabled()) {
            store.finishNotice(notice.id(), "NO_CHANNEL", now);
            return;
        }
        switch (whatsapp.send(notice.recipient(), notice.language(), notice.query(), properties.registerUrl())) {
            case SENT -> store.finishNotice(notice.id(), "SENT", now);
            case REJECTED -> store.finishNotice(notice.id(), "FAILED", now);
            case TEMPORARY_FAILURE -> retryOrFail(notice, now);
        }
    }

    private void retryOrFail(NoticeRow notice, Instant now) {
        if (notice.attempts() >= MAX_ATTEMPTS) {
            store.finishNotice(notice.id(), "FAILED", now);
        } else {
            store.retryNoticeAt(notice.id(), now.plus(Duration.ofMinutes(5L * notice.attempts())));
        }
    }
}
