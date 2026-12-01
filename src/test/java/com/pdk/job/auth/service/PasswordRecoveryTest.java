package com.pdk.job.auth.service;

import java.sql.ResultSet;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;

import static com.pdk.job.auth.service.PasswordRecovery.Result.*;
import static com.pdk.job.auth.service.VerificationChallengeService.Purpose.PASSWORD_RESET;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PasswordRecoveryTest {
    private static final String EMAIL = "candidate@example.com";
    private static final String BROWSER = "a".repeat(43);
    private static final String GRANT = "b".repeat(43);
    private static final String PASSWORD = "Fictional replacement password";
    private final JdbcClient db = mock(JdbcClient.class);
    private final VerificationChallengeService challenges = mock(VerificationChallengeService.class);
    private final VerificationEmailDelivery delivery = mock(VerificationEmailDelivery.class);
    private final PasswordEncoder passwords = mock(PasswordEncoder.class);
    private final RefreshSessions sessions = mock(RefreshSessions.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-04-01T00:00:00Z"), ZoneOffset.UTC);
    private final OffsetDateTime now = clock.instant().atOffset(ZoneOffset.UTC);
    private final UUID user = UUID.randomUUID();
    private final UUID challenge = UUID.randomUUID();
    private final byte[] browserDigest = {1};
    private final byte[] authorizationDigest = {2};

    @Test
    void missingEligibleAccountNeverIssuesOrSends() {
        var accounts = statement("SELECT id, full_name");
        row(accounts, null);
        service(false).request(EMAIL, BROWSER, false);
        verify(accounts).param("admin", false);
        verify(accounts).param("key", EMAIL);
        assertTrue(service(false).verify(EMAIL, BROWSER, "000042").isEmpty());
        verifyNoInteractions(challenges, delivery);
        when(challenges.rateKey("reset-authorization", GRANT)).thenReturn(authorizationDigest);
        assertEquals(INVALID, service(false).reset(BROWSER, GRANT, PASSWORD));
        verify(accounts).param("key", authorizationDigest);
        verifyNoInteractions(delivery, passwords, sessions);
    }

    @Test
    void createsOnlyBoundChallengeAndQueuesMailToRegisteredAddress() throws Exception {
        account("CANDIDATE");
        attempt(null);
        binding();
        var quota = statement("SELECT count(*) FILTER");
        JdbcClient.MappedQuerySpec<Boolean> available = mock();
        when(quota.query(Boolean.class)).thenReturn(available);
        when(available.single()).thenReturn(false, true);
        var store = statement("INSERT INTO password_reset_attempts");
        var issued = new VerificationChallengeService.Issued(challenge, "000042", Duration.ofMinutes(10));
        when(challenges.issue(user, PASSWORD_RESET, null)).thenReturn(issued);
        var recovery = service(false);
        recovery.request(EMAIL, BROWSER, false);
        verifyNoInteractions(delivery);
        recovery.request(EMAIL, BROWSER, false);
        verify(store).param("browser", browserDigest);
        verify(store).param("challenge", challenge);
        verify(store).param("expiry", now.plusMinutes(10));
        verify(store).update();
        verify(delivery).afterCommit("Fictional Candidate", "Candidate@EXAMPLE.COM", issued, PASSWORD_RESET);
        verify(quota, times(2)).param("hour", now.minusHours(1));
        verify(quota, times(2)).param("cooldown", now.minusMinutes(1));
        verify(quota, times(2)).param("limit", 5);
    }

    @Test
    void existingAttemptRejectsReplacementFromAnUnboundBrowser() throws Exception {
        account("CANDIDATE");
        attempt(attemptRow(null, now.plusMinutes(1)));
        when(challenges.rateKey("reset-browser:" + user, BROWSER)).thenReturn(new byte[]{9});
        var recovery = service(false);
        recovery.request(EMAIL, BROWSER, false);
        recovery.request(EMAIL, BROWSER, true);
        verify(challenges, never()).issue(any(), any(), any());
        verifyNoInteractions(delivery);
    }

    @Test
    void verificationRequiresActiveBindingAndStoresOnlyTheAuthorizationDigest() throws Exception {
        account("CANDIDATE");
        var read = attempt(attemptRow(null, now));
        binding();
        var recovery = service(false);
        assertTrue(recovery.verify(EMAIL, BROWSER, "000042").isEmpty());
        verify(challenges, never()).consume(any(), any(), any(), any());
        row(read, attemptRow(null, now.plusMinutes(1)));
        when(challenges.consume(user, PASSWORD_RESET, challenge, "000042")).thenReturn(false, true);
        when(challenges.newRegistrationSecret()).thenReturn(GRANT);
        var write = statement("UPDATE password_reset_attempts SET");
        assertTrue(recovery.verify(EMAIL, BROWSER, "000042").isEmpty());
        var authorization = recovery.verify(EMAIL, BROWSER, "000042").orElseThrow();
        assertEquals(GRANT, authorization.secret());
        assertEquals("Authorization[redacted]", authorization.toString());
        assertEquals(Duration.ofMinutes(5), authorization.lifetime());
        verify(write).param("digest", authorizationDigest);
        verify(write).param("expiry", now.plusMinutes(5));
        verify(write).update();
        verify(write, never()).param(anyString(), eq(GRANT));
        row(read, attemptRow(authorizationDigest, now.plusMinutes(5)));
        assertTrue(recovery.verify(EMAIL, BROWSER, "000042").isEmpty());
        verify(challenges, times(2)).consume(user, PASSWORD_RESET, challenge, "000042");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void successfulResetConsumesProofUpdatesHashRevokesSessionsAndAuditsAdmin(boolean admin) throws Exception {
        account(admin ? "ADMIN" : "CANDIDATE");
        attempt(attemptRow(authorizationDigest, now.plusMinutes(1)));
        binding();
        var delete = statement("DELETE FROM password_reset_attempts");
        var update = statement("UPDATE users SET password_hash");
        var invalidate = statement("UPDATE verification_challenges");
        var audit = statement("INSERT INTO password_reset_audit");
        when(passwords.encode(PASSWORD)).thenReturn("replacement-hash");
        when(passwords.matches(PASSWORD, "current-hash")).thenReturn(true, false);

        var recovery = service(admin);
        assertEquals(REUSED_PASSWORD, recovery.reset(BROWSER, GRANT, PASSWORD));
        verifyNoInteractions(delete, update, invalidate, audit, sessions);
        assertEquals(SUCCESS, recovery.reset(BROWSER, GRANT, PASSWORD));
        verify(update).param("hash", "replacement-hash");
        var order = inOrder(delete, update, invalidate, sessions, audit);
        order.verify(delete).update();
        order.verify(update).update();
        order.verify(invalidate).update();
        order.verify(sessions).revokeForPasswordReset(user, now);
        if (admin) {
            order.verify(audit).update();
            verify(audit).param("user", user);
            verify(audit).param("now", now);
        } else {
            verifyNoInteractions(audit);
        }
    }

    @Test
    void resetRechecksAuthorizationAndBrowserUnderTheLock() throws Exception {
        account("CANDIDATE");
        binding();
        var proof = attempt(null);
        var recovery = service(false);
        assertEquals(INVALID, recovery.reset(BROWSER, GRANT, PASSWORD));
        row(proof, attemptRow(new byte[]{9}, now.plusMinutes(1)));
        assertEquals(INVALID, recovery.reset(BROWSER, GRANT, PASSWORD));
        row(proof, attemptRow(authorizationDigest, now.plusMinutes(1)));
        when(challenges.rateKey("reset-browser:" + user, BROWSER)).thenReturn(new byte[]{9});
        assertEquals(INVALID, recovery.reset(BROWSER, GRANT, PASSWORD));
        verifyNoInteractions(passwords, sessions);
    }

    @Test
    void respectsExpiryAndPreservesVerifiedAuthorizationDuringResends() throws Exception {
        account("CANDIDATE");
        binding();
        var read = attempt(attemptRow(null, now));
        var recovery = service(false);
        recovery.request(EMAIL, BROWSER, true);
        row(read, attemptRow(authorizationDigest, now.plusMinutes(1)));
        recovery.request(EMAIL, BROWSER, true);
        verify(delivery, never()).afterCommit(anyString(), anyString(), any(), any());

        row(read, attemptRow(null, now.plusMinutes(1)));
        var quota = statement("SELECT count(*) FILTER");
        JdbcClient.MappedQuerySpec<Boolean> available = mock();
        when(quota.query(Boolean.class)).thenReturn(available);
        when(available.single()).thenReturn(true);
        statement("INSERT INTO password_reset_attempts");
        var second = new VerificationChallengeService.Issued(UUID.randomUUID(), "000043", Duration.ofMinutes(10));
        when(challenges.issue(user, PASSWORD_RESET, challenge)).thenReturn(second);
        new PasswordRecovery(db, clock, challenges, delivery, passwords, sessions,
                Duration.ofHours(2), 9, Duration.ofMinutes(5), false).request(EMAIL, BROWSER, true);
        verify(quota).param("oldest", now.minusHours(2));
        verify(quota).param("limit", 5);
        verify(delivery).afterCommit("Fictional Candidate", "Candidate@EXAMPLE.COM", second, PASSWORD_RESET);
    }

    @Test
    void resetDeniesMissingStoredAuthorizationAndExpiryDuringHashing() throws Exception {
        account("CANDIDATE");
        binding();
        var read = attempt(attemptRow(null, now.plusMinutes(1)));
        assertEquals(INVALID, service(false).reset(BROWSER, GRANT, PASSWORD));
        verifyNoInteractions(passwords);
        row(read, attemptRow(authorizationDigest, now.plusMinutes(1)));
        var advancingClock = mock(Clock.class);
        when(advancingClock.instant()).thenReturn(clock.instant(), clock.instant().plusSeconds(60));
        var recovery = new PasswordRecovery(db, advancingClock, challenges, delivery, passwords, sessions,
                Duration.ofMinutes(1), 5, Duration.ofMinutes(5), false);
        assertEquals(INVALID, recovery.reset(BROWSER, GRANT, PASSWORD));
        verify(passwords).encode(PASSWORD);
        verifyNoInteractions(sessions);
        verify(db, never()).sql(startsWith("DELETE"));
    }

    @Test
    void rejectsUnsafePolicyConfiguration() {
        assertThrows(IllegalArgumentException.class, () -> new PasswordRecovery(db, clock, challenges,
                delivery, passwords, sessions, Duration.ofSeconds(59), 5, Duration.ofMinutes(5), false));
        assertThrows(IllegalArgumentException.class, () -> new PasswordRecovery(db, clock, challenges,
                delivery, passwords, sessions, Duration.ofMinutes(1), 0, Duration.ofMinutes(5), false));
        for (Duration lifetime : new Duration[]{Duration.ZERO, Duration.ofMinutes(6)}) {
            assertThrows(IllegalArgumentException.class, () -> new PasswordRecovery(db, clock, challenges,
                    delivery, passwords, sessions, Duration.ofMinutes(1), 5, lifetime, false));
        }
    }

    private PasswordRecovery service(boolean admin) {
        return new PasswordRecovery(db, clock, challenges, delivery, passwords, sessions,
                Duration.ofMinutes(1), 5, Duration.ofMinutes(5), admin);
    }

    private void binding() {
        when(challenges.rateKey("reset-browser:" + user, BROWSER)).thenReturn(browserDigest);
        when(challenges.rateKey("reset-authorization", GRANT)).thenReturn(authorizationDigest);
    }

    private void account(String role) throws Exception {
        var result = mock(ResultSet.class);
        when(result.getObject("id", UUID.class)).thenReturn(user);
        when(result.getString("full_name")).thenReturn("Fictional Candidate");
        when(result.getString("email")).thenReturn("Candidate@EXAMPLE.COM");
        when(result.getString("role")).thenReturn(role);
        when(result.getString("password_hash")).thenReturn("current-hash");
        row(statement("SELECT id, full_name"), result);
    }

    private JdbcClient.StatementSpec attempt(ResultSet result) {
        var spec = statement("SELECT challenge_id, browser_digest");
        row(spec, result);
        return spec;
    }

    private ResultSet attemptRow(byte[] digest, OffsetDateTime expiry) throws Exception {
        var result = mock(ResultSet.class);
        when(result.getObject("challenge_id", UUID.class)).thenReturn(challenge);
        when(result.getObject("expires_at", OffsetDateTime.class)).thenReturn(expiry);
        when(result.getBytes("browser_digest")).thenReturn(browserDigest);
        when(result.getBytes("authorization_digest")).thenReturn(digest);
        return result;
    }

    private JdbcClient.StatementSpec statement(String prefix) {
        var spec = mock(JdbcClient.StatementSpec.class, RETURNS_SELF);
        when(db.sql(startsWith(prefix))).thenReturn(spec);
        return spec;
    }

    @SuppressWarnings("unchecked")
    private static void row(JdbcClient.StatementSpec stmt, ResultSet result) {
        doAnswer(call -> {
            RowMapper<Object> mapper = call.getArgument(0);
            JdbcClient.MappedQuerySpec<Object> query = mock();
            Optional<Object> value = result == null ? Optional.empty() : Optional.of(mapper.mapRow(result, 0));
            when(query.optional()).thenReturn(value);
            return query;
        }).when(stmt).query(any(RowMapper.class));
    }
}
