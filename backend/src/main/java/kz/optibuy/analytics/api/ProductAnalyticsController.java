package kz.optibuy.analytics.api;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

import kz.optibuy.analytics.service.ProductAnalytics;
import kz.optibuy.analytics.service.ProductAnalytics.BatchResult;
import kz.optibuy.identity.AuthenticatedUser;

import tools.jackson.databind.JsonNode;

/**
 * Events and the rating of the app, pseudonymous ({@code docs/api/11-analytics.md}). Any signed-in user, whatever the role; the
 * routes belong to no organization. The request log does not name the user on these routes ({@code UserlessRoutes}).
 */
@RestController
@RequestMapping("/api/analytics")
class ProductAnalyticsController {

    private final ProductAnalytics analytics;

    ProductAnalyticsController(ProductAnalytics analytics) {
        this.analytics = analytics;
    }

    /** The events are read as a tree, so that one wrong event drops itself and not the batch. */
    @PostMapping("/batch")
    @ResponseStatus(HttpStatus.ACCEPTED)
    BatchResult batch(@AuthenticationPrincipal AuthenticatedUser user, @RequestBody JsonNode body) {
        return analytics.record(user.id(), body);
    }

    @PostMapping("/rating")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void rating(@AuthenticationPrincipal AuthenticatedUser user, @Valid @RequestBody RatingRequest body) {
        analytics.rate(user.id(), body.rating(), body.comment(), body.context());
    }
}
