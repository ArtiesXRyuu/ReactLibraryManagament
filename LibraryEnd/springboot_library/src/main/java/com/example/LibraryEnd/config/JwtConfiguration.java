package com.example.LibraryEnd.config;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.proc.DefaultJOSEObjectTypeVerifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.MappedJwtClaimSetConverter;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestTemplate;

@Configuration
class JwtConfiguration {

    @Bean
    JwtDecoder jwtDecoder(@Value("${okta.oauth2.issuer}") String issuer,
                          @Value("${okta.oauth2.audience}") String audience,
                          @Value("${okta.oauth2.client-id}") String clientId) {
        URI issuerUri = URI.create(issuer);
        if (!"https".equals(issuerUri.getScheme()) || issuerUri.getHost() == null
                || issuerUri.getUserInfo() != null || issuerUri.getQuery() != null || issuerUri.getFragment() != null
                || !StringUtils.hasText(audience) || !StringUtils.hasText(clientId) || audience.equals(clientId)) {
            throw new IllegalStateException("Configure an HTTPS OIDC issuer and a distinct API audience and client ID");
        }

        var requestFactory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5)).build());
        requestFactory.setReadTimeout(Duration.ofSeconds(5));
        var discovery = new RestTemplate(requestFactory);
        discovery.getInterceptors().add((request, body, next) -> {
            URI target = request.getURI();
            if (!"https".equals(target.getScheme()) || target.getHost() == null || target.getUserInfo() != null) {
                throw new IllegalArgumentException("OIDC discovery and signing keys require HTTPS");
            }
            return next.execute(request, body);
        });

        NimbusJwtDecoder decoder = NimbusJwtDecoder.withIssuerLocation(issuer)
                .restOperations(discovery)
                .jwsAlgorithm(SignatureAlgorithm.RS256)
                .jwtProcessorCustomizer(processor -> processor.setJWSTypeVerifier(
                        new DefaultJOSEObjectTypeVerifier<>(JOSEObjectType.JWT, new JOSEObjectType("at+jwt"))))
                .build();
        decoder.setClaimSetConverter(MappedJwtClaimSetConverter.withDefaults(Map.of(
                JwtClaimNames.SUB, value -> value)));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuer),
                jwt -> {
                    Object rawSubject = jwt.getClaims().get(JwtClaimNames.SUB);
                    if (rawSubject instanceof String subject && StringUtils.hasText(subject)
                            && subject.length() <= 45 && subject.chars().allMatch(ch -> ch >= 0x20 && ch <= 0x7e)
                            && jwt.getExpiresAt() != null && jwt.getAudience() != null
                            && jwt.getAudience().contains(audience) && !jwt.getAudience().contains(clientId)) {
                        return OAuth2TokenValidatorResult.success();
                    }
                    return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
                }));
        return decoder;
    }
}
