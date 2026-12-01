package com.pdk.job.auth.service;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.pdk.job.auth.config.RegistrationEnabled;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RegistrationEnabled
public class VerificationChallengeService {
    public enum Purpose { EMAIL_VERIFICATION, PASSWORD_RESET }

    private final JdbcClient db;
    private final Clock clock;
    private final SecureRandom random;
    private final SecretKeySpec key;
    private final Duration verificationTtl;
    private final Duration resetTtl;
    private final int maxAttempts;

    public VerificationChallengeService(JdbcClient db, Clock clock, SecureRandom random,
            @Value("${gjn.auth.otp-hmac-key:}") String encodedKey,
            @Value("${gjn.auth.verification-otp-ttl:PT5M}") Duration verificationTtl,
            @Value("${gjn.auth.reset-otp-ttl:PT10M}") Duration resetTtl,
            @Value("${gjn.auth.otp-max-attempts:5}") int maxAttempts) {
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(encodedKey);
        } catch (IllegalArgumentException ignored) {
            throw new IllegalArgumentException("Invalid OTP key configuration.");
        }
        if (decoded.length < 32 || verificationTtl.getSeconds() < 1 || resetTtl.getSeconds() < 1
                || maxAttempts < 1 || maxAttempts > 10) {
            throw new IllegalArgumentException("Invalid OTP security configuration.");
        }
        this.db = db;
        this.clock = clock;
        this.random = random;
        this.key = new SecretKeySpec(decoded, "HmacSHA256");
        this.verificationTtl = verificationTtl;
        this.resetTtl = resetTtl;
        this.maxAttempts = maxAttempts;
    }

    // Internal only. The plaintext code is held briefly in memory for post-commit delivery.
    @Transactional
    public Issued issue(UUID user, Purpose purpose) {
        return issue(user, purpose, null);
    }

    @Transactional
    public Issued issue(UUID user, Purpose purpose, UUID previous) {
        lockUser(user);
        OffsetDateTime now = now();
        db.sql("""
                UPDATE verification_challenges SET invalidated_at = :now
                WHERE user_id = :user AND purpose = :purpose AND consumed_at IS NULL AND invalidated_at IS NULL
                """).param("now", now).param("user", user).param("purpose", purpose.name()).update();

        UUID id = UUID.randomUUID();
        int number = random.nextInt(1_000_000);
        String code = sixDigits(number);
        if (previous != null) {
            var prior = db.sql("""
                    SELECT challenge_digest FROM verification_challenges
                    WHERE id = :id AND user_id = :user AND purpose = :purpose
                    """).param("id", previous).param("user", user).param("purpose", purpose.name())
                    .query(byte[].class).optional();
            if (prior.isPresent() && MessageDigest.isEqual(prior.get(), digest(previous, user, purpose, code))) {
                code = sixDigits((number + 1 + random.nextInt(999_999)) % 1_000_000);
            }
        }
        Duration ttl = purpose == Purpose.EMAIL_VERIFICATION ? verificationTtl : resetTtl;
        db.sql("""
                INSERT INTO verification_challenges
                    (id, user_id, purpose, challenge_digest, created_at, expires_at, max_attempts)
                VALUES (:id, :user, :purpose, :digest, :now, :expiry, :attempts)
                """).param("id", id).param("user", user).param("purpose", purpose.name())
                .param("digest", digest(id, user, purpose, code)).param("now", now)
                .param("expiry", now.plus(ttl)).param("attempts", maxAttempts).update();
        return new Issued(id, code, ttl);
    }

    private static String sixDigits(int number) {
        return String.format(Locale.ROOT, "%06d", number);
    }

    // An invalid result is returned normally so the failed attempt can commit.
    @Transactional
    public boolean consume(UUID user, Purpose purpose, UUID expectedId, String code) {
        if (code == null || !code.matches("[0-9]{6}")) {
            return false;
        }
        if (!lockUser(user)) {
            return false;
        }
        OffsetDateTime now = now();
        var challenge = db.sql("""
                SELECT id, challenge_digest, expires_at, attempt_count, max_attempts
                FROM verification_challenges
                WHERE user_id = :user AND purpose = :purpose AND consumed_at IS NULL AND invalidated_at IS NULL
                """).param("user", user).param("purpose", purpose.name())
                .query((rs, row) -> new Challenge(rs.getObject("id", UUID.class), rs.getBytes("challenge_digest"),
                        rs.getObject("expires_at", OffsetDateTime.class),
                        rs.getInt("attempt_count"), rs.getInt("max_attempts"))).optional().orElse(null);
        if (challenge == null || !challenge.id().equals(expectedId) || !now.isBefore(challenge.expiry()) || challenge.attempts() >= challenge.maxAttempts()) {
            return false;
        }
        boolean valid = MessageDigest.isEqual(challenge.digest(), digest(challenge.id(), user, purpose, code));
        if (valid) {
            db.sql("UPDATE verification_challenges SET consumed_at = :now WHERE id = :id")
                    .param("now", now).param("id", challenge.id()).update();
        } else {
            db.sql("UPDATE verification_challenges SET attempt_count = attempt_count + 1 WHERE id = :id")
                    .param("id", challenge.id()).update();
        }
        return valid;
    }

    private boolean lockUser(UUID user) {
        return db.sql("SELECT id FROM users WHERE id = :id FOR UPDATE").param("id", user).query(UUID.class)
                .optional().isPresent();
    }

    private OffsetDateTime now() {
        return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    public String newRegistrationSecret() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    byte[] registrationDigest(String email, String secret) {
        return hmac("gjn-registration-v1:" + secret + ":" + email);
    }

    byte[] rateKey(String scope, String value) {
        return hmac("gjn-auth-rate-v1:" + scope + ":" + value);
    }

    private byte[] digest(UUID challenge, UUID user, Purpose purpose, String code) {
        return hmac("gjn-otp-v1:" + challenge + ":" + user + ":" + purpose.name() + ":" + code);
    }

    private byte[] hmac(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("OTP protection is unavailable.", failure);
        }
    }

    public record Issued(UUID id, String code, Duration validity) {
        @Override
        public String toString() {
            return "Issued[redacted]";
        }
    }

    private record Challenge(UUID id, byte[] digest, OffsetDateTime expiry, int attempts, int maxAttempts) {
    }
}
