package com.pdk.job.config;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ProductionDatabaseEnvironmentTests {
    private static final String URL = "jdbc:postgresql://postgres.example.com/jobs"
            + "?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory";
    private static final Map<String, Object> DEPLOYMENT = Map.of(
            "DB_URL", URL, "DB_USERNAME", "fictional-role", "DB_PASSWORD", "fictional-password");

    @Test
    void secureProductionDisablesStartupFlywayAndEnforcesSchemaValidation() {
        try (var context = launch("production", DEPLOYMENT, "--spring.flyway.enabled=true",
                "--spring.flyway.clean-disabled=false", "--spring.jpa.hibernate.ddl-auto=create")) {
            var env = context.getEnvironment();
            assertEquals(URL, env.getRequiredProperty("spring.datasource.url"));
            assertEquals("fictional-role", env.getRequiredProperty("spring.datasource.username"));
            assertEquals("false", env.getRequiredProperty("spring.flyway.enabled"));
            assertEquals("true", env.getRequiredProperty("spring.flyway.clean-disabled"));
            assertEquals("validate", env.getRequiredProperty("spring.jpa.hibernate.ddl-auto"));
            assertFalse(env.containsProperty("spring.config.import"));
        }
    }

    @Test
    void rejectsInsecureOrConflictingUrlParameters() {
        for (String invalid : new String[]{URL.replace("verify-full", "require"), URL + "&sslmode=disable",
                URL + "&sslfactory=org.postgresql.ssl.NonValidatingFactory"}) {
            var deployment = new HashMap<>(DEPLOYMENT);
            deployment.put("DB_URL", invalid);
            assertThrows(IllegalStateException.class, () -> launch("production", deployment));
        }
    }

    @Test
    void rejectsDatasourceAndDriverOverrides() {
        assertThrows(IllegalStateException.class, () -> launch("production", DEPLOYMENT,
                "--spring.datasource.hikari.jdbc-url=" + URL.replace("verify-full", "disable")));
        assertThrows(IllegalStateException.class, () -> launch("production", DEPLOYMENT,
                "--spring.datasource.hikari.data-source-properties.sslmode=disable"));
        var deployment = new HashMap<>(DEPLOYMENT);
        deployment.put("SPRING_DATASOURCE_HIKARI_DATA_SOURCE_PROPERTIES_SSLMODE", "disable");
        assertThrows(IllegalStateException.class, () -> launch("production", deployment));
    }

    @Test
    void rejectsMissingDeploymentCredentialsAndCombinedProfiles() {
        assertThrows(IllegalStateException.class, () -> launch("production", Map.of("DB_URL", URL),
                "--DB_USERNAME=fictional", "--DB_PASSWORD=fictional"));
        assertThrows(IllegalStateException.class, () -> launch("production,development", DEPLOYMENT));
    }

    @Test
    void defaultDevelopmentKeepsLocalEnvironmentImportAndFlyway() {
        try (var context = launch(null, DEPLOYMENT)) {
            var env = context.getEnvironment();
            assertEquals("development", env.getDefaultProfiles()[0]);
            assertEquals("optional:file:./.env[.properties]", env.getRequiredProperty("spring.config.import"));
            assertEquals("true", env.getRequiredProperty("spring.flyway.enabled"));
            assertEquals(URL, env.getRequiredProperty("spring.datasource.url"));
            assertEquals("fictional-gmail", env.getRequiredProperty("google.oauth.client-id"));
        }
    }

    private ConfigurableApplicationContext launch(String profile, Map<String, Object> settings, String... args) {
        var deployment = new HashMap<>(settings);
        deployment.put("GOOGLE_CLIENT_ID", "fictional-gmail");
        if (profile != null) {
            deployment.put("SPRING_PROFILES_ACTIVE", profile);
        }
        var env = new StandardEnvironment();
        env.getPropertySources().replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                new SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                        deployment));
        var application = new SpringApplication(EmptyConfiguration.class);
        application.setEnvironment(env);
        application.setWebApplicationType(WebApplicationType.NONE);
        application.setBannerMode(Banner.Mode.OFF);
        application.setLogStartupInfo(false);
        application.setDefaultProperties(Map.of("logging.level.root", "OFF"));
        return application.run(args);
    }

    @Configuration(proxyBeanMethods = false)
    static class EmptyConfiguration {}
}
