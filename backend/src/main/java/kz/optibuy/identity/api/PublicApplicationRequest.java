package kz.optibuy.identity.api;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import kz.optibuy.identity.OrganizationType;

/** The form of the landing. {@code website} is a trap for bots: a person leaves it empty. */
public record PublicApplicationRequest(
        @NotBlank @Size(max = 40) String phone,
        @NotBlank @Email @Size(max = 320) String email,
        @NotBlank @Size(max = 200) String organizationName,
        @NotNull OrganizationType clientType,
        @Size(max = 500) String website) {

    public PublicApplicationRequest {
        email = email == null ? null : email.strip();
    }

    /** Personal data stays out of logs. */
    @Override
    public String toString() {
        return "PublicApplicationRequest[clientType=" + clientType + "]";
    }
}
