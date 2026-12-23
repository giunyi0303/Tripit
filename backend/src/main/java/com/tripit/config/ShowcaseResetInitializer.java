package com.tripit.config;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;

/** Explicit, one-time replacement of application data for the approved showcase. */
@Component
@Profile("prod & showcase-reset")
public class ShowcaseResetInitializer implements InitializingBean {
    private static final Logger log = LoggerFactory.getLogger(ShowcaseResetInitializer.class);
    static final String MARKER_TABLE = "tripit_showcase_installations";
    private static final String INSTALLATION = "initial-showcase";
    private final DataSource dataSource;
    private final Resource schema;
    private final Resource seed;
    private final Resource tableList;

    @Autowired
    public ShowcaseResetInitializer(DataSource dataSource) {
        this(dataSource, new ClassPathResource("db/railway-schema.sql"),
                new ClassPathResource("db/railway-showcase-seed.sql"),
                new ClassPathResource("db/railway-showcase-tables.txt"));
    }

    ShowcaseResetInitializer(DataSource dataSource, Resource schema, Resource seed, Resource tableList) {
        this.dataSource = dataSource;
        this.schema = schema;
        this.seed = seed;
        this.tableList = tableList;
    }

    @Override
    public void afterPropertiesSet() throws Exception {
        if (!schema.exists() || !seed.exists() || !tableList.exists()) {
            throw new IllegalStateException("Showcase reset resources are missing; refusing to change data.");
        }
        List<String> tables = Arrays.stream(tableList.getContentAsString(StandardCharsets.UTF_8).split("\\R"))
                .filter(name -> !name.isBlank()).toList();
        if (tables.size() != 31 || new HashSet<>(tables).size() != 31
                || tables.stream().anyMatch(name -> !name.matches("[a-z0-9_]+"))) {
            throw new IllegalStateException("Invalid showcase reset table allowlist.");
        }
        try (Connection connection = dataSource.getConnection()) {
            if (!connection.getMetaData().getDatabaseProductName().equals("MySQL")) {
                throw new IllegalStateException("Showcase reset requires MySQL.");
            }
            String database = connection.getCatalog();
            if (database == null || database.isBlank()) throw new IllegalStateException("No application database selected.");
            String lockName = "tripit-showcase-" + Integer.toUnsignedString(database.hashCode());
            boolean autoCommit = connection.getAutoCommit();
            int foreignKeys = scalar(connection, "SELECT @@FOREIGN_KEY_CHECKS");
            boolean locked = false;
            try {
                locked = namedLock(connection, "SELECT GET_LOCK(?,60)", lockName);
                if (!locked) throw new IllegalStateException("Could not acquire showcase reset lock; no data changed.");
                execute(connection, "CREATE TABLE IF NOT EXISTS " + MARKER_TABLE + " ("
                        + "installation_key VARCHAR(64) PRIMARY KEY, completed_at DATETIME(6) NOT NULL) ENGINE=InnoDB");
                if (scalar(connection, "SELECT COUNT(*) FROM " + MARKER_TABLE
                        + " WHERE installation_key='" + INSTALLATION + "'") != 0) {
                    log.info("SHOWCASE_RESET_ALREADY_APPLIED: preserving existing data. Set SPRING_PROFILES_ACTIVE=prod.");
                    return;
                }
                // Schema DDL runs before data deletion. Missing tables/known migrations only.
                ScriptUtils.executeSqlScript(connection, new EncodedResource(schema, StandardCharsets.UTF_8));
                verifyTransactionalTables(connection, Set.copyOf(tables));
                connection.setAutoCommit(false);
                try {
                    execute(connection, "SET FOREIGN_KEY_CHECKS=0");
                    for (String table : tables) execute(connection, "DELETE FROM `" + table + "`");
                    ScriptUtils.executeSqlScript(connection, new EncodedResource(seed, StandardCharsets.UTF_8));
                    requireCount(connection, "SELECT COUNT(*) FROM members", 13);
                    requireCount(connection, "SELECT COUNT(*) FROM products WHERE status='ON_SALE'", 200);
                    requireCount(connection, "SELECT COUNT(*) FROM products WHERE status='SOLD'", 62);
                    requireCount(connection, "SELECT COUNT(*) FROM purchase_requests WHERE status='COMPLETED'", 62);
                    requireCount(connection, "SELECT COUNT(*) FROM purchase_transfers", 62);
                    requireCount(connection, "SELECT COUNT(*) FROM chat_rooms", 3);
                    requireCount(connection, "SELECT COUNT(*) FROM chat_messages", 12);
                    execute(connection, "INSERT INTO " + MARKER_TABLE
                            + " (installation_key,completed_at) VALUES ('" + INSTALLATION + "',UTC_TIMESTAMP(6))");
                    connection.commit();
                    log.info("SHOWCASE_RESET_COMPLETE: 13 members, 200 active / 62 sold products, 62 transfers, 3 chats. Set SPRING_PROFILES_ACTIVE=prod.");
                } catch (Exception failure) {
                    connection.rollback();
                    log.error("SHOWCASE_RESET_FAILED: data replacement rolled back; initialization did not complete.");
                    throw failure;
                }
            } finally {
                // Restore pooled-connection session state on success, failure and skip.
                try {
                    execute(connection, "SET FOREIGN_KEY_CHECKS=" + foreignKeys);
                    connection.setAutoCommit(autoCommit);
                } finally {
                    if (locked) namedLock(connection, "SELECT RELEASE_LOCK(?)", lockName);
                }
            }
        }
    }

    private void verifyTransactionalTables(Connection connection, Set<String> tables) throws SQLException {
        Set<String> found = new HashSet<>();
        try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(
                "SELECT table_name,engine FROM information_schema.tables WHERE table_schema=DATABASE() AND table_type='BASE TABLE'")) {
            while (rows.next()) {
                String table = rows.getString(1);
                if (!tables.contains(table) && !MARKER_TABLE.equals(table)) {
                    throw new IllegalStateException("Unexpected table " + table + "; refusing to reset this database.");
                }
                if (!"InnoDB".equalsIgnoreCase(rows.getString(2))) {
                    throw new IllegalStateException("Non-transactional table " + table + "; refusing to reset.");
                }
                found.add(table);
            }
        }
        if (!found.containsAll(tables)) throw new IllegalStateException("Showcase schema is incomplete.");
    }

    private static void requireCount(Connection connection, String query, int expected) throws SQLException {
        if (scalar(connection, query) != expected) throw new IllegalStateException("Showcase row count validation failed.");
    }

    private static int scalar(Connection connection, String query) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(query)) {
            if (!rows.next()) throw new SQLException("Expected scalar query result.");
            return rows.getInt(1);
        }
    }

    private static boolean namedLock(Connection connection, String query, String lockName) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setString(1, lockName);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() && rows.getInt(1) == 1;
            }
        }
    }

    private static void execute(Connection connection, String query) throws SQLException {
        try (Statement statement = connection.createStatement()) { statement.execute(query); }
    }
}
