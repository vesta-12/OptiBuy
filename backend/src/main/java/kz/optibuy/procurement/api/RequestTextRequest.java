package kz.optibuy.procurement.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/** {@code {text, version}}: the user's wording of the request and the version of the sub-order they saw. */
public record RequestTextRequest(@NotBlank @Size(max = 20000) String text, @NotNull @PositiveOrZero Long version) {
}
