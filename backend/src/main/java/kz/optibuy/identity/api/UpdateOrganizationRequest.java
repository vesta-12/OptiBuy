package kz.optibuy.identity.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record UpdateOrganizationRequest(@NotBlank @Size(max = 200) String name, @NotNull @PositiveOrZero Long version) {
}
