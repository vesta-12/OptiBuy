package kz.optibuy.supplier;

import java.util.UUID;

/** The profile of the supplier organization the caller works as: its id and what the offers need to know about it. */
public record OwnSupplier(UUID id, boolean verified, boolean published) {
}
