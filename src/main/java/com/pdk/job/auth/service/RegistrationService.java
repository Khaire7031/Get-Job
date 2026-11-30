package com.pdk.job.auth.service;

import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import com.pdk.job.auth.config.RegistrationEnabled;
import com.pdk.job.auth.dto.RegistrationRequest;
import com.pdk.job.auth.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.pdk.job.auth.service.VerificationChallengeService.Purpose.EMAIL_VERIFICATION;

@Service
@RegistrationEnabled
public class RegistrationService {
    public static final Duration ATTEMPT_LIFETIME = Duration.ofMinutes(30);
    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final VerificationChallengeService challenges;
    private final VerificationEmailDelivery delivery;
    private final JdbcClient db;
    private final Clock clock;
    private final Duration cooldown;
    private final int hourlyLimit;

    public RegistrationService(UserRepository users, PasswordEncoder passwords, VerificationChallengeService challenges,
            VerificationEmailDelivery delivery, JdbcClient db, Clock clock,
            @Value("${gjn.auth.otp-resend-cooldown:PT60S}") Duration cooldown,
            @Value("${gjn.auth.otp-deliveries-per-hour:5}") int hourlyLimit) {
        if (cooldown.compareTo(Duration.ofSeconds(60)) < 0 || hourlyLimit < 1) {
            throw new IllegalArgumentException("Invalid OTP resend policy.");
        }
        this.users = users;
        this.passwords = passwords;
        this.challenges = challenges;
        this.delivery = delivery;
        this.db = db;
        this.clock = clock;
        this.cooldown = cooldown;
        this.hourlyLimit = hourlyLimit;
    }

    @Transactional
    public void register(RegistrationRequest request, String secret) {
        UUID id = UUID.randomUUID();
        String hash = passwords.encode(request.password());
        String email = request.normalizedEmail();
        byte[] digest = challenges.registrationDigest(email, secret);
        if (users.insertCandidate(id, request.fullName(), request.email(), email, hash) == 1) {
            bind(id, request, hash, digest, now());
            return;
        }
        // A new browser can replace an unsolicited pending attempt only within the existing issuance limits.
        pending(email).ifPresent(account -> {
            OffsetDateTime now = now();
            if (!matches(account, digest, now) && canIssue(account.id(), now)) {
                bind(account.id(), request, hash, digest, now);
            }
        });
    }

    @Transactional
    public void resend(String email, String secret) {
        boundAccount(email, secret).ifPresent(account -> {
            if (canIssue(account.id(), now())) {
                var issued = issue(account.id(), account.name(), account.email());
                int updated = db.sql("UPDATE users SET registration_challenge_id = :challenge WHERE id = :id")
                        .param("challenge", issued.id()).param("id", account.id()).update();
                requireUpdate(updated);
            }
        });
    }

    // Return failure normally so failed-attempt updates commit before HTTP error mapping.
    @Transactional
    public boolean verify(String email, String secret, String code) {
        var account = boundAccount(email, secret).orElse(null);
        if (account == null || !challenges.consume(account.id(), EMAIL_VERIFICATION, account.challenge(), code)) {
            return false;
        }
        int updated = db.sql("""
                UPDATE users SET status = 'ACTIVE', email_verified_at = :now, updated_at = :now,
                    registration_digest = NULL, registration_expires_at = NULL, registration_challenge_id = NULL
                WHERE id = :id AND status = 'PENDING_VERIFICATION' AND role = 'CANDIDATE'
                """).param("now", now()).param("id", account.id()).update();
        requireUpdate(updated);
        return true;
    }

    private void bind(UUID id, RegistrationRequest request, String hash, byte[] digest, OffsetDateTime now) {
        var issued = issue(id, request.fullName(), request.email());
        int updated = db.sql("""
                UPDATE users SET full_name = :name, email = :email, password_hash = :hash, updated_at = :now,
                    registration_digest = :digest, registration_expires_at = :expiry,
                    registration_challenge_id = :challenge
                WHERE id = :id AND status = 'PENDING_VERIFICATION' AND role = 'CANDIDATE'
                """).param("name", request.fullName()).param("email", request.email()).param("hash", hash)
                .param("now", now).param("digest", digest).param("expiry", now.plus(ATTEMPT_LIFETIME))
                .param("challenge", issued.id()).param("id", id).update();
        requireUpdate(updated);
    }

    private Optional<PendingAccount> boundAccount(String email, String secret) {
        if (secret == null) {
            return Optional.empty();
        }
        byte[] digest = challenges.registrationDigest(email, secret);
        return pending(email).filter(account -> matches(account, digest, now()));
    }

    private static boolean matches(PendingAccount account, byte[] digest, OffsetDateTime now) {
        return account.digest() != null && now.isBefore(account.expiry())
                && MessageDigest.isEqual(account.digest(), digest);
    }

    private boolean canIssue(UUID id, OffsetDateTime now) {
        return db.sql("""
                SELECT count(*) FILTER (WHERE created_at > :hour) < :limit
                    AND NOT coalesce(bool_or(created_at > :cooldown), false)
                FROM verification_challenges
                WHERE user_id = :user AND purpose = 'EMAIL_VERIFICATION' AND created_at > :oldest
                """).param("user", id).param("hour", now.minusHours(1))
                .param("limit", hourlyLimit).param("cooldown", now.minus(cooldown))
                .param("oldest", now.minus(cooldown.compareTo(Duration.ofHours(1)) > 0
                        ? cooldown : Duration.ofHours(1))).query(Boolean.class).single();
    }

    private Optional<PendingAccount> pending(String email) {
        return db.sql("""
                SELECT id, full_name, email, registration_digest, registration_expires_at, registration_challenge_id
                FROM users WHERE normalized_email = :email AND status = 'PENDING_VERIFICATION' AND role = 'CANDIDATE'
                FOR UPDATE
                """).param("email", email).query((rs, row) -> new PendingAccount(
                        rs.getObject("id", UUID.class), rs.getString("full_name"), rs.getString("email"),
                        rs.getBytes("registration_digest"), rs.getObject("registration_expires_at", OffsetDateTime.class),
                        rs.getObject("registration_challenge_id", UUID.class))).optional();
    }

    private VerificationChallengeService.Issued issue(UUID user, String name, String email) {
        var issued = challenges.issue(user, EMAIL_VERIFICATION);
        delivery.afterCommit(name, email, issued);
        return issued;
    }

    private static void requireUpdate(int updated) {
        if (updated != 1) {
            throw new IllegalStateException("Registration state update failed.");
        }
    }

    private OffsetDateTime now() {
        return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private record PendingAccount(UUID id, String name, String email, byte[] digest, OffsetDateTime expiry,
            UUID challenge) {
    }
}
