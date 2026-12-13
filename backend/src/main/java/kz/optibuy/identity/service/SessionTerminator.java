package kz.optibuy.identity.service;

import java.util.UUID;

import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.stereotype.Component;

/**
 * Ends the sessions of a user in the session store (Spring Session JDBC). The principal name of a session is the user id
 * ({@code AuthenticatedUser#getUsername}), not the e-mail, so a change of e-mail does not change which sessions are found.
 */
@Component
public class SessionTerminator {

    private final FindByIndexNameSessionRepository<?> sessions;

    SessionTerminator(FindByIndexNameSessionRepository<?> sessions) {
        this.sessions = sessions;
    }

    /** Deletes every session of the user. */
    public void terminateAll(UUID userId) {
        terminateAllExcept(userId, null);
    }

    /** Deletes every session of the user but the one with this id ({@code null}: none is kept). */
    public void terminateAllExcept(UUID userId, String keptSessionId) {
        for (String id : sessions.findByPrincipalName(userId.toString()).keySet()) {
            if (!id.equals(keptSessionId)) {
                sessions.deleteById(id);
            }
        }
    }
}
