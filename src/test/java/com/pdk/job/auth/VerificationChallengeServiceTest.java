package com.pdk.job.auth;

import java.security.SecureRandom;
import java.sql.ResultSet;
import java.time.*;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

import com.pdk.job.auth.service.VerificationChallengeService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;

import static com.pdk.job.auth.service.VerificationChallengeService.Purpose.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class VerificationChallengeServiceTest {
    private final JdbcClient db = mock(JdbcClient.class);
    private final JdbcClient.StatementSpec lock = statement();
    private final JdbcClient.StatementSpec read = statement();
    private final JdbcClient.StatementSpec insert = statement();
    private final JdbcClient.StatementSpec invalidate = statement();
    private final JdbcClient.StatementSpec count = statement();
    private final JdbcClient.StatementSpec consume = statement();
    private final Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private final SecureRandom random = mock(SecureRandom.class);
    private final UUID user = UUID.randomUUID();
    private final String key = Base64.getEncoder().encodeToString(new byte[32]);

    @Test
    void producesSixDigitsWithLeadingZerosAndBindsDigestToPurpose() throws Exception {
        var service = service();
        bindUserAndStatements();
        when(random.nextInt(1_000_000)).thenReturn(42);
        assertEquals("000042", service.issue(user, EMAIL_VERIFICATION).code());
        verify(invalidate).update();
        var digest = ArgumentCaptor.forClass(byte[].class);
        var id = ArgumentCaptor.forClass(UUID.class);
        verify(insert).param(eq("digest"), digest.capture());
        verify(insert).param(eq("id"), id.capture());
        verify(insert).param("expiry", now().plusMinutes(5));
        verify(insert).param("attempts", 5);
        assertEquals(32, digest.getValue().length);
        verify(insert, never()).param(anyString(), eq("000042"));

        row(id.getValue(), digest.getValue(), now().plusMinutes(5), 0);
        assertFalse(service.consume(user, EMAIL_VERIFICATION, UUID.randomUUID(), "000042"));
        assertFalse(service.consume(user, PASSWORD_RESET, id.getValue(), "000042"));
        assertFalse(service.consume(user, EMAIL_VERIFICATION, id.getValue(), "000041"));
        verify(count, times(2)).update();
        assertTrue(service.consume(user, EMAIL_VERIFICATION, id.getValue(), "000042"));
        verify(consume).update();

        service.issue(user, PASSWORD_RESET);
        verify(insert).param("expiry", now().plusMinutes(10));
    }

    @Test
    void resetReplacementCannotReissueTheImmediatelyPreviousCode() {
        var service = service();
        bindUserAndStatements();
        when(random.nextInt(1_000_000)).thenReturn(42);
        assertEquals("000042", service.issue(user, PASSWORD_RESET).code());
        var capture = ArgumentCaptor.forClass(byte[].class);
        var id = ArgumentCaptor.forClass(UUID.class);
        verify(insert).param(eq("digest"), capture.capture());
        verify(insert).param(eq("id"), id.capture());

        var old = statement();
        JdbcClient.MappedQuerySpec<byte[]> oldDigest = mock();
        when(db.sql(startsWith("SELECT challenge_digest FROM"))).thenReturn(old);
        when(old.query(byte[].class)).thenReturn(oldDigest);
        when(oldDigest.optional()).thenReturn(Optional.of(capture.getValue()));
        assertEquals("000043", service.issue(user, PASSWORD_RESET, id.getValue()).code());
        verify(old).param("purpose", "PASSWORD_RESET");
        when(oldDigest.optional()).thenReturn(Optional.empty(), Optional.of(new byte[32]));
        assertEquals("000042", service.issue(user, PASSWORD_RESET, id.getValue()).code());
        assertEquals("000042", service.issue(user, PASSWORD_RESET, id.getValue()).code());
    }

    @Test
    void rejectsExpiredExhaustedAndMissingChallenges() throws Exception {
        var service = service();
        bindUserAndStatements();
        assertFalse(service.consume(user, EMAIL_VERIFICATION, UUID.randomUUID(), "bad"));
        assertFalse(service.consume(user, EMAIL_VERIFICATION, UUID.randomUUID(), null));
        UUID id = UUID.randomUUID();
        row(id, new byte[32], now(), 0);
        assertFalse(service.consume(user, EMAIL_VERIFICATION, id, "000042"));
        row(id, new byte[32], now().plusMinutes(1), 5);
        assertFalse(service.consume(user, EMAIL_VERIFICATION, id, "000042"));
        JdbcClient.MappedQuerySpec<Object> query = mock();
        doReturn(query).when(read).query(any(RowMapper.class));
        when(query.optional()).thenReturn(Optional.empty());
        assertFalse(service.consume(user, EMAIL_VERIFICATION, id, "000042"));
        verifyNoInteractions(count, consume);
    }

    @Test
    void rejectsBadKeyConfiguration() {
        for (String invalid : new String[]{"bad!", "", "c2hvcnQ="}) {
            assertThrows(IllegalArgumentException.class, () -> new VerificationChallengeService(db, clock,
                    random, invalid, Duration.ofMinutes(5), Duration.ofMinutes(10), 5));
        }
    }

    @Test
    void rejectsUnknownUsersWithoutLookingUpChallenges() {
        when(db.sql(startsWith("SELECT id FROM users"))).thenReturn(lock);
        JdbcClient.MappedQuerySpec<UUID> users = mock();
        when(lock.query(UUID.class)).thenReturn(users);
        when(users.optional()).thenReturn(Optional.empty());

        assertFalse(service().consume(user, EMAIL_VERIFICATION, UUID.randomUUID(), "000042"));
        verifyNoInteractions(read, consume, count);
    }

    @Test
    void rejectsUnsafeExpiryAndAttemptConfigurations() {
        Duration valid = Duration.ofMinutes(5);
        assertThrows(IllegalArgumentException.class, () ->
                new VerificationChallengeService(db, clock, random, key, Duration.ZERO, valid, 5));
        assertThrows(IllegalArgumentException.class, () ->
                new VerificationChallengeService(db, clock, random, key, valid, Duration.ZERO, 5));
        assertThrows(IllegalArgumentException.class, () ->
                new VerificationChallengeService(db, clock, random, key, valid, valid, 0));
        assertThrows(IllegalArgumentException.class, () ->
                new VerificationChallengeService(db, clock, random, key, valid, valid, 11));
    }

    private VerificationChallengeService service() {
        return new VerificationChallengeService(db, clock, random, key,
                Duration.ofMinutes(5), Duration.ofMinutes(10), 5);
    }

    private OffsetDateTime now() {
        return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private JdbcClient.StatementSpec statement() {
        return mock(JdbcClient.StatementSpec.class, RETURNS_SELF);
    }

    private void bindUserAndStatements() {
        when(db.sql(startsWith("SELECT id FROM users"))).thenReturn(lock);
        JdbcClient.MappedQuerySpec<UUID> users = mock();
        when(lock.query(UUID.class)).thenReturn(users);
        when(users.optional()).thenReturn(Optional.of(user));
        when(db.sql(startsWith("SELECT id, challenge_digest"))).thenReturn(read);
        when(db.sql(startsWith("INSERT INTO verification_challenges"))).thenReturn(insert);
        when(db.sql(startsWith("UPDATE verification_challenges SET invalidated_at"))).thenReturn(invalidate);
        when(db.sql(startsWith("UPDATE verification_challenges SET attempt_count"))).thenReturn(count);
        when(db.sql(startsWith("UPDATE verification_challenges SET consumed_at"))).thenReturn(consume);
    }

    @SuppressWarnings("unchecked")
    private void row(UUID id, byte[] digest, OffsetDateTime expiry, int attempts) throws Exception {
        var rs = mock(ResultSet.class);
        when(rs.getObject("id", UUID.class)).thenReturn(id);
        when(rs.getBytes("challenge_digest")).thenReturn(digest);
        when(rs.getObject("expires_at", OffsetDateTime.class)).thenReturn(expiry);
        when(rs.getInt("attempt_count")).thenReturn(attempts);
        when(rs.getInt("max_attempts")).thenReturn(5);
        doAnswer(invocation -> {
            RowMapper<Object> mapper = invocation.getArgument(0);
            JdbcClient.MappedQuerySpec<Object> result = mock();
            Object row = mapper.mapRow(rs, 0);
            when(result.optional()).thenReturn(Optional.of(row));
            return result;
        }).when(read).query(any(RowMapper.class));
    }
}
