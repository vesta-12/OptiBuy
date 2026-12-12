package kz.optibuy.identity.service;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.identity.OrganizationType;
import kz.optibuy.identity.persistence.UserAccount;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.ErrorCodes;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.api.PageRequests;
import kz.optibuy.shared.api.VersionCheck;
import kz.optibuy.staff.StaffAccess;
import kz.optibuy.staff.StaffJournal;

/**
 * Applications for an account (D-42): the visitor's form of the landing and the work of staff on it. The table holds personal
 * data: it is read by staff only, and no phone or e-mail goes to a log or the journal.
 */
@Service
public class ApplicationService {

    public static final String APPLICATION_HANDLED = "APPLICATION_HANDLED";

    public record AdminApplication(UUID id, String phone, String email, String organizationName, String clientType, String status,
            String rejectionReason, boolean emailTaken, Instant createdAt, Instant handledAt, UserRef handledBy,
            UUID createdUserId, long version) {
    }

    public record ApplicationFilter(String status, String clientType, String q) {
    }

    private static final Map<String, String> SORTABLE = Map.of("createdAt", "a.created_at");
    private static final Set<String> COLUMNS = Set.of("a.created_at", "a.id");
    private static final String SELECT = """
            select a.*, h.display_name as handler_name,
                   exists (select 1 from user_account u where u.email = a.email) as email_taken
            from registration_application a left join user_account h on h.id = a.handled_by_user_id""";

    private final NamedParameterJdbcTemplate jdbc;
    private final StaffAccess staff;
    private final StaffJournal journal;
    private final AccountService accounts;
    private final AdminAccountService adminAccounts;

    ApplicationService(NamedParameterJdbcTemplate jdbc, StaffAccess staff, StaffJournal journal, AccountService accounts,
            AdminAccountService adminAccounts) {
        this.jdbc = jdbc;
        this.staff = staff;
        this.journal = journal;
        this.accounts = accounts;
        this.adminAccounts = adminAccounts;
    }

    /**
     * The form of a visitor. Always the same outcome for the caller. A second application with the same e-mail while the first is
     * {@code NEW} updates the first. Whether an account with this e-mail exists is not looked at.
     *
     * @throws FieldValidationException {@code phone} is not a number of Kazakhstan
     */
    @Transactional
    public void submit(String phone, String email, String organizationName, OrganizationType type) {
        String normalizedPhone = AccountService.normalizedPhone(phone, "phone");
        String normalizedEmail = UserAccount.normalizeEmail(email);
        // one writer per e-mail, so two parallel forms cannot both insert
        jdbc.queryForObject("select 1 from (select pg_advisory_xact_lock(hashtext(:email))) locked",
                Map.of("email", "application:" + normalizedEmail), Integer.class);
        MapSqlParameterSource params = new MapSqlParameterSource("email", normalizedEmail).addValue("phone", normalizedPhone)
                .addValue("name", organizationName.strip()).addValue("type", type.name());
        int updated = jdbc.update("""
                update registration_application set phone = :phone, organization_name = :name, client_type = :type, version = version + 1
                where email = :email and status = 'NEW'""", params);
        if (updated == 0) {
            jdbc.update("""
                    insert into registration_application (id, phone, email, organization_name, client_type, status, created_at, version)
                    values (:id, :phone, :email, :name, :type, 'NEW', :now, 0)""", params.addValue("id", UUID.randomUUID())
                    .addValue("now", Instant.now().atOffset(ZoneOffset.UTC)));
        }
    }

    @Transactional(readOnly = true)
    public Page<AdminApplication> list(UUID actor, ApplicationFilter filter, Pageable requested) {
        staff.requireOperator(actor);
        Pageable pageable = PageRequests.restrictSort(requested, SORTABLE, Sort.by(Sort.Direction.DESC, "a.created_at"));
        MapSqlParameterSource params = new MapSqlParameterSource();
        List<String> where = new ArrayList<>();
        if (filter.status() != null && !filter.status().isBlank()) {
            where.add("a.status = :status");
            params.addValue("status", filter.status());
        }
        if (filter.clientType() != null && !filter.clientType().isBlank()) {
            where.add("a.client_type = :type");
            params.addValue("type", filter.clientType());
        }
        if (filter.q() != null && !filter.q().isBlank()) {
            where.add("(a.email ilike :q or a.phone ilike :q or a.organization_name ilike :q)");
            params.addValue("q", AdminSql.contains(filter.q()));
        }
        String condition = where.isEmpty() ? "" : " where " + String.join(" and ", where);
        long total = jdbc.queryForObject("select count(*) from registration_application a" + condition, params, Long.class);
        params.addValue("limit", pageable.getPageSize()).addValue("offset", pageable.getOffset());
        List<AdminApplication> items = jdbc.query(SELECT + condition + " order by " + AdminSql.orderBy(pageable, COLUMNS, "a.id")
                + " limit :limit offset :offset", params, (rs, n) -> map(rs));
        return new PageImpl<>(items, pageable, total);
    }

    @Transactional(readOnly = true)
    public AdminApplication get(UUID actor, UUID applicationId) {
        staff.requireOperator(actor);
        return read(applicationId, false);
    }

    /**
     * Makes the user, the organization of the application's type and the OWNER membership in one transaction.
     *
     * @throws ApiException 409 {@link #APPLICATION_HANDLED}, 409 {@code EMAIL_TAKEN}, 409 {@code CONCURRENT_MODIFICATION}
     */
    @Transactional
    public AdminAccountService.CreatedAccount approve(UUID actor, UUID applicationId, String email, String displayName,
            String organizationName, String phone, long version) {
        staff.requireOperator(actor);
        AdminApplication application = read(applicationId, true);
        if (!"NEW".equals(application.status())) {
            throw handled();
        }
        VersionCheck.require(version, application.version());
        AccountService.Provisioned made = accounts.provision(actor, email, displayName, phone,
                OrganizationType.valueOf(application.clientType()), organizationName);
        UUID userId = made.user().getId();
        jdbc.update("""
                update registration_application set status = 'APPROVED', handled_at = :now, handled_by_user_id = :actor,
                    created_user_id = :user, version = version + 1 where id = :id""",
                new MapSqlParameterSource("now", Instant.now().atOffset(ZoneOffset.UTC)).addValue("actor", actor)
                        .addValue("user", userId).addValue("id", applicationId));
        journal.record(actor, "APPLICATION_APPROVED", "APPLICATION", applicationId, made.organization().getName(),
                Map.of("fields", List.of("status")));
        journal.record(actor, "ACCOUNT_CREATED", "ACCOUNT", userId, made.user().getDisplayName(),
                Map.of("kind", application.clientType()));
        return new AdminAccountService.CreatedAccount(adminAccounts.account(userId), made.temporaryPassword());
    }

    @Transactional
    public AdminApplication reject(UUID actor, UUID applicationId, String reason, long version) {
        staff.requireOperator(actor);
        AdminApplication application = read(applicationId, true);
        if (!"NEW".equals(application.status())) {
            throw handled();
        }
        VersionCheck.require(version, application.version());
        jdbc.update("""
                update registration_application set status = 'REJECTED', rejection_reason = :reason, handled_at = :now,
                    handled_by_user_id = :actor, version = version + 1 where id = :id""",
                new MapSqlParameterSource("reason", reason == null || reason.isBlank() ? null : reason.strip())
                        .addValue("now", Instant.now().atOffset(ZoneOffset.UTC)).addValue("actor", actor).addValue("id", applicationId));
        journal.record(actor, "APPLICATION_REJECTED", "APPLICATION", applicationId, application.organizationName(),
                Map.of("fields", List.of("status", "rejectionReason")));
        return read(applicationId, false);
    }

    /** @throws ApiException 409 {@code CONFLICT} unless the application is rejected */
    @Transactional
    public AdminApplication reopen(UUID actor, UUID applicationId, long version) {
        staff.requireOperator(actor);
        AdminApplication application = read(applicationId, true);
        if (!"REJECTED".equals(application.status())) {
            throw ApiException.conflict(ErrorCodes.CONFLICT, "Only a rejected application can be reopened");
        }
        VersionCheck.require(version, application.version());
        jdbc.update("""
                update registration_application set status = 'NEW', rejection_reason = null, handled_at = null,
                    handled_by_user_id = null, version = version + 1 where id = :id""", Map.of("id", applicationId));
        journal.record(actor, "APPLICATION_REOPENED", "APPLICATION", applicationId, application.organizationName(),
                Map.of("fields", List.of("status")));
        return read(applicationId, false);
    }

    private static ApiException handled() {
        return ApiException.of(HttpStatus.CONFLICT, APPLICATION_HANDLED, "The application is already handled");
    }

    private AdminApplication read(UUID id, boolean lock) {
        List<AdminApplication> found = jdbc.query(SELECT + " where a.id = :id" + (lock ? " for update of a" : ""),
                Map.of("id", id), (rs, n) -> map(rs));
        if (found.isEmpty()) {
            throw ApiException.notFound("Application not found");
        }
        return found.getFirst();
    }

    private static AdminApplication map(java.sql.ResultSet rs) throws java.sql.SQLException {
        UUID handler = rs.getObject("handled_by_user_id", UUID.class);
        OffsetDateTime handledAt = rs.getObject("handled_at", OffsetDateTime.class);
        return new AdminApplication(rs.getObject("id", UUID.class), rs.getString("phone"), rs.getString("email"),
                rs.getString("organization_name"), rs.getString("client_type"), rs.getString("status"),
                rs.getString("rejection_reason"), rs.getBoolean("email_taken"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(), handledAt == null ? null : handledAt.toInstant(),
                handler == null ? null : new UserRef(handler, rs.getString("handler_name")),
                rs.getObject("created_user_id", UUID.class), rs.getLong("version"));
    }
}
