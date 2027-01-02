package app.settings;

import static org.assertj.core.api.Assertions.assertThat;

import java.security.Principal;

import app.auth.User;
import app.auth.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Settings against a real Postgres: the row is written to the {@code settings}
 * table and read back by a brand-new controller instance (nothing cached in memory).
 */
@SpringBootTest(properties = "manga.source.sync-on-startup=false")
@Testcontainers
class SettingsPersistenceTest {

    @SuppressWarnings("resource") // lifecycle owned by @Testcontainers
    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("manga_reader")
            .withUsername("manga_reader")
            .withPassword("manga_reader");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired
    private SettingsController controller;

    @Autowired
    private SettingsRepository settings;

    @Autowired
    private UserRepository users;

    @Test
    void putPersistsToTheDatabaseAndFreshControllerReadsItBack() {
        User user = new User();
        user.setUsername("settings-persistence-reader");
        user.setPasswordHash("x");
        users.save(user);
        Principal principal = () -> "settings-persistence-reader";

        SettingsController.SettingsView saved = controller.put(principal,
                new SettingsController.SettingsView("RTL", "width", "light"));

        assertThat(saved).isEqualTo(new SettingsController.SettingsView("RTL", "width", "light"));
        SettingsEntity row = settings.findById(user.getId()).orElseThrow();
        assertThat(row.getReadingDirection()).isEqualTo("RTL");
        assertThat(row.getFitMode()).isEqualTo("width");
        assertThat(row.getTheme()).isEqualTo("light");

        // a fresh controller has no in-memory state, so this read comes from the DB row
        SettingsController fresh = new SettingsController(settings, users);
        assertThat(fresh.get(principal)).isEqualTo(saved);
    }
}
