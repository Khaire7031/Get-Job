package com.pdk.job.auth.service;

import java.time.Duration;
import java.util.UUID;
import java.util.regex.Pattern;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.springframework.jdbc.core.simple.JdbcClient;

final class DisposablePostgres {
    private static final Pattern SCHEMA = Pattern.compile("gjn_it_[0-9a-f]{32}");
    private static final String DATABASE = "gjn_auth_integration";
    private static final String ROLE = "gjn_auth_it";
    private final String url;
    private final String password;
    private final UUID marker;

    DisposablePostgres() {
        if (!Boolean.getBoolean("gjn.auth.postgres.integration")) {
            throw new IllegalStateException("The integration profile is required.");
        }
        String mode = required("GJN_IT_MODE");
        if ("neon-disposable".equals(mode)) {
            NeonAuthIsolation.verifyEnvironment();
            this.url = NeonAuthIsolation.URL;
        } else if ("local-disposable".equals(mode)) {
            String port = System.getenv("GJN_IT_PG_PORT");
            if (port == null || !port.matches("[0-9]{1,5}") || Integer.parseInt(port) < 1024
                    || Integer.parseInt(port) > 65535) {
                throw new IllegalStateException("Set the approved integration port.");
            }
            this.url = "jdbc:postgresql://127.0.0.1:" + port + "/" + DATABASE
                    + "?sslmode=disable&connectTimeout=5&socketTimeout=20";
        } else {
            throw new IllegalStateException("Select an approved disposable PostgreSQL mode.");
        }
        try {
            marker = UUID.fromString(required("GJN_IT_MARKER"));
        } catch (IllegalArgumentException invalid) {
            throw new IllegalStateException("Set the disposable database marker UUID.");
        }
        this.password = required("GJN_IT_PG_PASSWORD");
    }

    void verifyTarget(JdbcClient jdbc) {
        // Read-only proof must succeed before any schema DDL.
        try {
            boolean approved = jdbc.sql("""
                    SELECT current_database() = :db AND current_user = :role AND session_user = :role
                        AND (SELECT count(*) = 1 AND count(*) FILTER (WHERE marker = :marker) = 1
                             FROM public.gjn_auth_integration_marker)
                    """).param("db", DATABASE).param("role", ROLE).param("marker", marker)
                    .query(Boolean.class).single();
            if (approved) {
                return;
            }
        } catch (RuntimeException rejected) {
            throw new IllegalStateException("Disposable PostgreSQL identity check failed.");
        }
        throw new IllegalStateException("Disposable PostgreSQL identity check failed.");
    }

    String newSchema() {
        return "gjn_it_" + UUID.randomUUID().toString().replace("-", "");
    }

    HikariDataSource pool(String schema) {
        return pool(schema, ROLE, password);
    }

    HikariDataSource runtimePool(String schema, String role, String credential) {
        if (!role.matches("gjn_rt_[0-9a-f]{32}")) {
            throw new IllegalArgumentException("Invalid generated integration role.");
        }
        return pool(schema, role, credential);
    }

    private HikariDataSource pool(String schema, String role, String credential) {
        if (schema != null) {
            requireGeneratedSchema(schema);
        }
        var config = new HikariConfig();
        config.setJdbcUrl(url);
        if (schema != null) {
            config.setSchema(schema);
        }
        config.setUsername(role);
        config.setPassword(credential);
        config.addDataSourceProperty("logServerErrorDetail", "false");
        config.setMaximumPoolSize(schema == null ? 1 : 4);
        config.setMinimumIdle(0);
        config.setConnectionTimeout(Duration.ofSeconds(5).toMillis());
        config.setPoolName("gjn-auth-it");
        return new HikariDataSource(config);
    }

    Flyway flyway(HikariDataSource pool, String schema, String target) {
        requireGeneratedSchema(schema);
        var config = Flyway.configure().dataSource(pool).defaultSchema(schema).schemas(schema)
                .createSchemas(false).cleanDisabled(true).locations("classpath:db/migration");
        if (target != null) {
            config.target(MigrationVersion.fromVersion(target));
        }
        return config.load();
    }

    void create(JdbcClient jdbc, String schema) {
        requireGeneratedSchema(schema);
        jdbc.sql("CREATE SCHEMA " + schema).update();
    }

    void drop(JdbcClient jdbc, String schema) {
        requireGeneratedSchema(schema);
        verifyTarget(jdbc);
        jdbc.sql("DROP SCHEMA " + schema + " CASCADE").update();
    }

    private static void requireGeneratedSchema(String schema) {
        if (!SCHEMA.matcher(schema).matches()) {
            throw new IllegalArgumentException("Invalid generated integration schema.");
        }
    }

    private static String required(String key) {
        String value = System.getenv(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing required integration configuration: " + key);
        }
        return value;
    }
}
