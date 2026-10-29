package kz.optibuy.identity.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * The password bound is the registration limit (72 bytes): a longer password cannot exist, and
 * bcrypt must never be fed with it.
 */
public record LoginRequest(
        @NotBlank @Size(max = 320) String email,
        @NotBlank @Utf8MaxBytes(72) String password) {

    public LoginRequest {
        email = (email == null) ? null : email.strip();
    }

    /** A record prints all components; the password must never reach a log. */
    @Override
    public String toString() {
        return "LoginRequest[email=" + email + ", password=***]";
    }
}
