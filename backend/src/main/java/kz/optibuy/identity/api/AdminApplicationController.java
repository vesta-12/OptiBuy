package kz.optibuy.identity.api;

import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import org.springframework.data.domain.Pageable;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.identity.service.AdminAccountService.CreatedAccount;
import kz.optibuy.identity.service.ApplicationService;
import kz.optibuy.identity.service.ApplicationService.AdminApplication;
import kz.optibuy.identity.service.ApplicationService.ApplicationFilter;
import kz.optibuy.shared.api.PageResponse;

/** D-42: applications for an account, for staff. Access is decided by the service ({@code StaffAccess.requireOperator}). */
@RestController
@RequestMapping("/api/admin/applications")
class AdminApplicationController {

    record ApproveRequest(@NotBlank @Email @Size(max = 320) String email, @NotBlank @Size(max = 200) String displayName,
            @NotBlank @Size(max = 200) String organizationName, @NotBlank @Size(max = 40) String phone,
            @NotNull @PositiveOrZero Long version) {
    }

    record RejectRequest(@Size(max = 500) String reason, @NotNull @PositiveOrZero Long version) {
    }

    record ReopenRequest(@NotNull @PositiveOrZero Long version) {
    }

    private final ApplicationService applications;

    AdminApplicationController(ApplicationService applications) {
        this.applications = applications;
    }

    @GetMapping
    PageResponse<AdminApplication> list(@AuthenticationPrincipal AuthenticatedUser user, @RequestParam(required = false) String status,
            @RequestParam(required = false) String clientType, @RequestParam(required = false) String q, Pageable pageable) {
        return PageResponse.from(applications.list(user.id(), new ApplicationFilter(status, clientType, q), pageable));
    }

    @GetMapping("/{applicationId}")
    AdminApplication get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID applicationId) {
        return applications.get(user.id(), applicationId);
    }

    @PostMapping("/{applicationId}/approve")
    ResponseEntity<CreatedAccount> approve(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID applicationId,
            @Valid @RequestBody ApproveRequest body) {
        CreatedAccount created = applications.approve(user.id(), applicationId, body.email(), body.displayName(),
                body.organizationName(), body.phone(), body.version());
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(created);
    }

    @PostMapping("/{applicationId}/reject")
    AdminApplication reject(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID applicationId,
            @Valid @RequestBody RejectRequest body) {
        return applications.reject(user.id(), applicationId, body.reason(), body.version());
    }

    @PostMapping("/{applicationId}/reopen")
    AdminApplication reopen(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID applicationId,
            @Valid @RequestBody ReopenRequest body) {
        return applications.reopen(user.id(), applicationId, body.version());
    }
}
