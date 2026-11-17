package kz.optibuy.catalog.imports;

import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * How a row relates to the common catalog ({@code ImportRow.match}). {@code status} is a {@code MatchStatus}:
 * {@code EXACT} when the name and the category are the same, {@code NEEDS_CONFIRMATION} for the rest.
 * {@code uncertain} is set when the row has candidates that nobody has confirmed (it gives {@code MATCH_UNCERTAIN}).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record MatchInfo(UUID productId, String productName, String status, List<Candidate> candidates,
        boolean uncertain) {

    public static final String STATUS_EXACT = "EXACT";
    public static final String STATUS_NEEDS_CONFIRMATION = "NEEDS_CONFIRMATION";

    public MatchInfo {
        candidates = candidates == null ? List.of() : List.copyOf(candidates);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Candidate(UUID productId, String name) {
    }

    /** Nothing in the catalog looks like it: the offer is made without a product. */
    public static MatchInfo none() {
        return new MatchInfo(null, null, STATUS_NEEDS_CONFIRMATION, List.of(), false);
    }

    public static MatchInfo exact(UUID productId, String name) {
        return new MatchInfo(productId, name, STATUS_EXACT, List.of(), false);
    }

    /** The user chose the product: that is the confirmation, the candidates stay for another choice. */
    public MatchInfo confirmed(UUID chosenId, String chosenName) {
        return new MatchInfo(chosenId, chosenName, STATUS_EXACT, candidates, false);
    }

    public MatchInfo cleared() {
        return new MatchInfo(null, null, STATUS_NEEDS_CONFIRMATION, candidates, false);
    }
}
