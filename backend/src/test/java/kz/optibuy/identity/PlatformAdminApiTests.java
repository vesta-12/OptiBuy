package kz.optibuy.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.ApiClient;
import kz.optibuy.IntegrationTestSupport;

/** D-42: applications, accounts, blocking, the own account, the journal. The matrix of access of every route is in the route registry. */
@RecordApplicationEvents
class PlatformAdminApiTests extends IntegrationTestSupport {

    @Autowired
    ApplicationEvents events;

    private record Account(UUID id, String email, String password) {
    }

    private TestUser operator() throws Exception {
        TestUser user = registerAndLogin("operator");
        jdbc.update("insert into staff_member (user_id, role, created_at) values (?, 'OPERATOR', now())", user.id());
        return user;
    }

    private Account createCafe(TestUser operator, String label) throws Exception {
        String email = uniqueEmail(label);
        ResultActions created = operator.client().post("/api/admin/accounts", Map.of("email", email, "displayName", "Client " + label,
                "phone", "8 701 123 45 67", "kind", "CAFE", "organizationName", "Cafe " + label + " " + UUID.randomUUID()));
        created.andExpect(status().isCreated()).andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.account.kind").value("CAFE")).andExpect(jsonPath("$.account.phone").value("+77011234567"))
                .andExpect(jsonPath("$.account.mustChangePassword").value(true))
                .andExpect(jsonPath("$.account.organizations[0].role").value("OWNER"));
        String json = body(created);
        return new Account(UUID.fromString(JsonPath.read(json, "$.account.id")), email, JsonPath.read(json, "$.temporaryPassword"));
    }

    private ApiClient signIn(Account account, String password) throws Exception {
        ApiClient client = newClient();
        client.post("/api/auth/login", Map.of("email", account.email(), "password", password)).andExpect(status().isOk());
        return client;
    }

    private ApiClient signInAgain(TestUser user) throws Exception {
        ApiClient client = newClient();
        client.post("/api/auth/login", Map.of("email", user.email(), "password", PASSWORD)).andExpect(status().isOk());
        return client;
    }

    private UUID submitApplication(String email) throws Exception {
        newClient().post("/api/public/applications", Map.of("phone", "+7 (701) 111-22-33", "email", email,
                "organizationName", "Landing cafe", "clientType", "CAFE")).andExpect(status().isAccepted());
        return jdbc.queryForObject("select id from registration_application where email = ? and status = 'NEW'", UUID.class, email);
    }

    private long versionOf(TestUser operator, UUID accountId) throws Exception {
        return ((Number) JsonPath.read(body(operator.client().get("/api/admin/accounts/" + accountId)), "$.version")).longValue();
    }

    private long sessionCount(UUID userId) {
        return jdbc.queryForObject("select count(*) from spring_session where principal_name = ?", Long.class, userId.toString());
    }

    // ------------------------------------------------------------------------------------------------ the form

    @Test
    void theFormStoresANormalizedPhoneAndUpdatesTheOpenApplicationOfTheSameEmail() throws Exception {
        String email = uniqueEmail("landing");
        ResultActions first = newClient().post("/api/public/applications", Map.of("phone", "8 (701) 111-22-33", "email", email.toUpperCase(),
                "organizationName", "First", "clientType", "CAFE"));
        first.andExpect(status().isAccepted());
        assertThat(body(first)).isEmpty();
        newClient().post("/api/public/applications", Map.of("phone", "7011112244", "email", email, "organizationName", "Second",
                "clientType", "SUPPLIER")).andExpect(status().isAccepted());

        List<Map<String, Object>> rows = jdbc.queryForList(
                "select phone, organization_name, client_type from registration_application where email = ?", email);
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst()).containsEntry("phone", "+77011112244").containsEntry("organization_name", "Second")
                .containsEntry("client_type", "SUPPLIER");
    }

    @Test
    void theFormAnswersTheSameWhateverHappens() throws Exception {
        TestUser existing = registerAndLogin("landing-existing");
        ResultActions known = newClient().post("/api/public/applications", Map.of("phone", "+77011112233", "email", existing.email(),
                "organizationName", "Known", "clientType", "CAFE"));
        ResultActions unknown = newClient().post("/api/public/applications", Map.of("phone", "+77011112233", "email", uniqueEmail("unknown"),
                "organizationName", "Unknown", "clientType", "CAFE"));
        ResultActions bot = newClient().post("/api/public/applications", Map.of("phone", "+77011112233", "email", uniqueEmail("bot"),
                "organizationName", "Bot", "clientType", "CAFE", "website", "http://spam.example"));

        for (ResultActions answer : List.of(known, unknown, bot)) {
            answer.andExpect(status().isAccepted());
            assertThat(body(answer)).isEmpty();
        }
    }

    @Test
    void theHoneypotSavesNothing() throws Exception {
        String email = uniqueEmail("honeypot");
        newClient().post("/api/public/applications", Map.of("phone", "+77011112233", "email", email, "organizationName", "Bot",
                "clientType", "CAFE", "website", "http://spam.example")).andExpect(status().isAccepted());

        assertThat(jdbc.queryForObject("select count(*) from registration_application where email = ?", Long.class, email)).isZero();
    }

    @Test
    void aPhoneThatIsNotKazakhIsRefused() throws Exception {
        newClient().post("/api/public/applications", Map.of("phone", "12345", "email", uniqueEmail("phone"), "organizationName", "X",
                "clientType", "CAFE")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("phone"));
    }

    @Test
    void theFormNeedsCsrf() throws Exception {
        newClient().postWithoutCsrf("/api/public/applications", Map.of("phone", "+77011112233", "email", uniqueEmail("csrf"),
                "organizationName", "X", "clientType", "CAFE")).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------------------------------------ applications

    @Test
    void approvalMakesTheUserTheOrganizationAndTheOwnerOnce() throws Exception {
        TestUser operator = operator();
        UUID id = submitApplication(uniqueEmail("approve"));
        operator.client().get("/api/admin/applications/" + id).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("NEW"))
                .andExpect(jsonPath("$.emailTaken").value(false)).andExpect(jsonPath("$.phone").value("+77011112233"));
        String approvedEmail = uniqueEmail("approved");
        Map<String, Object> approve = Map.of("email", approvedEmail, "displayName", "Approved", "organizationName", "Approved org",
                "phone", "+77011112233", "version", 0);

        events.clear();
        ResultActions approved = operator.client().post("/api/admin/applications/" + id + "/approve", approve);
        approved.andExpect(status().isCreated()).andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.account.email").value(approvedEmail)).andExpect(jsonPath("$.account.kind").value("CAFE"));
        String password = JsonPath.read(body(approved), "$.temporaryPassword");
        assertThat(password).hasSize(16);
        UUID userId = UUID.fromString(JsonPath.read(body(approved), "$.account.id"));

        assertThat(events.stream(OrganizationCreatedByStaff.class)).singleElement().satisfies(event -> {
            assertThat(event.type()).isEqualTo(OrganizationType.CAFE);
            assertThat(event.name()).isEqualTo("Approved org");
            assertThat(event.actorId()).isEqualTo(operator.id());
        });
        newClient().post("/api/auth/login", Map.of("email", approvedEmail, "password", password)).andExpect(status().isOk())
                .andExpect(jsonPath("$.mustChangePassword").value(true)).andExpect(jsonPath("$.memberships[0].role").value("OWNER"))
                .andExpect(jsonPath("$.phone").value("+77011112233"));
        assertThat(jdbc.queryForObject("select password_hash from user_account where id = ?", String.class, userId)).doesNotContain(password);
        operator.client().get("/api/admin/applications/" + id).andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.createdUserId").value(userId.toString()))
                .andExpect(jsonPath("$.handledBy.id").value(operator.id().toString()));

        operator.client().post("/api/admin/applications/" + id + "/approve", approve).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("APPLICATION_HANDLED"));
    }

    @Test
    void approvalWithATakenEmailChangesNothing() throws Exception {
        TestUser operator = operator();
        UUID id = submitApplication(uniqueEmail("taken"));
        operator.client().post("/api/admin/applications/" + id + "/approve", Map.of("email", operator.email(), "displayName", "X",
                "organizationName", "X", "phone", "+77011112233", "version", 0)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_TAKEN"));

        assertThat(jdbc.queryForObject("select status from registration_application where id = ?", String.class, id)).isEqualTo("NEW");
    }

    @Test
    void rejectAndReopenFollowTheStatusAndTheVersion() throws Exception {
        TestUser operator = operator();
        UUID id = submitApplication(uniqueEmail("reject"));
        operator.client().post("/api/admin/applications/" + id + "/reopen", Map.of("version", 0)).andExpect(status().isConflict());
        operator.client().post("/api/admin/applications/" + id + "/reject", Map.of("reason", "spam", "version", 5))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
        operator.client().post("/api/admin/applications/" + id + "/reject", Map.of("reason", "spam", "version", 0))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.rejectionReason").value("spam"));
        operator.client().get("/api/admin/applications?status=REJECTED&sort=createdAt,desc&size=100").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.id=='" + id + "')]").isNotEmpty());
        operator.client().post("/api/admin/applications/" + id + "/reopen", Map.of("version", 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NEW")).andExpect(jsonPath("$.handledAt").value(org.hamcrest.Matchers.nullValue()));
    }

    // ------------------------------------------------------------------------------------------------ isolation

    @Test
    void aCafeOwnerGetsNotFoundOnEveryAdminRouteAndAnAnonymousVisitorGetsUnauthorized() throws Exception {
        TestUser owner = registerAndLogin("not-staff");
        createOrganization(owner, "Not staff cafe", "CAFE");
        UUID any = UUID.randomUUID();
        for (String path : List.of("/api/admin/applications", "/api/admin/applications/" + any, "/api/admin/accounts",
                "/api/admin/accounts/" + any, "/api/admin/settings", "/api/admin/audit-log")) {
            owner.client().get(path).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
            newClient().get(path).andExpect(status().isUnauthorized());
        }
        owner.client().post("/api/admin/accounts/" + any + "/block", Map.of()).andExpect(status().isNotFound());
        owner.client().send(org.springframework.http.HttpMethod.PUT, "/api/admin/settings", Map.of("showDemoData", false, "version", 0)).andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------------------------------------ blocking

    @Test
    void aBlockedUsersLiveSessionStopsAtOnceAndSignInIsRefusedOnlyWithTheRightPassword() throws Exception {
        TestUser operator = operator();
        Account account = createCafe(operator, "block");
        ApiClient live = signIn(account, account.password());
        live.get("/api/auth/me").andExpect(status().isOk());

        operator.client().post("/api/admin/accounts/" + account.id() + "/block", Map.of("reason", "abuse")).andExpect(status().isOk())
                .andExpect(jsonPath("$.blocked").value(true)).andExpect(jsonPath("$.blockedReason").value("abuse"));

        live.get("/api/auth/me").andExpect(status().isUnauthorized());
        newClient().post("/api/auth/login", Map.of("email", account.email(), "password", account.password()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCOUNT_BLOCKED"));
        newClient().post("/api/auth/login", Map.of("email", account.email(), "password", "wrong password here"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        assertThat(sessionCount(account.id())).isZero();

        operator.client().post("/api/admin/accounts/" + account.id() + "/unblock", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.blocked").value(false));
        signIn(account, account.password()).get("/api/auth/me").andExpect(status().isOk());
    }

    @Test
    void staffCannotBlockOrResetItself() throws Exception {
        TestUser operator = operator();
        operator.client().post("/api/admin/accounts/" + operator.id() + "/block", Map.of()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SELF_ACTION"));
        operator.client().post("/api/admin/accounts/" + operator.id() + "/reset-password", null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SELF_ACTION"));
    }

    @Test
    void resetPasswordClosesSessionsAndMakesTheNewPasswordTemporary() throws Exception {
        TestUser operator = operator();
        Account account = createCafe(operator, "reset");
        ApiClient live = signIn(account, account.password());

        ResultActions reset = operator.client().post("/api/admin/accounts/" + account.id() + "/reset-password", null);
        reset.andExpect(status().isOk()).andExpect(header().string("Cache-Control", containsString("no-store")));
        String fresh = JsonPath.read(body(reset), "$.temporaryPassword");

        live.get("/api/auth/me").andExpect(status().isUnauthorized());
        newClient().post("/api/auth/login", Map.of("email", account.email(), "password", account.password())).andExpect(status().isUnauthorized());
        signIn(account, fresh).get("/api/auth/me").andExpect(jsonPath("$.mustChangePassword").value(true));
    }

    @Test
    void anEmailChangeClosesSessionsAndATakenEmailIsRefused() throws Exception {
        TestUser operator = operator();
        Account account = createCafe(operator, "email");
        ApiClient live = signIn(account, account.password());
        long version = versionOf(operator, account.id());
        String changed = uniqueEmail("changed");

        operator.client().patch("/api/admin/accounts/" + account.id(), Map.of("email", operator.email(), "version", version))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EMAIL_TAKEN"));
        live.get("/api/auth/me").andExpect(status().isOk());
        operator.client().patch("/api/admin/accounts/" + account.id(), Map.of("email", changed, "version", version))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(changed));

        live.get("/api/auth/me").andExpect(status().isUnauthorized());
        newClient().post("/api/auth/login", Map.of("email", changed, "password", account.password())).andExpect(status().isOk());
    }

    @Test
    void theCardShowsMembersAndBranchesAndTheListFilters() throws Exception {
        TestUser operator = operator();
        Account account = createCafe(operator, "card");

        operator.client().get("/api/admin/accounts/" + account.id()).andExpect(status().isOk())
                .andExpect(jsonPath("$.organizationDetails[0].members[0].email").value(account.email()))
                .andExpect(jsonPath("$.organizationDetails[0].branches").isArray());
        operator.client().get("/api/admin/accounts?q=" + account.email().substring(0, 12) + "&kind=CAFE&blocked=false&sort=email,asc")
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[?(@.id=='" + account.id() + "')]").isNotEmpty());
        operator.client().get("/api/admin/accounts?kind=STAFF&size=100").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.id=='" + operator.id() + "')]").isNotEmpty());
        operator.client().get("/api/admin/accounts?sort=passwordHash").andExpect(status().isBadRequest());
    }

    @Test
    void aStaffAccountBecomesAnOperatorAndTheOrganizationOfAClientIsRenamed() throws Exception {
        TestUser operator = operator();
        String email = uniqueEmail("staff-new");
        ResultActions created = operator.client().post("/api/admin/accounts",
                Map.of("email", email, "displayName", "New staff", "kind", "STAFF"));
        created.andExpect(status().isCreated()).andExpect(jsonPath("$.account.kind").value("STAFF"));
        UUID staffId = UUID.fromString(JsonPath.read(body(created), "$.account.id"));
        assertThat(jdbc.queryForObject("select role from staff_member where user_id = ?", String.class, staffId)).isEqualTo("OPERATOR");
        assertThat(jdbc.queryForObject("select count(*) from staff_action where action = 'STAFF_ROLE_GRANTED' and entity_id = ?",
                Long.class, staffId)).isEqualTo(1L);
        operator.client().post("/api/admin/accounts", Map.of("email", uniqueEmail("no-org"), "displayName", "X", "kind", "CAFE"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("organizationName"));

        Account cafe = createCafe(operator, "rename");
        String organization = JsonPath.read(body(operator.client().get("/api/admin/accounts/" + cafe.id())), "$.organizations[0].id");
        operator.client().patch("/api/admin/organizations/" + organization, Map.of("name", "Renamed by staff", "version", 0))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Renamed by staff"))
                .andExpect(jsonPath("$.type").value("CAFE")).andExpect(jsonPath("$.version").value(1));
        operator.client().patch("/api/admin/organizations/" + organization, Map.of("name", "Again", "version", 0))
                .andExpect(status().isConflict());
    }

    // ------------------------------------------------------------------------------------------------ own account

    @Test
    void aSignInSetsTheLastLoginWithoutTouchingTheVersion() throws Exception {
        TestUser user = registerAndLogin("last-login");

        assertThat(jdbc.queryForObject("select last_login_at is not null from user_account where id = ?", Boolean.class, user.id())).isTrue();
        assertThat(jdbc.queryForObject("select version from user_account where id = ?", Long.class, user.id())).isZero();
    }

    @Test
    void patchMeChangesNameAndPhoneAndMeIsFreshEvenInAnOldSession() throws Exception {
        TestUser user = registerAndLogin("patch-me");
        ApiClient other = signInAgain(user);

        user.client().patch("/api/auth/me", Map.of("displayName", "  Fresh Name ", "phone", "8 701 000 11 22")).andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Fresh Name")).andExpect(jsonPath("$.phone").value("+77010001122"));
        other.get("/api/auth/me").andExpect(jsonPath("$.displayName").value("Fresh Name"));
        user.client().patch("/api/auth/me", Map.of("phone", "")).andExpect(jsonPath("$.phone").value(org.hamcrest.Matchers.nullValue()));
        user.client().patch("/api/auth/me", Map.of("phone", "123")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("phone"));
        user.client().patch("/api/auth/me", Map.of("displayName", " ")).andExpect(status().isBadRequest());
    }

    @Test
    void changingThePasswordClosesTheOtherSessionsAndKeepsThisOne() throws Exception {
        TestUser user = registerAndLogin("password");
        ApiClient other = signInAgain(user);

        user.client().post("/api/auth/me/password", Map.of("currentPassword", "not the password", "newPassword", "a brand new password"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("currentPassword"));
        user.client().post("/api/auth/me/password", Map.of("currentPassword", PASSWORD, "newPassword", "short"))
                .andExpect(status().isBadRequest());
        user.client().post("/api/auth/me/password", Map.of("currentPassword", PASSWORD, "newPassword", "a brand new password"))
                .andExpect(status().isNoContent());

        user.client().get("/api/auth/me").andExpect(status().isOk());
        other.get("/api/auth/me").andExpect(status().isUnauthorized());
        newClient().post("/api/auth/login", Map.of("email", user.email(), "password", PASSWORD)).andExpect(status().isUnauthorized());
        newClient().post("/api/auth/login", Map.of("email", user.email(), "password", "a brand new password")).andExpect(status().isOk());
    }

    // ------------------------------------------------------------------------------------------------ journal and settings

    @Test
    void theJournalHoldsFieldNamesOnlyAndNoPersonalData() throws Exception {
        TestUser operator = operator();
        Account account = createCafe(operator, "journal");
        long version = versionOf(operator, account.id());
        operator.client().patch("/api/admin/accounts/" + account.id(), Map.of("phone", "+77019998877", "version", version))
                .andExpect(status().isOk());
        operator.client().post("/api/admin/accounts/" + account.id() + "/block", Map.of("reason", "very private reason"))
                .andExpect(status().isOk());
        ResultActions reset = operator.client().post("/api/admin/accounts/" + account.id() + "/reset-password", null);
        String temporary = JsonPath.read(body(reset), "$.temporaryPassword");

        ResultActions log = operator.client().get("/api/admin/audit-log?entityId=" + account.id() + "&sort=at,asc");
        log.andExpect(status().isOk());
        List<String> actions = JsonPath.read(body(log), "$.items[*].action");
        assertThat(actions).containsExactly("ACCOUNT_CREATED", "ACCOUNT_UPDATED", "ACCOUNT_BLOCKED", "ACCOUNT_PASSWORD_RESET");
        log.andExpect(jsonPath("$.items[0].actor.id").value(operator.id().toString()))
                .andExpect(jsonPath("$.items[1].details.fields[0]").value("phone"));
        String json = body(log);
        assertThat(json).doesNotContain(account.email(), "77019998877", "very private reason", temporary, account.password());
        String stored = jdbc.queryForList("select details::text from staff_action where entity_id = ?", String.class, account.id()).toString();
        assertThat(stored).doesNotContain(account.email(), "7701", temporary, "very private reason");
    }

    @Test
    void settingsAreReadAndChangedWithTheVersion() throws Exception {
        TestUser operator = operator();
        jdbc.update("update platform_setting set show_demo_data = true, version = version + 1 where id = 1");
        long version = ((Number) JsonPath.read(body(operator.client().get("/api/admin/settings")), "$.version")).longValue();

        operator.client().send(org.springframework.http.HttpMethod.PUT, "/api/admin/settings", Map.of("showDemoData", false, "version", version + 7)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
        operator.client().send(org.springframework.http.HttpMethod.PUT, "/api/admin/settings", Map.of("showDemoData", false, "version", version)).andExpect(status().isOk())
                .andExpect(jsonPath("$.showDemoData").value(false)).andExpect(jsonPath("$.updatedBy.id").value(operator.id().toString()));
        operator.client().get("/api/admin/audit-log?entityType=SETTINGS").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].action").value("SETTINGS_UPDATED"));
        jdbc.update("update platform_setting set show_demo_data = true, version = version + 1 where id = 1");
    }
}
