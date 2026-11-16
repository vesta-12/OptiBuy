package kz.optibuy.identity.api;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.identity.service.BranchService;

@RestController
@RequestMapping("/api/organizations/{organizationId}/branches")
class BranchController {

    private final BranchService branches;

    BranchController(BranchService branches) {
        this.branches = branches;
    }

    /** Active branches, or the archived ones with {@code archived=true}. Up to 100, no paging. */
    @GetMapping
    List<BranchResponse> list(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @RequestParam(defaultValue = "false") boolean archived, Locale language) {
        return branches.list(organizationId, user.id(), archived).stream()
                .map(view -> BranchResponse.of(view, language)).toList();
    }

    @PostMapping
    ResponseEntity<BranchResponse> create(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID organizationId, @Valid @RequestBody CreateBranchRequest body, Locale language) {
        BranchResponse created = BranchResponse.of(branches.create(organizationId, user.id(), body.toService()), language);
        return ResponseEntity.created(URI.create("/api/organizations/" + organizationId + "/branches/" + created.id()))
                .body(created);
    }

    @PatchMapping("/{branchId}")
    BranchResponse update(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID branchId, @Valid @RequestBody UpdateBranchRequest body, Locale language) {
        return BranchResponse.of(
                branches.update(organizationId, user.id(), branchId, body.toService(), body.version()), language);
    }

    @PostMapping("/{branchId}/archive")
    BranchResponse archive(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID branchId, Locale language) {
        return BranchResponse.of(branches.archive(organizationId, user.id(), branchId), language);
    }

    @PostMapping("/{branchId}/restore")
    BranchResponse restore(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID branchId, Locale language) {
        return BranchResponse.of(branches.restore(organizationId, user.id(), branchId), language);
    }
}
