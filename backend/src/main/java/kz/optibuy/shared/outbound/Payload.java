package kz.optibuy.shared.outbound;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * The secret part of a message, before encryption: recipient, subject, body. Format 1: a byte {@code 1}, then three
 * fields, each a 4-byte big-endian length (-1 for absent) and UTF-8 bytes. Decoding is strict: a wrong format byte,
 * a length past the end, bytes left over or invalid UTF-8 are refused, not guessed.
 */
record Payload(String recipient, String subject, String body) {

    private static final byte FORMAT = 1;

    byte[] encode() {
        ByteArrayOutputStream out = new ByteArrayOutputStream(64 + body.length() * 2);
        out.write(FORMAT);
        write(out, recipient);
        write(out, subject);
        write(out, body);
        return out.toByteArray();
    }

    static Payload decode(byte[] bytes) {
        ByteBuffer in = ByteBuffer.wrap(bytes);
        if (!in.hasRemaining() || in.get() != FORMAT) {
            throw new UnreadableMessageException("unknown payload format");
        }
        String recipient = read(in);
        String subject = read(in);
        String body = read(in);
        if (in.hasRemaining() || recipient == null || body == null) {
            throw new UnreadableMessageException("malformed payload");
        }
        return new Payload(recipient, subject, body);
    }

    private static void write(ByteArrayOutputStream out, String value) {
        byte[] bytes = value == null ? null : value.getBytes(StandardCharsets.UTF_8);
        int length = bytes == null ? -1 : bytes.length;
        out.write(length >>> 24);
        out.write(length >>> 16);
        out.write(length >>> 8);
        out.write(length);
        if (bytes != null) {
            out.writeBytes(bytes);
        }
    }

    private static String read(ByteBuffer in) {
        if (in.remaining() < 4) {
            throw new UnreadableMessageException("malformed payload");
        }
        int length = in.getInt();
        if (length == -1) {
            return null;
        }
        if (length < 0 || length > in.remaining()) {
            throw new UnreadableMessageException("malformed payload");
        }
        ByteBuffer slice = in.slice(in.position(), length);
        in.position(in.position() + length);
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(slice).toString();
        } catch (CharacterCodingException e) {
            throw new UnreadableMessageException("malformed payload");
        }
    }

    @Override
    public String toString() {
        return "Payload[***]";
    }
}
