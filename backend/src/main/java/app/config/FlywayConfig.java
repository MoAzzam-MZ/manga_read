package app.config;

import org.flywaydb.core.Flyway;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/**
 * Spring Boot 4.2.1 does not auto-configure Flyway, so we wire it manually.
 * Runs migrations on startup against the application DataSource.
 */
@Configuration
public class FlywayConfig {

    @Bean
    public Flyway flyway(DataSource dataSource) {
        return Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .baselineOnMigrate(false)
                .load();
    }

    @Bean
    public FlywayMigrations flywayMigrations(Flyway flyway) {
        return new FlywayMigrations(flyway);
    }

    /**
     * Runs {@code flyway.migrate()} once the context is ready, mirroring
     * Spring Boot's FlywayMigrationInitializer (removed in Boot 4).
     */
    public static class FlywayMigrations implements org.springframework.boot.CommandLineRunner {
        private final Flyway flyway;

        public FlywayMigrations(Flyway flyway) {
            this.flyway = flyway;
        }

        @Override
        public void run(String... args) {
            flyway.migrate();
        }
    }
}
