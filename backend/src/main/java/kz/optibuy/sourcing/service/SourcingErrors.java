package kz.optibuy.sourcing.service;

import org.springframework.http.HttpStatus;

import kz.optibuy.shared.api.ApiException;

/** The errors of the module that no other module raises. The texts are in {@code messages_ru} and {@code messages_kk}. */
final class SourcingErrors {

    /** {@code 503}: no search source is configured (no 2GIS key and no web search). */
    static final String SOURCING_UNAVAILABLE = "SOURCING_UNAVAILABLE";

    private SourcingErrors() {
    }

    static ApiException unavailable() {
        return ApiException.of(HttpStatus.SERVICE_UNAVAILABLE, SOURCING_UNAVAILABLE, "No search source is configured");
    }

    static ApiException requestNotFound() {
        return ApiException.notFound("Sourcing request not found").withMessage("NOT_FOUND.sourcingRequest");
    }

    static ApiException candidateNotFound() {
        return ApiException.notFound("Sourcing candidate not found").withMessage("NOT_FOUND.sourcingCandidate");
    }
}
