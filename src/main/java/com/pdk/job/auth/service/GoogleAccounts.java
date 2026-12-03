package com.pdk.job.auth.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import com.pdk.job.auth.config.GoogleSignInEnabled;
import com.pdk.job.auth.dto.AuthenticatedUser;
import com.pdk.job.auth.dto.RegistrationRequest;
import com.pdk.job.controller.ApiFailure;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@GoogleSignInEnabled
public class GoogleAccounts {
    private final JdbcClient db;
    private final Clock clock;
    private final PasswordEncoder passwords;
    private final RefreshSessions sessions;

    public GoogleAccounts(JdbcClient db, Clock clock, PasswordEncoder passwords, RefreshSessions sessions) {
        this.db = db;
        this.clock = clock;
        this.passwords = passwords;
        this.sessions = sessions;
    }

    public Optional<UUID> owner(String subject) {
        return db.sql("SELECT user_id FROM user_identities WHERE provider = 'GOOGLE' AND provider_subject = :subject")
                .param("subject", subject).query(UUID.class).optional();
    }

    @Transactional
    public RefreshSessions.Grant signIn(GoogleCredentials.Identity identity, boolean mailboxVerified) {
        var existing = owner(identity.subject());
        if (existing.isPresent()) {
            return sessions.start(activeAccount(existing.get()).orElseThrow(GoogleAccounts::invalid));
        }
        requireOwnership(identity, mailboxVerified);
        String name = displayName(identity);
        String email = identity.email();
        var now = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        UUID id = UUID.randomUUID();
        int inserted = db.sql("""
                INSERT INTO users (id, full_name, email, normalized_email, role, status, email_verified_at)
                VALUES (:id, :name, :email, :email, 'CANDIDATE', 'ACTIVE', :now)
                ON CONFLICT ON CONSTRAINT uq_users_normalized_email DO NOTHING
                """).param("id", id).param("name", name).param("email", email).param("now", now).update();
        if (inserted == 0) {
            id = db.sql("""
                    UPDATE users SET full_name = :name, email = :email, password_hash = NULL, status = 'ACTIVE',
                        email_verified_at = :now, updated_at = :now, registration_digest = NULL,
                        registration_expires_at = NULL, registration_challenge_id = NULL
                    WHERE normalized_email = :email AND status = 'PENDING_VERIFICATION' AND role = 'CANDIDATE'
                    RETURNING id
                    """).param("name", name).param("email", email).param("now", now)
                    .query(UUID.class).optional().orElseThrow(GoogleAccounts::invalid);
            db.sql("""
                    UPDATE verification_challenges SET invalidated_at = :now WHERE user_id = :id
                        AND purpose = 'EMAIL_VERIFICATION' AND consumed_at IS NULL AND invalidated_at IS NULL
                    """).param("now", now).param("id", id).update();
        }
        attach(id, identity.subject());
        return sessions.start(new AuthenticatedUser(id, name, email, "CANDIDATE", true));
    }

    @Transactional
    public void link(AuthenticatedUser user, GoogleCredentials.Identity identity, String password, boolean mailboxVerified) {
        requireOwnership(identity, mailboxVerified);
        if (!identity.email().equalsIgnoreCase(user.email())) {
            throw invalid();
        }
        var hash = db.sql("""
                SELECT password_hash FROM users WHERE id = :id AND normalized_email = :email
                    AND status = 'ACTIVE' AND email_verified_at IS NOT NULL
                    AND role = :role AND password_hash IS NOT NULL FOR SHARE
                """).param("id", user.id()).param("email", identity.email()).param("role", user.role())
                .query(String.class).optional();
        if (hash.isEmpty() || !passwords.matches(password, hash.get())) {
            throw invalid();
        }
        attach(user.id(), identity.subject());
    }

    private Optional<AuthenticatedUser> activeAccount(UUID id) {
        return db.sql("""
                SELECT full_name, email, role FROM users WHERE id = :id
                    AND status = 'ACTIVE' AND email_verified_at IS NOT NULL FOR SHARE
                """).param("id", id).query((rs, row) ->
                new AuthenticatedUser(id, rs.getString("full_name"), rs.getString("email"), rs.getString("role"), true)).optional();
    }

    private void attach(UUID user, String subject) {
        int inserted = db.sql("""
                INSERT INTO user_identities (id, user_id, provider, provider_subject)
                VALUES (:id, :user, 'GOOGLE', :subject) ON CONFLICT DO NOTHING
                """).param("id", UUID.randomUUID()).param("user", user).param("subject", subject).update();
        if (inserted != 1) {
            throw invalid();
        }
    }

    public static String displayName(GoogleCredentials.Identity identity) {
        try {
            return RegistrationRequest.validatedName(identity.name());
        } catch (ApiFailure invalidName) {
            throw invalid();
        }
    }

    private static void requireOwnership(GoogleCredentials.Identity identity, boolean mailboxVerified) {
        if (!identity.authoritative() && !mailboxVerified) {
            throw invalid();
        }
    }

    private static ApiFailure invalid() {
        return new ApiFailure(401, "invalid_credentials", "Invalid credentials.");
    }
}
