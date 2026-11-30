package com.pdk.job.auth.service;

import java.time.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AuthRateLimiterTest {
    private final JdbcClient db = mock(JdbcClient.class);
    private final VerificationChallengeService challenges = mock(VerificationChallengeService.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-02-01T00:00:00Z"), ZoneOffset.UTC);

    @Test
    void usesSeparateHmacScopesAndDoesNotAdmitRejectedUpserts() {
        var spec = mock(JdbcClient.StatementSpec.class, RETURNS_SELF);
        when(db.sql(startsWith("INSERT INTO auth_abuse_counters"))).thenReturn(spec);
        when(spec.update()).thenReturn(1, 1, 0);
        byte[] ipKey = {1};
        byte[] emailKey = {2};
        when(challenges.rateKey("ip", "127.0.0.1")).thenReturn(ipKey);
        when(challenges.rateKey("email:VERIFY", "candidate@example.com")).thenReturn(emailKey);

        var limiter = new AuthRateLimiter(db, clock, challenges, 60, 20);
        assertTrue(limiter.allowIp("127.0.0.1"));
        assertTrue(limiter.allowEmail(AuthRateLimiter.Action.VERIFY, "candidate@example.com"));
        assertFalse(limiter.allowEmail(AuthRateLimiter.Action.VERIFY, "candidate@example.com"));

        verify(spec).param("key", ipKey);
        verify(spec, times(2)).param("key", emailKey);
        verify(spec).param("limit", 60);
        verify(spec, times(2)).param("limit", 20);
        verify(spec, times(3)).param("expiry", OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).plusHours(1));
    }

    @Test
    void rejectsDisabledLimits() {
        assertThrows(IllegalArgumentException.class, () -> new AuthRateLimiter(db, clock, challenges, 0, 20));
        assertThrows(IllegalArgumentException.class, () -> new AuthRateLimiter(db, clock, challenges, 60, 0));
    }
}
