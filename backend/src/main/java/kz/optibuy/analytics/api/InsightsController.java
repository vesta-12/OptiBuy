package kz.optibuy.analytics.api;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.analytics.service.CafeInsights;
import kz.optibuy.analytics.service.CafeInsights.View;
import kz.optibuy.identity.AuthenticatedUser;

import tools.jackson.databind.JsonNode;

/** The year of a cafe and the active time of its people ({@code docs/api/11-analytics.md}). Only a cafe. */
@RestController
@RequestMapping("/api/organizations/{cafeOrgId}/insights")
class InsightsController {

    private final CafeInsights insights;

    InsightsController(CafeInsights insights) {
        this.insights = insights;
    }

    @GetMapping
    View get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID cafeOrgId,
            @RequestParam(name = "year", required = false) Integer year) {
        return insights.get(cafeOrgId, user.id(), year);
    }

    /** The body is read as a tree: the schema is checked by the service, with the field of the error. */
    @PostMapping("/activity")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void activity(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID cafeOrgId, @RequestBody JsonNode body) {
        insights.recordActivity(cafeOrgId, user.id(), body);
    }
}
