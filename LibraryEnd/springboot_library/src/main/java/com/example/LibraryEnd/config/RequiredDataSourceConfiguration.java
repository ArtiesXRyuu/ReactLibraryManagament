package com.example.LibraryEnd.config;

import java.util.ArrayList;
import java.util.List;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

public final class RequiredDataSourceConfiguration
        implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        Environment environment = context.getEnvironment();
        List<String> missing = new ArrayList<>();

        require(environment, "spring.datasource.url", "SPRING_DATASOURCE_URL", missing);
        require(environment, "spring.datasource.username", "SPRING_DATASOURCE_USERNAME", missing);
        require(environment, "spring.datasource.password", "SPRING_DATASOURCE_PASSWORD", missing);

        if (!missing.isEmpty()) {
            throw new IllegalStateException("Missing or unresolved database configuration: "
                    + String.join(", ", missing) + ". Set these environment variables or the "
                    + "corresponding spring.datasource properties through a secure external source.");
        }
    }

    private static void require(Environment environment, String property, String variable, List<String> missing) {
        try {
            if (StringUtils.hasText(environment.getProperty(property))) {
                return;
            }
        } catch (IllegalArgumentException unresolvedPlaceholder) {
            // Handle placeholder errors without logging their values.
        }
        missing.add(variable);
    }
}
