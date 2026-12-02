package com.pdk.job.config;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.Profiles;
import org.springframework.core.env.StandardEnvironment;

public final class ProductionDatabaseEnvironment implements EnvironmentPostProcessor, Ordered {
    private static final String URL_PARAMETERS =
            "sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory";
    private static final Pattern VERIFIED_JDBC_URL = Pattern.compile(
            "jdbc:postgresql://[a-zA-Z0-9-]+(?:\\.[a-zA-Z0-9-]+)+(?::[0-9]{1,5})?/[a-zA-Z0-9_-]+\\?"
                    + Pattern.quote(URL_PARAMETERS));

    @Override
    public int getOrder() {
        return ConfigDataEnvironmentPostProcessor.ORDER + 1;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment env, SpringApplication application) {
        boolean staging = env.acceptsProfiles(Profiles.of("staging"));
        boolean production = env.acceptsProfiles(Profiles.of("production"));
        if (!staging && !production) {
            return;
        }
        if ((staging && production) || env.acceptsProfiles(Profiles.of("development"))) {
            throw new IllegalStateException("Development, staging and production profiles are mutually exclusive.");
        }
        var deployment = env.getPropertySources().get(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        String url = required(deployment == null ? null : deployment.getProperty("DB_URL"));
        String user = required(deployment.getProperty("DB_USERNAME"));
        String password = required(deployment.getProperty("DB_PASSWORD"));
        if (!VERIFIED_JDBC_URL.matcher(url).matches()) {
            throw new IllegalStateException("Deployment DB_URL must use PostgreSQL with verify-full and the Java trust store.");
        }

        Binder binder = Binder.get(env);
        requireMatching(binder, "spring.datasource.url", url);
        requireMatching(binder, "spring.datasource.username", user);
        requireMatching(binder, "spring.datasource.password", password);
        requireMatching(binder, "spring.datasource.hikari.jdbc-url", url);
        requireMatching(binder, "spring.datasource.hikari.username", user);
        requireMatching(binder, "spring.datasource.hikari.password", password);
        requireMatching(binder, "spring.datasource.driver-class-name", "org.postgresql.Driver");
        requireMatching(binder, "spring.datasource.hikari.driver-class-name", "org.postgresql.Driver");
        requireMatching(binder, "spring.datasource.type", "com.zaxxer.hikari.HikariDataSource");
        requireMatching(binder, "spring.datasource.jndi-name", "");
        requireMatching(binder, "spring.datasource.hikari.data-source-jndi", "");
        requireMatching(binder, "spring.datasource.hikari.data-source-class-name", "");
        var properties = binder.bind("spring.datasource.hikari.data-source-properties",
                Bindable.mapOf(String.class, String.class)).orElse(Map.of());
        for (var entry : properties.entrySet()) {
            requireDriverProperty(normalize(entry.getKey()), entry.getValue());
        }
        if (deployment instanceof EnumerablePropertySource<?> enumerable) {
            String prefix = "springdatasourcehikaridatasourceproperties";
            for (String name : enumerable.getPropertyNames()) {
                String normalized = normalize(name);
                if (normalized.startsWith(prefix)) {
                    requireDriverProperty(normalized.substring(prefix.length()), enumerable.getProperty(name));
                }
            }
        }

        env.getPropertySources().addFirst(new MapPropertySource("deploymentDatabaseSafety", Map.of(
                "spring.datasource.url", url,
                "spring.datasource.username", user,
                "spring.datasource.password", password,
                "spring.jpa.hibernate.ddl-auto", "validate",
                "spring.flyway.enabled", "false",
                "spring.flyway.clean-disabled", "true")));
    }

    private static String required(Object value) {
        if (!(value instanceof String setting) || setting.isBlank()) {
            throw new IllegalStateException("Staging and production require DB_URL, DB_USERNAME and DB_PASSWORD in the deployment environment.");
        }
        return setting;
    }

    private static String normalize(String key) {
        return key.toLowerCase(Locale.ROOT).replaceAll("[._-]", "");
    }

    private static void requireDriverProperty(String key, Object value) {
        if (!"connecttimeout".equals(key) || !"15".equals(value)) {
            throw new IllegalStateException("Deployment JDBC driver property overrides are prohibited.");
        }
    }

    private static void requireMatching(Binder binder, String key, String expected) {
        if (binder.bind(key, String.class).map(value -> !expected.equals(value)).orElse(false)) {
            throw new IllegalStateException("Conflicting deployment datasource setting: " + key);
        }
    }
}
