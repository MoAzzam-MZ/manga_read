package app;

import static org.assertj.core.api.Assertions.assertThat;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@Testcontainers
class FlywayMigrationTest {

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
    private DataSource dataSource;

    @Test
    void migrationsApplyCleanly() throws Exception {
        try (var conn = dataSource.getConnection()) {
            var actual = tables(conn);
            System.out.println("Tables in public schema: " + actual);
            assertThat(actual).contains("users", "works", "chapters", "categories",
                    "library_entries", "progress", "settings");
        }
    }

    private java.util.Set<String> tables(java.sql.Connection conn) throws Exception {
        try (var ps = conn.prepareStatement(
                "SELECT table_name FROM information_schema.tables WHERE table_schema='public' ORDER BY table_name");
             var rs = ps.executeQuery()) {
            var set = new java.util.TreeSet<String>();
            while (rs.next()) {
                set.add(rs.getString(1));
            }
            return set;
        }
    }

    private boolean tableExists(java.sql.Connection conn, String name) throws Exception {
        try (var ps = conn.prepareStatement(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='public' AND table_name=?")) {
            ps.setString(1, name);
            try (var rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1) == 1;
            }
        }
    }
}
