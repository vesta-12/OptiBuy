package kz.optibuy.identity.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import kz.optibuy.shared.api.ApiException;

/**
 * D-42: registration is closed. Accounts are made by staff from applications. {@code optibuy.registration.open=true}
 * ({@code REGISTRATION_OPEN}) opens {@code POST /api/auth/register} and {@code POST /api/organizations} again: tests and local work only.
 */
@Component
public class RegistrationPolicy {

    public static final String REGISTRATION_CLOSED = "REGISTRATION_CLOSED";

    private final boolean open;

    RegistrationPolicy(@Value("${optibuy.registration.open:false}") boolean open) {
        this.open = open;
    }

    /** @throws ApiException 403 {@link #REGISTRATION_CLOSED} */
    public void requireOpen() {
        if (!open) {
            throw ApiException.of(HttpStatus.FORBIDDEN, REGISTRATION_CLOSED, "Registration is closed");
        }
    }
}
