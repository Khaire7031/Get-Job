package com.pdk.job.auth.service;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class RegistrationSecretTest {
    @Test
    void issues256BitSecretsAndBindsTheirDigestsToTheAccount() {
        var challenges = new VerificationChallengeService(mock(JdbcClient.class), Clock.systemUTC(),
                new SecureRandom(), Base64.getEncoder().encodeToString(new byte[32]),
                Duration.ofMinutes(5), Duration.ofMinutes(10), 5);
        String first = challenges.newRegistrationSecret();
        String second = challenges.newRegistrationSecret();
        assertTrue(first.matches("[A-Za-z0-9_-]{43}"));
        assertEquals(32, Base64.getUrlDecoder().decode(first).length);
        assertNotEquals(first, second);

        byte[] digest = challenges.registrationDigest("first@example.com", first);
        assertEquals(32, digest.length);
        assertArrayEquals(digest, challenges.registrationDigest("first@example.com", first));
        assertFalse(Arrays.equals(digest, challenges.registrationDigest("first@example.com", second)));
        assertFalse(Arrays.equals(digest, challenges.registrationDigest("second@example.com", first)));
    }
}
