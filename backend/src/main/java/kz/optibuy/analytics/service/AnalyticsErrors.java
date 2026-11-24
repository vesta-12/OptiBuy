package kz.optibuy.analytics.service;

import org.springframework.http.HttpStatus;

import kz.optibuy.shared.api.ApiException;

/** The errors of the module that no other module raises. The texts are in {@code messages_ru} and {@code messages_kk}. */
final class AnalyticsErrors {

    /** {@code 503}: no {@code ANALYTICS_SUBJECT_SECRET}, so no pseudonym can be made. */
    static final String ANALYTICS_UNAVAILABLE = "ANALYTICS_UNAVAILABLE";

    private AnalyticsErrors() {
    }

    static ApiException unavailable() {
        return ApiException.of(HttpStatus.SERVICE_UNAVAILABLE, ANALYTICS_UNAVAILABLE, "Product analytics is not configured");
    }
}
