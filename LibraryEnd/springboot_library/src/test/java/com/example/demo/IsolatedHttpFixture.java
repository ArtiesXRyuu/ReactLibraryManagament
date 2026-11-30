package com.example.demo;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.test.context.DynamicPropertyRegistry;

final class IsolatedHttpFixture {

    private IsolatedHttpFixture() {
    }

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

    static RSAPrivateKey readTestKey() throws Exception {
        String pem = Files.readString(Path.of(requiredEnvironmentValue("LIBRARY_TEST_SIGNING_KEY")));
        byte[] key = Base64.getMimeDecoder().decode(pem
                .replace("-----BEGIN PRIVATE KEY-----", "").replace("-----END PRIVATE KEY-----", ""));
        return (RSAPrivateKey) KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(key));
    }

    static String sign(JWTClaimsSet claims, RSAPrivateKey key, JWSAlgorithm algorithm, String type)
            throws Exception {
        var token = new SignedJWT(new JWSHeader.Builder(algorithm).type(new JOSEObjectType(type))
                .keyID("library-test").build(), claims);
        token.sign(new RSASSASigner(key));
        return token.serialize();
    }

    private static String requiredEnvironmentValue(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Set " + name + " using scripts/verify-backend.sh.");
        }
        return value;
    }
}
