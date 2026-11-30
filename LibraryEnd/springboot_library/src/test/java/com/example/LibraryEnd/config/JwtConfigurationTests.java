package com.example.LibraryEnd.config;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.BadJwtException;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtConfigurationTests {

    private final JwtConfiguration configuration = new JwtConfiguration();

    @Test
    void rejectsInvalidIssuerSettingsBeforeDiscovery() {
        assertThatThrownBy(() -> configuration.jwtDecoder("http://127.0.0.1:1", "urn:library:test", "test-client"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("HTTPS OIDC issuer");
    }

    @Test
    void defersDiscoveryAndRejectsTokensWhenTheIssuerIsUnavailable() {
        var decoder = configuration.jwtDecoder("https://127.0.0.1:1", "urn:library:test", "test-client");

        assertThatThrownBy(() -> decoder.decode("synthetic-unverified-token"))
                .isInstanceOf(BadJwtException.class)
                .hasMessage("Access token verification is unavailable")
                .hasNoCause();
    }
}
