package kz.optibuy.shared.outbound;

import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

/**
 * The parsed {@code optibuy.outbound.keys}: {@code id:base64,id:base64}. Every key is exactly 32 bytes (AES-256),
 * ids are unique, and the active one is among them. Error messages name the key id, never the key.
 */
record OutboundKeys(Map<String, SecretKey> byId, String activeId) {

    static final Pattern KEY_ID = Pattern.compile("^[a-z0-9][a-z0-9-]{0,31}$");
    static final int KEY_BYTES = 32;
    /** The key printed in {@code .env.example}: public, so never accepted (audit F9). */
    static final byte[] EXAMPLE_KEY = "change-me-local-only-32-bytes-!!".getBytes(java.nio.charset.StandardCharsets.US_ASCII);

    static OutboundKeys parse(String keys, String activeKey) {
        if (keys == null || keys.isBlank()) {
            throw new IllegalArgumentException("optibuy.outbound.keys is required (environment variable OUTBOUND_KEYS)");
        }
        if (activeKey == null || activeKey.isBlank()) {
            throw new IllegalArgumentException("optibuy.outbound.active-key is required (environment variable OUTBOUND_ACTIVE_KEY)");
        }
        Map<String, SecretKey> byId = new LinkedHashMap<>();
        for (String entry : keys.split(",")) {
            String item = entry.strip();
            int colon = item.indexOf(':');
            if (colon <= 0) {
                throw new IllegalArgumentException("optibuy.outbound.keys: every entry must be id:base64");
            }
            String id = item.substring(0, colon);
            if (!KEY_ID.matcher(id).matches()) {
                throw new IllegalArgumentException("optibuy.outbound.keys: bad key id '" + id + "'");
            }
            byte[] bytes;
            try {
                bytes = Base64.getDecoder().decode(item.substring(colon + 1).strip());
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("optibuy.outbound.keys: key '" + id + "' is not base64");
            }
            if (bytes.length != KEY_BYTES) {
                throw new IllegalArgumentException("optibuy.outbound.keys: key '" + id + "' must be " + KEY_BYTES
                        + " bytes, not " + bytes.length);
            }
            if (java.util.Arrays.equals(bytes, EXAMPLE_KEY)) {
                throw new IllegalArgumentException("optibuy.outbound.keys: key '" + id + "' is the published example of "
                        + ".env.example; generate one: openssl rand -base64 32");
            }
            if (byId.put(id, new SecretKeySpec(bytes, "AES")) != null) {
                throw new IllegalArgumentException("optibuy.outbound.keys: key '" + id + "' is listed twice");
            }
        }
        String active = activeKey.strip();
        if (!byId.containsKey(active)) {
            throw new IllegalArgumentException("optibuy.outbound.active-key '" + active + "' is not in optibuy.outbound.keys");
        }
        return new OutboundKeys(Map.copyOf(byId), active);
    }

    @Override
    public String toString() {
        return "OutboundKeys[ids=" + byId.keySet() + ", active=" + activeId + "]";
    }
}
