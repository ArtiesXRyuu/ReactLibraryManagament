package db.migration;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

public class V2__Validate_legacy_data extends BaseJavaMigration {

    private static final Map<String, String> CHECKS = Map.ofEntries(
            Map.entry("book.required_title", "select count(*) from book where title is null"),
            Map.entry("book.inventory", """
                    select count(*) from book where copies is null or copies_available is null
                           or copies < 0 or copies_available < 0 or copies_available > copies
                    """),
            Map.entry("checkout.book_reference", """
                    select count(*) from checkout c left join book b on c.book_id = b.id where b.id is null
                    """),
            Map.entry("review.book_reference", """
                    select count(*) from review r left join book b on r.book_id = b.id where b.id is null
                    """),
            Map.entry("review.rating", "select count(*) from review where rating is null or rating not between 0 and 5"),
            Map.entry("history.required_title", "select count(*) from history where title is null"),
            Map.entry("messages.required_content", "select count(*) from messages where title is null or question is null"),
            Map.entry("messages.closed_flag", "select count(*) from messages where closed is null or closed not in (0, 1)"),
            Map.entry("messages.admin_subject", """
                    select count(*) from messages where admin_email is not null
                    and (char_length(admin_email) > 45 or not regexp_like(convert(admin_email using utf8mb4), '[^[:space:]]'))
                    """));

    private static final Map<String, String> TEXT_COLUMNS = Map.of(
            "book", "title author description category",
            "checkout", "user_email checkout_date return_date",
            "history", "user_email checkout_date returned_date title author description",
            "messages", "user_email title question admin_email response",
            "review", "user_email review_description");

    @Override
    public Integer getChecksum() {
        // Revision of this Java migration. Future validation changes belong in a new migration.
        return 1;
    }

    @Override
    public void migrate(Context context) throws SQLException {
        validate(context.getConnection());
    }

    public static void validate(Connection connection) throws SQLException {
        Map<String, Long> violations = new LinkedHashMap<>();
        for (String name : CHECKS.keySet().stream().sorted().toList()) {
            record(violations, name, count(connection, CHECKS.get(name)));
        }
        for (String table : new String[]{"checkout", "history", "messages", "review"}) {
            record(violations, table + ".subject", count(connection, """
                    select count(*) from %s where user_email is null or char_length(user_email) > 45
                           or not regexp_like(convert(user_email using utf8mb4), '[^[:space:]]')
                    """.formatted(table)));
        }
        for (String table : new String[]{"checkout", "review"}) {
            record(violations, table + ".duplicate_subject_book", count(connection, """
                    select count(*) from (
                        select 1 from %s
                        group by cast(convert(user_email using utf8mb4) as binary), book_id
                        having count(*) > 1
                    ) duplicates
                    """.formatted(table)));
        }
        for (String table : TEXT_COLUMNS.keySet().stream().sorted().toList()) {
            for (String column : TEXT_COLUMNS.get(table).split(" ")) {
                record(violations, table + "." + column + ".encoding", count(connection, """
                        select count(*) from %s where cast(%s as binary)
                            <> cast(convert(convert(%s using utf8mb4) using latin1) as binary)
                        """.formatted(table, column, column)));
            }
        }
        validateDates(connection, violations, "checkout", "checkout_date", "return_date");
        validateDates(connection, violations, "history", "checkout_date", "returned_date");
        validateDates(connection, violations, "review", "date");

        if (!violations.isEmpty()) {
            throw new FlywayException("Legacy preflight rejected invalid data (counts only): " + violations);
        }
    }

    private static long count(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement(); var rows = statement.executeQuery(sql)) {
            rows.next();
            return rows.getLong(1);
        }
    }

    private static void record(Map<String, Long> violations, String key, long count) {
        if (count > 0) {
            violations.put(key, count);
        }
    }

    private static void validateDates(Connection connection, Map<String, Long> violations, String table, String... columns)
            throws SQLException {
        long[] counts = new long[columns.length];
        try (var statement = connection.createStatement()) {
            statement.setFetchSize(Integer.MIN_VALUE); // Stream legacy rows with Connector/J.
            String fields = String.join(", ", Arrays.stream(columns)
                    .map(column -> "cast(" + column + " as char)").toList());
            try (var rows = statement.executeQuery("select " + fields + " from " + table)) {
                while (rows.next()) {
                    for (int i = 0; i < columns.length; i++) {
                        String value = rows.getString(i + 1);
                        if (value != null && table.equals("review") && value.length() >= 10) {
                            value = value.substring(0, 10);
                        }
                        if (!validDate(value)) {
                            counts[i]++;
                        }
                    }
                }
            }
        }
        for (int i = 0; i < columns.length; i++) {
            record(violations, table + "." + columns[i], counts[i]);
        }
    }

    private static boolean validDate(String value) {
        if (value == null || value.length() != 10 || value.charAt(0) == '0') {
            return false;
        }
        try {
            return LocalDate.parse(value).getYear() >= 1000;
        } catch (DateTimeParseException exception) {
            return false;
        }
    }
}
