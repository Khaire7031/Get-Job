package com.pdk.job.auth.service;

import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import com.pdk.job.auth.config.JwtEnabled;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import static com.pdk.job.auth.service.VerificationChallengeService.Purpose.PASSWORD_RESET;

@Service
@JwtEnabled
public class PasswordRecovery {
    private final JdbcClient db;
    private final Clock clock;
    private final VerificationChallengeService challenges;
    private final VerificationEmailDelivery delivery;
    private final PasswordEncoder passwords;
    private final RefreshSessions sessions;
    private final Duration cooldown;
    private final Duration authorizationTtl;
    private final int hourlyLimit;
    private final boolean adminEnabled;

    public PasswordRecovery(JdbcClient db, Clock clock, VerificationChallengeService challenges,
            VerificationEmailDelivery delivery, PasswordEncoder passwords, RefreshSessions sessions,
            @Value("${gjn.auth.otp-resend-cooldown:PT60S}") Duration cooldown,
            @Value("${gjn.auth.otp-deliveries-per-hour:5}") int hourlyLimit,
            @Value("${gjn.auth.reset-authorization-ttl:PT5M}") Duration authorizationTtl,
            @Value("${gjn.auth.admin-password-recovery-enabled:false}") boolean adminEnabled) {
        if (cooldown.compareTo(Duration.ofSeconds(60)) < 0 || hourlyLimit < 1
                || authorizationTtl.toSeconds() < 1 || authorizationTtl.compareTo(Duration.ofMinutes(5)) > 0) {
            throw new IllegalArgumentException("Invalid password recovery policy.");
        }
        this.db = db;
        this.clock = clock;
        this.challenges = challenges;
        this.delivery = delivery;
        this.passwords = passwords;
        this.sessions = sessions;
        this.cooldown = cooldown;
        this.hourlyLimit = Math.min(hourlyLimit, 5);
        this.authorizationTtl = authorizationTtl;
        this.adminEnabled = adminEnabled;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void request(String email, String browser, boolean resend) {
        var account = eligible(email, null);
        if (account == null) {
            return;
        }
        var now = now();
        var attempt = attempt(account.id());
        byte[] binding = binding(account.id(), browser);
        boolean active = attempt != null && now.isBefore(attempt.expires());
        if (resend ? !active || !MessageDigest.isEqual(attempt.browser(), binding) || attempt.authorization() != null
                : active) {
            return;
        }
        if (!canDeliver(account.id(), now)) {
            return;
        }

        var issued = challenges.issue(account.id(), PASSWORD_RESET, attempt == null ? null : attempt.challenge());
        db.sql("""
                INSERT INTO password_reset_attempts (user_id, challenge_id, browser_digest, expires_at)
                VALUES (:user, :challenge, :browser, :expiry)
                ON CONFLICT (user_id) DO UPDATE SET challenge_id = excluded.challenge_id,
                    browser_digest = excluded.browser_digest, expires_at = excluded.expires_at,
                    authorization_digest = NULL
                """).param("user", account.id()).param("challenge", issued.id()).param("browser", binding)
                .param("expiry", now.plus(issued.validity())).update();
        delivery.afterCommit(account.name(), account.email(), issued, PASSWORD_RESET);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Optional<Authorization> verify(String email, String browser, String code) {
        var account = eligible(email, null);
        if (account == null) {
            return Optional.empty();
        }
        var attempt = attempt(account.id());
        if (!bound(attempt, account.id(), browser) || attempt.authorization() != null
                || !challenges.consume(account.id(), PASSWORD_RESET, attempt.challenge(), code)) {
            return Optional.empty();
        }

        String secret = challenges.newRegistrationSecret();
        var expiry = now().plus(authorizationTtl);
        db.sql("""
                UPDATE password_reset_attempts SET authorization_digest = :digest,
                    expires_at = :expiry WHERE user_id = :user
                """).param("digest", authorizationDigest(secret)).param("expiry", expiry)
                .param("user", account.id()).update();
        return Optional.of(new Authorization(secret, authorizationTtl));
    }

    public enum Result { SUCCESS, INVALID, REUSED_PASSWORD }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result reset(String browser, String secret, String newPassword) {
        byte[] digest = authorizationDigest(secret);
        var account = eligible(null, digest);
        if (account == null) {
            return Result.INVALID;
        }
        // Read again under the user lock because the lookup may have waited for a competing reset.
        var attempt = attempt(account.id());
        if (!bound(attempt, account.id(), browser) || attempt.authorization() == null
                || !MessageDigest.isEqual(attempt.authorization(), digest)) {
            return Result.INVALID;
        }
        if (passwords.matches(newPassword, account.hash())) {
            return Result.REUSED_PASSWORD;
        }
        String hash = passwords.encode(newPassword);
        var now = now();
        if (!now.isBefore(attempt.expires())) {
            return Result.INVALID;
        }
        UUID user = account.id();
        db.sql("DELETE FROM password_reset_attempts WHERE user_id = :user").param("user", user).update();
        db.sql("UPDATE users SET password_hash = :hash, updated_at = :now WHERE id = :user")
                .param("hash", hash).param("now", now).param("user", user).update();
        db.sql("""
                UPDATE verification_challenges SET invalidated_at = :now
                WHERE user_id = :user AND purpose = 'PASSWORD_RESET'
                    AND consumed_at IS NULL AND invalidated_at IS NULL
                """).param("now", now).param("user", user).update();
        sessions.revokeForPasswordReset(user, now);
        if ("ADMIN".equals(account.role())) {
            db.sql("INSERT INTO password_reset_audit (id, user_id, occurred_at) VALUES (:id, :user, :now)")
                    .param("id", UUID.randomUUID()).param("user", user).param("now", now).update();
        }
        return Result.SUCCESS;
    }

    private Account eligible(String email, byte[] digest) {
        String lookup = email == null
                ? "id = (SELECT user_id FROM password_reset_attempts WHERE authorization_digest = :key)"
                : "normalized_email = :key";
        return db.sql("""
                SELECT id, full_name, email, password_hash, role FROM users WHERE
                    status = 'ACTIVE' AND email_verified_at IS NOT NULL AND password_hash IS NOT NULL
                    AND (role = 'CANDIDATE' OR (:admin AND role = 'ADMIN')) AND
                """ + lookup + " FOR UPDATE").param("admin", adminEnabled)
                .param("key", email == null ? digest : email).query((rs, row) -> new Account(
                        rs.getObject("id", UUID.class), rs.getString("full_name"), rs.getString("email"),
                        rs.getString("password_hash"), rs.getString("role"))).optional().orElse(null);
    }

    private Attempt attempt(UUID user) {
        return db.sql("""
                SELECT challenge_id, browser_digest, expires_at, authorization_digest
                FROM password_reset_attempts WHERE user_id = :user
                """).param("user", user).query((rs, row) -> new Attempt(rs.getObject("challenge_id", UUID.class),
                        rs.getBytes("browser_digest"), rs.getObject("expires_at", OffsetDateTime.class),
                        rs.getBytes("authorization_digest"))).optional().orElse(null);
    }

    private boolean canDeliver(UUID user, OffsetDateTime now) {
        return db.sql("""
                SELECT count(*) FILTER (WHERE created_at > :hour) < :limit
                    AND NOT coalesce(bool_or(created_at > :cooldown), false)
                FROM verification_challenges
                WHERE user_id = :user AND purpose = 'PASSWORD_RESET' AND created_at > :oldest
                """).param("user", user).param("hour", now.minusHours(1)).param("limit", hourlyLimit)
                .param("cooldown", now.minus(cooldown))
                .param("oldest", now.minus(cooldown.compareTo(Duration.ofHours(1)) > 0
                        ? cooldown : Duration.ofHours(1))).query(Boolean.class).single();
    }

    private boolean bound(Attempt attempt, UUID user, String browser) {
        return attempt != null && now().isBefore(attempt.expires())
                && MessageDigest.isEqual(attempt.browser(), binding(user, browser));
    }

    private byte[] binding(UUID user, String browser) {
        return challenges.rateKey("reset-browser:" + user, browser);
    }

    private byte[] authorizationDigest(String secret) {
        return challenges.rateKey("reset-authorization", secret);
    }

    private OffsetDateTime now() {
        return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private record Account(UUID id, String name, String email, String hash, String role) {
        @Override
        public String toString() {
            return "Account[redacted]";
        }
    }

    private record Attempt(UUID challenge, byte[] browser, OffsetDateTime expires, byte[] authorization) {
    }

    public record Authorization(String secret, Duration lifetime) {
        @Override
        public String toString() {
            return "Authorization[redacted]";
        }
    }
}
