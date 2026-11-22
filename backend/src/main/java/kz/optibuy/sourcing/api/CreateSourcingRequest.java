package kz.optibuy.sourcing.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * {@code {query, quantity?, note?}} of {@code POST …/sourcing-requests}. Spaces at both ends do not count, and a blank optional
 * field is the same as an absent one. {@code query} is 2 to 120 characters, {@code quantity} up to 60, {@code note} up to 300.
 */
public record CreateSourcingRequest(@NotBlank @Size(min = 2, max = 120) String query, @Size(max = 60) String quantity,
        @Size(max = 300) String note) {

    public CreateSourcingRequest {
        query = query == null ? null : query.strip();
        quantity = quantity == null || quantity.isBlank() ? null : quantity.strip();
        note = note == null || note.isBlank() ? null : note.strip();
    }
}
