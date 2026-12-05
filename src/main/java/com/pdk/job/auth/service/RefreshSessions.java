package com.pdk.job.auth.service;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

import com.pdk.job.auth.config.JwtEnabled;
import com.pdk.job.auth.config.AuthenticationProfile;
import com.pdk.job.auth.dto.AuthenticatedUser;
import com.pdk.job.auth.entity.User.Role;
import com.pdk.job.controller.ApiFailure;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@JwtEnabled
public class RefreshSessions {
    private final JdbcClient db;
    private final Clock clock;
    private final SecureRandom random;
    private final PasswordEncoder passwords;
    private final JwtTokens jwt;
    private final Duration absoluteTtl;
    private final Duration idleTtl;
    private final String dummyHash;
    private boolean candidateOnly;

    public RefreshSessions(JdbcClient db, Clock clock, SecureRandom random, PasswordEncoder passwords, JwtTokens jwt,
            @Value("${gjn.auth.refresh-absolute-ttl:P7D}") Duration absoluteTtl,
            @Value("${gjn.auth.refresh-idle-ttl:PT24H}") Duration idleTtl) {
        if (idleTtl.toSeconds() < 1 || idleTtl.compareTo(absoluteTtl) > 0 || absoluteTtl.compareTo(Duration.ofDays(7)) > 0) {
            throw new IllegalArgumentException("Invalid refresh lifetime configuration.");
        }
        this.db = db;
        this.clock = clock;
        this.random = random;
        this.passwords = passwords;
        this.jwt = jwt;
        this.absoluteTtl = absoluteTtl;
        this.idleTtl = idleTtl;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    @Autowired
    void configureProfile(Environment environment) {
        candidateOnly = AuthenticationProfile.production(environment);
    }

    @Transactional
    public Optional<Grant> login(String email, String password) {
        var credentials = db.sql("""
                SELECT id, password_hash FROM users WHERE normalized_email = :email
                    AND status = 'ACTIVE' AND email_verified_at IS NOT NULL
                    AND (role = 'CANDIDATE' OR (NOT :candidateOnly AND role = 'ADMIN'))
                """).param("email", email).param("candidateOnly", candidateOnly).query((rs, row) ->
                new Credentials(rs.getObject("id", UUID.class), rs.getString("password_hash"))).optional().orElse(null);
        String hash = credentials == null ? null : credentials.hash();
        if (!passwords.matches(password, hash == null ? dummyHash : hash) || hash == null) {
            return Optional.empty();
        }
        var user = db.sql("""
                SELECT id, full_name, email, role FROM users WHERE id = :id AND password_hash = :hash
                    AND status = 'ACTIVE' AND email_verified_at IS NOT NULL
                    AND (role = 'CANDIDATE' OR (NOT :candidateOnly AND role = 'ADMIN')) FOR SHARE
                """).param("id", credentials.id()).param("hash", hash).param("candidateOnly", candidateOnly)
                .query(RefreshSessions::user).optional();
        return user.map(this::start);
    }

    Grant start(AuthenticatedUser account) {
        if (!Role.allowsAuthentication(account.role(), candidateOnly)) {
            throw new ApiFailure(401, "invalid_credentials", "Invalid credentials.");
        }
        UUID session = UUID.randomUUID();
        OffsetDateTime now = now();
        OffsetDateTime deadline = now.plus(absoluteTtl);
        db.sql("""
                INSERT INTO refresh_sessions (id, user_id, created_at, last_activity_at, absolute_expires_at)
                VALUES (:id, :user, :now, :now, :deadline)
                """).param("id", session).param("user", account.id()).param("now", now)
                .param("deadline", deadline).update();
        return mint(account, session, now, deadline).grant();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Optional<Grant> refresh(String credential) {
        var tokenDigest = digest(credential);
        var session = lockSession(tokenDigest).orElse(null);
        OffsetDateTime now = now();
        if (session == null || !session.activeAt(now, idleTtl)) {
            return Optional.empty();
        }
        // Re-read under the family lock so a concurrent rotation is visible.
        var token = db.sql("""
                SELECT id, consumed_at, revoked_at, expires_at FROM refresh_tokens
                WHERE session_id = :session AND token_digest = :digest
                """).param("session", session.id()).param("digest", tokenDigest).query((rs, row) ->
                new StoredToken(rs.getObject("id", UUID.class), date(rs, "consumed_at"), date(rs, "revoked_at"),
                        date(rs, "expires_at"))).optional().orElse(null);
        if (token == null || token.revokedAt() != null) {
            return Optional.empty();
        }
        if (token.consumedAt() != null) {
            revoke(session.id(), now, "REPLAY");
            // Return normally so the revocation commits before the HTTP 401.
            return Optional.empty();
        }
        if (!now.isBefore(token.expiresAt())) {
            return Optional.empty();
        }
        var user = activeUser(session.user()).orElse(null);
        if (user == null) {
            revoke(session.id(), now, "ACCOUNT_INACTIVE");
            return Optional.empty();
        }
        db.sql("UPDATE refresh_tokens SET consumed_at = :now WHERE id = :id")
                .param("now", now).param("id", token.id()).update();
        var minted = mint(user, session.id(), now, session.deadline());
        db.sql("UPDATE refresh_tokens SET replaced_by_token_id = :replacement WHERE id = :id")
                .param("replacement", minted.id()).param("id", token.id()).update();
        db.sql("UPDATE refresh_sessions SET last_activity_at = :now WHERE id = :id")
                .param("now", now).param("id", session.id()).update();
        return Optional.of(minted.grant());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void logout(String credential) {
        lockSession(digest(credential)).filter(session -> session.revokedAt() == null)
                .ifPresent(session -> revoke(session.id(), now(), "LOGOUT"));
    }

    public Optional<AuthenticatedUser> currentUser(UUID userId, UUID sessionId) {
        OffsetDateTime now = now();
        return db.sql("""
                SELECT u.id, u.full_name, u.email, u.role FROM users u
                JOIN refresh_sessions s ON s.user_id = u.id
                WHERE u.id = :user AND s.id = :session AND s.revoked_at IS NULL
                    AND s.absolute_expires_at > :now AND s.last_activity_at > :idle
                    AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                    AND (u.role = 'CANDIDATE' OR (NOT :candidateOnly AND u.role = 'ADMIN'))
                """).param("user", userId).param("session", sessionId).param("now", now)
                .param("idle", now.minus(idleTtl)).param("candidateOnly", candidateOnly)
                .query(RefreshSessions::user).optional();
    }

    private Optional<AuthenticatedUser> activeUser(UUID id) {
        return db.sql("""
                SELECT id, full_name, email, role FROM users
                WHERE id = :id AND status = 'ACTIVE' AND email_verified_at IS NOT NULL
                    AND (role = 'CANDIDATE' OR (NOT :candidateOnly AND role = 'ADMIN'))
                """).param("id", id).param("candidateOnly", candidateOnly).query(RefreshSessions::user).optional();
    }

    private Optional<Session> lockSession(byte[] digest) {
        if (digest == null) {
            return Optional.empty();
        }
        return db.sql("""
                SELECT s.id, s.user_id, s.last_activity_at, s.absolute_expires_at, s.revoked_at
                FROM refresh_sessions s JOIN refresh_tokens t ON t.session_id = s.id
                WHERE t.token_digest = :digest FOR UPDATE OF s
                """).param("digest", digest).query((rs, row) -> new Session(rs.getObject("id", UUID.class),
                rs.getObject("user_id", UUID.class), date(rs, "last_activity_at"), date(rs, "absolute_expires_at"),
                date(rs, "revoked_at"))).optional();
    }

    private Minted mint(AuthenticatedUser user, UUID session, OffsetDateTime now, OffsetDateTime deadline) {
        UUID id = UUID.randomUUID();
        byte[] entropy = new byte[32];
        random.nextBytes(entropy);
        String credential = Base64.getUrlEncoder().withoutPadding().encodeToString(entropy);
        OffsetDateTime expiresAt = now.plus(idleTtl);
        if (deadline.isBefore(expiresAt)) {
            expiresAt = deadline;
        }
        db.sql("""
                INSERT INTO refresh_tokens (id, session_id, token_digest, created_at, expires_at)
                VALUES (:id, :session, :digest, :now, :expiry)
                """).param("id", id).param("session", session).param("digest", digest(credential))
                .param("now", now).param("expiry", expiresAt).update();
        var token = jwt.issue(user.id(), session);
        return new Minted(id, new Grant(token.getTokenValue(), credential, Duration.between(now, expiresAt),
                jwt.lifetimeSeconds(), user));
    }

    private void revoke(UUID session, OffsetDateTime now, String reason) {
        db.sql("UPDATE refresh_sessions SET revoked_at = :now, revocation_reason = :reason WHERE id = :id")
                .param("now", now).param("reason", reason).param("id", session).update();
        db.sql("UPDATE refresh_tokens SET revoked_at = :now WHERE session_id = :id AND revoked_at IS NULL")
                .param("now", now).param("id", session).update();
    }

    // The caller holds the user lock. Wait for refreshes before taking the token-update snapshot.
    void revokeForPasswordReset(UUID user, OffsetDateTime now) {
        db.sql("""
                UPDATE refresh_sessions SET revoked_at = :now, revocation_reason = 'PASSWORD_RESET'
                WHERE user_id = :user AND revoked_at IS NULL
                """).param("user", user).param("now", now).update();
        db.sql("""
                UPDATE refresh_tokens SET revoked_at = :now
                WHERE revoked_at IS NULL AND session_id IN (SELECT id FROM refresh_sessions WHERE user_id = :user)
                """).param("user", user).param("now", now).update();
    }

    private static byte[] digest(String credential) {
        if (credential == null || !credential.matches("[A-Za-z0-9_-]{43}")) {
            return null;
        }
        try {
            return MessageDigest.getInstance("SHA-256").digest(credential.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("Refresh token protection unavailable.", failure);
        }
    }

    private OffsetDateTime now() {
        return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private static AuthenticatedUser user(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new AuthenticatedUser(rs.getObject("id", UUID.class), rs.getString("full_name"),
                rs.getString("email"), rs.getString("role"), true);
    }

    private static OffsetDateTime date(java.sql.ResultSet rs, String name) throws java.sql.SQLException {
        return rs.getObject(name, OffsetDateTime.class);
    }

    private record Credentials(UUID id, String hash) {
        @Override
        public String toString() {
            return "Credentials[redacted]";
        }
    }

    private record Session(UUID id, UUID user, OffsetDateTime activity, OffsetDateTime deadline, OffsetDateTime revokedAt) {
        boolean activeAt(OffsetDateTime now, Duration idleTtl) {
            return revokedAt == null && now.isBefore(deadline) && now.isBefore(activity.plus(idleTtl));
        }
    }

    private record StoredToken(UUID id, OffsetDateTime consumedAt, OffsetDateTime revokedAt, OffsetDateTime expiresAt) {
    }

    private record Minted(UUID id, Grant grant) {
    }

    public record Grant(String accessToken, String refreshToken, Duration cookieLifetime, long expiresIn,
            AuthenticatedUser user) {
        @Override
        public String toString() {
            return "Grant[redacted]";
        }
    }
}
