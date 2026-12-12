package kz.optibuy.identity.api;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.identity.persistence.UserAccount;
import kz.optibuy.identity.service.ApplicationService;
import kz.optibuy.shared.ratelimit.ClientAddress;
import kz.optibuy.shared.ratelimit.RateLimiter;

/**
 * D-42: the form of the landing. Open to everyone (CSRF stays on). The answer is {@code 202} without a body whatever happened:
 * an application was saved, an earlier one was updated, the trap caught a bot, or an account with the e-mail already exists.
 * The limits count before any work ({@code applications-ip}, {@code applications-email}).
 */
@RestController
@RequestMapping("/api/public")
class PublicApplicationController {

    private final ApplicationService applications;
    private final RateLimiter rateLimiter;
    private final ClientAddress clientAddress;
    private final RateLimiter.Policy byAddress;
    private final RateLimiter.Policy byEmail;

    PublicApplicationController(ApplicationService applications, RateLimiter rateLimiter, ClientAddress clientAddress) {
        this.applications = applications;
        this.rateLimiter = rateLimiter;
        this.clientAddress = clientAddress;
        this.byAddress = rateLimiter.policy("applications-ip");
        this.byEmail = rateLimiter.policy("applications-email");
    }

    @PostMapping("/applications")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void submit(@Valid @RequestBody PublicApplicationRequest body, HttpServletRequest request) {
        rateLimiter.acquire(byAddress.subject(clientAddress.of(request)),
                byEmail.subject(UserAccount.normalizeEmail(body.email())));
        if (body.website() != null && !body.website().isBlank()) {
            return;
        }
        applications.submit(body.phone(), body.email(), body.organizationName(), body.clientType());
    }
}
