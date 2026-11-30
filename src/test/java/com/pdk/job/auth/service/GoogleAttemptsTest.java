package com.pdk.job.auth.service;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GoogleAttemptsTest {
    private static final String NONCE = "a".repeat(43);
    private static final String BROWSER = "b".repeat(43);
    private static final byte[] PROOF = new byte[32];
    private static final byte[] OTP = new byte[32];
    private final JdbcClient db = mock(JdbcClient.class, RETURNS_DEEP_STUBS);
    private final SecureRandom random = mock(SecureRandom.class);
    private final VerificationChallengeService secrets = mock(VerificationChallengeService.class);
    private final VerificationEmailDelivery delivery = mock(VerificationEmailDelivery.class);
    private final GoogleAttempts attempts = new GoogleAttempts(db,
            Clock.fixed(Instant.parse("2026-11-30T00:00:00Z"), ZoneOffset.UTC), random, secrets, delivery);

    @Test
    void issuesAndConsumesOnlyTheBoundProof() {
        UUID owner = UUID.randomUUID();
        when(secrets.newRegistrationSecret()).thenReturn(NONCE, BROWSER);
        when(secrets.rateKey("google-proof", "link:" + owner + ":" + NONCE + ":" + BROWSER)).thenReturn(PROOF);
        assertEquals(new GoogleAttempts.Attempt(NONCE, BROWSER), attempts.begin(owner));
        var delete = db.sql(contains("otp_digest IS NULL")).param("key", PROOF).param(eq("now"), any());
        when(delete.update()).thenReturn(1, 0);
        assertFalse(attempts.claim(owner, NONCE, null));
        assertFalse(attempts.claim(owner, NONCE, "wrong"));
        assertTrue(attempts.claim(owner, NONCE, BROWSER));
        assertFalse(attempts.claim(owner, NONCE, BROWSER));
    }

    @Test
    void mailboxCodeIsIssuedAfterCommitAndConsumedOnce() {
        var identity = new GoogleCredentials.Identity("subject", "candidate@example.com", "Candidate", NONCE, false);
        when(secrets.rateKey("google-proof", "login:" + NONCE + ":" + BROWSER)).thenReturn(PROOF);
        String prefix = NONCE + ":" + BROWSER + ":subject:candidate@example.com:";
        when(secrets.rateKey("google-mailbox", prefix + "000042")).thenReturn(OTP);
        when(secrets.rateKey("google-mailbox", prefix + "000043")).thenReturn(new byte[]{1});
        when(random.nextInt(1_000_000)).thenReturn(42);
        attempts.sendMailboxCode(null, identity, BROWSER, "Candidate");
        verify(delivery).afterCommit(eq("Candidate"), eq(identity.email()), argThat(issued -> "000042".equals(issued.code())));

        var query = db.sql(contains("SELECT otp_digest")).param("key", PROOF)
                .param(eq("now"), any()).query(byte[].class);
        when(query.optional()).thenReturn(Optional.of(OTP), Optional.of(OTP), Optional.empty());
        assertFalse(attempts.confirmMailbox(null, identity, null, "000042"));
        assertFalse(attempts.confirmMailbox(null, identity, BROWSER, "42"));
        assertFalse(attempts.confirmMailbox(null, identity, BROWSER, "000043"));
        verify(db).sql(contains("SET failed_attempts"));
        assertTrue(attempts.confirmMailbox(null, identity, BROWSER, "000042"));
        assertFalse(attempts.confirmMailbox(null, identity, BROWSER, "000042"));
    }
}
