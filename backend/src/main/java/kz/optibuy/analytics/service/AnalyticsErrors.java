package kz.optibuy.analytics.service;

import org.springframework.http.HttpStatus;

import kz.optibuy.shared.api.ApiException;

/** The errors of the module that no other module raises. The texts are in {@code messages_ru} and {@code messages_kk}. */
final class AnalyticsErrors {

    /** {@code 503}: no {@code ANALYTICS_SUBJECT_SECRET}, so no pseudonym can be made. */
    static final String ANALYTICS_UNAVAILABLE = "ANALYTICS_UNAVAILABLE";

    /** {@code 409}: the year of a cafe is not finished yet (D-40); the body says from which day it opens. */
    static final String INSIGHTS_NOT_READY = "INSIGHTS_NOT_READY";

    private AnalyticsErrors() {
    }

    static ApiException insightsNotReady(java.time.LocalDate opensOn) {
        return ApiException.conflict(INSIGHTS_NOT_READY, "The year is not finished yet").withProperty("availableFrom", opensOn.toString());
    }

    static ApiException unavailable() {
        return ApiException.of(HttpStatus.SERVICE_UNAVAILABLE, ANALYTICS_UNAVAILABLE, "Product analytics is not configured");
    }
}
