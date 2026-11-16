package kz.optibuy.staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;

import kz.optibuy.IntegrationTestSupport;
import kz.optibuy.shared.api.ApiException;

class StaffAccessTests extends IntegrationTestSupport {

    @Autowired
    StaffAccess staffAccess;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void aUserWhoIsNotStaffHasNoRoleAndGetsNotFound() throws Exception {
        UUID userId = registerAndLogin("plain").id();

        assertThat(staffAccess.roleOf(userId)).isEmpty();
        assertThatThrownBy(() -> staffAccess.requireOperator(userId))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(e.getCode()).isEqualTo("NOT_FOUND");
                });
    }

    @Test
    void anOperatorHasTheRole() throws Exception {
        UUID userId = grantOperator(registerAndLogin("operator").id());

        assertThat(staffAccess.roleOf(userId)).contains(StaffRole.OPERATOR);
        assertThat(staffAccess.requireOperator(userId)).isEqualTo(StaffRole.OPERATOR);
    }

    @Test
    void meShowsTheStaffRoleOrNull() throws Exception {
        TestUser plain = registerAndLogin("me-plain");
        TestUser operator = registerAndLogin("me-operator");
        grantOperator(operator.id());

        plain.client().get("/api/auth/me").andExpect(status().isOk()).andExpect(jsonPath("$.staffRole").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.staffRole").hasJsonPath());
        operator.client().get("/api/auth/me").andExpect(status().isOk()).andExpect(jsonPath("$.staffRole").value("OPERATOR"));
    }

    private UUID grantOperator(UUID userId) {
        jdbc.update("INSERT INTO staff_member (user_id, role, created_at) VALUES (?, 'OPERATOR', now())", userId);
        return userId;
    }
}
