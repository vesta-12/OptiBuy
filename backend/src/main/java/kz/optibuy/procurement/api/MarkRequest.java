package kz.optibuy.procurement.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import kz.optibuy.procurement.service.MarkType;

import tools.jackson.databind.JsonNode;

/**
 * {@code {type, comment?, newTerms?, version}}. {@code newTerms} ({@code TermsChange}) is checked by the service: it is
 * required for {@code CHANGED} and refused for the other marks.
 */
public record MarkRequest(@NotNull MarkType type, String comment, JsonNode newTerms, @NotNull @PositiveOrZero Long version) {
}
