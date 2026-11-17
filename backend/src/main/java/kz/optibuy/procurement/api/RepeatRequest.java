package kz.optibuy.procurement.api;

import java.util.UUID;

/** {@code {branchId?}}: another branch of the café for the new need; without it the branch of the purchase. */
public record RepeatRequest(UUID branchId) {
}
