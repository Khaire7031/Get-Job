package com.pdk.job.auth.service;

import java.security.SecureRandom;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.*;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;

import com.pdk.job.auth.config.RegistrationConfig;
import com.pdk.job.auth.dto.RegistrationRequest;
import com.pdk.job.auth.entity.User;
import com.pdk.job.auth.repository.UserRepository;
import com.pdk.job.controller.ApiFailure;
import com.pdk.job.dto.AdminJob;
import com.pdk.job.dto.JobImport;
import com.pdk.job.dto.PublicJob;
import com.pdk.job.dto.PublicJobContent;
import com.pdk.job.service.JobPostService.JobIngestionService;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import com.pdk.job.dto.CreateJobRequest;
import com.pdk.job.dto.JobStatusRequest.Status;
import com.pdk.job.entity.JobPost;
import com.pdk.job.profile.ProfileFields;
import com.pdk.job.profile.ProfileStore;
import com.pdk.job.repository.JobPostRepository;
import com.pdk.job.service.JobPostService.JobPostService;
import tools.jackson.databind.json.JsonMapper;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.*;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.context.annotation.*;
import org.springframework.core.env.MapPropertySource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Timeout(60)
class AuthPostgresIT {
    private static final String NEW_PASSWORD = "Fictional replacement password";
    private static final String PASSWORD = "Fictional integration password";
    private final MutableClock clock = new MutableClock();
    private final ConcurrentMap<String, VerificationChallengeService.Issued> outbox = new ConcurrentHashMap<>();
    private DisposablePostgres fixture;
    private HikariDataSource control;
    private HikariDataSource appPool;
    private JdbcClient admin;
    private String schema;
    private boolean schemaCreated;
    private AnnotationConfigApplicationContext application;
    private JdbcClient db;
    private RegistrationService registrations;
    private VerificationChallengeService challenges;
    private RefreshSessions sessions;
    private PasswordRecovery recovery;
    private long fixtureSetupMillis;
    private long controlPoolMillis;
    private long applicationPoolMillis;

    @BeforeAll
    void setup() {
        long start = System.nanoTime();
        fixture = new DisposablePostgres();
        long poolStart = System.nanoTime();
        control = fixture.pool(null);
        controlPoolMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - poolStart);
        admin = JdbcClient.create(control);
        fixture.verifyTarget(admin);
        schema = fixture.newSchema();
        fixture.create(admin, schema);
        schemaCreated = true;
        poolStart = System.nanoTime();
        appPool = fixture.pool(schema);
        applicationPoolMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - poolStart);
        application = new AnnotationConfigApplicationContext();
        application.registerBean(DataSource.class, () -> appPool);
        fixture.flyway(appPool, schema, null).migrate();
        application.getEnvironment().setActiveProfiles("development", "auth-integration");
        application.getEnvironment().getPropertySources().addFirst(new MapPropertySource("auth-it", Map.of(
                "gjn.auth.registration-enabled", "true", "gjn.auth.jwt-enabled", "true",
                "gjn.auth.otp-hmac-key", randomKey(), "gjn.auth.jwt-signing-key", randomKey(),
                "gjn.auth.google-sign-in-enabled", "true", "gjn.auth.admin-password-recovery-enabled", "true")));
        application.getBeanFactory().setConversionService(ApplicationConversionService.getSharedInstance());
        application.registerBean("jobClock", Clock.class, () -> clock, bean -> bean.setPrimary(true));
        application.registerBean(VerificationEmailDelivery.class, this::captureOnlyDelivery);
        application.register(DatabaseConfig.class);
        application.refresh();
        db = application.getBean(JdbcClient.class);
        registrations = application.getBean(RegistrationService.class);
        challenges = application.getBean(VerificationChallengeService.class);
        sessions = application.getBean(RefreshSessions.class);
        recovery = application.getBean(PasswordRecovery.class);
        fixtureSetupMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    @AfterAll
    void cleanup() {
        try {
            if (application != null) {
                application.close();
            }
        } finally {
            if (appPool != null) {
                appPool.close();
            }
            if (control != null) {
                try {
                    if (schemaCreated) {
                        fixture.drop(admin, schema);
                    }
                } finally {
                    control.close();
                }
            }
        }
    }

    @Test
    @Timeout(240)
    void productionCandidatePermissionsEnforceLeastPrivilege() throws Exception {
        CandidatePermissionFixture.verify(fixture, admin);
    }

    @Test
    @Timeout(120)
    void candidateProfilesUpgradeFromV10AndUseAtomicOwnerScopedWrites() throws Exception {
        String upgradeSchema = fixture.newSchema();
        fixture.create(admin, upgradeSchema);
        try (var pool = fixture.pool(upgradeSchema)) {
            fixture.flyway(pool, upgradeSchema, "10").migrate();
            var upgrade = JdbcClient.create(pool);
            UUID owner = UUID.randomUUID();
            UUID other = UUID.randomUUID();
            for (UUID user : List.of(owner, other)) {
                upgrade.sql("""
                        INSERT INTO users (id, full_name, email, normalized_email, role, status, email_verified_at)
                        VALUES (:id, 'Synthetic Candidate', :email, :email, 'CANDIDATE', 'ACTIVE', now())
                        """).param("id", user).param("email", user + "@example.invalid").update();
            }
            assertFalse(upgrade.sql("SELECT to_regclass('candidate_profiles') IS NOT NULL").query(Boolean.class).single());
            var factory = new DatabaseConfig().entityManagerFactory(pool);
            factory.setPackagesToScan("com.pdk.job");
            try {
                factory.afterPropertiesSet();
                assertNotNull(factory.getObject());
            } finally {
                factory.destroy();
            }

            var latest = fixture.flyway(pool, upgradeSchema, "11");
            assertEquals(1, latest.migrate().migrationsExecuted);
            latest.validate();
            assertEquals("11", latest.info().current().getVersion().getVersion());
            var mapper = JsonMapper.builder().build();
            var store = new ProfileStore(upgrade, mapper);
            var fields = mapper.readValue("""
                    {"phone":"+915551234567","experienceLevel":"FRESHER","totalExperienceMonths":0,
                     "skills":["Java"],"certifications":["Sample"]}
                    """, ProfileFields.class);
            assertTrue(store.find(owner).isEmpty());
            assertEquals(0, upgrade.sql("SELECT count(*) FROM candidate_profiles").query(Integer.class).single());

            var creates = race(() -> store.create(owner, fields), () -> store.create(owner, fields));
            assertEquals(1, creates.stream().filter(java.util.Optional::isPresent).count());
            var saved = store.find(owner).orElseThrow();
            assertEquals(fields, saved.fields());
            assertEquals(0L, saved.version());
            assertTrue(store.find(other).isEmpty());
            assertTrue(store.replace(other, saved.id(), 0, fields).isEmpty());

            var cleared = mapper.readValue("""
                    {"currentLocation":"Pune","skills":[],"certifications":[]}
                    """, ProfileFields.class);
            var updates = race(() -> store.replace(owner, saved.id(), 0, cleared),
                    () -> store.replace(owner, saved.id(), 0, fields));
            assertEquals(1, updates.stream().filter(java.util.Optional::isPresent).count());
            assertTrue(store.replace(owner, saved.id(), 0, fields).isEmpty());
            var replaced = store.replace(owner, saved.id(), 1, cleared).orElseThrow();
            assertEquals(cleared, replaced.fields());
            assertEquals(saved.createdAt(), replaced.createdAt());
            assertFalse(replaced.updatedAt().isBefore(saved.updatedAt()));
            assertEquals(2L, replaced.version());

            assertThrows(DataIntegrityViolationException.class, () -> store.create(UUID.randomUUID(), fields));
            assertThrows(DataIntegrityViolationException.class, () -> upgrade.sql("""
                    INSERT INTO candidate_profiles (id, user_id) VALUES (:id, :user)
                    """).param("id", UUID.randomUUID()).param("user", owner).update());
            assertThrows(DataIntegrityViolationException.class, () -> upgrade.sql("""
                    UPDATE candidate_profiles SET total_experience_months = -1 WHERE user_id = :user
                    """).param("user", owner).update());
            assertEquals(1, upgrade.sql("SELECT count(*) FROM candidate_profiles").query(Integer.class).single());
            upgrade.sql("DELETE FROM users WHERE id = :id").param("id", owner).update();
            assertTrue(store.find(owner).isEmpty());
        } finally {
            fixture.drop(admin, upgradeSchema);
        }
    }

    @Test
    @Timeout(120) // This case performs two Flyway runs over the remote link.
    void freshMigrationAndUpgradeFromPopulatedV1() {
        assertEquals(13, db.sql("SELECT count(*) FROM flyway_schema_history WHERE success AND version IS NOT NULL")
                .query(Integer.class).single());
        assertEquals(1, db.sql("""
                SELECT count(*) FROM pg_attribute
                WHERE attrelid = 'job_posts'::regclass AND attname = 'version'
                    AND atttypid = 'bigint'::regtype AND attnotnull AND atthasdef AND NOT attisdropped
                """).query(Integer.class).single());
        assertEquals(1, db.sql("""
                SELECT count(*) FROM pg_constraint
                WHERE conrelid = 'job_posts'::regclass AND conname = 'uq_job_posts_post_url'
                    AND contype = 'u' AND convalidated AND pg_get_constraintdef(oid) = 'UNIQUE (post_url)'
                """).query(Integer.class).single());
        assertEquals(List.of("c:2", "f:2", "p:1", "u:2"), db.sql("""
                SELECT contype::text || ':' || count(*) FROM pg_constraint
                WHERE conrelid = 'password_reset_attempts'::regclass AND convalidated
                    AND contype IN ('c', 'f', 'p', 'u')
                GROUP BY contype ORDER BY contype
                """).query(String.class).list());
        assertEquals(List.of("f:1", "p:1"), db.sql("""
                SELECT contype::text || ':' || count(*) FROM pg_constraint
                WHERE conrelid = 'password_reset_audit'::regclass AND convalidated
                    AND contype IN ('f', 'p')
                GROUP BY contype ORDER BY contype
                """).query(String.class).list());
        assertEquals(2, db.sql("""
                SELECT count(*) FROM pg_indexes WHERE schemaname = current_schema()
                    AND ((tablename = 'password_reset_attempts' AND indexname = 'ix_password_reset_attempts_expiry')
                        OR (tablename = 'password_reset_audit' AND indexname = 'ix_password_reset_audit_user'))
                """).query(Integer.class).single());
        String upgradeSchema = fixture.newSchema();
        fixture.create(admin, upgradeSchema);
        try (var pool = fixture.pool(upgradeSchema)) {
            var v1 = fixture.flyway(pool, upgradeSchema, "1");
            v1.migrate();
            var upgrade = JdbcClient.create(pool);
            UUID job = UUID.randomUUID();
            upgrade.sql("INSERT INTO job_posts (id, job_title) VALUES (:id, 'Synthetic legacy job')")
                    .param("id", job).update();
            var latest = fixture.flyway(pool, upgradeSchema, null);
            latest.migrate();
            latest.validate();
            assertEquals("Synthetic legacy job", upgrade.sql("SELECT job_title FROM job_posts WHERE id = :id")
                    .param("id", job).query(String.class).single());
            assertEquals("13", latest.info().current().getVersion().getVersion());
        } finally {
            fixture.drop(admin, upgradeSchema);
        }
    }

    @Test
    @Timeout(180) // Three Flyway runs plus validation and cleanup took 140 seconds on the disposable link.
    void upgradeFromV5PreservesExistingUsersJobsAndIdentities() {
        String schema = fixture.newSchema();
        fixture.create(admin, schema);
        try (var pool = fixture.pool(schema)) {
            fixture.flyway(pool, schema, "5").migrate();
            var upgrade = JdbcClient.create(pool);
            UUID job = UUID.randomUUID();
            UUID user = UUID.randomUUID();
            UUID otherUser = UUID.randomUUID();
            UUID identity = UUID.randomUUID();
            String email = email();
            upgrade.sql("INSERT INTO job_posts (id, job_title) VALUES (:id, 'V5 fixture job')")
                    .param("id", job).update();
            upgrade.sql("""
                    INSERT INTO users (id, full_name, email, normalized_email, role, status, email_verified_at)
                    VALUES (:id, 'V5 fixture candidate', :email, :email, 'CANDIDATE', 'ACTIVE', CURRENT_TIMESTAMP)
                    """).param("id", user).param("email", email).update();
            upgrade.sql("""
                    INSERT INTO users (id, full_name, email, normalized_email, role, status)
                    VALUES (:id, 'Second fixture candidate', :email, :email, 'CANDIDATE', 'PENDING_VERIFICATION')
                    """).param("id", otherUser).param("email", email()).update();
            upgrade.sql("""
                    INSERT INTO user_identities (id, user_id, provider, provider_subject)
                    VALUES (:id, :user, 'GOOGLE', 'v5-fixture-subject')
                    """).param("id", identity).param("user", user).update();
            var latest = fixture.flyway(pool, schema, "6");
            assertEquals(1, latest.migrate().migrationsExecuted);
            latest.validate();
            assertEquals("6", latest.info().current().getVersion().getVersion());
            assertEquals("V5 fixture job", upgrade.sql("SELECT job_title FROM job_posts WHERE id = :id")
                    .param("id", job).query(String.class).single());
            assertEquals(user, upgrade.sql("SELECT id FROM users WHERE normalized_email = :email AND status = 'ACTIVE'")
                    .param("email", email).query(UUID.class).single());
            assertEquals(identity, upgrade.sql("""
                    SELECT id FROM user_identities WHERE user_id = :user AND provider = 'GOOGLE'
                        AND provider_subject = 'v5-fixture-subject'
                    """).param("user", user).query(UUID.class).single());
            assertEquals(0, upgrade.sql("SELECT count(*) FROM google_auth_attempts").query(Integer.class).single());
            assertEquals(1, upgrade.sql("""
                    SELECT count(*) FROM pg_indexes WHERE schemaname = current_schema()
                        AND indexname = 'ix_google_auth_attempts_expiry'
                    """).query(Integer.class).single());
            var v7 = fixture.flyway(pool, schema, "7");
            assertEquals(1, v7.migrate().migrationsExecuted);
            v7.validate();
            assertEquals("7", v7.info().current().getVersion().getVersion());
            var v8 = fixture.flyway(pool, schema, "8");
            assertEquals(1, v8.migrate().migrationsExecuted);
            v8.validate();
            assertEquals("8", v8.info().current().getVersion().getVersion());
            assertEquals(0, upgrade.sql("SELECT count(*) FROM password_reset_attempts").query(Integer.class).single());
            assertEquals("V5 fixture job", upgrade.sql("SELECT job_title FROM job_posts WHERE id = :id")
                    .param("id", job).query(String.class).single());
            assertEquals(user, upgrade.sql("SELECT id FROM users WHERE normalized_email = :email AND role = 'CANDIDATE'")
                    .param("email", email).query(UUID.class).single());
            assertEquals(user, upgrade.sql("SELECT user_id FROM user_identities WHERE id = :id")
                    .param("id", identity).query(UUID.class).single());
            assertThrows(DataIntegrityViolationException.class, () -> upgrade.sql("""
                    INSERT INTO user_identities (id, user_id, provider, provider_subject)
                    VALUES (:id, :user, 'GOOGLE', 'v5-fixture-subject')
                    """).param("id", UUID.randomUUID()).param("user", otherUser).update());
            assertThrows(DataIntegrityViolationException.class, () -> upgrade.sql("""
                    INSERT INTO user_identities (id, user_id, provider, provider_subject)
                    VALUES (:id, :user, 'GOOGLE', 'orphan-fixture-subject')
                    """).param("id", UUID.randomUUID()).param("user", UUID.randomUUID()).update());
            assertThrows(DataIntegrityViolationException.class, () -> upgrade.sql("""
                    INSERT INTO user_identities (id, user_id, provider, provider_subject)
                    VALUES (:id, :user, 'GOOGLE', 'second-fixture-subject')
                    """).param("id", UUID.randomUUID()).param("user", user).update());
        } finally {
            fixture.drop(admin, schema);
        }
    }

    @Test
    @Timeout(120)
    void v13PreservesExistingRolesAndEnforcesSingleRole() {
        String upgradeSchema = fixture.newSchema();
        fixture.create(admin, upgradeSchema);
        try (var pool = fixture.pool(upgradeSchema)) {
            fixture.flyway(pool, upgradeSchema, "12").migrate();
            var upgrade = JdbcClient.create(pool);
            UUID candidate = UUID.randomUUID();
            UUID administrator = UUID.randomUUID();
            for (var account : Map.of(candidate, "CANDIDATE", administrator, "ADMIN").entrySet()) {
                String email = email();
                upgrade.sql("""
                        INSERT INTO users (id, full_name, email, normalized_email, password_hash,
                            role, status, email_verified_at)
                        VALUES (:id, 'Synthetic Account', :email, :email, 'synthetic-hash',
                            :role, 'ACTIVE', CURRENT_TIMESTAMP)
                        """).param("id", account.getKey()).param("email", email)
                        .param("role", account.getValue()).update();
            }
            var updateRole = "UPDATE users SET role = :role WHERE id = :id";
            assertThrows(DataIntegrityViolationException.class, () ->
                    upgrade.sql(updateRole).param("role", "HR").param("id", candidate).update());
            assertEquals(1, fixture.flyway(pool, upgradeSchema, null).migrate().migrationsExecuted);
            var readRole = "SELECT role FROM users WHERE id = :id AND password_hash = 'synthetic-hash'";
            assertEquals("CANDIDATE", upgrade.sql(readRole).param("id", candidate).query(String.class).single());
            assertEquals("ADMIN", upgrade.sql(readRole).param("id", administrator).query(String.class).single());
            assertEquals(1, upgrade.sql(updateRole).param("role", "HR").param("id", candidate).update());
            assertThrows(DataIntegrityViolationException.class, () ->
                    upgrade.sql(updateRole).param("role", "SUPER_ADMIN").param("id", candidate).update());
            assertThrows(DataIntegrityViolationException.class, () ->
                    upgrade.sql("UPDATE users SET role = NULL WHERE id = :id").param("id", candidate).update());
            assertEquals("HR", upgrade.sql(readRole).param("id", candidate).query(String.class).single());
        } finally {
            fixture.drop(admin, upgradeSchema);
        }
    }

    @Test
    void inactiveHrCannotAuthenticateOrBePromotedThroughTheAdminCli() throws Exception {
        String email = activeCandidate();
        var original = sessions.login(email, PASSWORD).orElseThrow();
        var accounts = application.getBean(GoogleAccounts.class);
        var linked = google(email, UUID.randomUUID().toString());
        accounts.link(original.user(), linked, PASSWORD, false);
        db.sql("UPDATE users SET role = 'HR' WHERE id = :id").param("id", original.user().id()).update();
        var access = application.getBean(JwtTokens.class).decoder().decode(original.accessToken());
        assertTrue(sessions.currentUser(original.user().id(), UUID.fromString(access.getClaimAsString("sid"))).isEmpty());
        assertTrue(sessions.login(email, PASSWORD).isEmpty());
        assertTrue(sessions.refresh(original.refreshToken()).isEmpty());
        assertEquals(401, assertThrows(ApiFailure.class, () -> accounts.signIn(linked, false)).status());
        var unlinked = google(email, UUID.randomUUID().toString());
        assertEquals(401, assertThrows(ApiFailure.class, () -> accounts.signIn(unlinked, false)).status());
        assertTrue(accounts.owner(unlinked.subject()).isEmpty());
        assertEquals(AdminProvisioning.Outcome.INELIGIBLE, promote(email));
    }

    @Test
    void concurrentAdminPromotionRevokesSessionsAndAuditsOnlyOnce() throws Exception {
        String email = activeCandidate();
        var original = sessions.login(email, PASSWORD).orElseThrow();
        var access = application.getBean(JwtTokens.class).decoder().decode(original.accessToken());
        var originalSession = UUID.fromString(access.getClaimAsString("sid"));
        assertEquals("CANDIDATE", sessions.currentUser(original.user().id(), originalSession).orElseThrow().role());
        String hash = passwordHash(email);
        var results = race(() -> promote(email), () -> promote(email));
        assertEquals(1, results.stream().filter(AdminProvisioning.Outcome.PROMOTED::equals).count());
        assertEquals(1, results.stream().filter(AdminProvisioning.Outcome.ALREADY_ADMIN::equals).count());
        assertEquals(hash, passwordHash(email));
        assertTrue(sessions.refresh(original.refreshToken()).isEmpty());
        assertTrue(sessions.currentUser(original.user().id(), originalSession).isEmpty());
        var fresh = sessions.login(email, PASSWORD).orElseThrow();
        assertEquals(original.user().id(), fresh.user().id());
        assertEquals("ADMIN", fresh.user().role());
        assertEquals(1, db.sql("SELECT count(*) FROM admin_provisioning_audit WHERE target_user_id = :id")
                .param("id", fresh.user().id()).query(Integer.class).single());
        assertEquals("OWNER_CLI", db.sql("SELECT source FROM admin_provisioning_audit WHERE target_user_id = :id")
                .param("id", fresh.user().id()).query(String.class).single());
    }

    @Test
    void adminPromotionRollsBackRoleAndRevocationIfAuditWriteFails() throws Exception {
        String email = activeCandidate();
        var session = sessions.login(email, PASSWORD).orElseThrow();
        try (var pool = fixture.pool(schema); var connection = pool.getConnection(); var statement = connection.createStatement()) {
            statement.execute("CREATE TEMP TABLE admin_provisioning_audit (LIKE " + schema
                    + ".admin_provisioning_audit INCLUDING ALL, CHECK (false))");
            assertThrows(java.sql.SQLException.class, () -> AdminProvisioning.promote(connection, email));
        }
        assertEquals("CANDIDATE", sessions.refresh(session.refreshToken()).orElseThrow().user().role());
        assertEquals(0, db.sql("SELECT count(*) FROM admin_provisioning_audit WHERE target_user_id = :id")
                .param("id", session.user().id()).query(Integer.class).single());
    }

    @Test
    void promotionPreservesGoogleIdentityAndRejectsUnverifiedOrDisabledUsers() throws Exception {
        String email = activeCandidate();
        var accounts = application.getBean(GoogleAccounts.class);
        var identity = google(email, UUID.randomUUID().toString());
        var candidate = sessions.login(email, PASSWORD).orElseThrow().user();
        accounts.link(candidate, identity, PASSWORD, false);
        assertEquals(AdminProvisioning.Outcome.PROMOTED, promote(email));
        var googleUser = accounts.signIn(identity, false).user();
        assertEquals(candidate.id(), googleUser.id());
        assertEquals("ADMIN", googleUser.role());
        String pending = email();
        register(pending, challenges.newRegistrationSecret());
        assertEquals(AdminProvisioning.Outcome.INELIGIBLE, promote(pending));
        assertEquals(AdminProvisioning.Outcome.INELIGIBLE, promote(email()));
        db.sql("UPDATE users SET status = 'DISABLED' WHERE id = :id").param("id", googleUser.id()).update();
        assertEquals(AdminProvisioning.Outcome.INELIGIBLE, promote(email));
    }

    private String activeCandidate() {
        String email = email();
        String browser = challenges.newRegistrationSecret();
        register(email, browser);
        assertTrue(registrations.verify(email, browser, issued(email).code()));
        return email;
    }

    private AdminProvisioning.Outcome promote(String email) throws java.sql.SQLException {
        try (var connection = appPool.getConnection()) {
            return AdminProvisioning.promote(connection, email);
        }
    }

    @Test
    void publicProjectionLeavesPrivateJobRecordsIntact() {
        var jobs = application.getBean(JobPostService.class);
        var request = jobRequest(syntheticPostUrl());
        request.setJobDescription("Private source with +1 555 123 4567");
        var draft = jobs.createJobPost(request);
        var reviewed = jobs.reviewPublicContent(draft.getId(), draft.getVersion(),
                new PublicJobContent("Build Spring services.", "Submit a resume.", null, null));
        var published = jobs.changeStatus(draft.getId(), reviewed.getVersion(), Status.ACTIVE);
        var publicJob = jobs.publicDetail(published.getId());
        assertEquals(published.getId(), publicJob.id());
        assertEquals("Engineer", publicJob.jobTitle());
        assertEquals("Build Spring services.", publicJob.publicJobDescription());
        assertTrue(publicJob.earlyAccess());
        var stored = jobs.getJobPostById(published.getId());
        assertEquals(request.getHrEmail(), AdminJob.from(stored).hrEmail());
        assertEquals(request.getJobDescription(), AdminJob.from(stored).jobDescription());

        request.setVisibility("PRIVATE");
        var hidden = jobs.replaceJob(stored.getId(), stored.getVersion(), request);
        assertFalse(JobPostService.isPublic(hidden));
        assertEquals(stored.getPublishedAt(), hidden.getPublishedAt());
        assertThrows(ApiFailure.class, () -> jobs.publicDetail(hidden.getId()));
    }

    @Test
    void googlePendingTakeoverDiscardsPasswordAndOldOtpAndIssuesStandardSession() {
        var accounts = application.getBean(GoogleAccounts.class);
        String email = email();
        String browser = challenges.newRegistrationSecret();
        register(email, browser);
        String oldCode = issued(email).code();
        var identity = google(email, UUID.randomUUID().toString());
        var grant = accounts.signIn(identity, false);
        assertEquals("CANDIDATE", grant.user().role());
        assertTrue(db.sql("SELECT password_hash IS NULL FROM users WHERE normalized_email = :email")
                .param("email", email).query(Boolean.class).single());
        assertFalse(registrations.verify(email, browser, oldCode));
        assertTrue(sessions.login(email, PASSWORD).isEmpty());
        var changed = google(email(), identity.subject());
        assertEquals(grant.user(), accounts.signIn(changed, false).user());
        var rotated = sessions.refresh(grant.refreshToken()).orElseThrow();
        sessions.logout(rotated.refreshToken());
        assertTrue(sessions.refresh(rotated.refreshToken()).isEmpty());
        db.sql("UPDATE users SET status = 'DISABLED' WHERE id = :id").param("id", grant.user().id()).update();
        assertThrows(ApiFailure.class, () -> accounts.signIn(identity, false));
    }

    @Test
    void googleRequiresPasswordAndKeepsIdentityWithItsOriginalOwner() {
        var accounts = application.getBean(GoogleAccounts.class);
        String first = email();
        String second = email();
        for (String address : List.of(first, second)) {
            String browser = challenges.newRegistrationSecret();
            register(address, browser);
            assertTrue(registrations.verify(address, browser, issued(address).code()));
        }
        var identity = google(first, UUID.randomUUID().toString());
        var firstUser = sessions.login(first, PASSWORD).orElseThrow().user();
        var secondUser = sessions.login(second, PASSWORD).orElseThrow().user();
        String hash = passwordHash(first);
        assertThrows(ApiFailure.class, () -> accounts.signIn(identity, false));
        assertThrows(ApiFailure.class, () -> accounts.link(firstUser, identity, "wrong password", false));
        accounts.link(firstUser, identity, PASSWORD, false);
        assertEquals(firstUser, accounts.signIn(identity, false).user());
        assertEquals(hash, passwordHash(first));
        assertThrows(ApiFailure.class, () -> accounts.link(secondUser, google(second, identity.subject()), PASSWORD, false));
    }

    @Test
    void concurrentGoogleCreationRollsBackLosingUserAndCannotReplayAnAttempt() throws Exception {
        var accounts = application.getBean(GoogleAccounts.class);
        var attempts = application.getBean(GoogleAttempts.class);
        var attempt = attempts.begin(null);
        assertFalse(attempts.claim(UUID.randomUUID(), attempt.nonce(), attempt.browser()));
        assertFalse(attempts.claim(null, attempt.nonce(), challenges.newRegistrationSecret()));
        var claims = race(() -> attempts.claim(null, attempt.nonce(), attempt.browser()),
                () -> attempts.claim(null, attempt.nonce(), attempt.browser()));
        assertEquals(1, claims.stream().filter(Boolean::booleanValue).count());
        String subject = UUID.randomUUID().toString();
        String first = email();
        String second = email();
        race(() -> googleLoginOrConflict(accounts, google(first, subject)),
                () -> googleLoginOrConflict(accounts, google(second, subject)));
        assertEquals(1, db.sql("SELECT count(*) FROM users WHERE normalized_email IN (:first, :second)")
                .param("first", first).param("second", second).query(Integer.class).single());
        assertTrue(accounts.owner(subject).isPresent());
    }

    @Test
    void googleThirdPartyEmailRequiresBoundMailboxProof() {
        var accounts = application.getBean(GoogleAccounts.class);
        var attempts = application.getBean(GoogleAttempts.class);
        var attempt = attempts.begin(null);
        var identity = new GoogleCredentials.Identity(UUID.randomUUID().toString(), email(),
                "Fictional Candidate", attempt.nonce(), false);
        assertThrows(ApiFailure.class, () -> accounts.signIn(identity, false));
        assertTrue(attempts.claim(null, attempt.nonce(), attempt.browser()));
        attempts.sendMailboxCode(null, identity, attempt.browser(), identity.name());
        String code = issued(identity.email()).code();
        assertFalse(attempts.confirmMailbox(null, identity, challenges.newRegistrationSecret(), code));
        assertTrue(attempts.confirmMailbox(null, identity, attempt.browser(), code));
        assertFalse(attempts.confirmMailbox(null, identity, attempt.browser(), code));
        assertEquals(identity.email(), accounts.signIn(identity, true).user().email());
    }

    private static GoogleCredentials.Identity google(String email, String subject) {
        return new GoogleCredentials.Identity(subject, email, "Fictional Candidate", "a".repeat(43), true);
    }

    private static boolean googleLoginOrConflict(GoogleAccounts accounts, GoogleCredentials.Identity identity) {
        try {
            accounts.signIn(identity, false);
            return true;
        } catch (ApiFailure conflict) {
            assertEquals("invalid_credentials", conflict.code());
            return false;
        }
    }

    @Test
    void concurrentRegistrationPersistsOnlyOneNormalizedUserAndKeepsBinding() throws Exception {
        String email = email();
        String first = challenges.newRegistrationSecret();
        String second = challenges.newRegistrationSecret();
        race(() -> { register(email.toUpperCase(java.util.Locale.ROOT), first); return true; },
                () -> { register(email, second); return true; });
        assertEquals(1, db.sql("SELECT count(*) FROM users WHERE normalized_email = :email")
                .param("email", email).query(Integer.class).single());
        assertThrows(DataIntegrityViolationException.class, () -> db.sql("""
                INSERT INTO users(id, full_name, email, normalized_email, role, status)
                VALUES (:id, 'Fictional', :email, :email, 'CANDIDATE', 'PENDING_VERIFICATION')
                """).param("id", UUID.randomUUID()).param("email", email).update());
        String address = db.sql("SELECT email FROM users WHERE normalized_email = :email")
                .param("email", email).query(String.class).single();
        String code = issued(address).code();
        assertFalse(registrations.verify(email, challenges.newRegistrationSecret(), code));
        assertTrue(registrations.verify(email, first, code) ^ registrations.verify(email, second, code));
    }

    @Test
    void attemptsPersistAndOnlyOneConcurrentVerificationPreservesPassword() throws Exception {
        String email = email();
        String browser = challenges.newRegistrationSecret();
        register(email, browser);
        assertTrue(sessions.login(email, PASSWORD).isEmpty());
        String originalHash = passwordHash(email);
        String code = issued(email).code();
        String wrong = code.equals("000000") ? "000001" : "000000";
        assertFalse(registrations.verify(email, browser, wrong));
        assertEquals(1, db.sql("""
                SELECT c.attempt_count FROM verification_challenges c JOIN users u ON u.id = c.user_id
                WHERE u.normalized_email = :email
                """).param("email", email).query(Integer.class).single());
        var results = race(() -> registrations.verify(email, browser, code),
                () -> registrations.verify(email, browser, code));
        assertTrue(results.get(0) ^ results.get(1));
        assertTrue(passwordHash(email).equals(originalHash));
        assertEquals(1, db.sql("""
                SELECT count(*) FROM users u JOIN verification_challenges c ON c.user_id = u.id
                WHERE u.normalized_email = :email AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                    AND u.registration_digest IS NULL AND c.consumed_at IS NOT NULL
                """).param("email", email).query(Integer.class).single());
        assertFalse(registrations.verify(email, browser, code));
        assertTrue(sessions.login(email, PASSWORD).isPresent());
    }

    @Test
    void concurrentResendCreatesOnlyOneReplacement() throws Exception {
        String email = email();
        String browser = challenges.newRegistrationSecret();
        register(email, browser);
        UUID prior = issued(email).id();
        clock.advance(Duration.ofSeconds(60));
        race(() -> { registrations.resend(email, browser); return true; },
                () -> { registrations.resend(email, browser); return true; });
        assertNotEquals(prior, issued(email).id());
        assertEquals(1, db.sql("SELECT count(*) FROM verification_challenges WHERE id = :id AND invalidated_at IS NOT NULL")
                .param("id", prior).query(Integer.class).single());
        assertEquals(2, db.sql("""
                SELECT count(*) FROM verification_challenges c JOIN users u ON u.id = c.user_id
                WHERE u.normalized_email = :email
                """).param("email", email).query(Integer.class).single());
    }

    @Test
    void concurrentRefreshAndReplayCommitRevocationWithoutASecondDescendant() throws Exception {
        var grant = activatedSession();
        var family = family(grant);
        var results = race(() -> sessions.refresh(grant.refreshToken()),
                () -> sessions.refresh(grant.refreshToken()));
        assertTrue(results.get(0).isPresent() ^ results.get(1).isPresent());
        var descendant = results.get(0).orElseGet(() -> results.get(1).orElseThrow());
        assertTrue(sessions.refresh(descendant.refreshToken()).isEmpty());
        assertTrue(sessions.currentUser(grant.user().id(), family).isEmpty());
        assertEquals("REPLAY", db.sql("SELECT revocation_reason FROM refresh_sessions WHERE id = :id")
                .param("id", family).query(String.class).single());
        assertEquals(2, db.sql("SELECT count(*) FROM refresh_tokens WHERE session_id = :id AND revoked_at IS NOT NULL")
                .param("id", family).query(Integer.class).single());
    }

    @Test
    void logoutRevokesOnlyTheRecognizedFamilyAndIdleAndAbsoluteExpiryDenyUse() {
        var login = activatedSession();
        var independent = sessions.login(login.user().email(), PASSWORD).orElseThrow();
        var rotated = sessions.refresh(login.refreshToken()).orElseThrow();
        sessions.logout(rotated.refreshToken());
        sessions.logout(rotated.refreshToken());
        assertTrue(sessions.currentUser(login.user().id(), family(login)).isEmpty());
        assertTrue(sessions.refresh(rotated.refreshToken()).isEmpty());
        assertTrue(sessions.currentUser(independent.user().id(), family(independent)).isPresent());
        clock.advance(Duration.ofHours(24));
        assertTrue(sessions.refresh(independent.refreshToken()).isEmpty());

        var absolute = sessions.login(login.user().email(), PASSWORD).orElseThrow();
        db.sql("UPDATE refresh_sessions SET absolute_expires_at = :expiry WHERE id = :id")
                .param("expiry", OffsetDateTime.ofInstant(clock.instant().plusSeconds(1), ZoneOffset.UTC))
                .param("id", family(absolute)).update();
        clock.advance(Duration.ofSeconds(1));
        assertTrue(sessions.refresh(absolute.refreshToken()).isEmpty());
    }

    @Test
    void rollbackKeepsAccountAndChallengeWritesAndPostCommitDeliveryOut() {
        String email = email();
        var manager = application.getBean(JpaTransactionManager.class);
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            register(email, challenges.newRegistrationSecret());
            assertFalse(outbox.containsKey(email));
            status.setRollbackOnly();
        });
        assertFalse(outbox.containsKey(email));
        assertEquals(0, db.sql("SELECT count(*) FROM users WHERE normalized_email = :email")
                .param("email", email).query(Integer.class).single());

        String browser = challenges.newRegistrationSecret();
        register(email, browser);
        String code = issued(email).code();
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            assertTrue(registrations.verify(email, browser, code));
            status.setRollbackOnly();
        });
        assertTrue(registrations.verify(email, browser, code));
    }

    @Test
    void refreshRollbackLeavesOriginalTokenUsable() {
        var login = activatedSession();
        var manager = application.getBean(JpaTransactionManager.class);
        var transaction = new TransactionTemplate(manager);
        transaction.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
        transaction.executeWithoutResult(status -> {
            assertTrue(sessions.refresh(login.refreshToken()).isPresent());
            status.setRollbackOnly();
        });
        assertTrue(sessions.refresh(login.refreshToken()).isPresent());
        assertEquals(2, db.sql("SELECT count(*) FROM refresh_tokens WHERE session_id = :session")
                .param("session", family(login)).query(Integer.class).single());
    }

    @Test
    void replayRevocationSurvivesTheHttpUnauthorizedResponse() throws Exception {
        var login = activatedSession();
        var rotated = sessions.refresh(login.refreshToken()).orElseThrow();
        var rateLimiter = mock(AuthRateLimiter.class);
        when(rateLimiter.allowIp(anyString())).thenReturn(true);
        var controller = new com.pdk.job.auth.controller.TokenController(sessions, rateLimiter,
                new org.springframework.security.web.csrf.CookieCsrfTokenRepository());
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new com.pdk.job.controller.ApiExceptionHandler()).build();
        // This test exercises the MVC error boundary. CSRF/filter behavior is covered by TokenSecurityTest.
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/refresh")
                        .cookie(new jakarta.servlet.http.Cookie("__Host-gjn-refresh", login.refreshToken())))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                        .value("authentication_required"));
        assertTrue(sessions.currentUser(login.user().id(), family(login)).isEmpty());
        assertTrue(sessions.refresh(rotated.refreshToken()).isEmpty());
    }

    @Test
    void recoverySerializesDeliveryOtpVerificationAndAuthorizationConsumption() throws Exception {
        String email = activeCandidate();
        String browser = challenges.newRegistrationSecret();
        String other = challenges.newRegistrationSecret();
        race(() -> { recovery.request(email, browser, false); return true; },
                () -> { recovery.request(email, browser, false); return true; });
        assertEquals(1, resetChallengeCount(email));
        var first = issued(email);
        assertTrue(recovery.verify(email, other, first.code()).isEmpty());
        recovery.request(email, browser, true);
        assertEquals(first.id(), issued(email).id());

        clock.advance(Duration.ofMinutes(1));
        recovery.request(email, other, false);
        recovery.request(email, other, true);
        assertEquals(first.id(), issued(email).id());
        race(() -> { recovery.request(email, browser, true); return true; },
                () -> { recovery.request(email, browser, true); return true; });
        assertEquals(2, resetChallengeCount(email));
        var second = issued(email);
        assertNotEquals(first.code(), second.code());
        assertTrue(recovery.verify(email, browser, first.code()).isEmpty());
        assertEquals(1, db.sql("SELECT attempt_count FROM verification_challenges WHERE id = :id")
                .param("id", second.id()).query(Integer.class).single());

        var results = race(() -> recovery.verify(email, browser, second.code()),
                () -> recovery.verify(email, browser, second.code()));
        assertTrue(results.get(0).isPresent() ^ results.get(1).isPresent());
        String grant = results.get(0).orElseGet(() -> results.get(1).orElseThrow()).secret();
        clock.advance(Duration.ofMinutes(1));
        recovery.request(email, other, false);
        recovery.request(email, browser, true);
        assertEquals(2, resetChallengeCount(email));
        assertEquals(PasswordRecovery.Result.INVALID, recovery.reset(other, grant, NEW_PASSWORD));
        assertEquals(PasswordRecovery.Result.REUSED_PASSWORD, recovery.reset(browser, grant, PASSWORD));
        var resets = race(() -> recovery.reset(browser, grant, NEW_PASSWORD),
                () -> recovery.reset(browser, grant, NEW_PASSWORD));
        assertEquals(1, resets.stream().filter(PasswordRecovery.Result.SUCCESS::equals).count());
        assertEquals(PasswordRecovery.Result.INVALID, recovery.reset(browser, grant, NEW_PASSWORD));
        assertTrue(passwordHash(email).startsWith("{argon2id-v1}$argon2id$"));
    }

    @Test
    void recoveryRevokesExistingAndRacingPasswordSessions() throws Exception {
        var old = activatedSession();
        String email = old.user().email();
        String browser = challenges.newRegistrationSecret();
        String grant = resetGrant(email, browser);
        var results = race(() -> recovery.reset(browser, grant, NEW_PASSWORD) == PasswordRecovery.Result.SUCCESS,
                () -> sessions.login(email, PASSWORD).isPresent());
        assertTrue(results.get(0));
        assertEquals(0, db.sql("SELECT count(*) FROM refresh_sessions WHERE user_id = :user AND revoked_at IS NULL")
                .param("user", old.user().id()).query(Integer.class).single());
        assertTrue(sessions.currentUser(old.user().id(), family(old)).isEmpty());
        assertTrue(sessions.refresh(old.refreshToken()).isEmpty());
        assertTrue(sessions.login(email, PASSWORD).isEmpty());
        assertEquals(old.user().id(), sessions.login(email, NEW_PASSWORD).orElseThrow().user().id());
    }

    @Test
    void recoveryRevokesAnyDescendantCreatedByRacingRefresh() throws Exception {
        var old = activatedSession();
        String browser = challenges.newRegistrationSecret();
        String grant = resetGrant(old.user().email(), browser);
        var results = AuthPostgresIT.<Object>race(() -> recovery.reset(browser, grant, NEW_PASSWORD),
                () -> sessions.refresh(old.refreshToken()));
        assertEquals(PasswordRecovery.Result.SUCCESS, results.get(0));
        assertEquals(0, db.sql("SELECT count(*) FROM refresh_tokens WHERE session_id = :family AND revoked_at IS NULL")
                .param("family", family(old)).query(Integer.class).single());
        assertTrue(sessions.refresh(old.refreshToken()).isEmpty());
        assertTrue(sessions.currentUser(old.user().id(), family(old)).isEmpty());
    }

    @Test
    void administratorRecoveryRollsBackWhenAuditFailsAndPreservesGoogleIdentity() {
        var initial = activatedSession();
        String email = initial.user().email();
        UUID user = initial.user().id();
        var accounts = application.getBean(GoogleAccounts.class);
        var identity = google(email, UUID.randomUUID().toString());
        accounts.link(initial.user(), identity, PASSWORD, false);
        db.sql("UPDATE users SET role = 'ADMIN' WHERE id = :user").param("user", user).update();
        var existing = sessions.login(email, PASSWORD).orElseThrow();
        String browser = challenges.newRegistrationSecret();
        String grant = resetGrant(email, browser);
        String original = passwordHash(email);
        var tx = new TransactionTemplate(application.getBean(JpaTransactionManager.class));
        assertThrows(DataIntegrityViolationException.class, () -> tx.executeWithoutResult(status -> {
            db.sql("CREATE TEMP TABLE password_reset_audit (LIKE " + schema
                    + ".password_reset_audit INCLUDING ALL, CHECK (false)) ON COMMIT DROP").update();
            recovery.reset(browser, grant, NEW_PASSWORD);
        }));
        assertEquals(original, passwordHash(email));
        assertTrue(sessions.currentUser(user, family(existing)).isPresent());

        assertEquals(PasswordRecovery.Result.SUCCESS, recovery.reset(browser, grant, NEW_PASSWORD));
        assertTrue(sessions.currentUser(user, family(existing)).isEmpty());
        assertEquals("ADMIN", accounts.signIn(identity, false).user().role());
        assertEquals(user, accounts.owner(identity.subject()).orElseThrow());
        assertEquals(1, db.sql("SELECT count(*) FROM password_reset_audit WHERE user_id = :user")
                .param("user", user).query(Integer.class).single());
    }

    @Test
    void recoveryExcludesIneligibleAccountsAndDeniesExpiredProofs() {
        String browser = challenges.newRegistrationSecret();
        String pending = email();
        register(pending, browser);
        String disabled = activeCandidate();
        db.sql("UPDATE users SET status = 'DISABLED' WHERE normalized_email = :email").param("email", disabled).update();
        String googleOnly = email();
        application.getBean(GoogleAccounts.class).signIn(google(googleOnly, UUID.randomUUID().toString()), false);
        for (String email : List.of(pending, disabled, googleOnly, email())) {
            recovery.request(email, browser, false);
            assertEquals(0, resetChallengeCount(email));
        }

        String active = activeCandidate();
        recovery.request(active, browser, false);
        clock.advance(Duration.ofMinutes(10));
        assertTrue(recovery.verify(active, browser, issued(active).code()).isEmpty());
        String grant = resetGrant(active, browser);
        clock.advance(Duration.ofMinutes(5));
        assertEquals(PasswordRecovery.Result.INVALID, recovery.reset(browser, grant, NEW_PASSWORD));
        String fresh = resetGrant(active, browser);
        db.sql("UPDATE users SET status = 'DISABLED' WHERE normalized_email = :email").param("email", active).update();
        assertEquals(PasswordRecovery.Result.INVALID, recovery.reset(browser, fresh, NEW_PASSWORD));
    }

    @Test
    @Timeout(120) // The remote quota scenario took 99 seconds in the full run.
    void recoveryEnforcesRollingDeliveryAndPersistentVerificationLimits() {
        String email = activeCandidate();
        String browser = challenges.newRegistrationSecret();
        recovery.request(email, browser, false);
        var limiter = application.getBean(AuthRateLimiter.class);
        for (int delivery = 0; delivery < 5; delivery++) {
            String correct = issued(email).code();
            String wrong = "000000".equals(correct) ? "000001" : "000000";
            for (int hit = 0; hit < 5; hit++) {
                if (limiter.allowEmail(AuthRateLimiter.Action.RESET_VERIFY, email)) {
                    assertTrue(recovery.verify(email, browser, wrong).isEmpty());
                }
            }
            if (delivery < 4) {
                assertTrue(recovery.verify(email, browser, correct).isEmpty());
            }
            clock.advance(Duration.ofMinutes(1));
            recovery.request(email, browser, true);
        }
        assertEquals(5, resetChallengeCount(email));
        assertFalse(limiter.allowEmail(AuthRateLimiter.Action.RESET_VERIFY, email));
        for (int hit = 0; hit < 60; hit++) {
            assertTrue(limiter.allowIp("192.0.2.77"));
        }
        assertFalse(limiter.allowIp("192.0.2.77"));
        clock.advance(Duration.ofHours(1));
        recovery.request(email, browser, false);
        assertEquals(6, resetChallengeCount(email));
        assertTrue(limiter.allowEmail(AuthRateLimiter.Action.RESET_VERIFY, email));
    }

    private String resetGrant(String email, String browser) {
        recovery.request(email, browser, false);
        return recovery.verify(email, browser, issued(email).code()).orElseThrow().secret();
    }

    private int resetChallengeCount(String email) {
        return db.sql("""
                SELECT count(*) FROM verification_challenges c JOIN users u ON u.id = c.user_id
                WHERE u.normalized_email = :email AND c.purpose = 'PASSWORD_RESET'
                """).param("email", email).query(Integer.class).single();
    }

    private UUID family(RefreshSessions.Grant grant) {
        return UUID.fromString(application.getBean(JwtTokens.class).decoder().decode(grant.accessToken())
                .getClaimAsString("sid"));
    }

    private RefreshSessions.Grant activatedSession() {
        String email = email();
        String browser = challenges.newRegistrationSecret();
        register(email, browser);
        assertTrue(registrations.verify(email, browser, issued(email).code()));
        return sessions.login(email, PASSWORD).orElseThrow();
    }

    private String passwordHash(String email) {
        return db.sql("SELECT password_hash FROM users WHERE normalized_email = :email")
                .param("email", email).query(String.class).single();
    }

    private void register(String email, String browser) {
        registrations.register(new RegistrationRequest("Fictional Candidate", email, PASSWORD), browser);
    }

    private VerificationChallengeService.Issued issued(String email) {
        return java.util.Optional.ofNullable(outbox.get(email)).orElseThrow();
    }

    private VerificationEmailDelivery captureOnlyDelivery() {
        var sink = mock(VerificationEmailSender.class);
        try {
            doAnswer(args -> {
                outbox.put(args.getArgument(1), args.getArgument(2));
                return null;
            }).when(sink).send(anyString(), anyString(), any());
            doAnswer(args -> {
                outbox.put(args.getArgument(1), args.getArgument(2));
                return null;
            }).when(sink).sendPasswordReset(anyString(), anyString(), any());
        } catch (Exception failure) {
            throw new IllegalStateException("Cannot configure fake email capture.", failure);
        }
        return new VerificationEmailDelivery(sink, Runnable::run, true);
    }

    private static String email() {
        return "it-" + UUID.randomUUID() + "@example.invalid";
    }

    private static String randomKey() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    @Test
    @Timeout(180)
    void populatedV8UpgradeAddsZeroVersionAndPreservesUnknownStatusAndPrivateData() {
        String upgradeSchema = fixture.newSchema();
        fixture.create(admin, upgradeSchema);
        try (var pool = fixture.pool(upgradeSchema)) {
            fixture.flyway(pool, upgradeSchema, "8").migrate();
            var upgrade = JdbcClient.create(pool);
            UUID id = UUID.randomUUID();
            UUID candidateId = UUID.randomUUID();
            UUID identityId = UUID.randomUUID();
            String candidateEmail = email();
            upgrade.sql("""
                    INSERT INTO users (id, full_name, email, normalized_email, role, status, email_verified_at)
                    VALUES (:id, 'Synthetic Candidate', :email, :email, 'CANDIDATE', 'ACTIVE', CURRENT_TIMESTAMP)
                    """).param("id", candidateId).param("email", candidateEmail).update();
            upgrade.sql("""
                    INSERT INTO user_identities (id, user_id, provider, provider_subject)
                    VALUES (:id, :user, 'GOOGLE', 'v8-fixture-subject')
                    """).param("id", identityId).param("user", candidateId).update();
            upgrade.sql("""
                    INSERT INTO job_posts (id, job_title, status, hr_email, key_skills, created_at)
                    VALUES (:id, 'Engineer', 'legacy-unclassified', 'private@example.invalid', '["Java"]',
                        TIMESTAMP '2025-01-02 03:04:05')
                    """).param("id", id).update();
            var latest = fixture.flyway(pool, upgradeSchema, "9");
            assertEquals(1, latest.migrate().migrationsExecuted);
            latest.validate();
            assertEquals(1, upgrade.sql("""
                    SELECT count(*) FROM job_posts WHERE id = :id AND version = 0 AND job_title = 'Engineer'
                        AND status = 'legacy-unclassified' AND hr_email = 'private@example.invalid'
                        AND key_skills = '["Java"]' AND created_at = TIMESTAMP '2025-01-02 03:04:05'
                    """).param("id", id).query(Integer.class).single());
            assertEquals(candidateId, upgrade.sql("""
                    SELECT id FROM users WHERE normalized_email = :email AND role = 'CANDIDATE' AND status = 'ACTIVE'
                    """).param("email", candidateEmail).query(UUID.class).single());
            assertEquals(identityId, upgrade.sql("""
                    SELECT id FROM user_identities WHERE user_id = :user AND provider = 'GOOGLE'
                        AND provider_subject = 'v8-fixture-subject'
                    """).param("user", candidateId).query(UUID.class).single());
        } finally {
            fixture.drop(admin, upgradeSchema);
        }
    }

    @Test
    void concurrentJobCreationAndReplacementRespectUniquePostUrl() throws Exception {
        var jobs = application.getBean(JobPostService.class);
        String url = syntheticPostUrl();
        var creates = race(() -> jobResult(() -> jobs.createJobPost(jobRequest(url))),
                () -> jobResult(() -> jobs.createJobPost(jobRequest(url))));
        assertEquals(java.util.Set.of("ok", "duplicate_job"), java.util.Set.copyOf(creates));
        assertEquals(1, jobs.getAllJobPosts().stream().filter(job -> url.equals(job.getPostUrl())).count());

        var first = jobs.createJobPost(jobRequest(null));
        var second = jobs.createJobPost(jobRequest(null));
        String shared = syntheticPostUrl();
        var updates = race(
                () -> jobResult(() -> jobs.replaceJob(first.getId(), first.getVersion(), jobRequest(shared))),
                () -> jobResult(() -> jobs.replaceJob(second.getId(), second.getVersion(), jobRequest(shared))));
        assertEquals(java.util.Set.of("ok", "duplicate_job"), java.util.Set.copyOf(updates));
        var records = List.of(jobs.getJobPostById(first.getId()), jobs.getJobPostById(second.getId()));
        assertEquals(1, records.stream().filter(job -> shared.equals(job.getPostUrl())).count());
        assertEquals(1, records.stream().filter(job -> job.getPostUrl() == null && job.getVersion() == 0).count());
    }

    @Test
    void concurrentJobReplacementAndStatusChangesRejectStaleVersionsAndArchivePersists() throws Exception {
        var jobs = application.getBean(JobPostService.class);
        var created = jobs.createJobPost(jobRequest(null));
        UUID id = created.getId();
        var updated = jobRequest(null);
        updated.setJobTitle("Platform Engineer");
        var competing = jobRequest(null);
        competing.setJobTitle("Software Engineer");
        var replacements = race(
                () -> jobResult(() -> jobs.replaceJob(id, created.getVersion(), updated)),
                () -> jobResult(() -> jobs.replaceJob(id, created.getVersion(), competing)));
        assertEquals(java.util.Set.of("ok", "stale_job"), java.util.Set.copyOf(replacements));
        var edited = jobs.getJobPostById(id);
        assertEquals(created.getVersion() + 1, edited.getVersion());
        assertEquals(created.getCreatedAt(), edited.getCreatedAt());
        assertTrue(edited.getUpdatedAt().isAfter(created.getUpdatedAt()));

        var reviewed = jobs.reviewPublicContent(id, edited.getVersion(),
                new PublicJobContent("Build Spring services.", "Submit a resume.", null, null));
        var active = jobs.changeStatus(id, reviewed.getVersion(), Status.ACTIVE);
        var transitions = race(
                () -> jobResult(() -> jobs.changeStatus(id, active.getVersion(), Status.CLOSED)),
                () -> jobResult(() -> jobs.changeStatus(id, active.getVersion(), Status.EXPIRED)));
        assertEquals(java.util.Set.of("ok", "stale_job"), java.util.Set.copyOf(transitions));
        var latest = jobs.getJobPostById(id);
        var archiveRace = race(
                () -> jobResult(() -> jobs.replaceJob(id, latest.getVersion(), updated)),
                () -> jobResult(() -> jobs.changeStatus(id, latest.getVersion(), Status.ARCHIVED)));
        assertEquals(java.util.Set.of("ok", "stale_job"), java.util.Set.copyOf(archiveRace));
        var stored = jobs.getJobPostById(id);
        assertEquals(latest.getVersion() + 1, stored.getVersion());
        if (!"ARCHIVED".equals(stored.getStatus())) {
            stored = jobs.changeStatus(id, stored.getVersion(), Status.ARCHIVED);
        }
        stored = jobs.getJobPostById(id);
        assertEquals("ARCHIVED", stored.getStatus());
        assertEquals("private@example.invalid", stored.getHrEmail());
        assertFalse(JobPostService.isPublic(stored));
        assertEquals(stored.getVersion(), jobs.changeStatus(id, stored.getVersion(), Status.ARCHIVED).getVersion());
    }

    @Test
    void jobTransactionsRollBackSuccessfulEditsAndStatusChangesTogether() {
        var jobs = application.getBean(JobPostService.class);
        var original = jobs.createJobPost(jobRequest(null));
        var replacement = jobRequest(syntheticPostUrl());
        replacement.setCompanyName("Synthetic Replacement");
        var tx = new TransactionTemplate(application.getBean(JpaTransactionManager.class));
        tx.executeWithoutResult(status -> {
            var edited = jobs.replaceJob(original.getId(), original.getVersion(), replacement);
            jobs.changeStatus(original.getId(), edited.getVersion(), Status.ARCHIVED);
            status.setRollbackOnly();
        });
        var stored = jobs.getJobPostById(original.getId());
        assertEquals(original.getVersion(), stored.getVersion());
        assertEquals(original.getCompanyName(), stored.getCompanyName());
        assertEquals(original.getStatus(), stored.getStatus());
        assertEquals(original.getUpdatedAt(), stored.getUpdatedAt());
        assertNull(stored.getPostUrl());
    }

    @Test
    @Timeout(180)
    void populatedV9UpgradePreservesVersionAndKeepsSourceContentPrivate() {
        String upgradeSchema = fixture.newSchema();
        fixture.create(admin, upgradeSchema);
        try (var pool = fixture.pool(upgradeSchema)) {
            fixture.flyway(pool, upgradeSchema, "9").migrate();
            var upgrade = JdbcClient.create(pool);
            UUID job = UUID.randomUUID();
            UUID user = UUID.randomUUID();
            UUID administrator = UUID.randomUUID();
            UUID identity = UUID.randomUUID();
            String address = email();
            upgrade.sql("""
                    INSERT INTO users (id, full_name, email, normalized_email, role, status, email_verified_at)
                    VALUES (:id, 'Synthetic Candidate', :email, :email, 'CANDIDATE', 'ACTIVE', CURRENT_TIMESTAMP)
                    """).param("id", user).param("email", address).update();
            upgrade.sql("""
                    INSERT INTO users (id, full_name, email, normalized_email, role, status, email_verified_at)
                    VALUES (:id, 'Synthetic Administrator', :email, :email, 'ADMIN', 'ACTIVE', CURRENT_TIMESTAMP)
                    """).param("id", administrator).param("email", email()).update();
            upgrade.sql("""
                    INSERT INTO user_identities (id, user_id, provider, provider_subject)
                    VALUES (:id, :user, 'GOOGLE', 'v9-synthetic-subject')
                    """).param("id", identity).param("user", user).update();
            upgrade.sql("""
                    INSERT INTO job_posts (id, status, version, job_description, application_instructions)
                    VALUES (:id, 'ACTIVE', 7, 'Private source text', 'Private application text')
                    """).param("id", job).update();
            var latest = fixture.flyway(pool, upgradeSchema, "10");
            assertEquals(1, latest.migrate().migrationsExecuted);
            latest.validate();
            assertEquals(1, upgrade.sql("""
                    SELECT count(*) FROM job_posts WHERE id = :id AND version = 7 AND status = 'ACTIVE'
                    AND job_description = 'Private source text' AND application_instructions = 'Private application text'
                    AND public_job_description IS NULL AND public_application_instructions IS NULL
                    AND public_application_url IS NULL AND public_company_url IS NULL
                    """).param("id", job).query(Integer.class).single());
            assertEquals(user, upgrade.sql("SELECT id FROM users WHERE normalized_email = :email AND status = 'ACTIVE'")
                    .param("email", address).query(UUID.class).single());
            assertEquals(administrator, upgrade.sql("SELECT id FROM users WHERE id = :id AND role = 'ADMIN' AND status = 'ACTIVE'")
                    .param("id", administrator).query(UUID.class).single());
            assertEquals(identity, upgrade.sql("""
                    SELECT id FROM user_identities WHERE user_id = :id AND provider = 'GOOGLE'
                        AND provider_subject = 'v9-synthetic-subject'
                    """).param("id", user).query(UUID.class).single());
            assertEquals(4, upgrade.sql("""
                    SELECT count(*) FROM information_schema.columns
                    WHERE table_schema = current_schema() AND table_name = 'job_posts'
                        AND column_name IN ('public_job_description', 'public_application_instructions',
                                           'public_application_url', 'public_company_url')
                        AND data_type = 'text' AND is_nullable = 'YES' AND column_default IS NULL
                    """).query(Integer.class).single());
        } finally {
            fixture.drop(admin, upgradeSchema);
        }
    }

    @Test
    void partialImportCommitsDraftsAroundARejectedDatabaseRow() {
        var ingestion = application.getBean(JobIngestionService.class);
        var jobs = application.getBean(JobPostService.class);
        String first = syntheticPostUrl();
        String rejected = syntheticPostUrl();
        String last = syntheticPostUrl();
        db.sql("""
                ALTER TABLE job_posts ADD CONSTRAINT test_ingestion_rejection
                CHECK (job_title <> 'Synthetic Rejected Title')
                """).update();
        try {
            var request = new JobImport.Request(List.of(importRow(first, "Engineer"),
                    importRow(rejected, "Synthetic Rejected Title"), importRow(last, "Engineer"),
                    importRow(first, "Engineer"), importRow(syntheticPostUrl(), "")));
            var preview = ingestion.process(request, true);
            assertEquals(3, preview.summary().ready());
            assertEquals(1, preview.summary().duplicate());
            assertEquals(1, preview.summary().invalid());
            assertEquals(0, db.sql("SELECT count(*) FROM job_posts WHERE post_url IN (:urls)")
                    .param("urls", List.of(first, rejected, last)).query(Integer.class).single());
            var imported = ingestion.process(request, false);
            assertEquals(List.of(JobImport.Outcome.CREATED, JobImport.Outcome.FAILED, JobImport.Outcome.CREATED,
                            JobImport.Outcome.DUPLICATE_IN_BATCH, JobImport.Outcome.INVALID),
                    imported.results().stream().map(JobImport.Row::outcome).toList());
            assertEquals(0, db.sql("SELECT count(*) FROM job_posts WHERE post_url = :url")
                    .param("url", rejected).query(Integer.class).single());
            for (var row : List.of(imported.results().get(0), imported.results().get(2))) {
                JobPost job = jobs.getJobPostById(row.jobId());
                assertEquals("DRAFT", job.getStatus());
                assertEquals(0, job.getVersion());
                assertNotNull(job.getCreatedAt());
                assertFalse(JobPostService.isPublic(job));
            }
            assertEquals(3, ingestion.process(request, true).summary().duplicate());
        } finally {
            db.sql("ALTER TABLE job_posts DROP CONSTRAINT test_ingestion_rejection").update();
        }
    }

    @Test
    void concurrentImportsAndSingleCreationShareDatabaseUniqueness() throws Exception {
        var ingestion = application.getBean(JobIngestionService.class);
        var jobs = application.getBean(JobPostService.class);
        String sharedImport = syntheticPostUrl();
        var request = new JobImport.Request(List.of(importRow(sharedImport, "Engineer")));
        var imports = race(() -> ingestion.process(request, false).results().get(0).outcome().name(),
                () -> ingestion.process(request, false).results().get(0).outcome().name());
        assertEquals(1, imports.stream().filter("CREATED"::equals).count());
        assertTrue(imports.stream().anyMatch(result -> result.equals("CONFLICT") || result.equals("DUPLICATE_EXISTING")));

        String sharedCreate = syntheticPostUrl();
        var mixed = new JobImport.Request(List.of(importRow(sharedCreate, "Engineer")));
        var results = race(() -> jobResult(() -> jobs.createJobPost(jobRequest(sharedCreate))),
                () -> ingestion.process(mixed, false).results().get(0).outcome().name());
        assertEquals(1, results.stream().filter(result -> result.equals("ok") || result.equals("CREATED")).count());
        for (String source : List.of(sharedImport, sharedCreate)) {
            assertEquals(1, db.sql("SELECT count(*) FROM job_posts WHERE post_url = :source")
                    .param("source", source).query(Integer.class).single());
        }
    }

    @Test
    @Timeout(120)
    void productionApplicationStartsAgainstV12AndDeniesJobRoutes() throws Exception {
        String productionSchema = fixture.newSchema();
        fixture.create(admin, productionSchema);
        try (var pool = fixture.pool(productionSchema)) {
            fixture.flyway(pool, productionSchema, "10").migrate();
            assertEquals(2, fixture.flyway(pool, productionSchema, "12").migrate().migrationsExecuted);
            // The production environment processor validates synthetic deployment settings.
            // The application uses the existing identity-verified fixture for all database I/O.
            var environment = new org.springframework.core.env.StandardEnvironment();
            var sources = environment.getPropertySources();
            sources.remove(org.springframework.core.env.StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
            sources.replace(org.springframework.core.env.StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                    new MapPropertySource("systemEnvironment", Map.of(
                            "DB_URL", "jdbc:postgresql://unused.example.invalid/gjn"
                                    + "?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory",
                            "DB_USERNAME", "synthetic", "DB_PASSWORD", "synthetic")));
            var app = new org.springframework.boot.SpringApplication(com.pdk.job.GetJobNowApplication.class);
            app.setEnvironment(environment);
            app.setAdditionalProfiles("production");
            app.addInitializers(context ->
                    context.getBeanFactory().registerSingleton("dataSource", pool));
            try (var running = app.run("--server.address=127.0.0.1", "--server.port=0",
                    "--spring.devtools.restart.enabled=false")) {
                assertEquals("validate", running.getEnvironment().getProperty("spring.jpa.hibernate.ddl-auto"));
                assertEquals("false", running.getEnvironment().getProperty("spring.flyway.enabled"));
                var web = (org.springframework.boot.web.server.context.WebServerApplicationContext) running;
                var base = "http://127.0.0.1:" + web.getWebServer().getPort();
                var client = java.net.http.HttpClient.newHttpClient();
                for (String method : List.of("GET", "HEAD")) {
                    var health = java.net.http.HttpRequest.newBuilder(java.net.URI.create(base + "/health"))
                            .method(method, java.net.http.HttpRequest.BodyPublishers.noBody()).build();
                    assertEquals(200, client.send(health, java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode());
                }
                for (String path : List.of("/api/job-posts", "/api/job-posts/" + UUID.randomUUID(),
                        "/api/admin/job-posts", "/api/candidates/me/profile", "/api/auth/me")) {
                    var request = java.net.http.HttpRequest.newBuilder(java.net.URI.create(base + path)).build();
                    assertEquals(401, client.send(request, java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode());
                }
            }
            assertEquals(12, JdbcClient.create(pool).sql("""
                    SELECT count(*) FROM flyway_schema_history WHERE version IS NOT NULL AND success
                    """).query(Integer.class).single());
        } finally {
            fixture.drop(admin, productionSchema);
        }
    }

    @Test
    @Timeout(180)
    void v12LeavesLegacyJobsUnpublishedAndEnforcesTimestampConstraints() {
        String upgradeSchema = fixture.newSchema();
        fixture.create(admin, upgradeSchema);
        try (var pool = fixture.pool(upgradeSchema)) {
            fixture.flyway(pool, upgradeSchema, "11").migrate();
            var upgrade = JdbcClient.create(pool);
            UUID legacy = UUID.randomUUID();
            upgrade.sql("""
                    INSERT INTO job_posts (id, status, job_title, company_name,
                                           public_job_description, public_application_instructions)
                    VALUES (:id, 'ACTIVE', 'Engineer', 'Synthetic Labs', 'Build services.', 'Submit a resume.')
                    """).param("id", legacy).update();
            var latest = fixture.flyway(pool, upgradeSchema, "12");
            assertEquals(1, latest.migrate().migrationsExecuted);
            latest.validate();
            assertEquals(1, upgrade.sql("""
                    SELECT count(*) FROM job_posts WHERE id = :id AND status = 'ACTIVE'
                      AND published_at IS NULL AND public_visible_at IS NULL
                    """).param("id", legacy).query(Integer.class).single());
            assertThrows(DataIntegrityViolationException.class, () -> upgrade.sql("""
                    UPDATE job_posts SET published_at = now() WHERE id = :id
                    """).param("id", legacy).update());
            assertThrows(DataIntegrityViolationException.class, () -> upgrade.sql("""
                    UPDATE job_posts SET published_at = now(), public_visible_at = now() + interval '71 hours'
                    WHERE id = :id
                    """).param("id", legacy).update());
            assertTrue(upgrade.sql("""
                    SELECT to_regclass('ix_job_public_discovery') IS NOT NULL
                    """).query(Boolean.class).single());
        } finally {
            fixture.drop(admin, upgradeSchema);
        }
    }

    @Test
    void concurrentPublicationAndExactDiscoveryBoundaryUseStoredUtcInstants() throws Exception {
        var jobs = application.getBean(JobPostService.class);
        var draft = jobs.createJobPost(jobRequest(syntheticPostUrl()));
        assertNull(draft.getPublishedAt());
        assertEquals("DRAFT", draft.getStatus());
        var reviewed = jobs.reviewPublicContent(draft.getId(), draft.getVersion(),
                new PublicJobContent("Build Spring services.", "Submit a resume.", null, null));
        Instant start = clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        var result = race(() -> jobResult(() -> jobs.changeStatus(draft.getId(), reviewed.getVersion(), Status.ACTIVE)),
                () -> jobResult(() -> jobs.changeStatus(draft.getId(), reviewed.getVersion(), Status.ACTIVE)));
        assertEquals(java.util.Set.of("ok", "stale_job"), java.util.Set.copyOf(result));
        var published = jobs.getJobPostById(draft.getId());
        assertEquals(start, published.getPublishedAt());
        assertEquals(start.plus(Duration.ofHours(72)), published.getPublicVisibleAt());
        assertEquals(start, jobs.changeStatus(draft.getId(), published.getVersion(), Status.ACTIVE).getPublishedAt());
        assertTrue(jobs.publicDetail(draft.getId()).emailApplicationAvailable());
        assertTrue(jobs.publicDetail(draft.getId()).earlyAccess());
        assertTrue(jobs.getAllJobPosts().stream().anyMatch(job -> draft.getId().equals(job.getId())));
        var baseline = jobs.discover(0, 100);
        assertFalse(baseline.jobs().stream().anyMatch(job -> draft.getId().equals(job.id())));
        try {
            clock.advance(Duration.ofHours(24));
            assertFalse(jobs.discover(0, 100).jobs().stream().anyMatch(job -> draft.getId().equals(job.id())));
            clock.advance(Duration.ofHours(24));
            assertFalse(jobs.discover(0, 100).jobs().stream().anyMatch(job -> draft.getId().equals(job.id())));
            clock.advance(Duration.ofHours(24).minusNanos(1));
            var before = jobs.discover(0, 100);
            assertFalse(before.jobs().stream().anyMatch(job -> draft.getId().equals(job.id())));
            clock.advance(Duration.ofNanos(1));
            var at = jobs.discover(0, 100);
            assertEquals(before.total() + 1, at.total());
            assertTrue(at.jobs().stream().anyMatch(job -> draft.getId().equals(job.id()) && job.indexingEligible()));
            assertFalse(jobs.publicDetail(draft.getId()).earlyAccess());
            var closed = jobs.changeStatus(draft.getId(), published.getVersion(), Status.CLOSED);
            assertFalse(jobs.publicDetail(draft.getId()).applicationAvailable());
            assertEquals(before.total(), jobs.discover(0, 100).total());
            var reopened = jobs.changeStatus(draft.getId(), closed.getVersion(), Status.ACTIVE);
            assertEquals(start, reopened.getPublishedAt());
            assertTrue(jobs.publicDetail(draft.getId()).indexingEligible());
            jobs.changeStatus(draft.getId(), reopened.getVersion(), Status.ARCHIVED);
        } finally {
            clock.advance(Duration.between(clock.instant(), start));
        }
    }

    @Test
    void reviewedContentCommitsWithVersionAndReplacementRevokesApproval() throws Exception {
        var jobs = application.getBean(JobPostService.class);
        var request = jobRequest(syntheticPostUrl());
        request.setStatus("DRAFT");
        request.setJobDescription("Private application source");
        var job = jobs.createJobPost(request);
        var content = new PublicJobContent("Build Spring services.", "Submit a resume through the portal.",
                "https://careers.example.com/jobs/engineer", "https://example.com/careers");
        var approval = race(() -> jobResult(() -> jobs.reviewPublicContent(job.getId(), job.getVersion(), content)),
                () -> jobResult(() -> jobs.reviewPublicContent(job.getId(), job.getVersion(), content)));
        assertEquals(java.util.Set.of("ok", "stale_job"), java.util.Set.copyOf(approval));
        var reviewed = jobs.getJobPostById(job.getId());
        assertEquals("Private application source", reviewed.getJobDescription());
        assertEquals(content.publicJobDescription(), reviewed.getPublicJobDescription());
        assertFalse(JobPostService.isPublic(reviewed));
        var published = jobs.changeStatus(job.getId(), reviewed.getVersion(), Status.ACTIVE);
        assertEquals(content.publicApplicationUrl(), PublicJob.detail(published).publicApplicationUrl());
        request.setJobDescription("Changed private source");
        var edited = jobs.replaceJob(job.getId(), published.getVersion(), request);
        assertNull(PublicJob.detail(edited).publicJobDescription());
        assertNull(jobs.getJobPostById(job.getId()).getPublicCompanyUrl());
    }

    @Test
    void reviewRacesWithReplacementPublicationAndArchivalAndRollsBackOnConflict() throws Exception {
        var jobs = application.getBean(JobPostService.class);
        var old = new PublicJobContent("Build platform services.", "Submit a resume.", null, null);
        var updated = new PublicJobContent("Build Spring services.", "Submit a resume.", null, null);
        var draft = jobRequest(syntheticPostUrl());
        draft.setStatus("DRAFT");
        draft.setJobDescription("Private source");
        var job = jobs.createJobPost(draft);
        var reviewed = jobs.reviewPublicContent(job.getId(), job.getVersion(), old);
        var other = jobs.createJobPost(jobRequest(syntheticPostUrl()));
        var invalid = jobRequest(other.getPostUrl());
        assertEquals("duplicate_job", jobResult(() -> jobs.replaceJob(job.getId(), reviewed.getVersion(), invalid)));
        var preserved = jobs.getJobPostById(job.getId());
        assertEquals(reviewed.getVersion(), preserved.getVersion());
        assertEquals(old.publicJobDescription(), preserved.getPublicJobDescription());
        assertEquals("Private source", preserved.getJobDescription());

        db.sql("""
                ALTER TABLE job_posts ADD CONSTRAINT test_review_rejection
                CHECK (public_job_description <> 'Synthetic rejected review.')
                """).update();
        try {
            assertThrows(DataIntegrityViolationException.class, () -> jobs.reviewPublicContent(job.getId(),
                    preserved.getVersion(), new PublicJobContent("Synthetic rejected review.", "Send a resume.",
                            null, null)));
            var afterFailure = jobs.getJobPostById(job.getId());
            assertEquals(preserved.getVersion(), afterFailure.getVersion());
            assertEquals(old.publicJobDescription(), afterFailure.getPublicJobDescription());
            assertEquals(old.publicApplicationInstructions(), afterFailure.getPublicApplicationInstructions());
        } finally {
            db.sql("ALTER TABLE job_posts DROP CONSTRAINT test_review_rejection").update();
        }

        var replacement = jobRequest(job.getPostUrl());
        replacement.setJobDescription("Changed private source");
        var edits = race(() -> jobResult(() -> jobs.reviewPublicContent(job.getId(), preserved.getVersion(), updated)),
                () -> jobResult(() -> jobs.replaceJob(job.getId(), preserved.getVersion(), replacement)));
        assertEquals(java.util.Set.of("ok", "stale_job"), java.util.Set.copyOf(edits));
        var edited = jobs.getJobPostById(job.getId());
        if ("ok".equals(edits.get(1))) {
            assertNull(edited.getPublicJobDescription());
            assertEquals("Changed private source", edited.getJobDescription());
        } else {
            assertEquals(updated.publicJobDescription(), edited.getPublicJobDescription());
            assertEquals("Private source", edited.getJobDescription());
        }

        var publication = race(() -> jobResult(() -> jobs.reviewPublicContent(job.getId(), edited.getVersion(), old)),
                () -> jobResult(() -> jobs.changeStatus(job.getId(), edited.getVersion(), Status.ACTIVE)));
        assertTrue(publication.contains("ok"));
        assertTrue(publication.contains("stale_job") || publication.contains("job_not_publishable"));
        var afterPublication = jobs.getJobPostById(job.getId());
        assertEquals("ok".equals(publication.get(1)), JobPostService.isPublic(afterPublication));

        var archive = race(() -> jobResult(() -> jobs.reviewPublicContent(job.getId(), afterPublication.getVersion(), updated)),
                () -> jobResult(() -> jobs.changeStatus(job.getId(), afterPublication.getVersion(), Status.ARCHIVED)));
        assertEquals(java.util.Set.of("ok", "stale_job"), java.util.Set.copyOf(archive));
        var afterRace = jobs.getJobPostById(job.getId());
        var archived = jobs.changeStatus(job.getId(), afterRace.getVersion(), Status.ARCHIVED);
        assertFalse(JobPostService.isPublic(archived));
        assertEquals("invalid_job_transition", jobResult(() -> jobs.reviewPublicContent(job.getId(),
                archived.getVersion(), updated)));
    }

    @Test
    @Tag("ingestion-benchmark")
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named = "gjn.jobs.benchmark", matches = "true")
    @Timeout(420)
    void measureBoundedSequentialIngestion() throws Exception {
        var ingestion = application.getBean(JobIngestionService.class);
        var mapper = application.getBean(JsonMapper.class);
        var statistics = application.getBean(EntityManagerFactory.class)
                .unwrap(org.hibernate.SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        try {
            long connectionStart = System.nanoTime();
            assertEquals(1, db.sql("SELECT 1").query(Integer.class).single());
            System.out.printf("JOB002 setup_ms=%d control_pool_ms=%d app_pool_ms=%d pooled_probe_ms=%d%n",
                    fixtureSetupMillis, controlPoolMillis, applicationPoolMillis,
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - connectionStart));
            var warmup = new JobImport.Request(List.of(importRow(syntheticPostUrl(), "Engineer")));
            assertEquals(1, ingestion.process(warmup, true).summary().ready());
            assertEquals(1, ingestion.process(warmup, false).summary().created());
            for (int trial = 1; trial <= 2; trial++) {
                for (int size : List.of(1, 10, 50, 100)) {
                    String fixture = Files.readString(Path.of(".codex-evidence-local", "job-ingestion-fixtures",
                            "batch-" + size + ".json"));
                    String prefix = "https://example.com/jobs/bench-" + UUID.randomUUID() + "-";
                    var request = mapper.readValue(fixture.replace("https://example.com/jobs/bulk-fixture-", prefix),
                            JobImport.Request.class);
                    assertEquals(size, request.jobs().size());
                    statistics.clear();
                    long start = System.nanoTime();
                    var preview = ingestion.process(request, true).summary();
                    long previewMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                    long previewStatements = statistics.getPrepareStatementCount();
                    assertEquals(0, benchmarkDraftCount(prefix));
                    statistics.clear();
                    start = System.nanoTime();
                    var imported = ingestion.process(request, false).summary();
                    long importMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                    long importStatements = statistics.getPrepareStatementCount();
                    int committed = benchmarkDraftCount(prefix);
                    assertEquals(size / 10, imported.invalid());
                    assertEquals(2 * (size / 10), imported.duplicate());
                    assertEquals(size - imported.invalid() - imported.duplicate(), imported.created());
                    assertEquals(preview.ready(), imported.created());
                    assertEquals(preview.invalid(), imported.invalid());
                    assertEquals(preview.duplicate(), imported.duplicate());
                    assertEquals(imported.created(), committed);
                    System.out.printf("JOB002 trial=%d size=%d preview_ms=%d import_ms=%d accepted=%d invalid=%d "
                            + "duplicate=%d committed=%d preview_statements=%d import_statements=%d%n",
                            trial, size, previewMs, importMs, imported.created(), imported.invalid(), imported.duplicate(),
                            committed, previewStatements, importStatements);
                }
            }
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }

    private int benchmarkDraftCount(String prefix) {
        return db.sql("SELECT count(*) FROM job_posts WHERE status = 'DRAFT' AND post_url LIKE :prefix")
                .param("prefix", prefix + "%").query(Integer.class).single();
    }

    private tools.jackson.databind.JsonNode importRow(String url, String title) {
        return application.getBean(JsonMapper.class).createObjectNode()
                .put("companyName", "Example Labs").put("jobTitle", title).put("postUrl", url);
    }

    private static String jobResult(Runnable operation) {
        try {
            operation.run();
            return "ok";
        } catch (ApiFailure failure) {
            return failure.code();
        }
    }

    private static CreateJobRequest jobRequest(String url) {
        var request = new CreateJobRequest();
        request.setCompanyName("Synthetic Labs");
        request.setJobTitle("Engineer");
        request.setPostUrl(url);
        request.setHrEmail("private@example.invalid");
        return request;
    }

    private static String syntheticPostUrl() {
        return "https://example.invalid/jobs/" + UUID.randomUUID();
    }

    private static <T> List<T> race(Callable<T> first, Callable<T> second) throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var ready = new CyclicBarrier(2);
        try {
            var left = pool.submit(() -> { ready.await(5, TimeUnit.SECONDS); return first.call(); });
            var right = pool.submit(() -> { ready.await(5, TimeUnit.SECONDS); return second.call(); });
            return List.of(left.get(25, TimeUnit.SECONDS), right.get(25, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackageClasses = {UserRepository.class, JobPostRepository.class})
    @Import({RegistrationConfig.class, VerificationChallengeService.class, RegistrationService.class,
            JwtTokens.class, RefreshSessions.class, GoogleAccounts.class, GoogleAttempts.class, PasswordRecovery.class, AuthRateLimiter.class, JobPostService.class, JobIngestionService.class})
    static class DatabaseConfig {
        @Bean LocalValidatorFactoryBean validator() { return new LocalValidatorFactoryBean(); }
        @Bean JsonMapper jsonMapper() {
            return JsonMapper.builder().build();
        }

        @Bean JdbcClient jdbcClient(DataSource dataSource) {
            return JdbcClient.create(dataSource);
        }

        @Bean LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource dataSource) {
            var factory = new LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(dataSource);
            factory.setPackagesToScan(User.class.getPackageName(), JobPost.class.getPackageName());
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "validate", "hibernate.show_sql", "false",
                    "hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
            return factory;
        }

        @Bean JpaTransactionManager transactionManager(EntityManagerFactory entityManagerFactory, DataSource dataSource) {
            var manager = new JpaTransactionManager(entityManagerFactory);
            manager.setDataSource(dataSource);
            return manager;
        }
    }

    private static final class MutableClock extends Clock {
        private final AtomicReference<Instant> time = new AtomicReference<>(Instant.parse("2026-11-30T00:00:00Z"));
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(instant(), zone); }
        @Override public Instant instant() { return time.get(); }
        void advance(Duration duration) { time.updateAndGet(value -> value.plus(duration)); }
    }
}
