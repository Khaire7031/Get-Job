package com.pdk.job.auth.service;

import java.security.SecureRandom;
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
import com.pdk.job.entity.JobPost;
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

    @BeforeAll
    void setup() {
        fixture = new DisposablePostgres();
        control = fixture.pool(null);
        admin = JdbcClient.create(control);
        fixture.verifyTarget(admin);
        schema = fixture.newSchema();
        fixture.create(admin, schema);
        schemaCreated = true;
        appPool = fixture.pool(schema);
        application = new AnnotationConfigApplicationContext();
        application.registerBean(DataSource.class, () -> appPool);
        fixture.flyway(appPool, schema, null).migrate();
        application.getEnvironment().setActiveProfiles("development", "auth-integration");
        application.getEnvironment().getPropertySources().addFirst(new MapPropertySource("auth-it", Map.of(
                "gjn.auth.registration-enabled", "true", "gjn.auth.jwt-enabled", "true",
                "gjn.auth.otp-hmac-key", randomKey(), "gjn.auth.jwt-signing-key", randomKey())));
        application.getBeanFactory().setConversionService(ApplicationConversionService.getSharedInstance());
        application.registerBean("integrationClock", Clock.class, () -> clock, bean -> bean.setPrimary(true));
        application.registerBean(VerificationEmailDelivery.class, this::captureOnlyDelivery);
        application.register(DatabaseConfig.class);
        application.refresh();
        db = application.getBean(JdbcClient.class);
        registrations = application.getBean(RegistrationService.class);
        challenges = application.getBean(VerificationChallengeService.class);
        sessions = application.getBean(RefreshSessions.class);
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
    @Timeout(120) // This case performs two Flyway runs over the remote link.
    void freshMigrationAndUpgradeFromPopulatedV1() {
        assertEquals(5, db.sql("SELECT count(*) FROM flyway_schema_history WHERE success AND version IS NOT NULL")
                .query(Integer.class).single());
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
            assertEquals("5", latest.info().current().getVersion().getVersion());
        } finally {
            fixture.drop(admin, upgradeSchema);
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
    @EnableJpaRepositories(basePackageClasses = UserRepository.class)
    @Import({RegistrationConfig.class, VerificationChallengeService.class, RegistrationService.class,
            JwtTokens.class, RefreshSessions.class})
    static class DatabaseConfig {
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
