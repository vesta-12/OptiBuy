package kz.optibuy.sourcing.service.source;

/** How a cafe can reach a found supplier ({@code SourcingChannel} of the contract). The order is the order of the contacts. */
public enum SourcingChannel {
    WHATSAPP,
    EMAIL,
    TELEGRAM,
    PHONE,
    WEBSITE;

    /** Channels in which the cafe writes: a call and a web page are not marked. */
    public boolean writable() {
        return this != PHONE && this != WEBSITE;
    }
}
