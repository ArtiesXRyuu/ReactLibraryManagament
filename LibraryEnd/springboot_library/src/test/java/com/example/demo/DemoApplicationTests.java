package com.example.demo;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

import com.example.LibraryEnd.LibraryEndApplication;
import com.example.LibraryEnd.entity.Book;
import com.example.LibraryEnd.entity.Checkout;
import com.example.LibraryEnd.entity.History;
import com.example.LibraryEnd.entity.Message;
import com.example.LibraryEnd.entity.Review;
import com.example.LibraryEnd.repository.BookRepository;
import com.example.LibraryEnd.repository.CheckoutRepository;
import com.example.LibraryEnd.repository.HistoryRepository;
import com.example.LibraryEnd.repository.MessageRepository;
import com.example.LibraryEnd.repository.ReviewRepository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.http.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@AutoConfigureTestRestTemplate
@SpringBootTest(classes = LibraryEndApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "server.address=127.0.0.1",
            "spring.jpa.hibernate.ddl-auto=validate",
            "okta.oauth2.issuer=${LIBRARY_TEST_OIDC_ISSUER:https://127.0.0.1:1}"
        })
class DemoApplicationTests {

    private static final String SUBJECT_A = "fixture|CaseSensitive";
    private static final String SUBJECT_B = "fixture|casesensitive";
    private static final String BOOK_TITLE = "Stage 04.1 test book";
    private static final String HISTORY = "/api/histories/secure/mine";
    private static final String MESSAGES = "/api/messages/secure/mine";
    private static final String QUEUE = "/api/messages/secure/admin/queue";
    private static final String LOAN_COUNT = "/api/books/secure/currentloans/count";
    private static final String ORIGIN = "https://frontend.example.test";

    @Autowired private TestRestTemplate http;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate database;
    @Autowired private BookRepository books;
    @Autowired private CheckoutRepository checkouts;
    @Autowired private HistoryRepository histories;
    @Autowired private MessageRepository messages;
    @Autowired private ReviewRepository reviews;
    @Value("${okta.oauth2.issuer}") private String issuer;
    @Value("${okta.oauth2.audience}") private String audience;
    @Value("${okta.oauth2.client-id}") private String clientId;

    private static RSAPrivateKey signingKey;

    @DynamicPropertySource
    static void configureDisposableServices(DynamicPropertyRegistry properties) {
        IsolatedHttpFixture.configureDisposableServices(properties);
    }

    @BeforeAll
    static void loadTestKey() throws Exception {
        signingKey = IsolatedHttpFixture.readTestKey();
    }

    @BeforeEach
    void sendRealBrowserHeaders() {
        http.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
    }

    @AfterEach
    void cleanSyntheticRows() {
        database.update("delete from checkout where user_email in (?, ?)", SUBJECT_A, SUBJECT_B);
        database.update("delete from history where user_email in (?, ?)", SUBJECT_A, SUBJECT_B);
        database.update("delete from messages where user_email in (?, ?)", SUBJECT_A, SUBJECT_B);
        database.update("delete from review where user_email in (?, ?)", SUBJECT_A, SUBJECT_B);
        database.update("delete from book where title = ? or title like ?", BOOK_TITLE, "Stage 04 MOD %");
    }

    @Test
    void anonymousCatalogAllowsOnlyThePublicReadRoutes() throws Exception {
        Book book = book();
        var catalog = get("/api/books", null);
        assertThat(catalog.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(catalog.getBody()).contains(BOOK_TITLE).doesNotContain("findBooksByBookIds");
        assertThat(get("/api/books/" + book.getId(), null).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(get("/api/books/search/findByTitleContaining?title=04.1", null).getBody()).contains(BOOK_TITLE);
        assertThat(get("/api/books/search/findByCategory?category=Test", null).getBody()).contains(BOOK_TITLE);
    }

    @Test
    void anonymousProtectedReadsAndWritesRequireAuthentication() {
        for (String path : List.of(HISTORY, MESSAGES, QUEUE, LOAN_COUNT, "/api/reviews/secure/user/book?bookId=1")) {
            var response = get(path, null);
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).isEqualTo("Bearer");
        }
        assertThat(call("/api/books/secure/return?bookId=1", HttpMethod.PUT, null, null).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void validatesSignedAccessTokenAndAcceptsAuth0UserInfoAudience() throws Exception {
        var claims = claims(SUBJECT_A, null).audience(List.of(audience, issuer + "/userinfo")).build();
        assertThat(get(LOAN_COUNT, IsolatedHttpFixture.sign(claims, signingKey, JWSAlgorithm.RS256, "JWT")).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(get(LOAN_COUNT, IsolatedHttpFixture.sign(claims, signingKey, JWSAlgorithm.RS256, "at+jwt")).getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }

    @ParameterizedTest
    @ValueSource(strings = {"bad-signature", "expired", "future", "issuer", "audience", "unsigned",
            "prohibited-algorithm", "id-token", "client-and-api-audience", "empty-subject", "numeric-subject",
            "missing-expiry", "oversized-subject", "type"})
    void rejectsInvalidTokens(String scenario) throws Exception {
        var claims = claims(SUBJECT_A, null);
        JWSAlgorithm algorithm = JWSAlgorithm.RS256;
        String type = "JWT";
        RSAPrivateKey key = signingKey;
        switch (scenario) {
            case "bad-signature" -> {
                var generator = KeyPairGenerator.getInstance("RSA");
                generator.initialize(2048);
                key = (RSAPrivateKey) generator.generateKeyPair().getPrivate();
            }
            case "expired" -> claims.expirationTime(Date.from(Instant.now().minusSeconds(300)));
            case "future" -> claims.notBeforeTime(Date.from(Instant.now().plusSeconds(300)));
            case "issuer" -> claims.issuer("https://other.example.test/");
            case "audience" -> claims.audience("urn:unrelated-api");
            case "prohibited-algorithm" -> algorithm = JWSAlgorithm.PS256;
            case "id-token" -> claims.audience(clientId).claim("nonce", "synthetic-nonce");
            case "client-and-api-audience" -> claims.audience(List.of(clientId, audience));
            case "empty-subject" -> claims.subject(" ");
            case "numeric-subject" -> claims.claim("sub", 42);
            case "oversized-subject" -> claims.subject("x".repeat(46));
            case "missing-expiry" -> claims.expirationTime(null);
            case "type" -> type = "unrelated";
            case "unsigned" -> { }
            default -> throw new IllegalArgumentException("Unknown test case");
        }
        String token = scenario.equals("unsigned") ? new PlainJWT(claims.build()).serialize()
                : IsolatedHttpFixture.sign(claims.build(), key, algorithm, type);
        var response = get(HISTORY, token);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).isEqualTo("Bearer");
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "member", "Admin", "number", "array"})
    void roleValuesFailClosed(String variant) throws Exception {
        Object role = switch (variant) {
            case "missing" -> null;
            case "number" -> 1;
            case "array" -> List.of("admin");
            default -> variant;
        };
        assertThat(get(QUEUE, access(SUBJECT_A, role)).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void grantsAdminQueueAndMutationsOnlyToAdmin() throws Exception {
        Book book = book();
        Message message = message(SUBJECT_A, "Queue item");
        String regular = access(SUBJECT_A, "reader");
        String admin = access("fixture|admin", "admin");
        String increase = "/api/admin/secure/increase/book/quantity?bookId=" + book.getId();
        assertThat(call(increase, HttpMethod.PUT, regular, null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(books.findById(book.getId()).orElseThrow().getCopiesAvailable()).isEqualTo(1);
        var queue = get(QUEUE, admin);
        assertThat(queue.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(queue.getBody()).contains("Queue item");
        assertThat(call(increase, HttpMethod.PUT, admin, null).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(books.findById(book.getId()).orElseThrow().getCopiesAvailable()).isEqualTo(2);
        var reply = Map.of("id", message.getId(), "response", "Approved", "userType", "admin");
        String endpoint = "/api/messages/secure/admin/message";
        assertThat(call(endpoint, HttpMethod.PUT, regular, reply).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(messages.findById(message.getId()).orElseThrow().isClosed()).isFalse();
        assertThat(call(endpoint, HttpMethod.PUT, admin, reply).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(messages.findById(message.getId()).orElseThrow().getAdminEmail()).isEqualTo("fixture|admin");
    }

    @Test
    void adminCannotDeleteABookWithLoansAndSnapshotsSurviveLaterDeletion() throws Exception {
        Book book = book();
        book.setCopiesAvailable(0);
        books.save(book);
        checkouts.save(new Checkout(SUBJECT_A, "2024-02-29", "2024-03-07", book.getId()));
        var review = new Review();
        review.setBookId(book.getId());
        review.setUserEmail(SUBJECT_A);
        review.setRating(4);
        reviews.save(review);

        String admin = access("fixture|admin", "admin");
        String endpoint = "/api/admin/secure/delete/book?bookId=" + book.getId();
        assertThat(call(endpoint, HttpMethod.DELETE, admin, null).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(books.findById(book.getId())).isPresent();
        assertThat(reviews.findByUserEmailAndBookId(SUBJECT_A, book.getId())).isNotNull();

        String subject = access(SUBJECT_A, null);
        assertThat(call("/api/books/secure/return?bookId=" + book.getId(), HttpMethod.PUT, subject, null).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(call(endpoint, HttpMethod.DELETE, admin, null).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(books.findById(book.getId())).isEmpty();
        assertThat(reviews.findByUserEmailAndBookId(SUBJECT_A, book.getId())).isNull();
        assertThat(get(HISTORY, subject).getBody()).contains(BOOK_TITLE);
    }

    @Test
    void scopesPrivateHistoryAndMessagesToTheExactPrincipal() throws Exception {
        histories.save(new History(SUBJECT_A, "2026-10-01", "2026-10-03", "History A", "Test", "A", null));
        histories.save(new History(SUBJECT_B, "2026-10-01", "2026-10-03", "History B", "Test", "B", null));
        message(SUBJECT_A, "Message A");
        message(SUBJECT_B, "Message B");
        String a = access(SUBJECT_A, null);
        String b = access(SUBJECT_B, null);
        assertThat(get(HISTORY + "?userEmail=" + SUBJECT_B, a).getBody()).contains("History A").doesNotContain("History B");
        assertThat(get(HISTORY, b).getBody()).contains("History B").doesNotContain("History A");
        assertThat(get(MESSAGES + "?userEmail=" + SUBJECT_B, a).getBody()).contains("Message A").doesNotContain("Message B");
        assertThat(get(MESSAGES, b).getBody()).contains("Message B").doesNotContain("Message A");
        assertThat(get("/api/histories/search/findBooksByUserEmail?userEmail=" + SUBJECT_B, a).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(get("/api/messages/search/findByUserEmail?userEmail=" + SUBJECT_B, a).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(call("/api/messages/secure/add/message", HttpMethod.POST, a,
                Map.of("title", "Forged owner test", "question", "Question", "userEmail", SUBJECT_B)).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(get(MESSAGES, a).getBody()).contains("Forged owner test");
        assertThat(get(MESSAGES, b).getBody()).doesNotContain("Forged owner test");
    }

    @Test
    void cannotReturnOrRenewAnotherSubjectsLoans() throws Exception {
        Book book = book();
        Checkout checkout = checkouts.save(new Checkout(SUBJECT_B, "2026-10-01", "2099-10-08", book.getId()));
        String a = access(SUBJECT_A, null);
        String b = access(SUBJECT_B, null);
        assertThat(get(LOAN_COUNT, a).getBody()).isEqualTo("0");
        assertThat(get(LOAN_COUNT, b).getBody()).isEqualTo("1");
        assertThat(get("/api/books/secure/currentloans", b).getBody()).contains(BOOK_TITLE);
        for (String operation : List.of("return", "renew/loan")) {
            var response = call("/api/books/secure/" + operation + "?bookId=" + book.getId()
                    + "&userEmail=" + SUBJECT_B, HttpMethod.PUT, a, null);
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        }
        assertThat(checkouts.findById(checkout.getId()).orElseThrow().getReturnDate()).isEqualTo("2099-10-08");
        assertThat(books.findById(book.getId()).orElseThrow().getCopiesAvailable()).isEqualTo(1);
        assertThat(histories.count()).isZero();
    }

    @Test
    void repositoryWritesAndUndeclaredPathsAreDeniedEvenToAdmins() throws Exception {
        Book book = book();
        String admin = access(SUBJECT_A, "admin");
        long bookCount = books.count();
        assertThat(call("/api/books", HttpMethod.POST, admin, Map.of("title", BOOK_TITLE)).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(call("/api/books/" + book.getId(), HttpMethod.DELETE, admin, null).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        for (String path : List.of("/api", "/api/profile", "/api/profile/books", "/api/books/search",
                "/api/books/search/findBooksByBookIds", "/api/reviews", "/api/checkouts", "/api/histories",
                "/api/messages", "/api/books/" + book.getId() + "/association", "/api/unknown",
                "/oauth2/authorization/okta", "/login/oauth2/code/okta")) {
            assertThat(get(path, admin).getStatusCode()).as(path).isEqualTo(HttpStatus.FORBIDDEN);
        }
        assertThat(call("/api/books/" + book.getId(), HttpMethod.PUT, admin,
                Map.of("copiesAvailable", 100)).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(call("/api/books/" + book.getId(), HttpMethod.PATCH, admin,
                Map.of("copiesAvailable", 100)).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(books.count()).isEqualTo(bookCount);
        assertThat(books.findById(book.getId()).orElseThrow().getCopiesAvailable()).isEqualTo(1);
    }

    @Test
    void publicReviewsExcludePrivateIdentityAndUnmoderatedText() throws Exception {
        Book book = book();
        var review = new Review();
        review.setUserEmail(SUBJECT_B);
        review.setBookId(book.getId());
        review.setRating(4.25);
        review.setReviewDescription("Private description " + SUBJECT_B);
        reviews.save(review);
        var publicResponse = get("/api/reviews/search/findByBookId?bookId=" + book.getId(), null);
        assertThat(publicResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode published = json.readTree(publicResponse.getBody()).path("_embedded").path("reviews").get(0);
        assertThat(published.path("rating").asDouble()).isEqualTo(4.25);
        assertThat(published.has("userEmail")).isFalse();
        assertThat(published.has("reviewDescription")).isFalse();
        assertThat(publicResponse.getBody()).doesNotContain(SUBJECT_B);
        String privatePath = "/api/reviews/secure/user/book?bookId=" + book.getId();
        assertThat(get(privatePath, access(SUBJECT_A, null)).getBody()).isEqualTo("false");
        assertThat(get(privatePath, access(SUBJECT_B, null)).getBody()).isEqualTo("true");
    }

    @Test
    void corsAllowsOnlyConfiguredOriginsAndAuthorizationPreflight() {
        HttpHeaders headers = new HttpHeaders();
        headers.setOrigin(ORIGIN);
        headers.setAccessControlRequestMethod(HttpMethod.PUT);
        headers.setAccessControlRequestHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE));
        var preflight = http.exchange("/api/books/secure/return", HttpMethod.OPTIONS,
                new HttpEntity<>(headers), String.class);
        assertThat(preflight.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(preflight.getHeaders().getAccessControlAllowOrigin()).isEqualTo(ORIGIN);
        assertThat(preflight.getHeaders().getAccessControlAllowHeaders()).contains(HttpHeaders.AUTHORIZATION);
        assertThat(preflight.getHeaders().getAccessControlAllowCredentials()).isFalse();
        var actual = http.exchange("/api/books", HttpMethod.GET, new HttpEntity<>(headers), String.class);
        assertThat(actual.getHeaders().getAccessControlAllowOrigin()).isEqualTo(ORIGIN);
        headers.setOrigin("https://disallowed.example.test");
        var disallowed = http.exchange("/api/books", HttpMethod.GET, new HttpEntity<>(headers), String.class);
        assertThat(disallowed.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(disallowed.getHeaders().getAccessControlAllowOrigin()).isNull();
    }

    @Test
    void catalogSearchIsUnicodeSafeDeterministicPaginatedAndFiltersLiteralWildcards() throws Exception {
        Book first = catalogBook("Stage 04 MOD Işığın İzi + % _ 1", "Bilgi");
        Book second = catalogBook("Stage 04 MOD Işığın İzi + % _ 2", "Bilgi");
        catalogBook("Stage 04 MOD Işığın İzi + abc 3", "Bilgi");
        catalogBook("Stage 04 MOD Işığın İzi + % _ 4", "Diğer");
        String title = URLEncoder.encode("Işığın İzi + % _", StandardCharsets.UTF_8);
        String search = "/api/books/search/findByTitleContainingAndCategory?title=" + title + "&category=Bilgi";
        for (int page = 0; page < 2; page++) {
            var response = http.exchange(URI.create(http.getRootUri() + search + "&size=1&page=" + page),
                    HttpMethod.GET, HttpEntity.EMPTY, String.class);
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
            JsonNode result = json.readTree(response.getBody());
            assertThat(result.path("page").path("totalElements").asInt()).isEqualTo(2);
            assertThat(result.path("page").path("totalPages").asInt()).isEqualTo(2);
            assertThat(result.path("_embedded").path("books").get(0).path("id").asLong())
                    .isEqualTo(page == 0 ? first.getId() : second.getId());
        }
        assertThat(json.readTree(get("/api/books?size=999", null).getBody()).path("page").path("size").asInt()).isEqualTo(50);
        assertThat(get("/api/books/" + Long.MAX_VALUE, null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void ratingsValidateInputAndSummarizeAllRowsWithoutPublishingPrivateFields() throws Exception {
        var book = book();
        long id = book.getId();
        String summary = "/api/reviews/summary?bookId=" + id;
        String endpoint = "/api/reviews/secure";
        String member = access(SUBJECT_A, null);
        String other = access(SUBJECT_B, null);
        var empty = json.readTree(get(summary, null).getBody());
        assertThat(empty.path("count").asLong()).isZero();
        assertThat(empty.path("average").isNull()).isTrue();
        assertThat(call(endpoint, HttpMethod.POST, null, Map.of("bookId", id, "rating", 5)).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        for (Map<String, ?> invalid : List.<Map<String, ?>>of(Map.of("bookId", id), Map.of("bookId", id, "rating", 5.01),
                Map.of("bookId", id, "rating", -1), Map.of("bookId", 0, "rating", 4),
                Map.of("bookId", id, "rating", 4.251),
                Map.of("bookId", id, "rating", 2, "reviewDescription", "x".repeat(4001)))) {
            assertThat(call(endpoint, HttpMethod.POST, member, invalid).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        }
        assertThat(call(endpoint, HttpMethod.POST, member, Map.of("bookId", Long.MAX_VALUE, "rating", 4)).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(reviews.findByBookId(id, org.springframework.data.domain.PageRequest.of(0, 5))).isEmpty();
        assertThat(call(endpoint, HttpMethod.POST, member,
                Map.of("bookId", id, "rating", 0, "reviewDescription", "private notes", "userEmail", SUBJECT_B)).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(call(endpoint, HttpMethod.POST, member, Map.of("bookId", id, "rating", 5)).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        assertThat(call(endpoint, HttpMethod.POST, other, Map.of("bookId", id, "rating", 4.50)).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        var reviewsPage = get("/api/reviews/search/findByBookId?bookId=" + id + "&size=1", null);
        assertThat(reviewsPage.getBody()).doesNotContain("private notes", SUBJECT_A, SUBJECT_B);
        assertThat(json.readTree(reviewsPage.getBody()).path("page").path("totalElements").asInt()).isEqualTo(2);
        var rating = json.readTree(get(summary, null).getBody());
        assertThat(rating.path("count").asInt()).isEqualTo(2);
        assertThat(rating.path("average").asDouble()).isEqualTo(2.25);
        assertThat(reviews.findByUserEmailAndBookId(SUBJECT_A, id).getReviewDescription()).isEqualTo("private notes");
    }

    @Test
    void messageValidationAndSingleResponsePreserveOwnershipAndState() throws Exception {
        String user = access(SUBJECT_A, null);
        String other = access(SUBJECT_B, null);
        String admin = access("fixture|admin", "admin");
        String send = "/api/messages/secure/add/message";
        String reply = "/api/messages/secure/admin/message";
        for (Map<String, ?> invalid : List.<Map<String, ?>>of(Map.of("title", "Missing question"),
                Map.of("title", " ", "question", "Text"), Map.of("title", "x".repeat(46), "question", "Text"),
                Map.of("title", "Subject", "question", "x".repeat(5001)))) {
            assertThat(call(send, HttpMethod.POST, user, invalid).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        }
        assertThat(json.readTree(get(MESSAGES, user).getBody()).path("page").path("totalElements").asInt()).isZero();
        assertThat(call(send, HttpMethod.POST, user, Map.of("title", "Kütüphane", "question", "Çalışma saatleri?",
                "adminEmail", SUBJECT_B, "response", "forged response", "closed", true, "userEmail", SUBJECT_B)).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        var response = json.readTree(get(MESSAGES + "?size=1000", user).getBody());
        var message = response.path("_embedded").path("messages").get(0);
        long id = message.path("id").asLong();
        assertThat(response.path("page").path("size").asInt()).isEqualTo(50);
        assertThat(message.path("closed").asBoolean()).isFalse();
        assertThat(message.path("response").isNull()).isTrue();
        assertThat(messages.findById(id).orElseThrow().getAdminEmail()).isNull();
        assertThat(get(MESSAGES, other).getBody()).doesNotContain("Kütüphane");
        assertThat(get(QUEUE, admin).getBody()).contains("Kütüphane").doesNotContain(SUBJECT_A, "userEmail", "adminEmail");
        assertThat(call(reply, HttpMethod.PUT, admin, Map.of("id", id, "response", " ")).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(call(reply, HttpMethod.PUT, admin, Map.of("id", Long.MAX_VALUE, "response", "Valid reply")).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(messages.findById(id).orElseThrow().isClosed()).isFalse();
        assertThat(call(reply, HttpMethod.PUT, admin, Map.of("id", id, "response", "Library reply",
                "adminEmail", SUBJECT_B)).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(call(reply, HttpMethod.PUT, admin, Map.of("id", id, "response", "Overwrite")).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        assertThat(messages.findById(id).orElseThrow().getAdminEmail()).isEqualTo("fixture|admin");
        assertThat(get(QUEUE, admin).getBody()).doesNotContain("Kütüphane");
        assertThat(get(MESSAGES, user).getBody()).contains("Library reply").doesNotContain("Overwrite", "fixture|admin");
    }

    @Test
    void bookCreationUsesValidatedFieldsAndNeverAcceptsClientAvailability() throws Exception {
        String admin = access("fixture|admin", "admin");
        String user = access(SUBJECT_A, null);
        String endpoint = "/api/admin/secure/add/book";
        String title = "Stage 04 MOD Yönetim";
        assertThat(call(endpoint, HttpMethod.POST, user, Map.of("title", title, "copies", 1)).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        for (Map<String, ?> invalid : List.<Map<String, ?>>of(Map.of("title", title), Map.of("title", title, "copies", -1),
                Map.of("title", title, "copies", 1.5), Map.of("title", "x".repeat(46), "copies", 1),
                Map.of("title", title, "author", "x".repeat(46), "copies", 1),
                Map.of("title", title, "description", "x".repeat(10001), "copies", 1),
                Map.of("title", title, "category", "x".repeat(12), "copies", 1),
                Map.of("title", title, "copies", 1, "img", "data:image/svg+xml;base64,PHN2Zz4="),
                Map.of("title", title, "copies", 1, "img", "data:image/png;base64,PHN2Zz4="),
                Map.of("title", title, "copies", 1, "img", "data:image/png;base64," + "A".repeat(1398108)))) {
            assertThat(call(endpoint, HttpMethod.POST, admin, invalid).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        }
        assertThat(database.queryForObject("select count(*) from book where title = ?", Integer.class, title)).isZero();
        String png = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aRf8AAAAASUVORK5CYII=";
        assertThat(call(endpoint, HttpMethod.POST, admin, Map.of("title", title, "author", "Çağdaş", "category", "Bilgi",
                "description", "Açıklama", "copies", 2, "copiesAvailable", 99, "id", 1000000, "img", png)).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        var saved = database.queryForMap("select id,copies,copies_available,author,category from book where title = ?", title);
        assertThat(saved).containsEntry("copies", 2).containsEntry("copies_available", 2)
                .containsEntry("author", "Çağdaş").containsEntry("category", "Bilgi");
        assertThat(saved.get("id")).isNotEqualTo(1000000L);
        assertThat(get("/api/books/" + saved.get("id"), null).getBody()).contains(png);
        assertThat(call("/api/admin/secure/decrease/book/quantity?bookId=0", HttpMethod.PUT, admin, null).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void healthProbesAreMinimalAndDiagnosticEndpointsFailClosed() throws Exception {
        for (String path : List.of("/actuator/health/liveness", "/actuator/health/readiness")) {
            var probe = get(path, null);
            assertThat(probe.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(json.readTree(probe.getBody())).isEqualTo(json.readTree("{\"status\":\"UP\"}"));
            assertThat(probe.getHeaders().getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
        }
        String admin = access("fixture|admin", "admin");
        for (String endpoint : List.of("/actuator", "/actuator/health", "/actuator/env", "/actuator/configprops",
                "/actuator/loggers", "/actuator/heapdump")) {
            assertThat(get(endpoint, null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(get(endpoint, admin).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        }
    }

    private Book catalogBook(String title, String category) {
        var book = new Book();
        book.setTitle(title);
        book.setCategory(category);
        return books.save(book);
    }

    private Book book() {
        var book = new Book();
        book.setTitle(BOOK_TITLE);
        book.setCategory("Test");
        book.setCopies(1);
        book.setCopiesAvailable(1);
        return books.save(book);
    }

    private Message message(String subject, String title) {
        var message = new Message(title, "Synthetic question");
        message.setUserEmail(subject);
        return messages.save(message);
    }

    private JWTClaimsSet.Builder claims(String subject, Object role) {
        Instant now = Instant.now();
        return new JWTClaimsSet.Builder().issuer(issuer).audience(audience).subject(subject)
                .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(300))).claim("userType", role);
    }

    private String access(String subject, Object role) throws Exception {
        return IsolatedHttpFixture.sign(claims(subject, role).build(), signingKey, JWSAlgorithm.RS256, "JWT");
    }

    private ResponseEntity<String> get(String path, String token) {
        return call(path, HttpMethod.GET, token, null);
    }

    private ResponseEntity<String> call(String path, HttpMethod method, String token, Object body) {
        var headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return http.exchange(path, method, new HttpEntity<>(body, headers), String.class);
    }

}
