package kz.optibuy.identity.service;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.identity.OrganizationType;
import kz.optibuy.identity.persistence.Organization;
import kz.optibuy.identity.persistence.OrganizationRepository;
import kz.optibuy.identity.persistence.UserAccount;
import kz.optibuy.identity.persistence.UserAccountRepository;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.api.PageRequests;
import kz.optibuy.shared.api.VersionCheck;
import kz.optibuy.staff.StaffAccess;
import kz.optibuy.staff.StaffJournal;

/**
 * The accounts of the admin panel (D-42): the list, the card, the creation, the edit, block, password reset and the rename of an
 * organization. Every method starts with {@link StaffAccess#requireOperator}, so a user who is not staff gets 404. Each change
 * writes the journal in the same transaction; the journal holds names of fields, never a phone, an e-mail or a password.
 */
@Service
public class AdminAccountService {

    public static final String SELF_ACTION = "SELF_ACTION";

    public record OrganizationRef(UUID id, String name, String type, String role, long version) {
    }

    public record AdminAccount(UUID id, String email, String displayName, String phone, String kind,
            List<OrganizationRef> organizations, boolean blocked, Instant blockedAt, String blockedReason,
            boolean mustChangePassword, Instant lastLoginAt, Instant createdAt, long version) {
    }

    public record MemberRef(UUID userId, String email, String displayName, String role) {
    }

    public record BranchRef(UUID id, String name, String address, boolean archived) {
    }

    public record OrganizationDetails(UUID id, List<MemberRef> members, List<BranchRef> branches) {
    }

    public record AdminAccountDetails(UUID id, String email, String displayName, String phone, String kind,
            List<OrganizationRef> organizations, boolean blocked, Instant blockedAt, String blockedReason,
            boolean mustChangePassword, Instant lastLoginAt, Instant createdAt, long version,
            List<OrganizationDetails> organizationDetails) {
    }

    /** The password is shown once. */
    public record CreatedAccount(AdminAccount account, String temporaryPassword) {
        @Override
        public String toString() {
            return "CreatedAccount[account=" + account.id() + ", temporaryPassword=***]";
        }
    }

    public record AccountFilter(String q, String kind, Boolean blocked) {
    }

    public record RenamedOrganization(UUID id, String name, OrganizationType type, long version) {
    }

    private static final Map<String, String> SORTABLE = Map.of("createdAt", "u.created_at", "email", "u.email",
            "displayName", "u.display_name", "lastLoginAt", "u.last_login_at");
    private static final Set<String> COLUMNS = Set.of("u.created_at", "u.email", "u.display_name", "u.last_login_at", "u.id");

    /** STAFF if the user has a service role, else the type of the first organization, else NONE. */
    private static final String KIND = """
            (case when u.id = any(cast(string_to_array(:staff, ',') as uuid[])) then 'STAFF'
                  else coalesce((select o.type from organization_membership m join organization o on o.id = m.organization_id
                                 where m.user_id = u.id order by m.created_at, m.id limit 1), 'NONE') end)""";

    private final NamedParameterJdbcTemplate jdbc;
    private final UserAccountRepository users;
    private final OrganizationRepository organizations;
    private final AccountService accounts;
    private final StaffAccess staff;
    private final StaffJournal journal;
    private final SessionTerminator sessions;
    private final PasswordEncoder passwordEncoder;

    AdminAccountService(NamedParameterJdbcTemplate jdbc, UserAccountRepository users, OrganizationRepository organizations,
            AccountService accounts, StaffAccess staff, StaffJournal journal, SessionTerminator sessions,
            PasswordEncoder passwordEncoder) {
        this.jdbc = jdbc;
        this.users = users;
        this.organizations = organizations;
        this.accounts = accounts;
        this.staff = staff;
        this.journal = journal;
        this.sessions = sessions;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional(readOnly = true)
    public Page<AdminAccount> list(UUID actor, AccountFilter filter, Pageable requested) {
        staff.requireOperator(actor);
        Pageable pageable = PageRequests.restrictSort(requested, SORTABLE, Sort.by(Sort.Direction.DESC, "u.created_at"));
        MapSqlParameterSource params = staffParams();
        List<String> where = new ArrayList<>();
        if (filter.q() != null && !filter.q().isBlank()) {
            where.add("(u.email ilike :q or u.display_name ilike :q or coalesce(u.phone, '') ilike :q or exists ("
                    + "select 1 from organization_membership m join organization o on o.id = m.organization_id "
                    + "where m.user_id = u.id and o.name ilike :q))");
            params.addValue("q", AdminSql.contains(filter.q()));
        }
        if (filter.kind() != null && !filter.kind().isBlank()) {
            where.add(KIND + " = :kind");
            params.addValue("kind", filter.kind());
        }
        if (filter.blocked() != null) {
            where.add(filter.blocked() ? "u.blocked_at is not null" : "u.blocked_at is null");
        }
        String condition = where.isEmpty() ? "" : " where " + String.join(" and ", where);
        long total = jdbc.queryForObject("select count(*) from user_account u" + condition, params, Long.class);
        params.addValue("limit", pageable.getPageSize()).addValue("offset", pageable.getOffset());
        List<AdminAccount> items = load("select u.*, " + KIND + " as kind from user_account u" + condition + " order by "
                + AdminSql.orderBy(pageable, COLUMNS, "u.id") + " limit :limit offset :offset", params);
        return new PageImpl<>(items, pageable, total);
    }

    @Transactional(readOnly = true)
    public AdminAccountDetails get(UUID actor, UUID userId) {
        staff.requireOperator(actor);
        AdminAccount account = find(userId);
        List<OrganizationDetails> details = new ArrayList<>();
        for (OrganizationRef organization : account.organizations()) {
            List<MemberRef> members = jdbc.query("""
                    select u.id, u.email, u.display_name, m.role from organization_membership m join user_account u on u.id = m.user_id
                    where m.organization_id = :org order by m.created_at, m.id""", new MapSqlParameterSource("org", organization.id()),
                    (rs, n) -> new MemberRef(rs.getObject("id", UUID.class), rs.getString("email"), rs.getString("display_name"),
                            rs.getString("role")));
            List<BranchRef> branches = jdbc.query("""
                    select id, name, city, street, building, unit, archived from branch where organization_id = :org
                    order by created_at, id""", new MapSqlParameterSource("org", organization.id()), (rs, n) -> {
                        String unit = rs.getString("unit");
                        String address = rs.getString("city") + ", " + rs.getString("street") + ", " + rs.getString("building")
                                + (unit == null || unit.isBlank() ? "" : ", " + unit);
                        return new BranchRef(rs.getObject("id", UUID.class), rs.getString("name"), address, rs.getBoolean("archived"));
                    });
            details.add(new OrganizationDetails(organization.id(), members, branches));
        }
        return new AdminAccountDetails(account.id(), account.email(), account.displayName(), account.phone(), account.kind(),
                account.organizations(), account.blocked(), account.blockedAt(), account.blockedReason(),
                account.mustChangePassword(), account.lastLoginAt(), account.createdAt(), account.version(), details);
    }

    /**
     * @param kind {@code CAFE}, {@code SUPPLIER} or {@code STAFF}
     * @throws FieldValidationException {@code organizationName} is missing for a client
     */
    @Transactional
    public CreatedAccount create(UUID actor, String email, String displayName, String phone, String kind, String organizationName) {
        staff.requireOperator(actor);
        boolean isStaff = "STAFF".equals(kind);
        if (!isStaff && (organizationName == null || organizationName.isBlank())) {
            throw new FieldValidationException("organizationName", "VALIDATION.required");
        }
        OrganizationType type = isStaff ? null : OrganizationType.valueOf(kind);
        AccountService.Provisioned made = accounts.provision(actor, email, displayName, phone, type, isStaff ? null : organizationName);
        UUID userId = made.user().getId();
        journal.record(actor, "ACCOUNT_CREATED", "ACCOUNT", userId, made.user().getDisplayName(), Map.of("kind", kind));
        if (isStaff) {
            staff.grantOperator(actor, userId, made.user().getDisplayName());
        }
        return new CreatedAccount(find(userId), made.temporaryPassword());
    }

    @Transactional
    public AdminAccount update(UUID actor, UUID userId, String email, String displayName, String phone, long version) {
        staff.requireOperator(actor);
        UserAccount user = lock(userId);
        VersionCheck.require(version, user.getVersion());
        List<String> changed = new ArrayList<>();
        boolean emailChanged = false;
        if (email != null && !UserAccount.normalizeEmail(email).equals(user.getEmail())) {
            if (users.existsByEmail(UserAccount.normalizeEmail(email))) {
                throw AccountService.emailTaken();
            }
            user.changeEmail(email);
            changed.add("email");
            emailChanged = true;
        }
        if (displayName != null && !displayName.isBlank() && !displayName.strip().equals(user.getDisplayName())) {
            user.changeDisplayName(displayName);
            changed.add("displayName");
        }
        if (phone != null) {
            String normalized = phone.isBlank() ? null : AccountService.normalizedPhone(phone, "phone");
            if (!java.util.Objects.equals(normalized, user.getPhone())) {
                user.changePhone(normalized);
                changed.add("phone");
            }
        }
        if (changed.isEmpty()) {
            return find(userId);
        }
        try {
            users.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            if (AccountService.violatesEmailUniqueness(e)) {
                throw AccountService.emailTaken();
            }
            throw e;
        }
        if (emailChanged) {
            sessions.terminateAll(userId);
        }
        journal.record(actor, "ACCOUNT_UPDATED", "ACCOUNT", userId, user.getDisplayName(), Map.of("fields", changed));
        return find(userId);
    }

    @Transactional
    public AdminAccount block(UUID actor, UUID userId, String reason) {
        staff.requireOperator(actor);
        refuseSelf(actor, userId);
        UserAccount user = lock(userId);
        if (!user.isBlocked()) {
            user.block(reason == null || reason.isBlank() ? null : reason.strip(), Instant.now());
            users.saveAndFlush(user);
            sessions.terminateAll(userId);
            journal.record(actor, "ACCOUNT_BLOCKED", "ACCOUNT", userId, user.getDisplayName(),
                    Map.of("fields", List.of("blockedAt", "blockedReason")));
        }
        return find(userId);
    }

    @Transactional
    public AdminAccount unblock(UUID actor, UUID userId) {
        staff.requireOperator(actor);
        UserAccount user = lock(userId);
        if (user.isBlocked()) {
            user.unblock();
            users.saveAndFlush(user);
            journal.record(actor, "ACCOUNT_UNBLOCKED", "ACCOUNT", userId, user.getDisplayName(),
                    Map.of("fields", List.of("blockedAt", "blockedReason")));
        }
        return find(userId);
    }

    /** @return the new temporary password, shown once */
    @Transactional
    public String resetPassword(UUID actor, UUID userId) {
        staff.requireOperator(actor);
        refuseSelf(actor, userId);
        UserAccount user = lock(userId);
        String temporary = TemporaryPasswords.generate();
        user.changePasswordHash(passwordEncoder.encode(temporary), true);
        users.saveAndFlush(user);
        sessions.terminateAll(userId);
        journal.record(actor, "ACCOUNT_PASSWORD_RESET", "ACCOUNT", userId, user.getDisplayName(), Map.of("fields", List.of("password")));
        return temporary;
    }

    @Transactional
    public RenamedOrganization renameOrganization(UUID actor, UUID organizationId, String name, long version) {
        staff.requireOperator(actor);
        Organization organization = organizations.findByIdForUpdate(organizationId)
                .orElseThrow(() -> ApiException.notFound("Organization not found"));
        VersionCheck.require(version, organization.getVersion());
        if (!name.strip().equals(organization.getName())) {
            organization.rename(name);
            organizations.saveAndFlush(organization);
            journal.record(actor, "ORGANIZATION_UPDATED", "ORGANIZATION", organizationId, organization.getName(),
                    Map.of("fields", List.of("name")));
        }
        return new RenamedOrganization(organization.getId(), organization.getName(), organization.getType(), organization.getVersion());
    }

    /** Names of users, for {@code UserRef}. */
    @Transactional(readOnly = true)
    public Map<UUID, UserRef> userRefs(Collection<UUID> ids) {
        Map<UUID, UserRef> refs = new HashMap<>();
        Set<UUID> wanted = new java.util.HashSet<>(ids);
        wanted.remove(null);
        if (!wanted.isEmpty()) {
            users.findAllById(wanted).forEach(user -> refs.put(user.getId(), new UserRef(user.getId(), user.getDisplayName())));
        }
        return refs;
    }

    private void refuseSelf(UUID actor, UUID userId) {
        if (actor.equals(userId)) {
            throw ApiException.of(HttpStatus.CONFLICT, SELF_ACTION, "Staff cannot do this to their own account");
        }
    }

    private UserAccount lock(UUID userId) {
        return users.findByIdForUpdate(userId).orElseThrow(() -> ApiException.notFound("Account not found"));
    }

    /** One account without a staff check: for a caller that has made it in its own staff operation. */
    AdminAccount account(UUID userId) {
        return find(userId);
    }

    private AdminAccount find(UUID userId) {
        List<AdminAccount> found = load("select u.*, " + KIND + " as kind from user_account u where u.id = :id",
                staffParams().addValue("id", userId));
        if (found.isEmpty()) {
            throw ApiException.notFound("Account not found");
        }
        return found.getFirst();
    }

    private MapSqlParameterSource staffParams() {
        return new MapSqlParameterSource("staff", String.join(",", staff.staffUserIds().stream().map(UUID::toString).toList()));
    }

    private List<AdminAccount> load(String sql, MapSqlParameterSource params) {
        record Row(UUID id, String email, String displayName, String phone, String kind, Instant blockedAt, String blockedReason,
                boolean mustChange, Instant lastLoginAt, Instant createdAt, long version) {
        }
        List<Row> rows = jdbc.query(sql, params, (rs, n) -> new Row(rs.getObject("id", UUID.class), rs.getString("email"),
                rs.getString("display_name"), rs.getString("phone"), rs.getString("kind"), instant(rs.getObject("blocked_at", OffsetDateTime.class)),
                rs.getString("blocked_reason"), rs.getBoolean("must_change_password"),
                instant(rs.getObject("last_login_at", OffsetDateTime.class)), instant(rs.getObject("created_at", OffsetDateTime.class)),
                rs.getLong("version")));
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<OrganizationRef>> byUser = new LinkedHashMap<>();
        jdbc.query("""
                select m.user_id, o.id, o.name, o.type, m.role, o.version from organization_membership m
                join organization o on o.id = m.organization_id where m.user_id in (:ids) order by m.created_at, m.id""",
                new MapSqlParameterSource("ids", rows.stream().map(Row::id).toList()), rs -> {
                    byUser.computeIfAbsent(rs.getObject("user_id", UUID.class), k -> new ArrayList<>()).add(new OrganizationRef(
                            rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("type"), rs.getString("role"),
                            rs.getLong("version")));
                });
        return rows.stream().map(r -> new AdminAccount(r.id(), r.email(), r.displayName(), r.phone(), r.kind(),
                byUser.getOrDefault(r.id(), List.of()), r.blockedAt() != null, r.blockedAt(), r.blockedReason(), r.mustChange(),
                r.lastLoginAt(), r.createdAt(), r.version())).toList();
    }

    private static Instant instant(OffsetDateTime time) {
        return time == null ? null : time.toInstant();
    }
}
