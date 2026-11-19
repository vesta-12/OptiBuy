package kz.optibuy.procurement.api;

import jakarta.validation.constraints.NotNull;

/** {@code {title}}: 1..80 characters after trimming; the service checks it. */
public record SavedRequest(@NotNull String title) {
}
