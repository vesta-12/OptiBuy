package kz.optibuy.shared.outbound;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

/** AES-256-GCM of the queue: format, nonces, authentication, keys. No Spring, no database. */
class OutboundCipherTests {

    static final String KEY_A = "test-a:MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";
    static final String KEY_B = "test-b:ZmVkY2JhOTg3NjU0MzIxMGZlZGNiYTk4NzY1NDMyMTA=";
    /** Same id as KEY_A, other bytes: a key that was replaced instead of rotated. */
    static final String KEY_A_REPLACED = "test-a:" + Base64.getEncoder().encodeToString(new byte[32]);

    private final UUID id = UUID.randomUUID();
    private final byte[] secret = new Payload("buyer@example.test", "Тема", "Код 123456").encode();

    static OutboundCipher cipher(String keys, String active) {
        return new OutboundCipher(OutboundKeys.parse(keys, active));
    }

    @Test
    void roundTrip() {
        OutboundCipher cipher = cipher(KEY_A, "test-a");
        OutboundCipher.Sealed sealed = cipher.seal(id, Channel.EMAIL, secret);
        assertThat(sealed.keyId()).isEqualTo("test-a");
        assertThat(sealed.bytes()[0]).isEqualTo(OutboundCipher.FORMAT);
        assertThat(sealed.bytes()).hasSize(secret.length + OutboundCipher.OVERHEAD);
        assertThat(Payload.decode(cipher.open(id, Channel.EMAIL, "test-a", sealed.bytes())))
                .isEqualTo(new Payload("buyer@example.test", "Тема", "Код 123456"));
    }

    @Test
    void theSameMessageNeverEncryptsTheSameWay() {
        OutboundCipher cipher = cipher(KEY_A, "test-a");
        Set<String> nonces = new HashSet<>();
        Set<String> ciphertexts = new HashSet<>();
        for (int i = 0; i < 10_000; i++) {
            byte[] bytes = cipher.seal(id, Channel.EMAIL, secret).bytes();
            nonces.add(Base64.getEncoder().encodeToString(Arrays.copyOfRange(bytes, 1, 13)));
            ciphertexts.add(Base64.getEncoder().encodeToString(Arrays.copyOfRange(bytes, 13, bytes.length)));
        }
        assertThat(nonces).hasSize(10_000);
        assertThat(ciphertexts).hasSize(10_000);
    }

    @Test
    void theCiphertextDoesNotContainThePlaintext() {
        byte[] bytes = cipher(KEY_A, "test-a").seal(id, Channel.EMAIL, secret).bytes();
        String latin = new String(bytes, StandardCharsets.ISO_8859_1);
        assertThat(latin).doesNotContain("buyer").doesNotContain("123456");
        assertThat(indexOf(bytes, "Код".getBytes(StandardCharsets.UTF_8))).isNegative();
    }

    @Test
    void everyChangedByteIsDetected() {
        OutboundCipher cipher = cipher(KEY_A, "test-a");
        byte[] sealed = cipher.seal(id, Channel.EMAIL, secret).bytes();
        for (int i = 0; i < sealed.length; i++) {
            byte[] changed = sealed.clone();
            changed[i] ^= 0x01;
            int position = i;
            assertThatThrownBy(() -> cipher.open(id, Channel.EMAIL, "test-a", changed))
                    .as("byte %d", position).isInstanceOf(UnreadableMessageException.class);
        }
    }

    @Test
    void truncatedOrForeignBytesAreRefused() {
        OutboundCipher cipher = cipher(KEY_A, "test-a");
        byte[] sealed = cipher.seal(id, Channel.EMAIL, secret).bytes();
        assertThatThrownBy(() -> cipher.open(id, Channel.EMAIL, "test-a", Arrays.copyOf(sealed, sealed.length - 1)))
                .isInstanceOf(UnreadableMessageException.class);
        assertThatThrownBy(() -> cipher.open(id, Channel.EMAIL, "test-a", Arrays.copyOf(sealed, OutboundCipher.OVERHEAD - 1)))
                .isInstanceOf(UnreadableMessageException.class).hasMessageContaining("format");
        assertThatThrownBy(() -> cipher.open(id, Channel.EMAIL, "test-a", null)).isInstanceOf(UnreadableMessageException.class);
        // the plaintext itself is never accepted as a ciphertext: there is no fallback
        assertThatThrownBy(() -> cipher.open(id, Channel.EMAIL, "test-a", secret)).isInstanceOf(UnreadableMessageException.class);
    }

    @Test
    void theCiphertextIsBoundToItsMessageChannelAndKeyId() {
        OutboundCipher cipher = cipher(KEY_A + "," + KEY_B, "test-a");
        byte[] sealed = cipher.seal(id, Channel.EMAIL, secret).bytes();
        assertThatThrownBy(() -> cipher.open(UUID.randomUUID(), Channel.EMAIL, "test-a", sealed))
                .isInstanceOf(UnreadableMessageException.class).hasMessageContaining("authenticate");
        assertThatThrownBy(() -> cipher.open(id, Channel.SMS, "test-a", sealed)).isInstanceOf(UnreadableMessageException.class);
        assertThatThrownBy(() -> cipher.open(id, Channel.EMAIL, "test-b", sealed)).isInstanceOf(UnreadableMessageException.class);
    }

    @Test
    void aWrongKeyUnderTheSameIdIsDetected() {
        byte[] sealed = cipher(KEY_A, "test-a").seal(id, Channel.EMAIL, secret).bytes();
        assertThatThrownBy(() -> cipher(KEY_A_REPLACED, "test-a").open(id, Channel.EMAIL, "test-a", sealed))
                .isInstanceOf(UnreadableMessageException.class).hasMessageContaining("authenticate");
    }

    @Test
    void anUnknownKeyIdIsReportedByName() {
        byte[] sealed = cipher(KEY_A, "test-a").seal(id, Channel.EMAIL, secret).bytes();
        assertThatThrownBy(() -> cipher(KEY_B, "test-b").open(id, Channel.EMAIL, "test-a", sealed))
                .isInstanceOf(UnreadableMessageException.class).hasMessage("key 'test-a' is not configured");
    }

    @Test
    void rotationKeepsOldMessagesReadable() {
        byte[] old = cipher(KEY_A, "test-a").seal(id, Channel.SMS, secret).bytes();
        OutboundCipher rotated = cipher(KEY_A + "," + KEY_B, "test-b");
        OutboundCipher.Sealed fresh = rotated.seal(id, Channel.SMS, secret);
        assertThat(fresh.keyId()).isEqualTo("test-b");
        assertThat(rotated.open(id, Channel.SMS, "test-a", old)).isEqualTo(secret);
        assertThat(rotated.open(id, Channel.SMS, "test-b", fresh.bytes())).isEqualTo(secret);
        // the new key alone cannot read the old message, and it says so instead of guessing
        assertThatThrownBy(() -> cipher(KEY_B, "test-b").open(id, Channel.SMS, "test-a", old))
                .isInstanceOf(UnreadableMessageException.class);
    }

    @Test
    void keyConfigurationIsCheckedAndNeverEchoed() {
        String rawKey = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";
        assertThatThrownBy(() -> OutboundKeys.parse(null, "a")).hasMessageContaining("OUTBOUND_KEYS");
        assertThatThrownBy(() -> OutboundKeys.parse(" ", "a")).hasMessageContaining("OUTBOUND_KEYS");
        assertThatThrownBy(() -> OutboundKeys.parse(KEY_A, null)).hasMessageContaining("OUTBOUND_ACTIVE_KEY");
        assertThatThrownBy(() -> OutboundKeys.parse(KEY_A, "test-b")).hasMessageContaining("not in");
        assertThatThrownBy(() -> OutboundKeys.parse(rawKey, "a")).hasMessageContaining("id:base64");
        assertThatThrownBy(() -> OutboundKeys.parse("Bad_Id:" + rawKey, "Bad_Id")).hasMessageContaining("bad key id");
        assertThatThrownBy(() -> OutboundKeys.parse("k:not base64!", "k")).hasMessageContaining("not base64")
                .hasMessageNotContaining("not base64!");
        assertThatThrownBy(() -> OutboundKeys.parse("k:" + Base64.getEncoder().encodeToString(new byte[16]), "k"))
                .hasMessageContaining("32 bytes, not 16");
        assertThatThrownBy(() -> OutboundKeys.parse(KEY_A + "," + KEY_A_REPLACED, "test-a")).hasMessageContaining("twice")
                .hasMessageNotContaining(rawKey);
        // the key printed in .env.example is public (audit F9)
        assertThatThrownBy(() -> OutboundKeys.parse("change-me:Y2hhbmdlLW1lLWxvY2FsLW9ubHktMzItYnl0ZXMtISE=", "change-me"))
                .hasMessageContaining("published example").hasMessageNotContaining("Y2hhbmdl");
        OutboundKeys keys = OutboundKeys.parse(KEY_A + ", " + KEY_B, "test-b");
        assertThat(keys.toString()).doesNotContain(rawKey).contains("test-a", "test-b");
        assertThat(OutboundTestSupport.defaults().toString()).doesNotContain(rawKey).contains("keys=***");
    }

    @Test
    void thePayloadFormatIsStrict() {
        Payload sms = new Payload("+77011234567", null, "Код");
        assertThat(Payload.decode(sms.encode())).isEqualTo(sms);
        byte[] bytes = sms.encode();
        assertThatThrownBy(() -> Payload.decode(new byte[0])).isInstanceOf(UnreadableMessageException.class);
        byte[] wrongFormat = bytes.clone();
        wrongFormat[0] = 2;
        assertThatThrownBy(() -> Payload.decode(wrongFormat)).isInstanceOf(UnreadableMessageException.class);
        assertThatThrownBy(() -> Payload.decode(Arrays.copyOf(bytes, bytes.length + 1))).isInstanceOf(UnreadableMessageException.class);
        assertThatThrownBy(() -> Payload.decode(Arrays.copyOf(bytes, bytes.length - 1))).isInstanceOf(UnreadableMessageException.class);
        byte[] badUtf8 = new Payload("x", null, "y").encode();
        badUtf8[badUtf8.length - 1] = (byte) 0xff;
        assertThatThrownBy(() -> Payload.decode(badUtf8)).isInstanceOf(UnreadableMessageException.class);
        byte[] hugeLength = bytes.clone();
        hugeLength[1] = 0x7f;
        assertThatThrownBy(() -> Payload.decode(hugeLength)).isInstanceOf(UnreadableMessageException.class);
        assertThat(sms.toString()).doesNotContain("7701").doesNotContain("Код");
    }

    static int indexOf(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }
}
