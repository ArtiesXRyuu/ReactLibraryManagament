package com.example.LibraryEnd.repository;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Date;
import java.util.List;

import com.example.LibraryEnd.LibraryEndApplication;
import com.example.LibraryEnd.entity.Book;
import com.example.LibraryEnd.entity.Checkout;
import com.example.LibraryEnd.entity.History;
import com.example.LibraryEnd.entity.Message;
import com.example.LibraryEnd.entity.Review;
import com.example.LibraryEnd.config.LoanClockConfiguration;
import com.example.LibraryEnd.service.BookService;
import com.example.LibraryEnd.service.LoanPolicy;
import com.example.LibraryEnd.service.LockedBookInventory;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.show-sql=false",
        "okta.oauth2.issuer=http://127.0.0.1:1"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = LibraryEndApplication.class)
@Import({BookService.class, LockedBookInventory.class, LoanPolicy.class, LoanClockConfiguration.class})
@EnabledIfEnvironmentVariable(named = "LIBRARY_JPA_TEST_URL",
        matches = "jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/library_jpa_test(?:\\?.*)?")
class MySqlPersistenceTests {

    private static final String FIRST_SUBJECT = "test-provider|subject-first";
    private static final String SECOND_SUBJECT = "test-provider|subject-second";
    private static final String IMAGE = "data:image/png;base64,c3ludGhldGlj";

    @Autowired private HistoryRepository histories;
    @Autowired private BookRepository books;
    @Autowired private CheckoutRepository checkouts;
    @Autowired private ReviewRepository reviews;
    @Autowired private MessageRepository messages;
    @Autowired private BookService bookService;
    @Autowired private EntityManager entityManager;
    @Autowired private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void configureDatasource(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> System.getenv("LIBRARY_JPA_TEST_URL"));
        properties.add("spring.datasource.username", () -> System.getenv("LIBRARY_JPA_TEST_USERNAME"));
        properties.add("spring.datasource.password", () -> System.getenv("LIBRARY_JPA_TEST_PASSWORD"));
    }

    @Test
    void roundTripsHistorySnapshotsAndSeparatesSubjects() {
        var first = histories.saveAndFlush(new History(FIRST_SUBJECT, "2026-11-01", "2026-11-03",
                "First title", "First author", "First description", IMAGE));
        var second = histories.saveAndFlush(new History(SECOND_SUBJECT, "2026-11-02", "2026-11-06",
                "Second title", "Second author", "Second description", null));
        entityManager.clear();

        assertThat(first.getId()).isNotNull();
        assertThat(histories.findById(first.getId())).contains(first);
        assertThat(histories.findBooksByUserEmail(FIRST_SUBJECT, PageRequest.of(0, 10))).containsExactly(first);
        assertThat(histories.findBooksByUserEmail(SECOND_SUBJECT, PageRequest.of(0, 10))).containsExactly(second);
        assertThat(jdbc.queryForObject("select img from history where id = ?", byte[].class, first.getId()))
                .isEqualTo(IMAGE.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void recordsTheSnapshotWhenTheServiceReturnsABook() throws Exception {
        var book = saveBook(0);
        // Simulate an existing image stored as text bytes in the original MEDIUMBLOB column.
        jdbc.update("update book set img = ? where id = ?", IMAGE.getBytes(StandardCharsets.UTF_8), book.getId());
        checkouts.saveAndFlush(new Checkout(FIRST_SUBJECT, "2026-11-01", "2026-11-08", book.getId()));
        entityManager.clear();

        bookService.returnBook(FIRST_SUBJECT, book.getId());
        entityManager.flush();
        entityManager.clear();

        assertThat(checkouts.findBooksByUserEmail(FIRST_SUBJECT)).isEmpty();
        assertThat(books.findById(book.getId())).hasValueSatisfying(saved -> {
            assertThat(saved.getCopiesAvailable()).isEqualTo(1);
            assertThat(saved.getImg()).isEqualTo(IMAGE);
        });
        assertThat(histories.findBooksByUserEmail(FIRST_SUBJECT, PageRequest.of(0, 10))).singleElement()
                .satisfies(saved -> {
                    assertThat(saved.getUserEmail()).isEqualTo(FIRST_SUBJECT);
                    assertThat(saved.getCheckoutDate()).isEqualTo("2026-11-01");
                    assertThat(saved.getReturnedDate()).isEqualTo(LocalDate.now().toString());
                    assertThat(saved.getTitle()).isEqualTo(book.getTitle());
                    assertThat(saved.getAuthor()).isEqualTo(book.getAuthor());
                    assertThat(saved.getDescription()).isEqualTo(book.getDescription());
                    assertThat(saved.getImg()).isEqualTo(IMAGE);
                });
    }

    @Test
    void queriesAndDeletesUsingTheExistingRepositories() {
        var book = saveBook(1);
        var otherBook = saveBook(1);
        checkouts.save(new Checkout(FIRST_SUBJECT, "2026-11-01", "2026-11-08", book.getId()));
        checkouts.save(new Checkout(FIRST_SUBJECT, "2026-11-01", "2026-11-08", otherBook.getId()));
        saveReview(book);
        saveReview(otherBook);
        var message = new Message("Synthetic question", "Synthetic body");
        message.setUserEmail(FIRST_SUBJECT);
        messages.save(message);
        entityManager.flush();
        entityManager.clear();

        assertThat(books.findBooksByBookIds(List.of(book.getId()))).containsExactly(book);
        assertThat(reviews.findByBookId(book.getId(), PageRequest.of(0, 10))).singleElement()
                .satisfies(review -> assertThat(review.getRating()).isEqualTo(4.25));
        assertThat(messages.findByClosed(false, PageRequest.of(0, 10))).hasSize(1);
        checkouts.deleteAllByBookId(book.getId());
        reviews.deleteAllByBookId(book.getId());
        assertThat(checkouts.findBooksByUserEmail(FIRST_SUBJECT)).singleElement()
                .satisfies(checkout -> assertThat(checkout.getBookId()).isEqualTo(otherBook.getId()));
        assertThat(reviews.findByBookId(book.getId(), PageRequest.of(0, 10))).isEmpty();
        assertThat(reviews.findByBookId(otherBook.getId(), PageRequest.of(0, 10))).hasSize(1);
    }

    private Book saveBook(int copiesAvailable) {
        var book = new Book();
        book.setTitle("Synthetic title");
        book.setAuthor("Synthetic author");
        book.setDescription("Synthetic description");
        book.setCategory("Test");
        book.setCopies(1);
        book.setCopiesAvailable(copiesAvailable);
        return books.saveAndFlush(book);
    }

    private void saveReview(Book book) {
        var review = new Review();
        review.setBookId(book.getId());
        review.setUserEmail(FIRST_SUBJECT);
        review.setDate(new Date());
        review.setRating(4.25);
        review.setReviewDescription("Synthetic review");
        reviews.save(review);
    }
}
