package kz.optibuy.shared.idempotency;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;

/**
 * Records the SHA-256 of the raw bytes of a request body, before Jackson reads them, for a request that carries
 * {@code Idempotency-Key}. The fingerprint of an idempotent request is taken from these exact bytes and not
 * from the object they became: a field the object ignores or does not write back would otherwise make two
 * different requests look the same.
 * <p>
 * Spring calls this only when there is a body to read with {@code @RequestBody} or {@code HttpEntity}; a
 * request without one leaves no digest, and {@link IdempotentRequest#from} treats it as a request without a body.
 */
@ControllerAdvice
class RequestBodyDigest extends RequestBodyAdviceAdapter {

    static final String ATTRIBUTE = RequestBodyDigest.class.getName() + ".SHA256";

    @Override
    public boolean supports(MethodParameter methodParameter, Type targetType,
            Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public HttpInputMessage beforeBodyRead(HttpInputMessage inputMessage, MethodParameter parameter, Type targetType,
            Class<? extends HttpMessageConverter<?>> converterType) throws IOException {
        if (!inputMessage.getHeaders().containsHeader(IdempotencyKey.HEADER)) {
            return inputMessage;
        }
        byte[] body = inputMessage.getBody().readAllBytes();
        RequestContextHolder.currentRequestAttributes().setAttribute(ATTRIBUTE, sha256(body), RequestAttributes.SCOPE_REQUEST);
        HttpHeaders headers = inputMessage.getHeaders();
        return new HttpInputMessage() {
            @Override
            public InputStream getBody() {
                return new ByteArrayInputStream(body);
            }

            @Override
            public HttpHeaders getHeaders() {
                return headers;
            }
        };
    }

    static byte[] sha256(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every Java platform", e);
        }
    }
}
