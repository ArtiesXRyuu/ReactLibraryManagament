package com.example.LibraryEnd.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequiredDataSourceConfigurationTests {

    private static final Map<String, Object> SYNTHETIC_SETTINGS = Map.of(
            "SPRING_DATASOURCE_URL", "jdbc:mysql://127.0.0.1:1/librarydatabase?sslMode=VERIFY_IDENTITY",
            "SPRING_DATASOURCE_USERNAME", "synthetic-user",
            "SPRING_DATASOURCE_PASSWORD", "synthetic-test-value"
    );

    @Test
    void resolvesSettingsFromTheRuntimeEnvironment() {
        try (ConfigurableApplicationContext context = application(SYNTHETIC_SETTINGS).run()) {
            assertThat(context.getEnvironment().getProperty("spring.datasource.url"))
                    .isEqualTo(SYNTHETIC_SETTINGS.get("SPRING_DATASOURCE_URL"));
            assertThat(context.getEnvironment().getProperty("spring.datasource.username"))
                    .isEqualTo(SYNTHETIC_SETTINGS.get("SPRING_DATASOURCE_USERNAME"));
            assertThat(context.getEnvironment().getProperty("spring.datasource.password"))
                    .isEqualTo(SYNTHETIC_SETTINGS.get("SPRING_DATASOURCE_PASSWORD"));
        }
    }

    @Test
    void resolvesSettingsFromAnExternalConfigurationTree(@TempDir Path secrets) throws IOException {
        Files.writeString(secrets.resolve("spring.datasource.url"),
                (String) SYNTHETIC_SETTINGS.get("SPRING_DATASOURCE_URL"));
        Files.writeString(secrets.resolve("spring.datasource.username"),
                (String) SYNTHETIC_SETTINGS.get("SPRING_DATASOURCE_USERNAME"));
        Files.writeString(secrets.resolve("spring.datasource.password"),
                (String) SYNTHETIC_SETTINGS.get("SPRING_DATASOURCE_PASSWORD"));

        try (ConfigurableApplicationContext context = application(
                Map.of("SPRING_CONFIG_IMPORT", "configtree:" + secrets + "/")).run()) {
            assertThat(context.getEnvironment().getProperty("spring.datasource.password"))
                    .isEqualTo(SYNTHETIC_SETTINGS.get("SPRING_DATASOURCE_PASSWORD"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"SPRING_DATASOURCE_URL", "SPRING_DATASOURCE_USERNAME", "SPRING_DATASOURCE_PASSWORD"})
    void rejectsMissingSettingsWithoutReportingValues(String variable) {
        var runtimeSettings = new HashMap<>(SYNTHETIC_SETTINGS);
        runtimeSettings.remove(variable);

        assertThatThrownBy(() -> application(runtimeSettings).run())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(variable)
                .hasMessageNotContaining("synthetic-test-value");
    }

    @Test
    void rejectsBlankPasswords() {
        var runtimeSettings = new HashMap<>(SYNTHETIC_SETTINGS);
        runtimeSettings.put("SPRING_DATASOURCE_PASSWORD", "   ");

        assertThatThrownBy(() -> application(runtimeSettings).run())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SPRING_DATASOURCE_PASSWORD");
    }

    private static SpringApplication application(Map<String, Object> runtimeSettings) {
        // Load production config and registered initializers without enabling application auto-configuration.
        SpringApplication application = new SpringApplication(RequiredDataSourceConfigurationTests.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        var settings = new HashMap<>(runtimeSettings);
        settings.put("OKTA_OAUTH2_ISSUER", "http://127.0.0.1:1");
        settings.put("SPRING_MAIN_BANNERMODE", "off");
        settings.put("LOGGING_LEVEL_ROOT", "OFF");
        environment.getPropertySources().replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                new SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, settings));
        application.setEnvironment(environment);
        return application;
    }
}
