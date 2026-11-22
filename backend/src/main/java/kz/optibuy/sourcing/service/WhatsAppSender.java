package kz.optibuy.sourcing.service;

/**
 * Sends the invitation over WhatsApp. The only implementation is the WhatsApp Business Cloud API with a template approved by
 * Meta: a business may not start a conversation with free text. The seam is here so that tests need no network.
 */
interface WhatsAppSender {

    enum Result {
        /** The provider took the message. */
        SENT,
        /** The provider refused it for good (a number without WhatsApp, a template that is not approved). */
        REJECTED,
        /** A failure that may pass: the provider is busy or not reachable. */
        TEMPORARY_FAILURE
    }

    /** Off unless the token, the phone number id and the template are all configured. */
    boolean enabled();

    /**
     * @param to E.164 number with {@code +}
     * @param language {@code ru} or {@code kk}: the language of the template
     * @param query the product of the request
     * @param registerUrl the link to register
     */
    Result send(String to, String language, String query, String registerUrl);
}
