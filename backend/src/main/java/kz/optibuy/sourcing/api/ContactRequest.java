package kz.optibuy.sourcing.api;

import jakarta.validation.constraints.NotBlank;

/**
 * {@code {channel}} of the mark "the cafe pressed write". A text, not an enum, so that a channel the contract does not know is
 * {@code 400 VALIDATION_FAILED} on the field like a channel the candidate does not have, not a malformed body.
 */
public record ContactRequest(@NotBlank String channel) {
}
