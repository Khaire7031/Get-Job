package com.pdk.job.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.core.io.ClassPathResource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProductionDatabaseEnvironmentTests {
    private static final String URL = "jdbc:postgresql://postgres.example.com/jobs"
            + "?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory";
    private static final Map<String, Object> DEPLOYMENT = Map.of(
            "DB_URL", URL, "DB_USERNAME", "fictional-role", "DB_PASSWORD", "fictional-password");
    private static final String LOCAL_IMPORT = "optional:file:./.env[.properties]";

    @TempDir
    Path configDirectory;

    private String isolatedImport;

    @BeforeEach
    void stageApplicationConfigurationWithAnIsolatedDevelopmentImport() throws IOException {
        for (String file : new String[]{"application.properties", "application-production.properties",
                "application-staging.properties"}) {
            try (var source = new ClassPathResource(file).getInputStream()) {
                Files.copy(source, configDirectory.resolve(file));
            }
        }
        String development = new ClassPathResource("application-development.properties")
                .getContentAsString(StandardCharsets.UTF_8);
        assertTrue(development.contains("spring.config.import=" + LOCAL_IMPORT));
        Path fictionalEnvironment = configDirectory.resolve(".env");
        Files.writeString(fictionalEnvironment, "GOOGLE_CLIENT_ID=fictional-file-gmail\n");
        isolatedImport = "optional:" + fictionalEnvironment.toUri() + "[.properties]";
        Files.writeString(configDirectory.resolve("application-development.properties"),
                development.replace(LOCAL_IMPORT, isolatedImport));
    }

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
    void acceptsOnlyTheExpectedConnectionTimeoutOverride() {
        try (var context = launch("production", DEPLOYMENT,
                "--spring.datasource.hikari.data-source-properties.connectTimeout=15")) {
            assertEquals("validate", context.getEnvironment().getRequiredProperty("spring.jpa.hibernate.ddl-auto"));
        }
        assertThrows(IllegalStateException.class, () -> launch("production", DEPLOYMENT,
                "--spring.datasource.hikari.data-source-properties.connectTimeout=16"));
    }

    @Test
    void rejectsConflictingCredentialsAndAlternateDatasource() {
        assertThrows(IllegalStateException.class, () -> launch("production", DEPLOYMENT,
                "--spring.datasource.hikari.username=another-fictional-role"));
        assertThrows(IllegalStateException.class, () -> launch("production", DEPLOYMENT,
                "--spring.datasource.hikari.data-source-class-name=org.postgresql.ds.PGSimpleDataSource"));
    }

    @Test
    void rejectsMissingDeploymentCredentialsAndCombinedProfiles() {
        assertThrows(IllegalStateException.class, () -> launch("production", Map.of("DB_URL", URL),
                "--DB_USERNAME=fictional", "--DB_PASSWORD=fictional"));
        assertThrows(IllegalStateException.class, () -> launch("production,development", DEPLOYMENT));
    }

    @Test
    void stagingBindsTheHostingPortAndKeepsDatabaseStartupReadOnly() {
        var settings = new HashMap<>(DEPLOYMENT);
        settings.put("PORT", "10000");
        try (var context = launch("staging", settings, "--spring.flyway.enabled=true",
                "--spring.flyway.clean-disabled=false", "--spring.jpa.hibernate.ddl-auto=update")) {
            var env = context.getEnvironment();
            assertEquals("10000", env.getRequiredProperty("server.port"));
            assertEquals("0.0.0.0", env.getRequiredProperty("server.address"));
            assertEquals("none", env.getRequiredProperty("server.forward-headers-strategy"));
            assertEquals("false", env.getRequiredProperty("spring.flyway.enabled"));
            assertEquals("true", env.getRequiredProperty("spring.flyway.clean-disabled"));
            assertEquals("validate", env.getRequiredProperty("spring.jpa.hibernate.ddl-auto"));
            assertFalse(env.containsProperty("spring.config.import"));
        }
    }

    @Test
    void stagingRejectsMissingCredentialsInsecureUrlsAndMixedProfiles() {
        assertThrows(IllegalStateException.class, () -> launch("staging", Map.of()));
        var invalid = new HashMap<>(DEPLOYMENT);
        invalid.put("DB_URL", URL.replace("verify-full", "require"));
        assertThrows(IllegalStateException.class, () -> launch("staging", invalid));
        assertThrows(IllegalStateException.class, () -> launch("staging,development", DEPLOYMENT));
        assertThrows(IllegalStateException.class, () -> launch("staging,production", DEPLOYMENT));
    }

    @Test
    void defaultDevelopmentKeepsLocalEnvironmentImportAndFlyway() {
        try (var context = launch(null, DEPLOYMENT)) {
            var env = context.getEnvironment();
            assertEquals("development", env.getDefaultProfiles()[0]);
            assertEquals("3000", env.getRequiredProperty("server.port"));
            assertEquals(isolatedImport, env.getRequiredProperty("spring.config.import"));
            assertEquals("true", env.getRequiredProperty("spring.flyway.enabled"));
            assertEquals(URL, env.getRequiredProperty("spring.datasource.url"));
            assertEquals("fictional-gmail", env.getRequiredProperty("google.oauth.client-id"));
        }
    }

    @Test
    void developmentReadsFictionalEnvironmentFileWhenDeploymentSettingIsAbsent() {
        try (var context = launch("development", Map.of("GOOGLE_CLIENT_ID", "fictional-deployment"))) {
            assertEquals("fictional-deployment", context.getEnvironment().getRequiredProperty("google.oauth.client-id"));
        }
        try (var context = launch("development", Map.of())) {
            assertEquals("fictional-file-gmail", context.getEnvironment().getRequiredProperty("google.oauth.client-id"));
        }
    }

    private ConfigurableApplicationContext launch(String profile, Map<String, Object> settings, String... args) {
        var deployment = new HashMap<>(settings);
        if (profile == null) {
            deployment.put("GOOGLE_CLIENT_ID", "fictional-gmail");
        }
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
        String[] isolatedArgs = Arrays.copyOf(args, args.length + 1);
        isolatedArgs[args.length] = "--spring.config.location=" + configDirectory.toUri();
        return application.run(isolatedArgs);
    }

    @Configuration(proxyBeanMethods = false)
    static class EmptyConfiguration {}
}
