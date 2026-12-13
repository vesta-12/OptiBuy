package kz.optibuy.identity.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.IntegrationTestSupport;
import kz.optibuy.identity.persistence.UserAccount;
import kz.optibuy.staff.StaffAccess;

/** D-42: the first administrator from the environment. Each test removes the staff of the shared database inside its own rolled-back transaction. */
@Transactional
class AdminBootstrapTests extends IntegrationTestSupport {

    @Autowired
    AccountService accounts;

    @Autowired
    StaffAccess staff;

    @Autowired
    JdbcTemplate template;

    private void noStaff() {
        template.update("delete from staff_member");
    }

    @Test
    void makesTheAdministratorOnlyWhenNobodyIsStaff() {
        noStaff();
        String email = uniqueEmail("admin");

        new AdminBootstrap(accounts, email, "a long enough password").run(null);

        assertThat(staff.isEmpty()).isFalse();
        assertThat(accounts.findByEmail(email)).isPresent();
        String other = uniqueEmail("admin2");
        new AdminBootstrap(accounts, other, "a long enough password").run(null);
        assertThat(accounts.findByEmail(other)).isEmpty();
    }

    @Test
    void anExistingUserBecomesTheOperatorWithoutChangingThePassword() {
        noStaff();
        String email = uniqueEmail("existing-admin");
        UserAccount user = accounts.register(email, "the original password", "Existing");
        String hash = user.getPasswordHash();

        new AdminBootstrap(accounts, email, "another password here").run(null);

        assertThat(staff.staffUserIds()).contains(user.getId());
        assertThat(accounts.findByEmail(email).orElseThrow().getPasswordHash()).isEqualTo(hash);
    }

    @Test
    void aBadPasswordMakesNoAdministratorAndDoesNotFail() {
        noStaff();
        String email = uniqueEmail("weak-admin");

        new AdminBootstrap(accounts, email, "short").run(null);
        new AdminBootstrap(accounts, email, "x".repeat(73)).run(null);
        new AdminBootstrap(accounts, "", "a long enough password").run(null);

        assertThat(staff.isEmpty()).isTrue();
        assertThat(accounts.findByEmail(email)).isEmpty();
    }
}
