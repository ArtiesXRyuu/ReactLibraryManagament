package com.example.demo;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.interfaces.RSAPrivateKey;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import com.example.LibraryEnd.LibraryEndApplication;
import com.example.LibraryEnd.service.BookService;
import com.example.LibraryEnd.service.LoanPolicy;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jwt.JWTClaimsSet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = {LibraryEndApplication.class, LoanConcurrencyTests.FixedBusinessTime.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "server.address=127.0.0.1",
            "spring.jpa.hibernate.ddl-auto=validate",
            "spring.datasource.hikari.connection-init-sql=SET SESSION innodb_lock_wait_timeout=7",
            "okta.oauth2.issuer=${LIBRARY_TEST_OIDC_ISSUER:https://127.0.0.1:1}"
        })
class LoanConcurrencyTests {

    private static final LocalDate TODAY = LocalDate.of(2024, 2, 22);
    private static final String SUBJECT_A = "concurrency|Owner";
    private static final String SUBJECT_B = "concurrency|owner";
    private static final String BOOKS = "/api/books/secure/";
    private static final String ADMIN = "/api/admin/secure/";
    private static final String IMAGE = "data:image/png;base64,c3ludGhldGlj";
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    @Autowired private JdbcTemplate jdbc;
    @Autowired private BookService bookService;
    @Autowired private ObjectMapper json;
    @Autowired private DataSource dataSource;
    @LocalServerPort private int port;
    @Value("${okta.oauth2.issuer}") private String issuer;
    @Value("${okta.oauth2.audience}") private String audience;

    private static RSAPrivateKey signingKey;
    private final List<BookFixture> fixtures = new ArrayList<>();
    private String owner;
    private String other;
    private String admin;

    @DynamicPropertySource
    static void configureServices(DynamicPropertyRegistry properties) {
        IsolatedHttpFixture.configureDisposableServices(properties);
    }

    @BeforeAll
    static void readSigningKey() throws Exception {
        signingKey = IsolatedHttpFixture.readTestKey();
    }

    @BeforeEach
    void warmTokenVerifier() throws Exception {
        owner = token(SUBJECT_A, null);
        other = token(SUBJECT_B, null);
        admin = token("concurrency|admin", "admin");
        assertThat(send(new Operation("GET", BOOKS + "currentloans/count", owner)).statusCode()).isEqualTo(200);
    }

    @AfterEach
    void removeSyntheticRows() {
        for (BookFixture book : fixtures) {
            jdbc.update("delete from checkout where book_id=?", book.id());
            jdbc.update("delete from review where book_id=?", book.id());
            jdbc.update("delete from history where title=?", book.title());
            jdbc.update("delete from book where id=?", book.id());
        }
    }

    @Test
    void con01_onlyOneUserClaimsTheLastCopy() throws Exception {
        var book = book(1, 1);
        var responses = race(book, loan("checkout", book, owner), loan("checkout", book, other));
        assertThat(statuses(responses)).containsExactlyInAnyOrder(200, 409);
        assertThat(responses.stream().filter(response -> response.statusCode() == 409).findFirst().orElseThrow().body())
                .contains("No available copy");
        assertStock(book, 1, 0, 1, 0);
    }

    @Test
    void con02_sameUserCannotBorrowTheSameBookTwice() throws Exception {
        var book = book(2, 2);
        var responses = race(book, loan("checkout", book, owner), loan("checkout", book, owner));
        assertThat(statuses(responses)).containsExactlyInAnyOrder(200, 409);
        assertThat(responses.stream().filter(response -> response.statusCode() == 409).findFirst().orElseThrow().body())
                .contains("already checked out");
        assertStock(book, 2, 1, 1, 0);
        assertThat(jdbc.queryForList("select user_email from checkout where book_id=?", String.class, book.id()))
                .containsExactly(SUBJECT_A);
    }

    @Test
    void con03_fourUsersCanBorrowFourCopiesConcurrently() throws Exception {
        var book = book(4, 4);
        var responses = race(book, loan("checkout", book, owner), loan("checkout", book, other),
                loan("checkout", book, token("concurrency|third", null)),
                loan("checkout", book, token("concurrency|fourth", null)));
        assertThat(statuses(responses)).containsExactly(200, 200, 200, 200);
        assertStock(book, 4, 0, 4, 0);
        assertThat(jdbc.queryForList("select user_email from checkout where book_id=?", String.class, book.id()))
                .containsExactlyInAnyOrder(SUBJECT_A, SUBJECT_B, "concurrency|third", "concurrency|fourth");
    }

    @Test
    void con04_twoReturnsIncreaseStockAndWriteHistoryOnlyOnce() throws Exception {
        var book = book(1, 0);
        seedLoan(book, SUBJECT_A, TODAY.plusDays(1));
        assertThat(statuses(race(book, loan("return", book, owner), loan("return", book, owner))))
                .containsExactlyInAnyOrder(200, 404);
        assertThat(send(loan("return", book, owner)).statusCode()).isEqualTo(404);
        assertStock(book, 1, 1, 0, 1);
        assertThat(jdbc.queryForObject("select user_email from history where title=?", String.class, book.title())).isEqualTo(SUBJECT_A);
        assertThat(jdbc.queryForObject("select hex(img) from history where title=?", String.class, book.title()))
                .isEqualTo(java.util.HexFormat.of().withUpperCase().formatHex(IMAGE.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertThat(jdbc.queryForObject("select cast(checkout_date as char) from history where title=?", String.class, book.title()))
                .isEqualTo("2024-02-15");
        assertThat(jdbc.queryForObject("select cast(returned_date as char) from history where title=?", String.class, book.title()))
                .isEqualTo(TODAY.toString());
    }

    @Test
    void con05_renewalCannotResurrectAReturnedLoan() throws Exception {
        var book = book(1, 0);
        seedLoan(book, SUBJECT_A, TODAY.plusDays(1));
        var responses = statuses(race(book, loan("return", book, owner), loan("renew/loan", book, owner)));
        assertThat(responses.get(0)).isEqualTo(200);
        assertThat(responses.get(1)).isIn(200, 404);
        assertThat(send(loan("renew/loan", book, owner)).statusCode()).isEqualTo(404);
        assertStock(book, 1, 1, 0, 1);
    }

    @Test
    void con06_borrowAndRemoveLastAvailableCopyCannotBothSucceed() throws Exception {
        var book = book(1, 1);
        var result = statuses(race(book, loan("checkout", book, owner),
                admin("PUT", "decrease/book/quantity", book)));
        assertThat(result).containsExactlyInAnyOrder(200, 409);
        int remainingTotal = result.getFirst() == 200 ? 1 : 0;
        assertStock(book, remainingTotal, 0, remainingTotal, 0);
    }

    @Test
    void con07_returnAndAdminIncreaseDoNotLoseAnUpdate() throws Exception {
        var book = book(1, 0);
        seedLoan(book, SUBJECT_A, TODAY.plusDays(1));
        assertThat(statuses(race(book, loan("return", book, owner), admin("PUT", "increase/book/quantity", book))))
                .containsExactly(200, 200);
        assertStock(book, 2, 2, 0, 1);
    }

    @Test
    void con08_deletionAndBorrowingCannotLoseRelatedRecords() throws Exception {
        var book = book(1, 1);
        jdbc.update("insert into history (user_email,checkout_date,returned_date,title) values (?,'2024-02-29','2024-03-01',?)",
                SUBJECT_A, book.title());
        jdbc.update("insert into review (user_email,date,rating,book_id) values (?,now(6),4,?)", SUBJECT_A, book.id());
        var result = statuses(race(book, loan("checkout", book, owner), admin("DELETE", "delete/book", book)));
        if (result.getFirst() == 200) {
            assertThat(result).containsExactly(200, 409);
            assertStock(book, 1, 0, 1, 1);
            assertThat(count("review", "book_id", book.id())).isEqualTo(1);
        } else {
            assertThat(result).containsExactly(404, 200);
            assertThat(count("book", "id", book.id())).isZero();
            assertThat(count("checkout", "book_id", book.id())).isZero();
            assertThat(count("review", "book_id", book.id())).isZero();
            assertThat(count("history", "title", book.title())).isEqualTo(1);
        }
    }

    @Test
    void con09_foreignLoanIsNotExposedToReturnOrRenewal() throws Exception {
        var book = book(1, 0);
        var due = TODAY.plusDays(2);
        seedLoan(book, SUBJECT_A, due);
        assertThat(send(loan("return", book, other)).statusCode()).isEqualTo(404);
        assertThat(send(loan("renew/loan", book, other)).statusCode()).isEqualTo(404);
        assertStock(book, 1, 0, 1, 0);
        assertThat(dueDate(book)).isEqualTo(due.toString());
    }

    @Test
    void con10_mysqlFailureRollsBackAlreadyWrittenChanges() throws Exception {
        var book = book(1, 1);
        jdbc.execute("""
                CREATE TRIGGER tx_test_checkout_rollback BEFORE UPDATE ON book FOR EACH ROW
                BEGIN
                    IF EXISTS (SELECT 1 FROM checkout WHERE book_id=OLD.id) THEN
                        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='synthetic checkout rollback';
                    END IF;
                END
                """);
        try {
            assertSafeFailure(send(loan("checkout", book, owner)));
            assertStock(book, 1, 1, 0, 0);
            assertThat(checkoutCount(SUBJECT_A)).isZero();
        } finally {
            jdbc.execute("DROP TRIGGER tx_test_checkout_rollback");
        }

        assertThat(send(loan("checkout", book, owner)).statusCode()).isEqualTo(200);
        jdbc.execute("""
                CREATE TRIGGER tx_test_return_rollback BEFORE DELETE ON checkout FOR EACH ROW
                BEGIN
                    IF EXISTS (SELECT 1 FROM history h JOIN book b ON h.title=b.title
                               WHERE b.id=OLD.book_id AND h.user_email=OLD.user_email AND b.copies_available=1) THEN
                        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='synthetic return rollback';
                    END IF;
                END
                """);
        try {
            assertSafeFailure(send(loan("return", book, owner)));
            assertStock(book, 1, 0, 1, 0);
        } finally {
            jdbc.execute("DROP TRIGGER tx_test_return_rollback");
        }

        var deletable = book(1, 1);
        jdbc.update("insert into review (user_email,date,rating,book_id) values (?,now(6),4,?)", SUBJECT_A, deletable.id());
        jdbc.execute("""
                CREATE TRIGGER tx_test_delete_rollback BEFORE DELETE ON book FOR EACH ROW
                BEGIN
                    IF NOT EXISTS (SELECT 1 FROM review WHERE book_id=OLD.id) THEN
                        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='synthetic delete rollback';
                    END IF;
                END
                """);
        try {
            assertSafeFailure(send(admin("DELETE", "delete/book", deletable)));
            assertStock(deletable, 1, 1, 0, 0);
            assertThat(count("review", "book_id", deletable.id())).isEqualTo(1);
        } finally {
            jdbc.execute("DROP TRIGGER tx_test_delete_rollback");
        }
    }

    @Test
    void con11_withoutInventoryNoCheckoutIsCreated() throws Exception {
        var book = book(0, 0);
        assertThat(send(loan("checkout", book, owner)).statusCode()).isEqualTo(409);
        assertStock(book, 0, 0, 0, 0);
    }

    @Test
    void con12_renewalChangesOnlyTheDueDate() throws Exception {
        var book = book(1, 0);
        seedLoan(book, SUBJECT_A, TODAY.plusDays(2));
        Long checkout = jdbc.queryForObject("select id from checkout where book_id=?", Long.class, book.id());
        LocalDate today = TODAY;
        assertThat(send(loan("renew/loan", book, owner)).statusCode()).isEqualTo(200);
        assertThat(dueDate(book)).isEqualTo(today.plusDays(7).toString());
        assertThat(jdbc.queryForObject("select id from checkout where book_id=?", Long.class, book.id())).isEqualTo(checkout);
        assertStock(book, 1, 0, 1, 0);
    }

    @Test
    void con13_realMySqlLockTimeoutReturnsSafeConflictWithoutChanges() throws Exception {
        var book = book(1, 1);
        try (Connection blocker = holdBookLock(book); var worker = Executors.newSingleThreadExecutor()) {
            var response = worker.submit(() -> send(loan("checkout", book, owner)));
            try {
                awaitWaitingTransactions(book, 1);
                var failure = response.get(12, TimeUnit.SECONDS);
                assertThat(failure.statusCode()).isEqualTo(409);
                assertThat(failure.body()).contains("busy").doesNotContain("1205", "SQL", SUBJECT_A);
                assertStock(book, 1, 1, 0, 0);
            } finally {
                blocker.rollback();
            }
        }
        assertThat(send(loan("checkout", book, owner)).statusCode()).isEqualTo(200);
        assertStock(book, 1, 0, 1, 0);
    }

    @Test
    void con14_repeatedRacesPreserveInventoryAndOneHistoryPerCycle() throws Exception {
        var book = book(1, 1);
        for (int round = 1; round <= 4; round++) {
            var borrowers = statuses(race(book, loan("checkout", book, owner), loan("checkout", book, other)));
            assertThat(borrowers).containsExactlyInAnyOrder(200, 409);
            String winner = borrowers.getFirst() == 200 ? owner : other;
            assertStock(book, 1, 0, 1, round - 1);
            assertThat(statuses(race(book, loan("return", book, winner), loan("return", book, winner))))
                    .containsExactlyInAnyOrder(200, 404);
            assertStock(book, 1, 1, 0, round);
        }
    }

    @Test
    void inconsistentLegacyInventoryIsReportedAndNeverRecalculated() throws Exception {
        var book = book(2, 1);
        var response = send(loan("checkout", book, owner));
        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(response.body()).contains("Inventory does not match active loans");
        assertThat(send(admin("PUT", "increase/book/quantity", book)).statusCode()).isEqualTo(409);
        assertStock(book, 2, 1, 0, 0);
        assertThat(send(new Operation("PUT", BOOKS + "checkout?bookId=-1", owner)).statusCode()).isEqualTo(400);
    }

    @Test
    void signedCategoryControlsPolicyAndStoredDueDate() throws Exception {
        assertThat(send(new Operation("GET", BOOKS + "loan-policy", null)).statusCode()).isEqualTo(401);
        var cases = List.of(
                new PolicyCase(null, "STANDARD", 7, "2024-02-29"),
                new PolicyCase("student-test", "STUDENT", 27, "2024-03-20"),
                new PolicyCase("academic-test", "ACADEMIC", 37, "2024-04-01"));
        for (var terms : cases) {
            String bearer = token("policy|" + terms.category(), null, terms.claim());
            var book = book(1, 1);
            var view = summary(bearer);
            assertThat(view.path("loanDays").asInt()).isEqualTo(terms.days());
            assertThat(view.path("category").asText()).isEqualTo(terms.category());
            assertThat(view.path("maxActiveLoans").asInt()).isEqualTo(5);
            assertThat(send(loan("checkout", book, bearer)).statusCode()).isEqualTo(200);
            assertThat(dueDate(book)).isEqualTo(terms.due());
            assertThat(json.readTree(send(new Operation("GET", BOOKS + "currentloans", bearer)).body())
                    .get(0).path("dueDate").asText()).isEqualTo(terms.due());
            assertStock(book, 1, 0, 1, 0);
        }
    }

    @Test
    void roleAndForgedParametersDoNotGrantBorrowerPrivileges() throws Exception {
        assertThat(summary(admin).path("category").asText()).isEqualTo("STANDARD");
        assertThat(summary(admin).path("maxActiveLoans").asInt()).isEqualTo(5);
        for (Object claim : List.of("unknown", "admin", 123, List.of("academic-test"))) {
            assertThat(summary(token(SUBJECT_A, null, claim)).path("loanDays").asInt()).isEqualTo(7);
        }
        var book = book(1, 1);
        assertThat(send(new Operation("PUT", BOOKS + "checkout?bookId=" + book.id()
                + "&borrowerCategory=academic-test&userType=admin&userEmail=forged", owner)).statusCode()).isEqualTo(200);
        assertThat(dueDate(book)).isEqualTo("2024-02-29");
        assertThat(jdbc.queryForObject("select user_email from checkout where book_id=?", String.class, book.id()))
                .isEqualTo(SUBJECT_A);
        assertStock(book, 1, 0, 1, 0);
    }

    @Test
    void serverLimitAlsoAppliesToAdminAndLegacyExcessCanBeReturned() throws Exception {
        var old = seedActive("concurrency|admin", 6);
        var next = book(1, 1);
        var rejected = send(loan("checkout", next, admin));
        assertThat(rejected.statusCode()).isEqualTo(409);
        assertThat(rejected.body()).contains("Active loan limit reached");
        assertStock(next, 1, 1, 0, 0);
        assertThat(send(loan("return", old.get(0), admin)).statusCode()).isEqualTo(200);
        assertThat(summary(admin).path("remainingCapacity").asInt()).isZero();
        assertThat(send(loan("return", old.get(1), admin)).statusCode()).isEqualTo(200);
        assertThat(summary(admin).path("remainingCapacity").asInt()).isEqualTo(1);
        assertThat(send(loan("checkout", next, admin)).statusCode()).isEqualTo(200);
        assertThat(summary(admin).path("activeLoans").asInt()).isEqualTo(5);
        assertStock(next, 1, 0, 1, 0);
    }

    @Test
    void renewalUsesCurrentCategoryAndRejectsOverdueWithoutRewritingExistingDates() throws Exception {
        var studentToken = token(SUBJECT_A, null, "student-test");
        var academicToken = token(SUBJECT_A, null, "academic-test");
        var book = book(1, 0);
        seedLoan(book, SUBJECT_A, TODAY);
        assertThat(summary(academicToken).path("category").asText()).isEqualTo("ACADEMIC");
        assertThat(dueDate(book)).isEqualTo(TODAY.toString());
        assertThat(send(loan("renew/loan", book, academicToken)).statusCode()).isEqualTo(200);
        assertThat(dueDate(book)).isEqualTo("2024-04-01");
        assertThat(send(loan("renew/loan", book, studentToken)).statusCode()).isEqualTo(200);
        assertThat(dueDate(book)).isEqualTo("2024-04-01");
        assertStock(book, 1, 0, 1, 0);

        var overdue = book(1, 0);
        seedLoan(overdue, SUBJECT_A, TODAY.minusDays(1));
        var conflict = send(loan("renew/loan", overdue, studentToken));
        assertThat(conflict.statusCode()).isEqualTo(409);
        assertThat(conflict.body()).contains("Overdue loans cannot be renewed");
        assertThat(dueDate(overdue)).isEqualTo(TODAY.minusDays(1).toString());
        assertStock(overdue, 1, 0, 1, 0);
        assertThat(send(loan("return", overdue, studentToken)).statusCode()).isEqualTo(200);
        assertStock(overdue, 1, 1, 0, 1);
    }

    @Test
    void limit01_twoDifferentBooksCompeteForTheOneRemainingSlot() throws Exception {
        seedActive(SUBJECT_A, 4);
        var a = book(1, 1);
        var b = book(1, 1);
        var responses = statuses(subjectRace(SUBJECT_A, loan("checkout", a, owner), loan("checkout", b, owner)));
        assertThat(responses).containsExactlyInAnyOrder(200, 409);
        var candidates = List.of(a, b);
        for (int i = 0; i < candidates.size(); i++) {
            int active = responses.get(i) == 200 ? 1 : 0;
            assertStock(candidates.get(i), 1, 1 - active, active, 0);
        }
        assertThat(summary(owner).path("activeLoans").asInt()).isEqualTo(5);
        assertThat(checkoutCount(SUBJECT_A)).isEqualTo(5);
    }

    @Test
    void limit02_multipleDifferentBooksCannotPushTheOwnerAboveFive() throws Exception {
        seedActive(SUBJECT_A, 3);
        var books = List.of(book(1, 1), book(1, 1), book(1, 1), book(1, 1));
        var responses = statuses(subjectRace(SUBJECT_A, books.stream()
                .map(book -> loan("checkout", book, owner)).toArray(Operation[]::new)));
        assertThat(responses).containsExactlyInAnyOrder(200, 200, 409, 409);
        assertThat(checkoutCount(SUBJECT_A)).isEqualTo(5);
        for (int i = 0; i < books.size(); i++) {
            int active = responses.get(i) == 200 ? 1 : 0;
            assertStock(books.get(i), 1, 1 - active, active, 0);
        }
    }

    @Test
    void limit03_returnAndNewBorrowShareTheOwnerLock() throws Exception {
        var returned = seedActive(SUBJECT_A, 5).getFirst();
        var requested = book(1, 1);
        var responses = statuses(subjectRace(SUBJECT_A, loan("return", returned, owner), loan("checkout", requested, owner)));
        assertThat(responses.getFirst()).isEqualTo(200);
        assertThat(responses.get(1)).isIn(200, 409);
        boolean borrowed = responses.get(1) == 200;
        assertStock(returned, 1, 1, 0, 1);
        assertStock(requested, 1, borrowed ? 0 : 1, borrowed ? 1 : 0, 0);
        assertThat(checkoutCount(SUBJECT_A)).isEqualTo(borrowed ? 5 : 4);
    }

    @Test
    void limit05_caseSpacingAndUnicodeDoNotShareTheSameLockOrCount() throws Exception {
        seedActive(SUBJECT_A, 5);
        var lower = book(1, 1);
        var padded = book(1, 1);
        try (var blocker = holdSubjectLock(SUBJECT_A)) {
            assertThat(send(loan("checkout", lower, other)).statusCode()).isEqualTo(200);
            assertThat(send(loan("checkout", padded, token(SUBJECT_A + " ", null))).statusCode()).isEqualTo(200);
            blocker.rollback();
        }
        assertThat(checkoutCount(SUBJECT_A)).isEqualTo(5);
        assertThat(checkoutCount(SUBJECT_B)).isEqualTo(1);
        assertThat(checkoutCount(SUBJECT_A + " ")).isEqualTo(1);
        assertStock(lower, 1, 0, 1, 0);
        assertStock(padded, 1, 0, 1, 0);

        // The SQL/internal boundary supports Unicode legacy identities. The public JWT contract remains ASCII-only.
        String composed = "unicode|é";
        String decomposed = "unicode|e\u0301";
        seedActive(composed, 5);
        var unicodeBook = book(1, 1);
        assertThat(send(loan("checkout", unicodeBook, token(decomposed, null))).statusCode()).isEqualTo(401);
        try (var blocker = holdSubjectLock(composed);
             var worker = Executors.newSingleThreadExecutor()) {
            var independent = worker.submit(() -> bookService.checkoutBook(decomposed, unicodeBook.id(), LoanPolicy.Category.STANDARD));
            assertThat(independent.get(4, TimeUnit.SECONDS).getId()).isEqualTo(unicodeBook.id());
            blocker.rollback();
        }
        assertThat(checkoutCount(composed)).isEqualTo(5);
        assertThat(checkoutCount(decomposed)).isEqualTo(1);
        assertStock(unicodeBook, 1, 0, 1, 0);
    }

    @Test
    void limit06_rejectedAndRolledBackBorrowDoNotConsumeCapacity() throws Exception {
        seedActive(SUBJECT_A, 4);
        var empty = book(0, 0);
        var available = book(1, 1);
        var responses = statuses(subjectRace(SUBJECT_A, loan("checkout", empty, owner), loan("checkout", available, owner)));
        assertThat(responses).containsExactly(409, 200);
        assertStock(empty, 0, 0, 0, 0);
        assertStock(available, 1, 0, 1, 0);
        assertThat(checkoutCount(SUBJECT_A)).isEqualTo(5);
    }

    @Test
    void simultaneousReviewsByOneSubjectPersistExactlyOne() throws Exception {
        var book = book(1, 1);
        var review = new Operation("POST", "/api/reviews/secure", owner,
                json.writeValueAsString(java.util.Map.of("bookId", book.id(), "rating", 4.25)));
        var responses = race(book, review, review);
        assertThat(statuses(responses)).containsExactlyInAnyOrder(200, 409);
        assertThat(count("review", "book_id", book.id())).isEqualTo(1);
    }

    @Test
    void reviewAndBookDeletionShareTheBookLockAndLeaveNoOrphan() throws Exception {
        var book = book(1, 1);
        var review = new Operation("POST", "/api/reviews/secure", owner,
                json.writeValueAsString(java.util.Map.of("bookId", book.id(), "rating", 3)));
        var responses = statuses(race(book, review, admin("DELETE", "delete/book", book)));
        assertThat(responses.get(0)).isIn(200, 404);
        assertThat(responses.get(1)).isEqualTo(200);
        assertThat(count("book", "id", book.id())).isZero();
        assertThat(count("review", "book_id", book.id())).isZero();
    }

    @Test
    void simultaneousAdministratorRepliesPersistOnlyTheWinningAnswer() throws Exception {
        var key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var insert = connection.prepareStatement("""
                    insert into messages (user_email,title,question,closed) values ('concurrency|Owner','TX reply','Test question',0)
                    """, java.sql.Statement.RETURN_GENERATED_KEYS);
            return insert;
        }, key);
        long id = key.getKey().longValue();
        String secondAdmin = token("concurrency|second-admin", "admin");
        String path = "/api/messages/secure/admin/message";
        var first = new Operation("PUT", path, admin, json.writeValueAsString(java.util.Map.of("id", id, "response", "First answer")));
        var second = new Operation("PUT", path, secondAdmin, json.writeValueAsString(java.util.Map.of("id", id, "response", "Second answer")));
        try (var blocker = holdRowLock("select id from messages where id=? for update", id)) {
            var responses = statuses(raceWithBlocker(blocker, () -> awaitWaitingTransactions("messages", id, 2), first, second));
            assertThat(responses).containsExactlyInAnyOrder(200, 409);
            boolean firstWon = responses.getFirst() == 200;
            assertThat(jdbc.queryForMap("select response,admin_email from messages where id=? and closed=1", id))
                    .containsEntry("response", firstWon ? "First answer" : "Second answer")
                    .containsEntry("admin_email", firstWon ? "concurrency|admin" : "concurrency|second-admin");
        } finally {
            jdbc.update("delete from messages where id=?", id);
        }
    }

    @Test
    void mysqlDetectsDeadlockAndRollsBackActualCheckout() throws Exception {
        var book = book(1, 1);
        var subject = "concurrency|deadlock-" + book.id();
        var borrower = token(subject, null);
        var padding = new ArrayList<BookFixture>();
        for (int i = 0; i < 8; i++) {
            padding.add(book(0, 0));
        }
        long before = deadlockCount();

        try (Connection competitor = holdBookLock(book); var worker = Executors.newSingleThreadExecutor()) {
            try (var update = competitor.prepareStatement("update book set author=? where id=?")) {
                // Make the competing fixture transaction heavier than the checkout.
                for (var row : padding) {
                    update.setString(1, "Deadlock fixture");
                    update.setLong(2, row.id());
                    assertThat(update.executeUpdate()).isEqualTo(1);
                }
            }
            var pending = worker.submit(() -> send(loan("checkout", book, borrower)));
            try {
                awaitWaitingTransactions(book, 1);
                try (var acquireSubject = competitor.prepareStatement(
                        "insert into loan_subject_lock (subject) values (?) on duplicate key update subject=subject")) {
                    acquireSubject.setString(1, subject);
                    acquireSubject.setQueryTimeout(9);
                    acquireSubject.executeUpdate();
                }
                var response = pending.get(12, TimeUnit.SECONDS);
                assertThat(response.statusCode()).isEqualTo(409);
                assertThat(response.body()).contains("busy").doesNotContain("1213", "SQL", subject);
                assertThat(deadlockCount()).isEqualTo(before + 1);
            } finally {
                competitor.rollback();
            }
        }
        assertStock(book, 1, 1, 0, 0);
        assertThat(count("loan_subject_lock", "subject", subject)).isZero();
        assertThat(padding).allSatisfy(row -> assertThat(jdbc.queryForObject(
                "select author from book where id=?", String.class, row.id())).isNull());
        try {
            assertThat(send(loan("checkout", book, borrower)).statusCode()).isEqualTo(200);
            assertStock(book, 1, 0, 1, 0);
        } finally {
            jdbc.update("delete from loan_subject_lock where subject=?", subject);
        }
    }

    private long deadlockCount() {
        return jdbc.queryForObject("""
                select sum_error_raised from performance_schema.events_errors_summary_global_by_error
                where error_number=1213
                """, Long.class);
    }

    private List<BookFixture> seedActive(String subject, int count) {
        List<BookFixture> loans = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            var book = book(1, 0);
            seedLoan(book, subject, TODAY.minusDays(1));
            loans.add(book);
        }
        return loans;
    }

    private int checkoutCount(String subject) {
        return jdbc.queryForObject("""
                select count(*) from checkout where user_email=? and cast(user_email as binary)=cast(? as binary)
                """, Integer.class, subject, subject);
    }

    private JsonNode summary(String bearer) throws Exception {
        var response = send(new Operation("GET", BOOKS + "loan-policy", bearer));
        assertThat(response.statusCode()).isEqualTo(200);
        return json.readTree(response.body());
    }

    private List<HttpResponse<String>> subjectRace(String subject, Operation... operations) throws Exception {
        try (var blocker = holdSubjectLock(subject)) {
            return raceWithBlocker(blocker, () -> awaitWaitingTransactions(null, operations.length), operations);
        }
    }

    private Connection holdSubjectLock(String subject) throws SQLException {
        jdbc.update("insert ignore into loan_subject_lock (subject) values (?)", subject);
        Connection blocker = dataSource.getConnection();
        try {
            blocker.setAutoCommit(false);
            try (var lock = blocker.prepareStatement("select subject from loan_subject_lock where subject=? for update")) {
                lock.setString(1, subject);
                try (var row = lock.executeQuery()) {
                    assertThat(row.next()).isTrue();
                }
            }
            return blocker;
        } catch (SQLException | RuntimeException | Error failure) {
            blocker.close();
            throw failure;
        }
    }

    private record PolicyCase(String claim, String category, int days, String due) { }

    @TestConfiguration
    static class FixedBusinessTime {
        @Bean
        @Primary
        Clock fixedLoanClock() {
            return Clock.fixed(Instant.parse("2024-02-22T12:00:00Z"), ZoneOffset.UTC);
        }
    }

    private List<HttpResponse<String>> race(BookFixture book, Operation... operations) throws Exception {
        try (Connection blocker = holdBookLock(book)) {
            return raceWithBlocker(blocker, () -> awaitWaitingTransactions(book, operations.length), operations);
        }
    }

    private List<HttpResponse<String>> raceWithBlocker(Connection blocker, WaitingCheck check, Operation... operations)
            throws Exception {
        try (var workers = Executors.newFixedThreadPool(operations.length)) {
            var start = new CountDownLatch(1);
            List<Future<HttpResponse<String>>> results = new ArrayList<>();
            for (Operation operation : operations) {
                results.add(workers.submit(() -> {
                    if (!start.await(3, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Concurrent start timed out");
                    }
                    return send(operation);
                }));
            }
            try {
                start.countDown();
                check.await();
            } finally {
                blocker.rollback();
            }
            List<HttpResponse<String>> responses = new ArrayList<>();
            for (var result : results) {
                responses.add(result.get(12, TimeUnit.SECONDS));
            }
            return responses;
        }
    }

    private Connection holdBookLock(BookFixture book) throws SQLException {
        return holdRowLock("select id from book where id=? for update", book.id());
    }

    private Connection holdRowLock(String sql, long id) throws SQLException {
        Connection blocker = dataSource.getConnection();
        try {
            blocker.setAutoCommit(false);
            try (var lock = blocker.prepareStatement(sql)) {
                lock.setLong(1, id);
                try (var row = lock.executeQuery()) {
                    assertThat(row.next()).isTrue();
                }
            }
            return blocker;
        } catch (SQLException | RuntimeException | Error failure) {
            blocker.close();
            throw failure;
        }
    }

    private void awaitWaitingTransactions(BookFixture book, int expected) throws InterruptedException {
        awaitWaitingTransactions(book == null ? "loan_subject_lock" : "book", book == null ? null : book.id(), expected);
    }

    private void awaitWaitingTransactions(String table, Long id, int expected) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(4).toNanos();
        int waiting;
        do {
            waiting = jdbc.queryForObject("""
                    select count(distinct w.requesting_engine_transaction_id)
                    from performance_schema.data_lock_waits w
                    join performance_schema.data_locks l on l.engine_lock_id=w.requesting_engine_lock_id
                    where l.object_schema=database() and l.index_name='PRIMARY'
                        and ((l.object_name=? and (? is null or l.lock_data=?))
                             or (? and l.object_name='loan_subject_lock'))
                    """, Integer.class, table, id == null ? null : id.toString(), id == null ? null : id.toString(), table.equals("book"));
            if (waiting >= expected) {
                return;
            }
            Thread.sleep(20);
        } while (System.nanoTime() < deadline);
        assertThat(waiting).as("Independent MySQL transactions observed waiting on the expected row").isGreaterThanOrEqualTo(expected);
    }

    private BookFixture book(int total, int available) {
        String title = "TX " + UUID.randomUUID();
        var id = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var insert = connection.prepareStatement(
                    "insert into book (title,copies,copies_available,img) values (?,?,?,?)",
                    java.sql.Statement.RETURN_GENERATED_KEYS);
            insert.setString(1, title);
            insert.setInt(2, total);
            insert.setInt(3, available);
            insert.setBytes(4, IMAGE.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return insert;
        }, id);
        var book = new BookFixture(id.getKey().longValue(), title);
        fixtures.add(book);
        return book;
    }

    private void seedLoan(BookFixture book, String subject, LocalDate due) {
        jdbc.update("insert into checkout (user_email,checkout_date,return_date,book_id) values (?,'2024-02-15',?,?)",
                subject, due.toString(), book.id());
    }

    private String dueDate(BookFixture book) {
        return jdbc.queryForObject("select cast(return_date as char) from checkout where book_id=?", String.class, book.id());
    }

    private void assertStock(BookFixture book, int total, int available, int active, int history) {
        var stock = jdbc.queryForMap("select copies,copies_available from book where id=?", book.id());
        assertThat(stock).containsEntry("copies", total).containsEntry("copies_available", available);
        assertThat(count("checkout", "book_id", book.id())).isEqualTo(active);
        assertThat(count("history", "title", book.title())).isEqualTo(history);
    }

    private int count(String table, String column, Object key) {
        return jdbc.queryForObject("select count(*) from " + table + " where " + column + "=?", Integer.class, key);
    }

    private static void assertSafeFailure(HttpResponse<String> response) {
        assertThat(response.statusCode()).isEqualTo(500);
        assertThat(response.body()).contains("Loan or inventory operation failed")
                .doesNotContain("SQL", "synthetic", "Jdbc", SUBJECT_A);
    }

    private static List<Integer> statuses(List<HttpResponse<String>> responses) {
        return responses.stream().map(HttpResponse::statusCode).toList();
    }

    private Operation loan(String action, BookFixture book, String bearer) {
        return new Operation("PUT", BOOKS + action + "?bookId=" + book.id(), bearer);
    }

    private Operation admin(String method, String action, BookFixture book) {
        return new Operation(method, ADMIN + action + "?bookId=" + book.id(), admin);
    }

    private HttpResponse<String> send(Operation operation) throws Exception {
        var body = operation.body() == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(operation.body());
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + operation.path()))
                .timeout(Duration.ofSeconds(12))
                .method(operation.method(), body);
        if (operation.body() != null) {
            request.header("Content-Type", "application/json");
        }
        if (operation.bearer() != null) {
            request.header("Authorization", "Bearer " + operation.bearer());
        }
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private String token(String subject, String role) throws Exception {
        return token(subject, role, null);
    }

    private String token(String subject, String role, Object borrowerCategory) throws Exception {
        var claims = new JWTClaimsSet.Builder().issuer(issuer).audience(audience).subject(subject)
                .expirationTime(Date.from(Instant.now().plusSeconds(180))).claim("userType", role).claim(LoanPolicy.CATEGORY_CLAIM, borrowerCategory).build();
        return IsolatedHttpFixture.sign(claims, signingKey, JWSAlgorithm.RS256, "JWT");
    }

    private interface WaitingCheck {
        void await() throws InterruptedException;
    }

    private record Operation(String method, String path, String bearer, String body) {
        Operation(String method, String path, String bearer) {
            this(method, path, bearer, null);
        }
    }

    private record BookFixture(long id, String title) {
    }
}
