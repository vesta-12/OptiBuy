package kz.optibuy.identity.api;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import org.springframework.data.domain.Pageable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.identity.service.AdminAccountService;
import kz.optibuy.identity.service.UserRef;
import kz.optibuy.shared.api.PageResponse;
import kz.optibuy.staff.PlatformSettings;
import kz.optibuy.staff.StaffAuditLog;
import tools.jackson.databind.JsonNode;

/**
 * D-42: the platform settings and the journal of service actions. The controllers are here because the staff module does
 * not know identity: the names of users ({@code UserRef}) come from this side.
 */
@RestController
@RequestMapping("/api/admin")
class AdminSettingsController {

    record SettingsResponse(boolean showDemoData, Instant updatedAt, UserRef updatedBy, long version) {
    }

    record UpdateSettingsRequest(@NotNull Boolean showDemoData, @NotNull @PositiveOrZero Long version) {
    }

    record AuditEntry(UUID id, Instant at, UserRef actor, String action, String entityType, UUID entityId, String entityLabel,
            JsonNode details) {
    }

    private final PlatformSettings settings;
    private final StaffAuditLog audit;
    private final AdminAccountService accounts;

    AdminSettingsController(PlatformSettings settings, StaffAuditLog audit, AdminAccountService accounts) {
        this.settings = settings;
        this.audit = audit;
        this.accounts = accounts;
    }

    @GetMapping("/settings")
    SettingsResponse get(@AuthenticationPrincipal AuthenticatedUser user) {
        return response(settings.get(user.id()));
    }

    @PutMapping("/settings")
    SettingsResponse put(@AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody UpdateSettingsRequest body) {
        return response(settings.update(user.id(), body.showDemoData(), body.version()));
    }

    @GetMapping("/audit-log")
    PageResponse<AuditEntry> auditLog(@AuthenticationPrincipal AuthenticatedUser user, @RequestParam(required = false) String entityType,
            @RequestParam(required = false) UUID entityId, @RequestParam(required = false) UUID actorId, Pageable pageable) {
        var page = audit.page(user.id(), entityType, entityId, actorId, pageable);
        Map<UUID, UserRef> refs = accounts.userRefs(page.getContent().stream().map(StaffAuditLog.Entry::actorId).toList());
        return PageResponse.from(page, e -> new AuditEntry(e.id(), e.at(), refs.get(e.actorId()), e.action(), e.entityType(),
                e.entityId(), e.entityLabel(), e.details()));
    }

    private SettingsResponse response(PlatformSettings.Settings s) {
        return new SettingsResponse(s.showDemoData(), s.updatedAt(), accounts.userRefs(java.util.Collections.singletonList(s.updatedBy())).get(s.updatedBy()),
                s.version());
    }
}
