package kz.optibuy.shared.outbound;

/**
 * A stored message that cannot be decrypted or decoded: unknown key, wrong key, changed bytes, broken format. The
 * text says which, never what the bytes were.
 */
class UnreadableMessageException extends RuntimeException {

    UnreadableMessageException(String message) {
        super(message, null, false, false);
    }
}
