package com.pdk.job.auth.service;

import java.sql.ResultSet;
import java.time.*;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import com.pdk.job.auth.dto.RegistrationRequest;
import com.pdk.job.auth.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;

import static com.pdk.job.auth.service.VerificationChallengeService.Purpose.EMAIL_VERIFICATION;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AccountActivationTest {
    private static final String ADDRESS = "candidate@example.com";
    private static final String ORIGINAL_BROWSER = "a".repeat(43);
    private static final String OTHER_BROWSER = "b".repeat(43);
    private final byte[] originalDigest = {1};
    private final byte[] otherDigest = {2};
    private final UUID user = UUID.randomUUID();
    private final UUID reference = UUID.randomUUID();
    private final Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private final OffsetDateTime now = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    private final JdbcClient db = mock(JdbcClient.class);
    private final JdbcClient.StatementSpec pending = mock(JdbcClient.StatementSpec.class, RETURNS_SELF);
    private final JdbcClient.StatementSpec activate = mock(JdbcClient.StatementSpec.class, RETURNS_SELF);
    private final JdbcClient.StatementSpec history = mock(JdbcClient.StatementSpec.class, RETURNS_SELF);
    private final VerificationChallengeService challenges = mock(VerificationChallengeService.class);
    private final VerificationEmailDelivery delivery = mock(VerificationEmailDelivery.class);
    private final PasswordEncoder passwords = mock(PasswordEncoder.class);
    private final UserRepository users = mock(UserRepository.class);
    private final RegistrationService service = new RegistrationService(users, passwords,
            challenges, delivery, db, clock, Duration.ofMinutes(1), 5);

    @BeforeEach
    void wirePendingLookup() {
        when(db.sql(startsWith("SELECT id, full_name, email, registration_digest"))).thenReturn(pending);
        when(challenges.registrationDigest(ADDRESS, ORIGINAL_BROWSER)).thenReturn(originalDigest);
        when(challenges.registrationDigest(ADDRESS, OTHER_BROWSER)).thenReturn(otherDigest);
    }

    @Test
    void successfulProofActivatesOnceWithoutReadingOrRewritingPassword() throws Exception {
        account(originalDigest, now.plusMinutes(30), reference, true, false);
        when(challenges.consume(user, EMAIL_VERIFICATION, reference, "000042")).thenReturn(true);
        when(db.sql(startsWith("UPDATE users SET status"))).thenReturn(activate);
        when(activate.update()).thenReturn(1);
        assertTrue(service.verify(ADDRESS, ORIGINAL_BROWSER, "000042"));
        assertFalse(service.verify(ADDRESS, ORIGINAL_BROWSER, "000042"));
        verify(activate).param("now", now);
        verify(activate).param("id", user);
        verify(activate).update();
        verify(db, never()).sql(contains("password_hash"));
        verifyNoInteractions(passwords, delivery);
    }

    @Test
    void otpAloneOrFromAnotherBrowserCannotActivateOrResendUnsolicitedRegistration() throws Exception {
        account(originalDigest, now.plusMinutes(30), reference, true, true);
        assertFalse(service.verify(ADDRESS, null, "000042"));
        assertFalse(service.verify(ADDRESS, OTHER_BROWSER, "000042"));
        service.resend(ADDRESS, OTHER_BROWSER);
        verify(challenges, never()).consume(any(), any(), any(), anyString());
        verifyNoInteractions(passwords, activate, history, delivery);
    }

    @Test
    void expiredOrFailedProofAndIneligibleAccountDoNotTouchCredentials() throws Exception {
        account(originalDigest, now, reference, true);
        assertFalse(service.verify(ADDRESS, ORIGINAL_BROWSER, "000042"));
        account(originalDigest, now.plusMinutes(30), reference, true, false);
        assertFalse(service.verify(ADDRESS, ORIGINAL_BROWSER, "000042"));
        assertFalse(service.verify(ADDRESS, ORIGINAL_BROWSER, "000042"));
        verify(challenges).consume(user, EMAIL_VERIFICATION, reference, "000042");
        verifyNoInteractions(passwords, activate, delivery);
    }

    @Test
    void recoveringBrowserRebindsPendingPasswordAndChallengeWithinIssuedLimits() throws Exception {
        account(originalDigest, now.plusMinutes(30), reference, true, true, false);
        permit(true);
        var bind = mock(JdbcClient.StatementSpec.class, RETURNS_SELF);
        when(db.sql(startsWith("UPDATE users SET full_name"))).thenReturn(bind);
        when(bind.update()).thenReturn(1);
        when(passwords.encode("Owner Password")).thenReturn("owner-hash");
        UUID replacement = UUID.randomUUID();
        var issued = new VerificationChallengeService.Issued(replacement, "000086", Duration.ofMinutes(5));
        when(challenges.issue(user, EMAIL_VERIFICATION)).thenReturn(issued);
        var request = new RegistrationRequest("Mailbox Owner", ADDRESS, "Owner Password");

        service.register(request, ORIGINAL_BROWSER);
        service.register(request, OTHER_BROWSER);
        service.register(request, OTHER_BROWSER);
        verify(bind).param("hash", "owner-hash");
        verify(bind).param("digest", otherDigest);
        verify(bind).param("challenge", replacement);
        verify(bind).update();
        verify(history).param("limit", 5);
        verify(delivery).afterCommit("Mailbox Owner", ADDRESS, issued);

        account(otherDigest, now.plusMinutes(30), replacement, true, true);
        assertFalse(service.verify(ADDRESS, ORIGINAL_BROWSER, "000086"));
        verify(challenges, never()).consume(any(), any(), any(), anyString());
        assertFalse(service.verify(ADDRESS, OTHER_BROWSER, "000042"));
        verify(challenges).consume(user, EMAIL_VERIFICATION, replacement, "000042");
    }

    @Test
    void resendUsesLockedHistoryAndKeepsTheBrowserBindingAndPassword() throws Exception {
        account(originalDigest, now.plusMinutes(30), reference, true, true, false);
        permit(true, false);
        var issued = new VerificationChallengeService.Issued(UUID.randomUUID(), "000042", Duration.ofMinutes(5));
        when(challenges.issue(user, EMAIL_VERIFICATION)).thenReturn(issued);
        var update = mock(JdbcClient.StatementSpec.class, RETURNS_SELF);
        when(db.sql(startsWith("UPDATE users SET registration_challenge_id"))).thenReturn(update);
        when(update.update()).thenReturn(1);
        service.resend(ADDRESS, ORIGINAL_BROWSER);
        service.resend(ADDRESS, ORIGINAL_BROWSER);
        service.resend(ADDRESS, ORIGINAL_BROWSER);
        verify(history, times(2)).param("limit", 5);
        verify(history, times(2)).param("cooldown", now.minusMinutes(1));
        verify(history, times(2)).param("hour", now.minusHours(1));
        verify(update).param("challenge", issued.id());
        verify(challenges).issue(user, EMAIL_VERIFICATION);
        verify(delivery).afterCommit("Candidate", ADDRESS, issued);
        verifyNoInteractions(passwords, activate);
    }

    @Test
    void rejectsUnsafeResendConfiguration() {
        for (int[] policy : new int[][]{{59, 5}, {60, 0}}) {
            assertThrows(IllegalArgumentException.class, () -> new RegistrationService(users,
                    passwords, challenges, delivery, db, clock, Duration.ofSeconds(policy[0]), policy[1]));
        }
    }

    @Test
    void recoveryDuringCooldownDoesNotReplacePendingCredentials() throws Exception {
        account(originalDigest, now.plusMinutes(30), reference, true);
        permit(false);
        service.register(new RegistrationRequest("Mailbox Owner", ADDRESS, "Owner Password"), OTHER_BROWSER);
        verify(db, never()).sql(startsWith("UPDATE users SET full_name"));
        verify(challenges, never()).issue(any(), any());
        verifyNoInteractions(delivery);
    }

    private void permit(boolean first, Boolean... later) {
        when(db.sql(startsWith("SELECT count(*) FILTER"))).thenReturn(history);
        JdbcClient.MappedQuerySpec<Boolean> eligibility = mock();
        when(history.query(Boolean.class)).thenReturn(eligibility);
        when(eligibility.single()).thenReturn(first, later);
    }

    @SuppressWarnings("unchecked")
    private void account(byte[] digest, OffsetDateTime expiry, UUID challenge, boolean... available) throws Exception {
        var result = mock(ResultSet.class);
        when(result.getObject("id", UUID.class)).thenReturn(user);
        when(result.getString("full_name")).thenReturn("Candidate");
        when(result.getString("email")).thenReturn(ADDRESS);
        when(result.getBytes("registration_digest")).thenReturn(digest);
        when(result.getObject("registration_expires_at", OffsetDateTime.class)).thenReturn(expiry);
        when(result.getObject("registration_challenge_id", UUID.class)).thenReturn(challenge);
        var index = new AtomicInteger();
        doAnswer(invocation -> {
            RowMapper<Object> mapper = invocation.getArgument(0);
            Object row = mapper.mapRow(result, 0);
            JdbcClient.MappedQuerySpec<Object> response = mock();
            when(response.optional()).thenReturn(available[index.getAndIncrement()]
                    ? Optional.of(row) : Optional.empty());
            return response;
        }).when(pending).query(any(RowMapper.class));
    }
}
