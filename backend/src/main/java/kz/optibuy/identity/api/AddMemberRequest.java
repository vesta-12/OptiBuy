package kz.optibuy.identity.api;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import kz.optibuy.identity.MembershipRole;

public record AddMemberRequest(
        @NotBlank @Email @Size(max = 320) String email,
        @NotNull MembershipRole role) {

    public AddMemberRequest {
        email = (email == null) ? null : email.strip();
    }
}
