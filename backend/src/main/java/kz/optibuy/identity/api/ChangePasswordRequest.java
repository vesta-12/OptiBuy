package kz.optibuy.identity.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** The new password follows the rule of {@link RegisterRequest}: at least 12 characters, at most 72 bytes. */
public record ChangePasswordRequest(
        @NotBlank @Utf8MaxBytes(72) String currentPassword,
        @NotNull @Size(min = 12) @Utf8MaxBytes(72) String newPassword) {

    @Override
    public String toString() {
        return "ChangePasswordRequest[currentPassword=***, newPassword=***]";
    }
}
