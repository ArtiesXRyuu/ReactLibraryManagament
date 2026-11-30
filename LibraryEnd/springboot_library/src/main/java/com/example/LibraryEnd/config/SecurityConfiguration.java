package com.example.LibraryEnd.config;

import java.net.URI;
import java.util.Arrays;
import java.util.List;

import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.util.matcher.RegexRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
public class SecurityConfiguration {

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http,
                                    @Qualifier("corsConfigurationSource") CorsConfigurationSource cors) throws Exception {
        JwtAuthenticationConverter principal = new JwtAuthenticationConverter();
        principal.setPrincipalClaimName(JwtClaimNames.SUB);
        principal.setJwtGrantedAuthoritiesConverter(jwt -> "admin".equals(jwt.getClaims().get("userType"))
                ? List.of(new SimpleGrantedAuthority("ROLE_ADMIN")) : List.of());

        AuthenticationEntryPoint unauthorized = (request, response, failure) -> {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
        };
        http
                // This API accepts Authorization Bearer tokens only, never session or cookie credentials.
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .cors(configuration -> configuration.configurationSource(cors))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(unauthorized))
                .authorizeHttpRequests(access -> access
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health/liveness",
                                "/actuator/health/readiness").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/books", "/api/books/search/findByTitleContaining",
                                "/api/books/search/findByCategory", "/api/books/search/findByTitleContainingAndCategory",
                                "/api/reviews/search/findByBookId", "/api/reviews/summary").permitAll()
                        .requestMatchers(RegexRequestMatcher.regexMatcher(HttpMethod.GET,
                                "/api/books/[0-9]+(?:\\?.*)?")).permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/admin/secure/add/book").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/admin/secure/delete/book").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/admin/secure/increase/book/quantity",
                                "/api/admin/secure/decrease/book/quantity", "/api/messages/secure/admin/message").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/messages/secure/admin/queue").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/books/secure/currentloans",
                                "/api/books/secure/currentloans/count", "/api/books/secure/loan-policy", "/api/books/secure/ischeckedout/byuser",
                                "/api/reviews/secure/user/book", "/api/histories/secure/mine",
                                "/api/messages/secure/mine").authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/books/secure/checkout", "/api/books/secure/return",
                                "/api/books/secure/renew/loan").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/reviews/secure",
                                "/api/messages/secure/add/message").authenticated()
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth2 -> oauth2.authenticationEntryPoint(unauthorized)
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(principal)));
        return http.build();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(
            @Value("${library.security.allowed-origins:}") String configuredOrigins) {
        List<String> origins = Arrays.stream(configuredOrigins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .map(SecurityConfiguration::requireOrigin)
                .toList();
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(origins);
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE"));
        cors.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE));
        cors.setAllowCredentials(false);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", cors);
        return source;
    }

    private static String requireOrigin(String origin) {
        URI uri = URI.create(origin);
        if ((!"https".equals(uri.getScheme()) && !"http".equals(uri.getScheme())) || uri.getHost() == null
                || uri.getUserInfo() != null || !uri.getRawPath().isEmpty()
                || uri.getQuery() != null || uri.getFragment() != null || uri.getPort() > 65535 || uri.getPort() == 0
                || origin.contains("*")) {
            throw new IllegalArgumentException("Configure exact HTTP(S) origins without paths or wildcards");
        }
        return origin;
    }
}
