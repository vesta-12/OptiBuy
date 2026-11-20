package kz.optibuy.relationships.api;

import jakarta.validation.constraints.NotNull;

import kz.optibuy.relationships.service.SupplierMarks.Mark;

/** {@code {mark: MINE | BLOCKED}}. */
public record MarkRequest(@NotNull Mark mark) {
}
