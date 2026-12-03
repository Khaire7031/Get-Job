package com.pdk.job.auth.service;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import com.pdk.job.auth.dto.AuthenticatedUser;
import com.pdk.job.controller.ApiFailure;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GoogleAccountsTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-30T00:00:00Z"), ZoneOffset.UTC);
    private static final String EMAIL = "candidate@gmail.com";
    private static final GoogleCredentials.Identity IDENTITY = identity(EMAIL, "Candidate", true);
    private final JdbcClient db = mock(JdbcClient.class, RETURNS_DEEP_STUBS);
    private final PasswordEncoder passwords = mock(PasswordEncoder.class);
    private final RefreshSessions sessions = mock(RefreshSessions.class);
    private final GoogleAccounts accounts = new GoogleAccounts(db, CLOCK, passwords, sessions);

    @BeforeEach
    void setup() {
        when(ownerQuery().optional()).thenReturn(Optional.empty());
    }

    @Test
    void createsGoogleCandidateWithStandardSession() {
        when(insertUser().update()).thenReturn(1);
        when(insertIdentity().update()).thenReturn(1);
        accounts.signIn(IDENTITY, false);
        verify(sessions).start(argThat(user -> user.id() != null && EMAIL.equals(user.email())
                && "CANDIDATE".equals(user.role()) && user.emailVerified()));
    }

    @Test
    void pendingConversionInvalidatesOtpAndActiveCollisionCannotLink() {
        UUID id = UUID.randomUUID();
        var pending = db.sql(contains("UPDATE users SET")).param(eq("name"), anyString()).param("email", EMAIL)
                .param(eq("now"), any()).query(UUID.class);
        when(pending.optional()).thenReturn(Optional.empty(), Optional.of(id));
        when(insertIdentity().update()).thenReturn(1);
        assertThrows(ApiFailure.class, () -> accounts.signIn(IDENTITY, false));
        accounts.signIn(IDENTITY, false);
        verify(sessions).start(new AuthenticatedUser(id, "Candidate", EMAIL, "CANDIDATE", true));
        verify(db).sql(contains("UPDATE verification_challenges"));
    }

    @Test
    void returningSubjectUsesStoredProfileAndActiveCandidateLookup() {
        var user = new AuthenticatedUser(UUID.randomUUID(), "Stored Name", EMAIL, "CANDIDATE", true);
        when(ownerQuery().optional()).thenReturn(Optional.of(user.id()));
        var query = db.sql(contains("SELECT full_name, email")).param("id", user.id())
                .query(org.mockito.ArgumentMatchers.<org.springframework.jdbc.core.RowMapper<AuthenticatedUser>>any());
        when(query.optional()).thenReturn(Optional.of(user), Optional.empty());
        var changed = identity("changed@example.com", "", false);
        accounts.signIn(changed, false);
        verify(sessions).start(user);
        assertThrows(ApiFailure.class, () -> accounts.signIn(changed, false));
    }

    @Test
    void passwordAndMailboxProofAreRequiredAndIdentityConflictsFail() {
        var user = new AuthenticatedUser(UUID.randomUUID(), "Candidate", EMAIL, "CANDIDATE", true);
        var hash = db.sql(contains("SELECT password_hash")).param("id", user.id()).param("email", EMAIL)
                .param("role", "CANDIDATE").query(String.class);
        when(hash.optional()).thenReturn(Optional.empty(), Optional.of("hash"), Optional.of("hash"), Optional.of("hash"));
        when(passwords.matches("current", "hash")).thenReturn(true);
        when(insertIdentity().update()).thenReturn(1, 0);
        assertThrows(ApiFailure.class, () -> accounts.link(user, identity("other@example.com", "", false), "current", false));
        assertThrows(ApiFailure.class, () -> accounts.link(user, identity("other@example.com", "", true), "current", false));
        assertThrows(ApiFailure.class, () -> accounts.link(user, IDENTITY, "current", false));
        assertThrows(ApiFailure.class, () -> accounts.link(user, IDENTITY, "wrong", false));
        accounts.link(user, IDENTITY, "current", false);
        assertThrows(ApiFailure.class, () -> accounts.link(user, IDENTITY, "current", false));
        verifyNoInteractions(sessions);
    }

    @Test
    void nonAuthoritativeCreationNeedsIndependentProofAndAllNewAccountsNeedAName() {
        var missingName = identity("candidate@example.com", "", false);
        assertThrows(ApiFailure.class, () -> accounts.signIn(missingName, false));
        assertThrows(ApiFailure.class, () -> accounts.signIn(missingName, true));
        verifyNoInteractions(sessions);
    }

    private JdbcClient.MappedQuerySpec<UUID> ownerQuery() {
        return db.sql(contains("SELECT user_id FROM user_identities")).param("subject", "sub").query(UUID.class);
    }

    private JdbcClient.StatementSpec insertUser() {
        return db.sql(contains("INSERT INTO users")).param(eq("id"), any(UUID.class)).param("name", "Candidate")
                .param("email", EMAIL).param(eq("now"), any());
    }

    private JdbcClient.StatementSpec insertIdentity() {
        return db.sql(contains("INSERT INTO user_identities")).param(eq("id"), any(UUID.class))
                .param(eq("user"), any(UUID.class)).param("subject", "sub");
    }

    private static GoogleCredentials.Identity identity(String email, String name, boolean authoritative) {
        return new GoogleCredentials.Identity("sub", email, name, "a".repeat(43), authoritative);
    }
}
