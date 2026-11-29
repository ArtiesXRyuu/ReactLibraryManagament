package com.example.LibraryEnd.migration;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;

import db.migration.V2__Validate_legacy_data;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;

/** Explicit operator entry point for an original MySQL schema, before the first Flyway baseline. */
public final class LegacyBaseline {

    private static final Map<String, String> ORIGINAL_TABLES = Map.of(
            "book", "b2ae263affd0532a824b95e9341c51acfcd7a7725bc575b9e46f4f9df17491e5",
            "checkout", "cffd515899a41b7edd23f6f1dd674cc57d105e93b80e4db7b47c5a9bf4b30dcc",
            "history", "1cf6a7d3b7f6d0d4caeb95bcfcb53b4685ea4afa84858cc89b5173582a20cae2",
            "messages", "290782732229f0f949b66fd59367912198ab31140e48ab845649bc98ed186469",
            "review", "5105bb9ac966569cf50a87d7b11c100bef1646f618541df5e9b869e662932340");

    private LegacyBaseline() {
    }

    public static void main(String[] args) throws SQLException {
        if (args.length != 1 || (!"--check".equals(args[0]) && !"--approve-baseline-after-backup".equals(args[0]))) {
            throw new IllegalArgumentException("Use --check or --approve-baseline-after-backup");
        }
        String url = required("SPRING_DATASOURCE_URL");
        String user = required("SPRING_DATASOURCE_USERNAME");
        String password = required("SPRING_DATASOURCE_PASSWORD");
        if ("--check".equals(args[0])) {
            try (var connection = DriverManager.getConnection(url, user, password)) {
                check(connection);
            }
            System.out.println("Original schema and legacy data preflight passed. No baseline recorded.");
            return;
        }
        baseline(url, user, password);
        System.out.println("Original schema baselined at version 1. Migrations have not yet run.");
    }

    static void baseline(String url, String user, String password) throws SQLException {
        try (var connection = DriverManager.getConnection(url, user, password)) {
            check(connection);
        }
        Flyway.configure().dataSource(url, user, password)
                .baselineVersion("1")
                .baselineDescription("Verified original library schema")
                .baselineOnMigrate(false)
                .cleanDisabled(true)
                .load()
                .baseline();
    }

    private static void check(Connection connection) throws SQLException {
        if (!connection.getMetaData().getDatabaseProductName().equals("MySQL")) {
            throw new FlywayException("Legacy baseline requires MySQL");
        }
        try (var statement = connection.createStatement()) {
            Set<String> actual = new HashSet<>();
            try (var rows = statement.executeQuery("""
                    select table_name, table_type, table_collation from information_schema.tables
                    where table_schema = database()
                    """)) {
                while (rows.next()) {
                    if (!"BASE TABLE".equals(rows.getString(2)) || !"latin1_swedish_ci".equals(rows.getString(3))) {
                        throw new FlywayException("Legacy schema has an unexpected table type or default collation");
                    }
                    actual.add(rows.getString(1));
                }
            }
            if (!actual.equals(ORIGINAL_TABLES.keySet())) {
                throw new FlywayException("Legacy schema must contain exactly the five original tables and no migration history");
            }
            try (var rows = statement.executeQuery("""
                    select
                        (select count(*) from information_schema.triggers where trigger_schema = database()) +
                        (select count(*) from information_schema.routines where routine_schema = database()) +
                        (select count(*) from information_schema.events where event_schema = database())
                    """)) {
                if (rows.next() && rows.getInt(1) != 0) {
                    throw new FlywayException("Legacy schema contains additional database objects");
                }
            }
            statement.execute("SET SESSION sql_quote_show_create = 1");
            for (String table : ORIGINAL_TABLES.keySet()) {
                try (var rows = statement.executeQuery("SHOW CREATE TABLE " + table)) {
                    if (!rows.next() || !ORIGINAL_TABLES.get(table).equals(fingerprint(rows.getString(2)))) {
                        throw new FlywayException("Legacy schema differs from the original definition of " + table);
                    }
                }
            }
        }
        V2__Validate_legacy_data.validate(connection);
    }

    private static String fingerprint(String ddl) {
        String canonical = ddl.replaceFirst(" AUTO_INCREMENT=[0-9]+(?=\\s|$)", "");
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Set " + name + " before checking an original schema");
        }
        return value;
    }
}
