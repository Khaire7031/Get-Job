package com.pdk.job.auth.service;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import com.pdk.job.auth.dto.RegistrationRequest;

public final class AdminProvisioning {
    private AdminProvisioning() {}

    public static int run(String[] args, Map<String, String> env) {
        return run(args, env, DriverManager::getConnection);
    }

    static int run(String[] args, Map<String, String> env, ConnectionFactory connector) {
        try {
            String address = email(args, env);
            String host = setting(env, "GJN_ADMIN_DB_HOST", "[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+");
            String database = setting(env, "GJN_ADMIN_DB_NAME", "[A-Za-z0-9_][A-Za-z0-9_-]{0,62}");
            String role = setting(env, "GJN_ADMIN_DB_ROLE", "[A-Za-z0-9_][A-Za-z0-9_-]{0,62}");
            String password = env.get("GJN_ADMIN_DB_PASSWORD");
            if (password == null || password.isBlank()) {
                throw new IllegalArgumentException();
            }
            String url = "jdbc:postgresql://" + host + ":5432/" + database
                    + "?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory"
                    + "&connectTimeout=10&socketTimeout=30";
            try (var connection = connector.open(url, role, password)) {
                verifyTarget(connection, database, role);
                var outcome = promote(connection, address);
                System.out.println(switch (outcome) {
                    case PROMOTED -> "Administrator provisioned. Previous sessions were revoked.";
                    case ALREADY_ADMIN -> "The account already has the administrator role.";
                    case INELIGIBLE -> "No eligible verified account was found.";
                });
                return outcome == Outcome.INELIGIBLE ? 1 : 0;
            }
        } catch (IllegalArgumentException invalid) {
            System.err.println("Provisioning requires explicit activation and valid email and database configuration.");
            return 2;
        } catch (SQLException failure) {
            System.err.println("Administrator provisioning failed. Check the database target and provisioning permissions.");
            return 1;
        }
    }

    static String email(String[] args, Map<String, String> env) {
        if (args.length != 3 || !"promote-admin".equals(args[0]) || !"--email".equals(args[1])
                || !"true".equals(env.get("GJN_ADMIN_PROVISIONING_ENABLED"))) {
            throw new IllegalArgumentException();
        }
        String email = args[2].strip();
        if (!RegistrationRequest.validEmail(email)) {
            throw new IllegalArgumentException();
        }
        return email.toLowerCase(Locale.ROOT);
    }

    private static String setting(Map<String, String> env, String key, String pattern) {
        String value = env.get(key);
        if (value == null || !value.matches(pattern)) {
            throw new IllegalArgumentException();
        }
        return value;
    }

    static void verifyTarget(Connection connection, String database, String role) throws SQLException {
        try (var stmt = connection.createStatement();
             var row = stmt.executeQuery("SELECT current_database(), current_user, session_user")) {
            if (!row.next() || !database.equals(row.getString(1))
                    || !role.equals(row.getString(2)) || !role.equals(row.getString(3))) {
                throw new SQLException("Provisioning target identity mismatch.");
            }
        }
    }

    static Outcome promote(Connection connection, String normalizedEmail) throws SQLException {
        connection.setAutoCommit(false);
        try {
            Outcome result = changeRole(connection, normalizedEmail);
            connection.commit();
            return result;
        } catch (SQLException | RuntimeException failure) {
            connection.rollback();
            throw failure;
        }
    }

    private static Outcome changeRole(Connection connection, String email) throws SQLException {
        UUID user;
        try (var stmt = connection.prepareStatement("""
                SELECT id, role FROM users WHERE normalized_email = ? AND status = 'ACTIVE'
                    AND email_verified_at IS NOT NULL FOR UPDATE
                """)) {
            stmt.setString(1, email);
            try (var row = stmt.executeQuery()) {
                if (!row.next()) {
                    return Outcome.INELIGIBLE;
                }
                String role = row.getString("role");
                if ("ADMIN".equals(role)) {
                    return Outcome.ALREADY_ADMIN;
                }
                if (!"CANDIDATE".equals(role)) {
                    return Outcome.INELIGIBLE;
                }
                user = row.getObject("id", UUID.class);
            }
        }
        if (update(connection, """
                UPDATE users SET role = 'ADMIN', updated_at = CURRENT_TIMESTAMP WHERE id = ? AND role = 'CANDIDATE'
                """, user) != 1) {
            throw new SQLException("Unexpected promotion row count.");
        }
        update(connection, """
                UPDATE refresh_sessions SET revoked_at = CURRENT_TIMESTAMP, revocation_reason = 'ROLE_CHANGED'
                    WHERE user_id = ? AND revoked_at IS NULL
                """, user);
        update(connection, """
                UPDATE refresh_tokens SET revoked_at = CURRENT_TIMESTAMP WHERE revoked_at IS NULL AND session_id IN
                    (SELECT id FROM refresh_sessions WHERE user_id = ? AND revocation_reason = 'ROLE_CHANGED')
                """, user);
        try (var audit = connection.prepareStatement("""
                INSERT INTO admin_provisioning_audit (id, target_user_id, event_type, previous_role, new_role, source)
                    VALUES (?, ?, 'PROMOTE_ADMIN', 'CANDIDATE', 'ADMIN', 'OWNER_CLI')
                """)) {
            audit.setObject(1, UUID.randomUUID());
            audit.setObject(2, user);
            if (audit.executeUpdate() != 1) {
                throw new SQLException("Unexpected audit row count.");
            }
        }
        return Outcome.PROMOTED;
    }

    private static int update(Connection connection, String sql, UUID user) throws SQLException {
        try (var stmt = connection.prepareStatement(sql)) {
            stmt.setObject(1, user);
            return stmt.executeUpdate();
        }
    }

    enum Outcome { PROMOTED, ALREADY_ADMIN, INELIGIBLE }

    @FunctionalInterface
    interface ConnectionFactory {
        Connection open(String url, String role, String password) throws SQLException;
    }
}
