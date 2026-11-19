package kz.optibuy.identity.api;

import java.util.List;

import jakarta.validation.constraints.NotNull;

import kz.optibuy.identity.service.TourService;

/** {@code TourState} of the contract (D-31). The format of the keys and their number are checked by the service. */
public record TourStateDto(@NotNull Boolean active, @NotNull List<String> seen) {

    static TourStateDto from(TourService.State state) {
        return new TourStateDto(state.active(), state.seen());
    }
}
