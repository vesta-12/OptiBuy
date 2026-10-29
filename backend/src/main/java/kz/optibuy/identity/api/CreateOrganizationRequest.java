package kz.optibuy.identity.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import kz.optibuy.identity.OrganizationType;

public record CreateOrganizationRequest(
        @NotBlank @Size(max = 200) String name,
        @NotNull OrganizationType type) {
}
