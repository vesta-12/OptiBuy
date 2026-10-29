package kz.optibuy.identity.api;

import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.identity.service.MembershipService;
import kz.optibuy.shared.api.PageResponse;

@RestController
@RequestMapping("/api/organizations/{organizationId}/members")
class MemberController {

    private final MembershipService memberships;

    MemberController(MembershipService memberships) {
        this.memberships = memberships;
    }

    @GetMapping
    PageResponse<MemberResponse> list(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID organizationId, Pageable pageable) {
        return PageResponse.from(memberships.list(organizationId, user.id(), pageable), MemberResponse::from);
    }

    /** Adds an already registered user. Inviting people who have no account yet is an open decision. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    MemberResponse add(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @Valid @RequestBody AddMemberRequest body) {
        return MemberResponse.from(memberships.add(organizationId, user.id(), body.email(), body.role()));
    }

    @DeleteMapping("/{membershipId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID membershipId) {
        memberships.remove(organizationId, user.id(), membershipId);
    }
}
