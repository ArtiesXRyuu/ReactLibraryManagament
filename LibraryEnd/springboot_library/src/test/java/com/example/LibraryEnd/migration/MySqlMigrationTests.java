package com.example.LibraryEnd.migration;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Map;
import java.util.List;
import java.util.regex.Pattern;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MySqlMigrationTests {

    private static final List<String> TABLES = List.of("book", "checkout", "history", "messages", "review");
    private static final String BOOK = "insert into book (id,title,copies,copies_available) values (1,'Test book',4,1)";
    private static final byte[] IMAGE = {(byte) 0xff, 0, 0x42, (byte) 0x80};
    private static final String LEGACY_PREDICATE =
            "user_email = 'fixture|Case' and cast(user_email as binary) = cast('fixture|Case' as binary)";

    @Test
    void initializesFreshAndValidatesVersionHistoryAndChecksums() {
        var database = Database.named("fresh");
        var flyway = database.flyway();
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(5);
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(flyway.validateWithResult().validationSuccessful).isTrue();
        assertThat(database.jdbc().queryForList(
                "select version from flyway_schema_history where success and version is not null order by installed_rank",
                String.class)).containsExactly("1", "2", "3", "4", "5");

        database.jdbc().update("update flyway_schema_history set checksum = checksum + 1 where version = '4'");
        try {
            var result = flyway.validateWithResult();
            assertThat(result.validationSuccessful).isFalse();
            assertThat(result.invalidMigrations).anyMatch(item -> item.errorDetails.errorCode == org.flywaydb.core.api.CoreErrorCode.CHECKSUM_MISMATCH);
        } finally {
            database.jdbc().update("update flyway_schema_history set checksum = checksum - 1 where version = '4'");
        }
    }

    @Test
    void upgradesOnlyAfterGuardedBaselineAndPreservesAllLegacyRows() throws Exception {
        var database = Database.named("legacy");
        JdbcTemplate jdbc = database.jdbc();
        loadOriginal(jdbc);
        jdbc.update("insert into book values (1, ?, 'Writer', 'Original €', 4, 1, 'Test', ?)", "Çöl ve Üzüm", IMAGE);
        for (String subject : List.of("fixture|Case", "fixture|case", "fixture|Case ")) {
            jdbc.update("insert into checkout (user_email,checkout_date,return_date,book_id) values (?,'2024-02-29','2024-03-07',1)", subject);
        }
        jdbc.update("insert into history values (1,'fixture|Case','2024-02-29','2024-03-02','Çöl','Writer','Description',?)", IMAGE);
        jdbc.update("insert into messages values (1,'fixture|Case','Çözüm','Question',NULL,'Response',0)");
        jdbc.update("insert into review values (1,'fixture|Case','2024-02-29 12:34:56.123456',4.25,1,'Review')");
        var before = snapshot(jdbc);
        assertThatThrownBy(() -> database.flyway().migrate()).isInstanceOf(FlywayException.class);
        assertThat(historyExists(jdbc)).isFalse();

        database.baseline();
        assertThat(jdbc.queryForObject("select type from flyway_schema_history where version = '1'", String.class))
                .isEqualTo("BASELINE");
        assertThat(database.flyway().migrate().migrationsExecuted).isEqualTo(4);
        assertThat(snapshot(jdbc)).isEqualTo(before);

        var equivalent = Database.named("compare");
        equivalent.flyway().migrate();
        assertThat(schema(jdbc)).isEqualTo(schema(equivalent.jdbc()));
        assertThat(databaseCollation(jdbc)).isEqualTo(databaseCollation(equivalent.jdbc()))
                .isEqualTo("utf8mb4_0900_ai_ci");
    }

    @Test
    void upgradesAnAlreadyMigratedV4WithoutChangingDomainRows() {
        var database = Database.named("prior");
        Flyway.configure().dataSource(database.url(), database.user(), database.password()).target("4")
                .cleanDisabled(true).load().migrate();
        var jdbc = database.jdbc();
        jdbc.execute(BOOK);
        jdbc.update("""
                insert into checkout (user_email,checkout_date,return_date,book_id)
                values ('fixture|v4','2024-02-29','2024-03-09',1)
                """);
        jdbc.update("""
                insert into history (user_email,checkout_date,returned_date,title)
                values ('fixture|v4','2024-01-01','2024-01-08','Snapshot')
                """);
        var rows = snapshot(jdbc);
        var domainDdl = schema(jdbc);
        var checksums = jdbc.queryForList("select checksum from flyway_schema_history order by installed_rank");
        assertThat(database.flyway().migrate().migrationsExecuted).isEqualTo(1);
        assertThat(database.flyway().validateWithResult().validationSuccessful).isTrue();
        assertThat(snapshot(jdbc)).isEqualTo(rows);
        assertThat(schema(jdbc)).isEqualTo(domainDdl);
        assertThat(jdbc.queryForList("select checksum from flyway_schema_history where version <= '4' order by installed_rank"))
                .isEqualTo(checksums);
        assertThat(jdbc.queryForObject("select count(*) from loan_subject_lock", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("""
                select collation_name from information_schema.columns
                where table_schema=database() and table_name='loan_subject_lock' and column_name='subject'
                """, String.class)).isEqualTo("utf8mb4_0900_bin");
    }

    @ParameterizedTest
    @CsvSource({
            "duplicate,checkout.duplicate_subject_book",
            "orphan,checkout.book_reference",
            "inventory,book.inventory",
            "date,history.returned_date",
            "incomplete,review.rating"
    })
    void rejectsInvalidOriginalDataWithoutCreatingABaseline(String scenario, String finding) throws Exception {
        var database = Database.named("invalid_" + scenario);
        JdbcTemplate jdbc = database.jdbc();
        loadOriginal(jdbc);
        jdbc.execute(BOOK);
        switch (scenario) {
            case "duplicate" -> {
                String checkout = "insert into checkout (user_email,checkout_date,return_date,book_id) values ('fixture|same','2026-01-01','2026-01-08',1)";
                jdbc.update(checkout);
                jdbc.update(checkout);
            }
            case "orphan" -> jdbc.update("""
                    insert into checkout (user_email,checkout_date,return_date,book_id)
                    values ('fixture|orphan','2026-01-01','2026-01-08',9999)
                    """);
            case "inventory" -> jdbc.update("update book set copies=-1, copies_available=10 where id=1");
            case "date" -> jdbc.update("""
                    insert into history (user_email,checkout_date,returned_date,title)
                    values ('fixture|date','2026-01-01','2026-02-30','Book')
                    """);
            case "incomplete" -> jdbc.update("""
                    insert into review (user_email,date,rating,book_id) values ('','2026-01-01 00:00:00',6,1)
                    """);
            default -> throw new IllegalArgumentException("Unexpected scenario");
        }
        var before = snapshot(jdbc);
        var originalSchema = schema(jdbc);
        assertThatThrownBy(database::baseline).isInstanceOf(FlywayException.class).hasMessageContaining(finding);
        assertThat(historyExists(jdbc)).isFalse();
        assertThat(snapshot(jdbc)).isEqualTo(before);
        assertThat(schema(jdbc)).isEqualTo(originalSchema);
    }

    @Test
    void rejectsAnUnverifiedLegacySchema() throws Exception {
        var database = Database.named("drift");
        loadOriginal(database.jdbc());
        database.jdbc().execute("alter table book add column unexpected int");
        assertThatThrownBy(database::baseline).isInstanceOf(FlywayException.class).hasMessageContaining("book");
        assertThat(historyExists(database.jdbc())).isFalse();
    }

    @Test
    void repeatsPreflightDuringMigrationAfterAnExplicitBaseline() throws Exception {
        var database = Database.named("invalid_late");
        JdbcTemplate jdbc = database.jdbc();
        loadOriginal(jdbc);
        database.baseline();
        jdbc.update("insert into book (title,copies,copies_available) values ('Invalid after baseline',1,2)");
        var before = snapshot(jdbc);
        var originalSchema = schema(jdbc);
        assertThatThrownBy(() -> database.flyway().migrate()).isInstanceOf(FlywayException.class)
                .hasRootCauseMessage("Legacy preflight rejected invalid data (counts only): {book.inventory=1}");
        assertThat(snapshot(jdbc)).isEqualTo(before);
        assertThat(schema(jdbc)).isEqualTo(originalSchema);
        assertThat(jdbc.queryForObject("select count(*) from flyway_schema_history where version in ('3','4')", Integer.class)).isZero();
    }

    @Test
    void enforcesConstraintsAndPreservesExactUnicodeIdentityAndImages() {
        var database = Database.named("constraints");
        database.flyway().migrate();
        JdbcTemplate jdbc = database.jdbc();
        jdbc.execute(BOOK);
        String unicode = "İğdır, Şişli, ı, 📚, 你好";
        jdbc.update("update book set description = ?, img = ? where id = 1", unicode, IMAGE);
        assertThat(jdbc.queryForObject("select description from book where id = 1", String.class)).isEqualTo(unicode);
        assertThat(jdbc.queryForObject("select img from book where id = 1", byte[].class)).containsExactly(IMAGE);

        String checkout = "insert into checkout (user_email,checkout_date,return_date,book_id) values (?,'2024-02-29','2024-03-07',?)";
        for (String identity : List.of("fixture|Case", "fixture|case", "fixture|Case ", "fixture|é", "fixture|e\u0301")) {
            jdbc.update(checkout, identity, 1);
        }
        assertThat(jdbc.queryForObject("select count(*) from checkout where " + LEGACY_PREDICATE, Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select pad_attribute from information_schema.collations where collation_name='utf8mb4_0900_bin'", String.class))
                .isEqualTo("NO PAD");
        reject(1062, () -> jdbc.update(checkout, "fixture|Case", 1));
        reject(1452, () -> jdbc.update(checkout, "fixture|missing-book", 99));
        reject(3819, () -> jdbc.update(checkout, " ", 1));
        reject(1406, () -> jdbc.update(checkout, "x".repeat(46), 1));
        reject(1048, () -> jdbc.update("insert into checkout (user_email,checkout_date,return_date,book_id) values (NULL,'2024-02-29','2024-03-07',1)"));
        reject(1292, () -> jdbc.update("insert into checkout (user_email,checkout_date,return_date,book_id) values ('fixture|bad-date','2024-02-30','2024-03-07',1)"));
        reject(3819, () -> jdbc.update("update book set copies = -1 where id=1"));
        reject(3819, () -> jdbc.update("update book set copies_available = -1 where id=1"));
        reject(3819, () -> jdbc.update("update book set copies_available = 5 where id=1"));
        reject(1048, () -> jdbc.update("update book set copies = NULL where id=1"));

        String review = "insert into review (user_email,date,rating,book_id) values (?,'2024-02-29 12:30:00.123456',?,?)";
        jdbc.update(review, "fixture|Case", 0, 1);
        jdbc.update(review, "fixture|case", 5, 1);
        reject(1062, () -> jdbc.update(review, "fixture|Case", 1, 1));
        reject(3819, () -> jdbc.update(review, "fixture|bad-rating", 5.01, 1));
        reject(3819, () -> jdbc.update(review, "fixture|bad-rating", -0.01, 1));
        reject(1048, () -> jdbc.update(review, "fixture|no-rating", null, 1));
        reject(1452, () -> jdbc.update(review, "fixture|missing-book", 2, 99));
        reject(1451, () -> jdbc.update("delete from book where id=1"));
    }

    @Test
    void syntheticDemoSeedIsOptionalAndRepeatable() throws Exception {
        var database = Database.named("demo");
        database.flyway().migrate();
        JdbcTemplate jdbc = database.jdbc();
        assertThat(jdbc.queryForObject("select count(*) from book", Integer.class)).isZero();
        String seed = Files.readString(Path.of("scripts/synthetic-demo-data.sql"));
        for (int run = 0; run < 2; run++) {
            jdbc.execute((ConnectionCallback<Void>) connection -> {
                try (var statement = connection.createStatement()) {
                    for (String sql : seed.split(";")) {
                        if (!sql.isBlank()) {
                            statement.execute(sql);
                        }
                    }
                }
                return null;
            });
        }
        assertThat(jdbc.queryForList("select title from book order by id", String.class))
                .containsExactly("Çevrimdışı Kütüphane", "Test Atlası");
    }

    @Test
    void explainsIndexChoicesForActualQueries() {
        var database = Database.named("indexes");
        database.flyway().migrate();
        JdbcTemplate jdbc = database.jdbc();
        jdbc.execute(BOOK);
        for (int i = 0; i < 120; i++) {
            jdbc.update("insert into book (title,category,copies,copies_available) values (?, ?, 1, 1)",
                    "Synthetic book " + i, "category" + i);
            String subject = "fixture|" + i;
            jdbc.update("insert into checkout (user_email,checkout_date,return_date,book_id) values (?,'2024-02-29','2024-03-07',1)", subject);
            jdbc.update("insert into history (user_email,checkout_date,returned_date,title) values (?,'2024-02-29','2024-03-07','Book')", subject);
            jdbc.update("insert into messages (user_email,title,question,closed) values (?,'Title','Question',?)", subject, i == 3 ? 0 : 1);
            jdbc.update("insert into review (user_email,date,rating,book_id) values (?,'2024-02-29 12:00:00',4,1)", subject);
        }
        explain(jdbc, "category", "select * from book where category='category3'", "ix_book_category");
        explain(jdbc, "current loans", "select * from checkout where user_email='fixture|3' and cast(user_email as binary)=cast('fixture|3' as binary)", "uq_checkout_subject_book");
        explain(jdbc, "history", "select * from history where user_email='fixture|3' and cast(user_email as binary)=cast('fixture|3' as binary) order by id desc limit 5", "ix_history_subject");
        explain(jdbc, "messages", "select * from messages where user_email='fixture|3' and cast(user_email as binary)=cast('fixture|3' as binary) order by id desc limit 5", "ix_messages_subject");
        explain(jdbc, "admin queue", "select * from messages where closed=0 order by id desc limit 5", "ix_messages_closed");
        explain(jdbc, "reviews", "select * from review where book_id=1 order by id desc limit 5", "ix_review_book");
        System.out.println("EXPLAIN title contains: " + jdbc.queryForMap("explain select * from book where title like '%3%'").get("type"));
    }

    private static void explain(JdbcTemplate jdbc, String name, String sql, String index) {
        var row = jdbc.queryForMap("explain " + sql);
        assertThat(String.valueOf(row.get("possible_keys"))).contains(index);
        System.out.printf("EXPLAIN %s: possible=%s chosen=%s access=%s%n",
                name, row.get("possible_keys"), row.get("key"), row.get("type"));
    }

    private static void reject(int mysqlErrorCode, Runnable write) {
        assertThatThrownBy(write::run).isInstanceOf(DataAccessException.class)
                .satisfies(error -> assertThat(NestedExceptionUtils.getMostSpecificCause(error))
                        .isInstanceOfSatisfying(SQLException.class,
                                sql -> assertThat(sql.getErrorCode()).isEqualTo(mysqlErrorCode)));
    }

    private static List<List<Map<String, Object>>> snapshot(JdbcTemplate jdbc) {
        return List.of(
                jdbc.queryForList("select id,title,author,description,copies,copies_available,category,hex(img) as image from book order by id"),
                jdbc.queryForList("select id,user_email,cast(checkout_date as char) as checkout_date,cast(return_date as char) as return_date,book_id from checkout order by id"),
                jdbc.queryForList("select id,user_email,cast(checkout_date as char) as checkout_date,cast(returned_date as char) as returned_date,title,author,description,hex(img) as image from history order by id"),
                jdbc.queryForList("select * from messages order by id"),
                jdbc.queryForList("select id,user_email,cast(date as char) as review_date,rating,book_id,review_description from review order by id"));
    }

    private static List<String> schema(JdbcTemplate jdbc) {
        return TABLES.stream().map(table -> jdbc.queryForObject("show create table " + table,
                (row, n) -> row.getString(2).replaceFirst(" AUTO_INCREMENT=[0-9]+(?=\\s|$)", ""))).toList();
    }

    private static String databaseCollation(JdbcTemplate jdbc) {
        return jdbc.queryForObject("""
                select default_collation_name from information_schema.schemata where schema_name=database()
                """, String.class);
    }

    private static void loadOriginal(JdbcTemplate jdbc) throws Exception {
        jdbc.execute("alter database character set latin1 collate latin1_swedish_ci");
        String original = Files.readString(Path.of("../../mysql/React-Springboot-Add-Tables-Script-1.sql"));
        var definitions = Pattern.compile("(?ms)^CREATE TABLE .*?^\\) ENGINE=[^;]*;").matcher(original);
        int count = 0;
        while (definitions.find()) {
            jdbc.execute(definitions.group());
            count++;
        }
        assertThat(count).isEqualTo(5);
    }

    private static boolean historyExists(JdbcTemplate jdbc) {
        return jdbc.queryForObject("""
                select count(*) from information_schema.tables
                where table_schema=database() and table_name='flyway_schema_history'
                """, Integer.class) != 0;
    }

    private record Database(String url, String user, String password) {
        static Database named(String suffix) {
            String url = System.getenv("LIBRARY_JPA_TEST_URL");
            if (url == null || !url.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/library_jpa_test\\?sslMode=REQUIRED")
                    || !suffix.matches("[a-z_]+")) {
                throw new IllegalStateException("Use scripts/verify-backend.sh with the disposable loopback MySQL fixture");
            }
            return new Database(url.replace("/library_jpa_test?", "/library_" + suffix + "_test?"),
                    System.getenv("LIBRARY_JPA_TEST_USERNAME"), System.getenv("LIBRARY_JPA_TEST_PASSWORD"));
        }

        JdbcTemplate jdbc() {
            return new JdbcTemplate(new DriverManagerDataSource(url, user, password));
        }

        Flyway flyway() {
            return Flyway.configure().dataSource(url, user, password).cleanDisabled(true).baselineOnMigrate(false).load();
        }

        void baseline() throws Exception {
            LegacyBaseline.baseline(url, user, password);
        }
    }
}
