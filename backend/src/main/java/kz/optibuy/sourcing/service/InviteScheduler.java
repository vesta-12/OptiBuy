package kz.optibuy.sourcing.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import kz.optibuy.sourcing.persistence.SourcingStore;
import kz.optibuy.sourcing.service.SourcingRequests.Contact;
import kz.optibuy.sourcing.service.source.SourcingChannel;

/**
 * Plans the one anonymous invitation of a supplier (D-36), inside the transaction of the first "write" mark.
 * <p>
 * Every contact of the candidate is put in {@code sourcing_contacted} as an HMAC with {@code ON CONFLICT DO NOTHING}. If any
 * of them was there already, somebody wrote to this supplier before (this cafe on another request, another cafe) and no
 * invitation is planned. Two cafes pressing at the same moment: the second insert of the same hash waits for the first
 * transaction, then finds the row and plans nothing. The hashes are inserted in one fixed order, so two transactions with two
 * shared contacts do not wait for each other crosswise.
 */
@Component
class InviteScheduler {

    private static final Logger log = LoggerFactory.getLogger(InviteScheduler.class);

    private final SourcingStore store;
    private final SourcingProperties properties;
    private final ContactHasher hasher;

    InviteScheduler(SourcingStore store, SourcingProperties properties) {
        this.store = store;
        this.properties = properties;
        this.hasher = properties.hasContactSecret() ? new ContactHasher(properties.contactSecret()) : null;
    }

    /**
     * @param query the product of the request: the only thing from the request the invitation will say
     * @param language {@code ru} or {@code kk}
     */
    void planFor(UUID candidateId, List<Contact> contacts, String query, String language, Instant now) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("The invitation is planned in the transaction of the mark");
        }
        if (hasher == null) {
            log.warn("No invitation is planned: SOURCING_CONTACT_SECRET is not set");
            return;
        }
        TreeSet<String> normalized = new TreeSet<>();
        for (Contact contact : contacts) {
            String value = ContactHasher.normalized(contact.channel(), contact.value());
            if (value != null) {
                normalized.add(value);
            }
        }
        boolean known = false;
        for (String value : normalized) {
            if (!store.insertContacted(hasher.hash(value), now)) {
                known = true;
            }
        }
        if (known) {
            return;
        }
        List<Contact> mail = new ArrayList<>(contacts.stream().filter(contact -> contact.channel() == SourcingChannel.EMAIL).toList());
        List<Contact> whatsapp = contacts.stream().filter(contact -> contact.channel() == SourcingChannel.WHATSAPP).toList();
        if (!mail.isEmpty()) {
            store.insertNotice(UUID.randomUUID(), candidateId, "EMAIL", mail.get(0).value(), query, language,
                    now.plus(properties.noticeDelay()), now);
        } else if (!whatsapp.isEmpty()) {
            store.insertNotice(UUID.randomUUID(), candidateId, "WHATSAPP", whatsapp.get(0).value(), query, language,
                    now.plus(properties.noticeDelay()), now);
        }
    }
}
