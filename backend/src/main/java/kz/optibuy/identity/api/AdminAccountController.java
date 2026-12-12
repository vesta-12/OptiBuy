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
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.identity.service.AdminAccountService;
import kz.optibuy.identity.service.AdminAccountService.AccountFilter;
import kz.optibuy.identity.service.AdminAccountService.AdminAccount;
import kz.optibuy.identity.service.AdminAccountService.AdminAccountDetails;
import kz.optibuy.identity.service.AdminAccountService.CreatedAccount;
import kz.optibuy.identity.service.AdminAccountService.RenamedOrganization;
import kz.optibuy.shared.api.PageResponse;

/** D-42: accounts and organizations, for staff. Access is decided by the service ({@code StaffAccess.requireOperator}). */
@RestController
@RequestMapping("/api/admin")
class AdminAccountController {

    enum AccountKind { CAFE, SUPPLIER, STAFF }

    record CreateRequest(@NotBlank @Email @Size(max = 320) String email, @NotBlank @Size(max = 200) String displayName,
            @Size(max = 40) String phone, @NotNull AccountKind kind, @Size(max = 200) String organizationName) {
    }

    record UpdateRequest(@Email @Size(max = 320) String email, @Size(max = 200) String displayName, @Size(max = 40) String phone,
            @NotNull @PositiveOrZero Long version) {
    }

    record BlockRequest(@Size(max = 500) String reason) {
    }

    /** Shown once. */
    record PasswordResponse(String temporaryPassword) {
        @Override
        public String toString() {
            return "PasswordResponse[temporaryPassword=***]";
        }
    }

    private final AdminAccountService accounts;

    AdminAccountController(AdminAccountService accounts) {
        this.accounts = accounts;
    }

    @GetMapping("/accounts")
    PageResponse<AdminAccount> list(@AuthenticationPrincipal AuthenticatedUser user, @RequestParam(required = false) String q,
            @RequestParam(required = false) String kind, @RequestParam(required = false) Boolean blocked, Pageable pageable) {
        return PageResponse.from(accounts.list(user.id(), new AccountFilter(q, kind, blocked), pageable));
    }

    @PostMapping("/accounts")
    ResponseEntity<CreatedAccount> create(@AuthenticationPrincipal AuthenticatedUser user, @Valid @RequestBody CreateRequest body) {
        CreatedAccount created = accounts.create(user.id(), body.email(), body.displayName(), body.phone(), body.kind().name(),
                body.organizationName());
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(created);
    }

    @GetMapping("/accounts/{userId}")
    AdminAccountDetails get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID userId) {
        return accounts.get(user.id(), userId);
    }

    @PatchMapping("/accounts/{userId}")
    AdminAccount update(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID userId, @Valid @RequestBody UpdateRequest body) {
        return accounts.update(user.id(), userId, body.email(), body.displayName(), body.phone(), body.version());
    }

    @PostMapping("/accounts/{userId}/block")
    AdminAccount block(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID userId,
            @Valid @RequestBody(required = false) BlockRequest body) {
        return accounts.block(user.id(), userId, body == null ? null : body.reason());
    }

    @PostMapping("/accounts/{userId}/unblock")
    AdminAccount unblock(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID userId) {
        return accounts.unblock(user.id(), userId);
    }

    @PostMapping("/accounts/{userId}/reset-password")
    ResponseEntity<PasswordResponse> resetPassword(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID userId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new PasswordResponse(accounts.resetPassword(user.id(), userId)));
    }

    /** The path variable is not called {@code organizationId} on purpose: staff may rename any organization (see the route registry). */
    @PatchMapping("/organizations/{id}")
    RenamedOrganization renameOrganization(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id,
            @Valid @RequestBody UpdateOrganizationRequest body) {
        return accounts.renameOrganization(user.id(), id, body.name(), body.version());
    }
}
