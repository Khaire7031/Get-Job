package com.pdk.job.auth.service;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;

final class NeonAuthIsolation {
    static final String PROJECT = "crimson-night-08574717";
    static final String BRANCH = "br-crimson-art-be1p218h";
    static final String HOST = "ep-wispy-lake-be5tqix0.c-9.us-east-2.aws.neon.tech";
    static final String DATABASE = "gjn_auth_integration";
    static final String ROLE = "gjn_auth_it";
    static final String URL = "jdbc:postgresql://" + HOST + ":5432/" + DATABASE
            + "?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory"
            + "&connectTimeout=10&socketTimeout=30";

    private NeonAuthIsolation() {}

    static void verifyLaunch(String provider, String project, String branch, String host, String url) {
        if (!"neon-disposable".equals(provider) || !PROJECT.equals(project) || !BRANCH.equals(branch)
                || !HOST.equals(host) || !URL.equals(url)) {
            throw new IllegalStateException("Unapproved Neon test configuration.");
        }
    }

    static void verifyIdentity(String database, String user, String sessionUser) {
        if (!DATABASE.equals(database) || !ROLE.equals(user) || !ROLE.equals(sessionUser)) {
            throw new IllegalStateException("Disposable database or role mismatch.");
        }
    }

    static void verifyMarker(long total, long matching) {
        if (total != 1 || matching != 1) {
            throw new IllegalStateException("Disposable marker verification failed.");
        }
    }

    static void verifyEnvironment() {
        verifyLaunch(System.getenv("GJN_IT_MODE"), System.getenv("GJN_IT_NEON_PROJECT"),
                System.getenv("GJN_IT_NEON_BRANCH"), System.getenv("GJN_IT_NEON_HOST"), URL);
    }

    // Invoked only from the authenticated Windows launcher, outside Maven.
    public static void main(String[] args) {
        try {
            verifyEnvironment();
            if (args.length != 1 || !("rotate".equals(args[0]) || "verify".equals(args[0]))) {
                throw new IllegalStateException("Select the marker operation.");
            }
            UUID marker = UUID.fromString(System.getenv("GJN_IT_MARKER"));
            try (var connection = DriverManager.getConnection(URL, ROLE, System.getenv("GJN_IT_PG_PASSWORD"))) {
                connection.setReadOnly("verify".equals(args[0]));
                verifyConnection(connection);
                if ("rotate".equals(args[0])) {
                    rotate(connection, marker);
                    System.out.println("Marker rotation committed.");
                } else {
                    verifyStoredMarker(connection, marker);
                    System.out.println("Independent marker match: PASS.");
                    try (var statement = connection.createStatement();
                         var rows = statement.executeQuery("SELECT rolcreaterole FROM pg_roles WHERE rolname = current_user")) {
                        rows.next();
                        System.out.println("Integration role can create a disposable SQL role: " + rows.getBoolean(1) + ".");
                    }
                    try (var statement = connection.createStatement();
                         var rows = statement.executeQuery("""
                                 SELECT count(*) FROM pg_namespace
                                 WHERE nspname ~ '^gjn_it_[0-9a-f]{32}$'
                                   AND nspowner = (SELECT oid FROM pg_roles WHERE rolname = current_user)
                                 """)) {
                        rows.next();
                        System.out.println("Generated fixture schemas owned by the integration role: " + rows.getLong(1));
                        if (rows.getLong(1) != 0) {
                            throw new IllegalStateException("Generated fixture schemas remain.");
                        }
                    }
                }
            }
        } catch (SQLException failure) {
            System.err.println("Disposable database operation failed (SQLSTATE " + failure.getSQLState() + ").");
            System.exit(1);
        } catch (RuntimeException failure) {
            System.err.println("Disposable database operation rejected.");
            System.exit(1);
        }
    }

    private static void verifyConnection(Connection connection) throws SQLException {
        try (var stmt = connection.createStatement();
             var row = stmt.executeQuery("SELECT current_database(), current_user, session_user")) {
            if (!row.next()) {
                throw new IllegalStateException("Database identity unavailable.");
            }
            verifyIdentity(row.getString(1), row.getString(2), row.getString(3));
        }
        System.out.println("JDBC certificate and hostname, database, current_user and session_user: PASS.");
        try (var stmt = connection.createStatement();
             var row = stmt.executeQuery("SELECT ssl FROM pg_stat_ssl WHERE pid = pg_backend_pid()")) {
            if (row.next() && row.getObject(1) instanceof Boolean ssl) {
                System.out.println("PostgreSQL backend TLS diagnostic: " + ssl + ".");
            } else {
                System.out.println("PostgreSQL backend TLS diagnostic: unavailable.");
            }
        } catch (SQLException failure) {
            System.out.println("PostgreSQL backend TLS diagnostic: unavailable.");
        }
    }

    static void rotate(Connection connection, UUID marker) throws SQLException {
        connection.setAutoCommit(false);
        try {
            try (var stmt = connection.createStatement()) {
                stmt.execute("SET LOCAL lock_timeout = '5s'");
                stmt.execute("LOCK TABLE public.gjn_auth_integration_marker IN SHARE ROW EXCLUSIVE MODE");
                try (var row = stmt.executeQuery("SELECT count(*) FROM public.gjn_auth_integration_marker")) {
                    if (!row.next() || row.getLong(1) != 1) {
                        throw new IllegalStateException("Expected one existing marker.");
                    }
                }
            }
            try (var stmt = connection.prepareStatement(
                    "UPDATE public.gjn_auth_integration_marker SET marker = ? WHERE marker <> ?")) {
                stmt.setObject(1, marker);
                stmt.setObject(2, marker);
                if (stmt.executeUpdate() != 1) {
                    throw new IllegalStateException("Expected one updated marker.");
                }
            }
            verifyStoredMarker(connection, marker);
            connection.commit();
        } catch (SQLException | RuntimeException failure) {
            connection.rollback();
            throw failure;
        }
    }

    private static void verifyStoredMarker(Connection connection, UUID marker) throws SQLException {
        try (var stmt = connection.prepareStatement("""
                SELECT count(*), count(*) FILTER (WHERE marker = ?) FROM public.gjn_auth_integration_marker
                """)) {
            stmt.setObject(1, marker);
            try (var row = stmt.executeQuery()) {
                if (!row.next()) {
                    throw new IllegalStateException("Marker query returned no result.");
                }
                verifyMarker(row.getLong(1), row.getLong(2));
            }
        }
    }
}
