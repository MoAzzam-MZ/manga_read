package app.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Creates the single application user at startup from {@code APP_AUTH_USERNAME} /
 * {@code APP_AUTH_PASSWORD}. If either variable is absent, no user is created
 * (there is no default password). BCrypt-hashed before persisting.
 */
@Component
public class StartupUserInitializer implements CommandLineRunner {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;

    @Value("${APP_AUTH_USERNAME:}")
    private String username;

    @Value("${APP_AUTH_PASSWORD:}")
    private String password;

    public StartupUserInitializer(UserRepository users, PasswordEncoder passwordEncoder) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(String... args) {
        if (this.username.isBlank() || this.password.isBlank()) {
            System.out.println("AUTH_DEBUG StartupUserInitializer: env vars blank, skipping user creation");
            return;
        }
        if (this.users.findByUsername(this.username).isPresent()) {
            System.out.println("AUTH_DEBUG StartupUserInitializer: user " + this.username + " already exists");
            return;
        }
        System.out.println("AUTH_DEBUG StartupUserInitializer: creating user " + this.username);
        User user = new User();
        user.setUsername(this.username);
        user.setPasswordHash(this.passwordEncoder.encode(this.password));
        this.users.save(user);
    }
}
