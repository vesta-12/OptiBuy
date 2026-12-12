package kz.optibuy.identity.api;

import java.net.URI;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.identity.service.OrganizationService;
import kz.optibuy.identity.service.RegistrationPolicy;
import kz.optibuy.shared.api.PageResponse;

@RestController
@RequestMapping("/api/organizations")
class OrganizationController {

    private final OrganizationService organizations;
    private final RegistrationPolicy registration;

    OrganizationController(OrganizationService organizations, RegistrationPolicy registration) {
        this.organizations = organizations;
        this.registration = registration;
    }

    @PostMapping
    ResponseEntity<OrganizationResponse> create(@AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody CreateOrganizationRequest body) {
        registration.requireOpen(); // D-42
        OrganizationResponse created = OrganizationResponse
                .from(organizations.create(user.id(), body.name(), body.type()));
        return ResponseEntity.created(URI.create("/api/organizations/" + created.id())).body(created);
    }

    /** Only the organizations the current user is a member of. */
    @GetMapping
    PageResponse<OrganizationResponse> list(@AuthenticationPrincipal AuthenticatedUser user, Pageable pageable) {
        return PageResponse.from(organizations.listForUser(user.id(), pageable), OrganizationResponse::from);
    }

    @GetMapping("/{organizationId}")
    OrganizationResponse get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId) {
        return OrganizationResponse.from(organizations.get(organizationId, user.id()));
    }

    @PatchMapping("/{organizationId}")
    OrganizationResponse update(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @Valid @RequestBody UpdateOrganizationRequest body) {
        return OrganizationResponse.from(organizations.rename(organizationId, user.id(), body.name(), body.version()));
    }
}
