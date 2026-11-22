package kz.optibuy.sourcing.api;

import java.util.Locale;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.sourcing.service.SourcingRequests;
import kz.optibuy.sourcing.service.SourcingRequests.Candidate;
import kz.optibuy.sourcing.service.SourcingRequests.Request;

/** Search for a supplier outside the platform ({@code docs/api/10-sourcing.md}, D-36). Only a cafe; the request is its own. */
@RestController
@RequestMapping("/api/organizations/{organizationId}/sourcing-requests")
class SourcingController {

    private final SourcingRequests requests;

    SourcingController(SourcingRequests requests) {
        this.requests = requests;
    }

    /** The search runs inside this call (up to {@code search-timeout}); an empty list of candidates is still {@code 201}. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Request create(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @Valid @RequestBody CreateSourcingRequest body, Locale language) {
        return requests.create(organizationId, user.id(), body.query(), body.quantity(), body.note(), language);
    }

    @GetMapping("/{requestId}")
    Request get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID requestId, Locale language) {
        return requests.get(organizationId, user.id(), requestId, language);
    }

    /** Idempotent: a repeat answers the same. The answer does not say whether an invitation was planned. */
    @PostMapping("/{requestId}/candidates/{candidateId}/contacts")
    Candidate contacts(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID requestId, @PathVariable UUID candidateId, @Valid @RequestBody ContactRequest body) {
        return requests.markContacted(organizationId, user.id(), requestId, candidateId, body.channel());
    }
}
