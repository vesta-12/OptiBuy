package kz.optibuy.identity.service;

import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.identity.persistence.UserAccount;
import kz.optibuy.identity.persistence.UserAccountRepository;

/**
 * Loads a user by e-mail for the password check. The returned principal carries the hash only
 * until Spring Security has verified the password and erased it.
 */
@Service
class IdentityUserDetailsService implements UserDetailsService {

    private final UserAccountRepository users;

    IdentityUserDetailsService(UserAccountRepository users) {
        this.users = users;
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        UserAccount user = users.findByEmail(UserAccount.normalizeEmail(email))
                .orElseThrow(() -> new UsernameNotFoundException("User not found"));
        return AuthenticatedUser.forPasswordCheck(user.getId(), user.getEmail(), user.getDisplayName(),
                user.getPasswordHash());
    }
}
