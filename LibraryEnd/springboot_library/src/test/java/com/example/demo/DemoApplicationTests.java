package com.example.demo;

import com.example.LibraryEnd.LibraryEndApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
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

    @Autowired
    private TestRestTemplate http;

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

    @Test
    void contextLoadsAndEnforcesTheExistingCatalogPolicy() {
        assertThat(http.getForEntity("/api/books", String.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    private static String requiredEnvironmentValue(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Set " + name + " using scripts/verify-backend.sh.");
        }
        return value;
    }
}
