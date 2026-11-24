package kz.optibuy.analytics.api;

import java.time.LocalDate;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.analytics.service.SupplierAnalytics;
import kz.optibuy.analytics.service.SupplierAnalytics.View;
import kz.optibuy.identity.AuthenticatedUser;

/** The statistics of a supplier about itself ({@code docs/api/11-analytics.md}). A cafe gets 404. */
@RestController
@RequestMapping("/api/organizations/{supplierOrgId}/supplier/analytics")
class SupplierAnalyticsController {

    private final SupplierAnalytics analytics;

    SupplierAnalyticsController(SupplierAnalytics analytics) {
        this.analytics = analytics;
    }

    @GetMapping
    View get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID supplierOrgId,
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return analytics.get(supplierOrgId, user.id(), from, to);
    }
}
