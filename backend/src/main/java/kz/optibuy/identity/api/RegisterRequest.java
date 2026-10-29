package kz.optibuy.identity.api;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * The password needs at least 12 characters and at most 72 bytes in UTF-8 (the bcrypt limit).
 * Surrounding blanks of the e-mail are removed before validation.
 */
public record RegisterRequest(
        @NotBlank @Email @Size(max = 320) String email,
        @NotNull @Size(min = 12) @Utf8MaxBytes(72) String password,
        @NotBlank @Size(max = 200) String displayName) {

    public RegisterRequest {
        email = (email == null) ? null : email.strip();
    }

    /** A record prints all components; the password must never reach a log. */
    @Override
    public String toString() {
        return "RegisterRequest[email=" + email + ", password=***, displayName=" + displayName + "]";
    }
}
