package kz.optibuy.shared.outbound;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.UUID;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * AES-256-GCM of the secret part of a message (decision {@code D-23}).
 * <p>
 * Stored bytes, format 1: {@code 0x01 ‖ nonce (12 bytes) ‖ ciphertext ‖ tag (16 bytes)}; the key id is in its own
 * column. The nonce is 12 fresh bytes of {@link SecureRandom} for every encryption: random nonces under one key stay
 * safe far beyond the number of messages this queue will ever hold (the limit is about 2^32 per key).
 * <p>
 * The associated data binds the ciphertext to its row: {@code "optibuy.outbound.v1" 0x00 ‖ message id (16 bytes) ‖
 * channel name 0x00 ‖ key id}. Ciphertext copied to another message, another channel or relabelled with another key
 * id fails the tag check. There is no plaintext fallback: anything that does not decrypt is
 * {@link UnreadableMessageException}.
 */
@Component
class OutboundCipher {

    static final byte FORMAT = 1;
    static final int NONCE_BYTES = 12;
    static final int TAG_BITS = 128;
    static final int OVERHEAD = 1 + NONCE_BYTES + TAG_BITS / 8;
    private static final byte[] CONTEXT = "optibuy.outbound.v1".getBytes(StandardCharsets.US_ASCII);

    private final OutboundKeys keys;
    private final SecureRandom random = new SecureRandom();

    @Autowired
    OutboundCipher(OutboundProperties properties) {
        this(OutboundKeys.parse(properties.keys(), properties.activeKey()));
    }

    OutboundCipher(OutboundKeys keys) {
        this.keys = keys;
    }

    record Sealed(String keyId, byte[] bytes) {
    }

    Sealed seal(UUID id, Channel channel, byte[] plaintext) {
        String keyId = keys.activeId();
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, keys.byId().get(keyId), new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(associatedData(id, channel, keyId));
            byte[] sealed = cipher.doFinal(plaintext);
            return new Sealed(keyId, ByteBuffer.allocate(1 + NONCE_BYTES + sealed.length).put(FORMAT).put(nonce).put(sealed).array());
        } catch (GeneralSecurityException e) {
            // AES-GCM is part of every Java runtime; reaching this means the runtime itself is broken
            throw new IllegalStateException("AES-GCM encryption failed", e);
        }
    }

    byte[] open(UUID id, Channel channel, String keyId, byte[] bytes) {
        SecretKey key = keys.byId().get(keyId);
        if (key == null) {
            throw new UnreadableMessageException("key '" + keyId + "' is not configured");
        }
        if (bytes == null || bytes.length < OVERHEAD || bytes[0] != FORMAT) {
            throw new UnreadableMessageException("unknown ciphertext format");
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, bytes, 1, NONCE_BYTES));
            cipher.updateAAD(associatedData(id, channel, keyId));
            return cipher.doFinal(bytes, 1 + NONCE_BYTES, bytes.length - 1 - NONCE_BYTES);
        } catch (AEADBadTagException e) {
            throw new UnreadableMessageException("ciphertext does not authenticate (wrong key, changed bytes or other message)");
        } catch (GeneralSecurityException e) {
            throw new UnreadableMessageException("ciphertext cannot be decrypted");
        }
    }

    static byte[] associatedData(UUID id, Channel channel, String keyId) {
        byte[] channelName = channel.name().getBytes(StandardCharsets.US_ASCII);
        byte[] key = keyId.getBytes(StandardCharsets.US_ASCII);
        return ByteBuffer.allocate(CONTEXT.length + 1 + 16 + channelName.length + 1 + key.length)
                .put(CONTEXT).put((byte) 0)
                .putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits())
                .put(channelName).put((byte) 0)
                .put(key)
                .array();
    }
}
