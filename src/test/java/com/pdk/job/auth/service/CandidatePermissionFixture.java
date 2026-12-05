package com.pdk.job.auth.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

import static org.junit.jupiter.api.Assertions.*;

final class CandidatePermissionFixture {
    private CandidatePermissionFixture() {}

    static void verify(DisposablePostgres fixture, JdbcClient owner) throws Exception {
        fixture.verifyTarget(owner);
        String schema = fixture.newSchema();
        String role = "gjn_rt_" + UUID.randomUUID().toString().replace("-", "");
        String password = UUID.randomUUID().toString() + UUID.randomUUID();
        fixture.create(owner, schema);
        boolean createdRole = false;
        try (var migration = fixture.pool(schema); var admin = migration.getConnection()) {
            fixture.flyway(migration, schema, "10").migrate();
            execute(admin, """
                    INSERT INTO users (id, full_name, email, normalized_email, role, status)
                    VALUES ('00000000-0000-4000-8000-000000000008', 'Fixture Admin',
                        'admin@example.invalid', 'admin@example.invalid', 'ADMIN', 'DISABLED')
                    """);
            var latest = fixture.flyway(migration, schema, "12");
            assertEquals(2, latest.migrate().migrationsExecuted);
            latest.validate();
            try {
                execute(admin, "CREATE ROLE " + role + " LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE"
                        + " NOREPLICATION NOBYPASSRLS PASSWORD '" + password + "'");
            } catch (SQLException failure) {
                throw new IllegalStateException("Disposable login creation failed (SQLSTATE " + failure.getSQLState() + ").");
            }
            createdRole = true;
            execute(admin, "GRANT CONNECT ON DATABASE gjn_auth_integration TO " + role);
            execute(admin, "GRANT USAGE ON SCHEMA " + schema + " TO " + role);
            execute(admin, "ALTER ROLE " + role
                    + " IN DATABASE gjn_auth_integration SET default_transaction_read_only = on");
            try (var runtime = fixture.runtimePool(schema, role, password); var connection = runtime.getConnection()) {
                assertEquals(1, number(connection, "SELECT count(*) FROM pg_roles WHERE rolname = session_user"
                        + " AND current_database() = 'gjn_auth_integration' AND current_user = '" + role + "'"
                        + " AND session_user = current_user AND current_setting('default_transaction_read_only') = 'on'"));
            }
            String grantScript = Files.readString(Path.of("tools/auth-integration/production-candidate-permissions.sql"))
                    .replace("gjn_production_runtime", role)
                    .replace("public.", schema + ".").replace("'public'", "'" + schema + "'");
            execute(admin, grantScript);
            try (var runtime = fixture.runtimePool(schema, role, password); var connection = runtime.getConnection()) {
                assertEquals(1, number(connection, "SELECT count(*) FROM pg_roles WHERE rolname = session_user"
                        + " AND current_database() = 'gjn_auth_integration' AND current_user = '" + role + "'"
                        + " AND session_user = current_user AND current_setting('default_transaction_read_only') = 'off'"
                        + " AND NOT (rolsuper OR rolcreaterole OR rolcreatedb OR rolreplication OR rolbypassrls)"));
                exerciseCandidateWrites(connection);
                assertEquals(0, number(connection, "SELECT count(*) FROM users WHERE role = 'ADMIN'"));
                assertEquals(0, number(connection, """
                        WITH changed AS (UPDATE users SET full_name = 'Unexpected'
                            WHERE role = 'ADMIN' RETURNING id) SELECT count(*) FROM changed
                        """));
                execute(connection, "SET row_security = off");
                assertEquals("42501", assertThrows(SQLException.class,
                        () -> number(connection, "SELECT count(*) FROM users")).getSQLState());
                execute(connection, "RESET row_security");
                for (String denied : new String[]{"SET ROLE gjn_auth_it", "ALTER TABLE users DISABLE ROW LEVEL SECURITY"}) {
                    assertEquals("42501", assertThrows(SQLException.class, () -> execute(connection, denied)).getSQLState());
                }
                assertEquals("42501", assertThrows(SQLException.class, () -> execute(connection, """
                        INSERT INTO users (id, full_name, email, normalized_email, role, status)
                        VALUES ('00000000-0000-4000-8000-000000000009', 'Denied',
                            'denied@example.invalid', 'denied@example.invalid', 'ADMIN', 'DISABLED')
                        """)).getSQLState());
                for (String denied : new String[]{"SELECT id FROM job_posts", "SELECT id FROM admin_provisioning_audit",
                        "SELECT id FROM password_reset_audit", "SELECT installed_rank FROM flyway_schema_history",
                        "SELECT user_id FROM user_identities", "DELETE FROM google_auth_attempts",
                        "UPDATE users SET role = 'ADMIN'", "DELETE FROM users", "CREATE TABLE " + schema + ".denied (id int)"}) {
                    assertEquals("42501", assertThrows(SQLException.class, () -> execute(connection, denied)).getSQLState());
                }
                assertEquals(0, number(connection, "SELECT count(*) FROM pg_roles"
                        + " WHERE rolname = session_user AND has_database_privilege(rolname, current_database(), 'CREATE')"));
                System.out.println("AUTH009 grants, fresh-login transaction defaults, candidate DML and denial checks: PASS.");
            }
            assertEquals(1, number(admin, "SELECT count(*) FROM users WHERE role = 'ADMIN' AND full_name = 'Fixture Admin'"));
            verifyGooglePermissions(admin, fixture, schema, role, password);
            String rollbackScript = Files.readString(Path.of("tools/auth-integration/production-candidate-permissions-rollback.sql"))
                    .replace("gjn_production_runtime", role).replace("IN DATABASE neondb", "IN DATABASE gjn_auth_integration")
                    .replace("public.", schema + ".");
            execute(admin, rollbackScript);
            try (var runtime = fixture.runtimePool(schema, role, password); var connection = runtime.getConnection()) {
                assertEquals(1, number(connection, "SELECT count(*) FROM pg_roles WHERE rolname = session_user"
                        + " AND current_setting('default_transaction_read_only') = 'on'"));
                assertEquals(0, number(connection, """
                        SELECT count(*) FROM pg_class
                        WHERE relnamespace = current_schema()::regnamespace AND relkind = 'r'
                          AND (has_any_column_privilege(oid, 'SELECT,INSERT,UPDATE,REFERENCES')
                               OR has_table_privilege(oid, 'DELETE,TRUNCATE,TRIGGER'))
                        """));
            }
            assertEquals(0, number(admin, """
                    SELECT count(*) FROM pg_class WHERE oid = 'users'::regclass AND relrowsecurity
                    """));
            assertEquals(0, number(admin, "SELECT count(*) FROM pg_policy WHERE polrelid = 'users'::regclass"));
            assertEquals(3, number(admin, "SELECT count(*) FROM users"));
            System.out.println("Candidate-only row policy, privilege rollback and preserved fixtures: PASS.");
        } finally {
            fixture.drop(owner, schema);
            if (createdRole) {
                owner.sql("REVOKE CONNECT ON DATABASE gjn_auth_integration FROM " + role).update();
                owner.sql("DROP ROLE " + role).update();
            }
            assertEquals(0, owner.sql("SELECT count(*) FROM pg_roles WHERE rolname = :name")
                    .param("name", role).query(Integer.class).single());
            assertEquals(0, owner.sql("SELECT count(*) FROM pg_namespace WHERE nspname = :name")
                    .param("name", schema).query(Integer.class).single());
            System.out.println("AUTH009 generated login and all schema fixtures removed: PASS.");
        }
    }

    private static void verifyGooglePermissions(Connection admin, DisposablePostgres fixture, String schema,
            String role, String password) throws Exception {
        execute(admin, """
                INSERT INTO user_identities (id, user_id, provider, provider_subject)
                VALUES ('00000000-0000-4000-8000-000000000010',
                    '00000000-0000-4000-8000-000000000008', 'GOOGLE', 'restricted-fixture');
                """);
        execute(admin, googlePermissionScript("production-google-permissions.sql", schema, role));
        try (var runtime = fixture.runtimePool(schema, role, password); var connection = runtime.getConnection()) {
            execute(connection, """
                    INSERT INTO users (id, full_name, email, normalized_email, role, status, email_verified_at)
                    VALUES ('00000000-0000-4000-8000-000000000011', 'Google Candidate',
                        'google@example.invalid', 'google@example.invalid', 'CANDIDATE', 'ACTIVE', now())
                    ON CONFLICT ON CONSTRAINT uq_users_normalized_email DO NOTHING;
                    INSERT INTO user_identities (id, user_id, provider, provider_subject)
                    VALUES ('00000000-0000-4000-8000-000000000012',
                        '00000000-0000-4000-8000-000000000011', 'GOOGLE', 'candidate-fixture')
                    ON CONFLICT DO NOTHING;
                    INSERT INTO google_auth_attempts (proof_digest, expires_at, otp_digest)
                    VALUES (decode(repeat('08', 32), 'hex'), now() + interval '5 minutes', decode(repeat('09', 32), 'hex'));
                    SELECT otp_digest FROM google_auth_attempts WHERE failed_attempts < 5 FOR UPDATE;
                    UPDATE google_auth_attempts SET failed_attempts = failed_attempts + 1;
                    """);
            assertEquals(1, number(connection,
                    "SELECT count(user_id) FROM user_identities WHERE provider = 'GOOGLE' AND provider_subject = 'candidate-fixture'"));
            assertEquals(0, number(connection,
                    "SELECT count(user_id) FROM user_identities WHERE provider_subject = 'restricted-fixture'"));
            assertEquals(1, number(connection, """
                    WITH consumed AS (DELETE FROM google_auth_attempts
                        WHERE proof_digest = decode(repeat('08', 32), 'hex') AND expires_at > now()
                        AND otp_digest IS NOT NULL AND failed_attempts = 1 RETURNING proof_digest)
                    SELECT count(*) FROM consumed
                    """));
            for (String denied : new String[]{"SELECT id FROM user_identities", "DELETE FROM user_identities",
                    "UPDATE user_identities SET provider_subject = 'denied'", "UPDATE google_auth_attempts SET expires_at = now()",
                    "UPDATE users SET role = 'ADMIN'", "SELECT id FROM job_posts"}) {
                assertEquals("42501", assertThrows(SQLException.class, () -> execute(connection, denied)).getSQLState());
            }
            assertEquals("42501", assertThrows(SQLException.class, () -> execute(connection, """
                    INSERT INTO user_identities (id, user_id, provider, provider_subject)
                    VALUES ('00000000-0000-4000-8000-000000000013',
                        '00000000-0000-4000-8000-000000000008', 'GOOGLE', 'denied-fixture')
                    ON CONFLICT DO NOTHING
                    """)).getSQLState());
            execute(admin, googlePermissionScript("production-google-permissions-rollback.sql", schema, role));
            assertEquals("42501", assertThrows(SQLException.class,
                    () -> execute(connection, "SELECT user_id FROM user_identities")).getSQLState());
            assertEquals("42501", assertThrows(SQLException.class,
                    () -> execute(connection, "DELETE FROM google_auth_attempts")).getSQLState());
            assertEquals(1, number(connection, "SELECT count(id) FROM users WHERE email = 'google@example.invalid'"));
        }
        assertEquals(2, number(admin, "SELECT count(*) FROM user_identities"));
        System.out.println("Production Google grants, candidate identity isolation and additive rollback: PASS.");
    }

    private static String googlePermissionScript(String name, String schema, String role) throws Exception {
        return Files.readString(Path.of("tools/auth-integration", name))
                .replace("gjn_production_runtime", role).replace("public.", schema + ".");
    }

    private static void exerciseCandidateWrites(Connection connection) throws SQLException {
        execute(connection, """
                INSERT INTO users (id, full_name, email, normalized_email, password_hash, role, status)
                VALUES ('00000000-0000-4000-8000-000000000001', 'Fixture Candidate', 'auth009@example.invalid',
                    'auth009@example.invalid', 'synthetic-hash', 'CANDIDATE', 'PENDING_VERIFICATION')
                ON CONFLICT ON CONSTRAINT uq_users_normalized_email DO NOTHING;
                SELECT id, registration_digest, registration_expires_at, registration_challenge_id
                    FROM users WHERE normalized_email = 'auth009@example.invalid' FOR UPDATE;
                INSERT INTO verification_challenges
                    (id, user_id, purpose, challenge_digest, created_at, expires_at, max_attempts)
                VALUES ('00000000-0000-4000-8000-000000000002', '00000000-0000-4000-8000-000000000001',
                    'EMAIL_VERIFICATION', decode(repeat('01', 32), 'hex'), now(), now() + interval '5 minutes', 5);
                UPDATE verification_challenges SET attempt_count = attempt_count + 1;
                UPDATE verification_challenges SET consumed_at = now();
                UPDATE users SET status = 'ACTIVE', email_verified_at = now(), updated_at = now(),
                    registration_digest = NULL, registration_expires_at = NULL, registration_challenge_id = NULL;
                SELECT id, password_hash, role FROM users WHERE status = 'ACTIVE' FOR SHARE;
                INSERT INTO auth_abuse_counters (bucket_key, expires_at, request_count)
                VALUES (decode(repeat('02', 32), 'hex'), now() + interval '1 hour', 1)
                ON CONFLICT (bucket_key) DO UPDATE SET request_count = auth_abuse_counters.request_count + 1;
                INSERT INTO auth_abuse_counters (bucket_key, expires_at, request_count)
                VALUES (decode(repeat('02', 32), 'hex'), now() + interval '1 hour', 1)
                ON CONFLICT (bucket_key) DO UPDATE SET request_count = auth_abuse_counters.request_count + 1;
                INSERT INTO refresh_sessions (id, user_id, created_at, last_activity_at, absolute_expires_at)
                VALUES ('00000000-0000-4000-8000-000000000003', '00000000-0000-4000-8000-000000000001',
                    now(), now(), now() + interval '7 days');
                INSERT INTO refresh_tokens (id, session_id, token_digest, created_at, expires_at)
                VALUES ('00000000-0000-4000-8000-000000000004', '00000000-0000-4000-8000-000000000003',
                    decode(repeat('03', 32), 'hex'), now(), now() + interval '1 day');
                SELECT s.id, s.user_id, s.last_activity_at, s.absolute_expires_at, s.revoked_at
                    FROM refresh_sessions s JOIN refresh_tokens t ON t.session_id = s.id
                    WHERE t.token_digest = decode(repeat('03', 32), 'hex') FOR UPDATE OF s;
                UPDATE refresh_tokens SET consumed_at = now();
                UPDATE refresh_sessions SET last_activity_at = now();
                INSERT INTO verification_challenges
                    (id, user_id, purpose, challenge_digest, created_at, expires_at, max_attempts)
                VALUES ('00000000-0000-4000-8000-000000000006', '00000000-0000-4000-8000-000000000001',
                    'PASSWORD_RESET', decode(repeat('05', 32), 'hex'), now(), now() + interval '10 minutes', 5);
                INSERT INTO password_reset_attempts (user_id, challenge_id, browser_digest, expires_at)
                VALUES ('00000000-0000-4000-8000-000000000001', '00000000-0000-4000-8000-000000000006',
                    decode(repeat('06', 32), 'hex'), now() + interval '10 minutes');
                UPDATE password_reset_attempts SET authorization_digest = decode(repeat('07', 32), 'hex');
                DELETE FROM password_reset_attempts WHERE authorization_digest IS NOT NULL;
                UPDATE users SET password_hash = 'synthetic-new-hash', updated_at = now();
                UPDATE refresh_sessions SET revoked_at = now(), revocation_reason = 'PASSWORD_RESET';
                UPDATE refresh_tokens SET revoked_at = now();
                """);
        assertEquals(1, number(connection, "SELECT count(*) FROM users WHERE password_hash = 'synthetic-new-hash'"));
        assertEquals(1, number(connection, "SELECT count(*) FROM refresh_sessions WHERE revoked_at IS NOT NULL"));
        assertEquals(1, number(connection, "SELECT count(*) FROM auth_abuse_counters WHERE request_count = 2"));
        assertEquals(0, number(connection, "SELECT count(*) FROM password_reset_attempts"));
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static int number(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement(); var rows = statement.executeQuery(sql)) {
            assertTrue(rows.next());
            return rows.getInt(1);
        }
    }
}
