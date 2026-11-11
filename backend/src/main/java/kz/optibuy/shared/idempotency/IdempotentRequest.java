package kz.optibuy.shared.idempotency;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;

import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.ErrorCodes;

/**
 * Who asks for which operation with which key, and what exactly was asked.
 * <p>
 * The scope of a key is {@code (userId, operation, key)}: the same text from another user or for another
 * operation is another key. The fingerprint is SHA-256 over the method, the path, the query string and the
 * raw body (rules in {@code docs/development/tasks/B0-07.md}). The path holds the organization and the object,
 * so a key reused for another object of the same operation is a different request.
 *
 * @param userId the authenticated user, from the session; never from the request
 * @param operation a stable name chosen by the code, such as {@code procurement.checkout}
 * @param fingerprint SHA-256, 32 bytes
 */
public record IdempotentRequest(UUID userId, String operation, IdempotencyKey key, byte[] fingerprint) {

    private static final Pattern OPERATION = Pattern.compile("[a-z][a-z0-9]*(\\.[a-z][a-z0-9-]*)+");
    private static final int OPERATION_MAX = 100;
    private static final String VERSION = "optibuy-idempotency-v1";

    public IdempotentRequest {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(fingerprint, "fingerprint");
        if (operation == null || operation.length() > OPERATION_MAX || !OPERATION.matcher(operation).matches()) {
            throw new IllegalArgumentException("Operation must be a dotted lower-case name: " + operation);
        }
        if (fingerprint.length != 32) {
            throw new IllegalArgumentException("Fingerprint must be a SHA-256");
        }
        fingerprint = fingerprint.clone();
    }

    /**
     * The request as the controller received it. Call it inside the controller method: the body is covered only when
     * Spring has read it as {@code @RequestBody} or {@code HttpEntity}, which happens before the method runs.
     *
     * @throws ApiException 400 {@code BAD_REQUEST} if the header is missing, repeated or not a UUID
     * @throws IllegalStateException if the request has a body that was not read that way (a form, a multipart upload,
     *         a call from a filter or interceptor). Its fingerprint would leave the body out, and the same key with
     *         another body would then be replayed instead of refused, so this fails loudly on the first use
     */
    public static IdempotentRequest from(HttpServletRequest request, UUID userId, String operation) {
        List<String> values = Collections.list(request.getHeaders(IdempotencyKey.HEADER));
        if (values.size() > 1) {
            throw ApiException.badRequest(ErrorCodes.BAD_REQUEST, "The Idempotency-Key header must be sent once")
                    .withMessage("BAD_REQUEST.idempotencyKeyMalformed");
        }
        IdempotencyKey key = IdempotencyKey.parse(values.isEmpty() ? null : values.getFirst());
        byte[] body = (byte[]) request.getAttribute(RequestBodyDigest.ATTRIBUTE);
        if (body == null && hasBody(request)) {
            throw new IllegalStateException("The body of an idempotent request must be read with @RequestBody or HttpEntity");
        }
        return new IdempotentRequest(userId, operation, key,
                fingerprint(request.getMethod(), request.getRequestURI(), request.getQueryString(), body));
    }

    private static boolean hasBody(HttpServletRequest request) {
        return request.getContentLengthLong() > 0 || request.getHeader("Transfer-Encoding") != null;
    }

    /**
     * Every part is written with its length, and an absent query or body differs from an empty one, so no two
     * different requests give the same input to the hash.
     *
     * @param bodySha256 SHA-256 of the raw body, or {@code null} for a request without one
     */
    static byte[] fingerprint(String method, String path, String query, byte[] bodySha256) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            writeText(out, VERSION);
            writeText(out, Objects.requireNonNull(method, "method"));
            writeText(out, Objects.requireNonNull(path, "path"));
            writeOptional(out, query == null ? null : query.getBytes(StandardCharsets.UTF_8));
            writeOptional(out, bodySha256);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return RequestBodyDigest.sha256(bytes.toByteArray());
    }

    private static void writeText(DataOutputStream out, String text) throws IOException {
        byte[] value = text.getBytes(StandardCharsets.UTF_8);
        out.writeInt(value.length);
        out.write(value);
    }

    private static void writeOptional(DataOutputStream out, byte[] value) throws IOException {
        out.writeBoolean(value != null);
        if (value != null) {
            out.writeInt(value.length);
            out.write(value);
        }
    }

    @Override
    public byte[] fingerprint() {
        return fingerprint.clone();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof IdempotentRequest that && userId.equals(that.userId) && operation.equals(that.operation)
                && key.equals(that.key) && java.util.Arrays.equals(fingerprint, that.fingerprint);
    }

    @Override
    public int hashCode() {
        return Objects.hash(userId, operation, key, java.util.Arrays.hashCode(fingerprint));
    }

    @Override
    public String toString() {
        return "IdempotentRequest[userId=" + userId + ", operation=" + operation + "]";
    }
}
