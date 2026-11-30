package com.pdk.job.auth.service;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.time.*;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RefreshSessionsTest {
    private static final String EMAIL = "candidate@example.com";
    private static final String PASSWORD = "Fictional Password";
    private static final String TOKEN = "a".repeat(43);
    private static final Instant INSTANT = Instant.parse("2026-02-01T00:00:00Z");
    private static final OffsetDateTime NOW = OffsetDateTime.ofInstant(INSTANT, ZoneOffset.UTC);
    private static final Clock CLOCK = Clock.fixed(INSTANT, ZoneOffset.UTC);
    private final UUID user = UUID.randomUUID();
    private final UUID family = UUID.randomUUID();
    private final UUID refresh = UUID.randomUUID();
    private final JdbcClient db = mock(JdbcClient.class);
    private final PasswordEncoder passwords = mock(PasswordEncoder.class);

    @Test
    void loginCreatesASessionAndStoresOnlyRefreshDigest() throws Exception {
        var service = service();
        var row = userRow();
        when(row.getString("password_hash")).thenReturn("stored-hash");
        read("SELECT id, password_hash FROM users", row);
        read("SELECT id, full_name, email, role FROM users WHERE id", row);
        when(passwords.matches(PASSWORD, "stored-hash")).thenReturn(true);
        var sessionInsert = statement("INSERT INTO refresh_sessions");
        var tokenInsert = statement("INSERT INTO refresh_tokens");
        var issued = service.login(EMAIL, PASSWORD).orElseThrow();

        assertEquals(user, issued.user().id());
        assertEquals(900, issued.expiresIn());
        assertEquals(Duration.ofHours(24), issued.cookieLifetime());
        assertTrue(issued.refreshToken().matches("[A-Za-z0-9_-]{43}"));
        verify(sessionInsert).param("deadline", NOW.plusDays(7));
        verify(tokenInsert).param("expiry", NOW.plusHours(24));
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(issued.refreshToken().getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        var stored = ArgumentCaptor.forClass(byte[].class);
        verify(tokenInsert).param(eq("digest"), stored.capture());
        assertArrayEquals(digest, stored.getValue());
    }

    @Test
    void unknownInactiveUnverifiedAndGoogleOnlyUseDummyPasswordWork() throws Exception {
        var service = service();
        var credentials = statement("SELECT id, password_hash FROM users");
        noRow(credentials);
        assertTrue(service.login(EMAIL, PASSWORD).isEmpty());

        mapped(credentials, userRow()); // An otherwise eligible Google-only row has a null password hash.
        assertTrue(service.login(EMAIL, PASSWORD).isEmpty());
        verify(passwords, times(2)).matches(PASSWORD, "dummy-hash");

        var row = userRow();
        when(row.getString("password_hash")).thenReturn("stored-hash");
        mapped(credentials, row);
        assertTrue(service.login(EMAIL, PASSWORD).isEmpty());
        verify(passwords).matches(PASSWORD, "stored-hash");
        verify(db, never()).sql(startsWith("INSERT INTO refresh_sessions"));
        verify(db, atLeastOnce()).sql(contains("status = 'ACTIVE' AND email_verified_at IS NOT NULL"));
    }

    @Test
    void refreshSerializesFamilyThenConsumesAndInsertsOneDescendantWithCappedExpiry() throws Exception {
        var service = service();
        family(NOW.minusHours(2), NOW.plusHours(3), null);
        token(null, null, NOW.plusHours(1));
        read("SELECT id, full_name, email, role FROM users", userRow());
        var consumed = statement("UPDATE refresh_tokens SET consumed_at");
        var insert = statement("INSERT INTO refresh_tokens");
        var link = statement("UPDATE refresh_tokens SET replaced_by_token_id");
        var activity = statement("UPDATE refresh_sessions SET last_activity_at");

        var result = service.refresh(TOKEN).orElseThrow();
        assertNotEquals(TOKEN, result.refreshToken());
        assertEquals(Duration.ofHours(3), result.cookieLifetime());
        var order = inOrder(db, consumed, insert, link, activity);
        order.verify(db).sql(contains("FOR UPDATE OF s"));
        order.verify(db).sql(startsWith("SELECT id, consumed_at"));
        order.verify(consumed).update();
        order.verify(insert).update();
        order.verify(link).update();
        order.verify(activity).update();
        verify(insert).param("expiry", NOW.plusHours(3));
        verify(db, never()).sql(contains("SET absolute_expires_at"));
    }

    @Test
    void replayCommitsRevocationBeforeCallerCanReturnUnauthorized() throws Exception {
        var service = service();
        family(NOW.minusHours(2), NOW.plusDays(3), null);
        token(NOW.minusMinutes(1), null, NOW.plusHours(1));
        var revokeFamily = statement("UPDATE refresh_sessions SET revoked_at");
        var revokeTokens = statement("UPDATE refresh_tokens SET revoked_at");
        var manager = mock(PlatformTransactionManager.class);
        var status = new SimpleTransactionStatus();
        when(manager.getTransaction(any())).thenReturn(status);

        var response = new TransactionTemplate(manager).execute(transaction -> service.refresh(TOKEN));
        assertTrue(response.isEmpty());
        verify(revokeFamily).param("reason", "REPLAY");
        verify(revokeTokens).param("id", family);
        verify(manager).commit(status);
        verify(db, never()).sql(startsWith("INSERT INTO refresh_tokens"));
    }

    @Test
    void rejectsExpiredIdleRevokedAndMissingSessionsBeforeReadingCredentialState() throws Exception {
        var service = service();
        assertTrue(service.refresh(null).isEmpty());
        assertTrue(service.refresh("bad").isEmpty());
        family(NOW.minusHours(1), NOW, null);
        assertTrue(service.refresh(TOKEN).isEmpty());
        family(NOW.minusHours(24), NOW.plusDays(1), null);
        assertTrue(service.refresh(TOKEN).isEmpty());
        family(NOW.minusHours(1), NOW.plusDays(1), NOW.minusMinutes(1));
        assertTrue(service.refresh(TOKEN).isEmpty());
        verify(db, never()).sql(startsWith("SELECT id, consumed_at"));
    }

    @Test
    void rejectsMissingExpiredOrRevokedTokenAndRevokesInactiveAccounts() throws Exception {
        var service = service();
        family(NOW.minusHours(1), NOW.plusDays(1), null);
        var lookup = statement("SELECT id, consumed_at, revoked_at");
        noRow(lookup);
        assertTrue(service.refresh(TOKEN).isEmpty());
        token(null, NOW.minusMinutes(1), NOW.plusHours(1));
        assertTrue(service.refresh(TOKEN).isEmpty());
        token(null, null, NOW);
        assertTrue(service.refresh(TOKEN).isEmpty());
        token(null, null, NOW.plusHours(1));
        noRow(statement("SELECT id, full_name, email, role FROM users"));
        var revoke = statement("UPDATE refresh_sessions SET revoked_at");
        statement("UPDATE refresh_tokens SET revoked_at");
        assertTrue(service.refresh(TOKEN).isEmpty());
        verify(revoke).param("reason", "ACCOUNT_INACTIVE");
    }

    @Test
    void logoutRevokesKnownFamilyAndIsSafeToRepeat() throws Exception {
        var service = service();
        var revoke = statement("UPDATE refresh_sessions SET revoked_at");
        statement("UPDATE refresh_tokens SET revoked_at");
        family(NOW.minusHours(1), NOW.plusDays(1), null);
        service.logout(TOKEN);
        family(NOW.minusHours(1), NOW.plusDays(1), NOW);
        service.logout(TOKEN);
        service.logout(null);
        verify(revoke).param("reason", "LOGOUT");
        verify(revoke).update();
    }

    @Test
    void currentUserQueryChecksPrincipalAndSessionWithoutWritingActivity() throws Exception {
        var service = service();
        var query = read("SELECT u.id, u.full_name", userRow());
        assertEquals(user, service.currentUser(user, family).orElseThrow().id());
        verify(query).param("user", user);
        verify(query).param("session", family);
        verify(query).param("idle", NOW.minusHours(24));
        verify(db, never()).sql(startsWith("UPDATE refresh_sessions"));
    }

    @Test
    void rejectsInvalidLifetimeConfiguration() {
        assertThrows(IllegalArgumentException.class, () -> construct(Duration.ofDays(7), Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> construct(Duration.ofDays(1), Duration.ofDays(2)));
        assertThrows(IllegalArgumentException.class, () -> construct(Duration.ofDays(8), Duration.ofDays(1)));
    }

    private RefreshSessions service() {
        when(passwords.encode(anyString())).thenReturn("dummy-hash");
        return construct(Duration.ofDays(7), Duration.ofHours(24));
    }

    private RefreshSessions construct(Duration absolute, Duration idle) {
        return new RefreshSessions(db, CLOCK, new SecureRandom(), passwords,
                JwtTokensTest.configured(new byte[64], INSTANT), absolute, idle);
    }

    private ResultSet userRow() throws Exception {
        var row = mock(ResultSet.class);
        when(row.getObject("id", UUID.class)).thenReturn(user);
        when(row.getString("full_name")).thenReturn("Fictional Candidate");
        when(row.getString("email")).thenReturn(EMAIL);
        when(row.getString("role")).thenReturn("CANDIDATE");
        return row;
    }

    private void family(OffsetDateTime activity, OffsetDateTime deadline, OffsetDateTime revoked) throws Exception {
        var row = mock(ResultSet.class);
        when(row.getObject("id", UUID.class)).thenReturn(family);
        when(row.getObject("user_id", UUID.class)).thenReturn(user);
        when(row.getObject("last_activity_at", OffsetDateTime.class)).thenReturn(activity);
        when(row.getObject("absolute_expires_at", OffsetDateTime.class)).thenReturn(deadline);
        when(row.getObject("revoked_at", OffsetDateTime.class)).thenReturn(revoked);
        read("SELECT s.id, s.user_id", row);
    }

    private void token(OffsetDateTime consumed, OffsetDateTime revoked, OffsetDateTime expiry) throws Exception {
        var row = mock(ResultSet.class);
        when(row.getObject("id", UUID.class)).thenReturn(refresh);
        when(row.getObject("consumed_at", OffsetDateTime.class)).thenReturn(consumed);
        when(row.getObject("revoked_at", OffsetDateTime.class)).thenReturn(revoked);
        when(row.getObject("expires_at", OffsetDateTime.class)).thenReturn(expiry);
        read("SELECT id, consumed_at, revoked_at", row);
    }

    private JdbcClient.StatementSpec read(String prefix, ResultSet row) {
        var statement = statement(prefix);
        mapped(statement, row);
        return statement;
    }

    private JdbcClient.StatementSpec statement(String prefix) {
        var statement = mock(JdbcClient.StatementSpec.class, RETURNS_SELF);
        when(db.sql(startsWith(prefix))).thenReturn(statement);
        return statement;
    }

    @SuppressWarnings("unchecked")
    private static void mapped(JdbcClient.StatementSpec statement, ResultSet result) {
        doAnswer(invocation -> {
            RowMapper<Object> mapper = invocation.getArgument(0);
            Object row = mapper.mapRow(result, 0);
            JdbcClient.MappedQuerySpec<Object> query = mock();
            when(query.optional()).thenReturn(Optional.of(row));
            return query;
        }).when(statement).query(any(RowMapper.class));
    }

    @SuppressWarnings("unchecked")
    private static void noRow(JdbcClient.StatementSpec statement) {
        JdbcClient.MappedQuerySpec<Object> query = mock();
        doReturn(query).when(statement).query(any(RowMapper.class));
        when(query.optional()).thenReturn(Optional.empty());
    }
}
