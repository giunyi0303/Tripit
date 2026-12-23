package com.tripit.config;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs only against an explicitly supplied, disposable local MySQL test database. */
@EnabledIfEnvironmentVariable(named = "TRIPIT_SHOWCASE_TEST_URL",
        matches = "jdbc:mysql://(?:127\\.0\\.0\\.1|localhost):[0-9]+/tripit_showcase_reset_test_[a-z0-9]+")
class ShowcaseResetMySqlTest {
    @Test
    void replacesExistingDataOnceAndRollsBackFailedReplacement() throws Exception {
        var dataSource = new DriverManagerDataSource(System.getenv("TRIPIT_SHOWCASE_TEST_URL"),
                System.getenv("TRIPIT_SHOWCASE_TEST_USER"), System.getenv("TRIPIT_SHOWCASE_TEST_PASSWORD"));
        var jdbc = new JdbcTemplate(dataSource);
        var initializer = new ShowcaseResetInitializer(dataSource);
        // Existing data in an older database is removed as well as initializing an empty schema.
        jdbc.execute("CREATE TABLE posts (id BIGINT AUTO_INCREMENT PRIMARY KEY,title VARCHAR(150) NOT NULL,"
                + "author_name VARCHAR(50) NOT NULL,created_at DATETIME(6) NOT NULL) ENGINE=InnoDB");
        jdbc.update("INSERT INTO posts(title,author_name,created_at) VALUES ('old data','test',UTC_TIMESTAMP(6))");
        initializer.afterPropertiesSet();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM posts", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM members", Integer.class)).isEqualTo(13);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE status='ON_SALE'", Integer.class)).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM purchase_transfers", Integer.class)).isEqualTo(62);
        assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT buyer_id) FROM purchase_requests WHERE seller_id="
                + "(SELECT id FROM members WHERE login_id='ssafy1')", Integer.class)).isEqualTo(7);
        assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT seller_id) FROM purchase_requests WHERE buyer_id="
                + "(SELECT id FROM members WHERE login_id='ssafy2')", Integer.class)).isEqualTo(7);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tripit_showcase_installations", Integer.class)).isEqualTo(1);
        var passwords = PasswordEncoderFactories.createDelegatingPasswordEncoder();
        for (String login : new String[]{"ssafy1", "ssafy2"}) {
            assertThat(passwords.matches("12341234", jdbc.queryForObject(
                    "SELECT password_hash FROM members WHERE login_id=?", String.class, login))).isTrue();
        }

        jdbc.update("INSERT INTO posts(title,author_name,created_at) VALUES ('keep after restart','test',UTC_TIMESTAMP(6))");
        initializer.afterPropertiesSet();
        assertThat(jdbc.queryForObject("SELECT title FROM posts", String.class)).isEqualTo("keep after restart");

        // Simulate a first-run seed failure after DELETE: original data must survive, marker must not.
        jdbc.update("DELETE FROM tripit_showcase_installations");
        var broken = new ShowcaseResetInitializer(dataSource, new ClassPathResource("db/railway-schema.sql"),
                new ByteArrayResource("INSERT INTO nonexistent_showcase_test_table VALUES (1);".getBytes(StandardCharsets.UTF_8)),
                new ClassPathResource("db/railway-showcase-tables.txt"));
        assertThatThrownBy(broken::afterPropertiesSet).isInstanceOf(RuntimeException.class);
        assertThat(jdbc.queryForObject("SELECT title FROM posts", String.class)).isEqualTo("keep after restart");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM products", Integer.class)).isEqualTo(262);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM purchase_transfers", Integer.class)).isEqualTo(62);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tripit_showcase_installations", Integer.class)).isZero();

        // Retry after failure succeeds; it is not incorrectly marked as already complete.
        initializer.afterPropertiesSet();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM posts", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tripit_showcase_installations", Integer.class)).isEqualTo(1);
        try (var connection = dataSource.getConnection(); var statement = connection.createStatement()) {
            // Cross-table foreign keys still work after initialization.
            assertThatThrownBy(() -> statement.executeUpdate("INSERT INTO purchase_transfers VALUES (-1,'invalid')"))
                    .isInstanceOf(java.sql.SQLException.class);
        }
        jdbc.update("DELETE FROM tripit_showcase_installations");
        jdbc.execute("CREATE TABLE unrelated_test_data (id INT) ENGINE=InnoDB");
        assertThatThrownBy(initializer::afterPropertiesSet).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Unexpected table");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM products", Integer.class)).isEqualTo(262);
    }
}
