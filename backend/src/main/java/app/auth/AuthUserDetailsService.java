package app.auth;

import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.stereotype.Service;

/**
 * Loads application users for Spring Security authentication.
 * Password comparison is delegated to DaoAuthenticationProvider + BCryptPasswordEncoder.
 */
@Service
public class AuthUserDetailsService implements UserDetailsService {

    private final UserRepository users;

    public AuthUserDetailsService(UserRepository users) {
        this.users = users;
    }

    @Override
    public UserDetails loadUserByUsername(String username) {
        app.auth.User user = this.users.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("User not found: " + username));
        return org.springframework.security.core.userdetails.User
                .withUsername(user.getUsername())
                .password(user.getPasswordHash())
                .authorities(AuthorityUtils.NO_AUTHORITIES)
                .build();
    }
}
