package com.example.demo;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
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
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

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
        String url = requiredEnvironmentValue("LIBRARY_JPA_TEST_URL");
        if (!url.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/library_jpa_test\\?sslMode=REQUIRED")) {
            throw new IllegalStateException("Use the disposable loopback MySQL database from scripts/verify-backend.sh.");
        }
        String issuer = requiredEnvironmentValue("LIBRARY_TEST_OIDC_ISSUER");
        if (!issuer.matches("https://127\\.0\\.0\\.1:[0-9]+")) {
            throw new IllegalStateException("Use the loopback HTTPS OIDC fixture from scripts/verify-backend.sh.");
        }
        properties.add("spring.datasource.url", () -> url);
        properties.add("spring.datasource.username", () -> requiredEnvironmentValue("LIBRARY_JPA_TEST_USERNAME"));
        properties.add("spring.datasource.password", () -> requiredEnvironmentValue("LIBRARY_JPA_TEST_PASSWORD"));
        properties.add("okta.oauth2.issuer", () -> issuer);
    }

    @BeforeAll
    static void loadTestKey() throws Exception {
        String pem = Files.readString(Path.of(requiredEnvironmentValue("LIBRARY_TEST_SIGNING_KEY")));
        byte[] key = Base64.getMimeDecoder().decode(pem
                .replace("-----BEGIN PRIVATE KEY-----", "").replace("-----END PRIVATE KEY-----", ""));
        signingKey = (RSAPrivateKey) KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(key));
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
        database.update("delete from book where title = ?", BOOK_TITLE);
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
        assertThat(get(LOAN_COUNT, sign(claims, signingKey, JWSAlgorithm.RS256, "JWT")).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(get(LOAN_COUNT, sign(claims, signingKey, JWSAlgorithm.RS256, "at+jwt")).getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }

    @ParameterizedTest
    @ValueSource(strings = {"bad-signature", "expired", "future", "issuer", "audience", "unsigned",
            "prohibited-algorithm", "id-token", "client-and-api-audience", "empty-subject", "numeric-subject",
            "missing-expiry", "oversized-subject"})
    void rejectsInvalidTokens(String scenario) throws Exception {
        var claims = claims(SUBJECT_A, null);
        JWSAlgorithm algorithm = JWSAlgorithm.RS256;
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
            case "unsigned" -> { }
            default -> throw new IllegalArgumentException("Unknown test case");
        }
        String token = scenario.equals("unsigned") ? new PlainJWT(claims.build()).serialize()
                : sign(claims.build(), key, algorithm, "JWT");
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
        return sign(claims(subject, role).build(), signingKey, JWSAlgorithm.RS256, "JWT");
    }

    private static String sign(JWTClaimsSet claims, RSAPrivateKey key, JWSAlgorithm algorithm, String type)
            throws Exception {
        var token = new SignedJWT(new JWSHeader.Builder(algorithm).type(new JOSEObjectType(type))
                .keyID("library-test").build(), claims);
        token.sign(new RSASSASigner(key));
        return token.serialize();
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

    private static String requiredEnvironmentValue(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Set " + name + " using scripts/verify-backend.sh.");
        }
        return value;
    }
}
