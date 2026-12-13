package kz.optibuy.identity.service;

import java.nio.charset.StandardCharsets;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * D-42: the first administrator comes from the environment ({@code ADMIN_EMAIL}, {@code ADMIN_PASSWORD}). It runs at every
 * start, in any profile, and acts only if both are set and nobody is staff yet. Before the demo seeding, which
 * takes minutes on a small server: the administrator can sign in as soon as the application answers. The password is never logged; one that breaks the rule of passwords is refused
 * with a clear line in the log, without an administrator and without stopping the application.
 */
@Component
@Order(AdminBootstrap.ORDER)
class AdminBootstrap implements ApplicationRunner {

    static final int ORDER = 50;
    static final int MIN_LENGTH = 12;
    static final int MAX_BYTES = 72;

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final AccountService accounts;
    private final String email;
    private final String password;

    AdminBootstrap(AccountService accounts, @Value("${optibuy.admin.email:}") String email,
            @Value("${optibuy.admin.password:}") String password) {
        this.accounts = accounts;
        this.email = email;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (email.isBlank() || password.isEmpty()) {
            return;
        }
        if (!email.strip().matches("[^@\\s]+@[^@\\s]+") || email.strip().length() > 320) {
            log.error("ADMIN_EMAIL is not an e-mail address: no administrator was made");
            return;
        }
        if (password.length() < MIN_LENGTH || password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            log.error("ADMIN_PASSWORD must have at least {} characters and at most {} bytes: no administrator was made",
                    MIN_LENGTH, MAX_BYTES);
            return;
        }
        try {
            if (accounts.bootstrapAdministrator(email, password)) {
                log.info("The first administrator was made from ADMIN_EMAIL");
            }
        } catch (RuntimeException e) {
            // the message of the exception could hold the e-mail: only its type is logged
            log.error("The first administrator could not be made ({})", e.getClass().getSimpleName());
        }
    }
}
