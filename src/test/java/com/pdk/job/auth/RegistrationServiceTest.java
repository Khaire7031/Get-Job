package com.pdk.job.auth;

import java.util.Map;
import java.util.UUID;

import com.pdk.job.auth.dto.RegistrationRequest;
import com.pdk.job.auth.repository.UserRepository;
import com.pdk.job.auth.service.RegistrationService;
import com.pdk.job.auth.service.VerificationChallengeService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;

import static com.pdk.job.auth.service.VerificationChallengeService.Purpose.EMAIL_VERIFICATION;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RegistrationServiceTest {
    @Test
    void hashesUnicodePasswordAndOnlyChallengesNewAccounts() {
        var users = mock(UserRepository.class);
        var challenges = mock(VerificationChallengeService.class);
        var encoder = new DelegatingPasswordEncoder("argon2id-v1",
                Map.of("argon2id-v1", new Argon2PasswordEncoder(16, 32, 1, 19456, 2)));
        var db = mock(org.springframework.jdbc.core.simple.JdbcClient.class, RETURNS_DEEP_STUBS);
        var statement = mock(org.springframework.jdbc.core.simple.JdbcClient.StatementSpec.class, RETURNS_SELF);
        when(db.sql(startsWith("UPDATE users SET full_name"))).thenReturn(statement);
        when(statement.update()).thenReturn(1);
        when(challenges.issue(any(), eq(EMAIL_VERIFICATION))).thenReturn(
                new VerificationChallengeService.Issued(UUID.randomUUID(), "000042", java.time.Duration.ofMinutes(5)));
        var service = new RegistrationService(users, encoder, challenges,
                mock(com.pdk.job.auth.service.VerificationEmailDelivery.class), db,
                java.time.Clock.systemUTC(), java.time.Duration.ofMinutes(1), 5);
        String password = "🌐".repeat(100) + " spaces allowed ";
        var request = new RegistrationRequest("Candidate", "First.Last+Alias@Example.COM", password);
        when(users.insertCandidate(any(), anyString(), anyString(), anyString(), anyString())).thenReturn(1, 0);
        service.register(request, "a".repeat(43));
        service.register(request, "a".repeat(43));

        var ids = ArgumentCaptor.forClass(UUID.class);
        var hashes = ArgumentCaptor.forClass(String.class);
        verify(users, times(2)).insertCandidate(ids.capture(), eq("Candidate"), eq(request.email()),
                eq("first.last+alias@example.com"), hashes.capture());
        for (String hash : hashes.getAllValues()) {
            assertNotEquals(password, hash);
            assertTrue(encoder.matches(password, hash));
            assertFalse(encoder.matches(password + "x", hash));
        }
        assertNotEquals(hashes.getAllValues().get(0), hashes.getAllValues().get(1));
        verify(challenges).issue(ids.getAllValues().get(0), EMAIL_VERIFICATION);
        verify(challenges, times(1)).issue(any(), eq(EMAIL_VERIFICATION));
    }
}
