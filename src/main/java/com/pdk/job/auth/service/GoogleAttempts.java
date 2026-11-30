package com.pdk.job.auth.service;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.UUID;

import com.pdk.job.auth.config.GoogleSignInEnabled;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@GoogleSignInEnabled
public class GoogleAttempts {
    public static final Duration LIFETIME = Duration.ofMinutes(5);
    private final JdbcClient db;
    private final Clock clock;
    private final SecureRandom random;
    private final VerificationChallengeService secrets;
    private final VerificationEmailDelivery delivery;

    public GoogleAttempts(JdbcClient db, Clock clock, SecureRandom random, VerificationChallengeService secrets,
            VerificationEmailDelivery delivery) {
        this.db = db;
        this.clock = clock;
        this.random = random;
        this.secrets = secrets;
        this.delivery = delivery;
    }

    @Transactional
    public Attempt begin(UUID user) {
        var now = now();
        String nonce = secrets.newRegistrationSecret();
        String browser = secrets.newRegistrationSecret();
        db.sql("DELETE FROM google_auth_attempts WHERE expires_at <= :now").param("now", now).update();
        db.sql("INSERT INTO google_auth_attempts (proof_digest, expires_at) VALUES (:key, :expiry)")
                .param("key", key(user, nonce, browser)).param("expiry", now.plus(LIFETIME)).update();
        return new Attempt(nonce, browser);
    }

    public boolean claim(UUID user, String nonce, String browser) {
        return validSecret(browser) && db.sql("""
                DELETE FROM google_auth_attempts
                WHERE proof_digest = :key AND expires_at > :now AND otp_digest IS NULL
                """).param("key", key(user, nonce, browser)).param("now", now()).update() == 1;
    }

    @Transactional
    public void sendMailboxCode(UUID user, GoogleCredentials.Identity identity, String browser, String name) {
        String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        db.sql("""
                INSERT INTO google_auth_attempts (proof_digest, expires_at, otp_digest)
                VALUES (:key, :expiry, :otp)
                """).param("key", key(user, identity.nonce(), browser)).param("expiry", now().plus(LIFETIME))
                .param("otp", otp(identity, browser, code)).update();
        delivery.afterCommit(name, identity.email(), new VerificationChallengeService.Issued(UUID.randomUUID(), code, LIFETIME));
    }

    @Transactional
    public boolean confirmMailbox(UUID user, GoogleCredentials.Identity identity, String browser, String code) {
        if (!validSecret(browser) || !code.matches("[0-9]{6}")) {
            return false;
        }
        byte[] key = key(user, identity.nonce(), browser);
        var expected = db.sql("""
                SELECT otp_digest FROM google_auth_attempts WHERE proof_digest = :key
                    AND expires_at > :now AND otp_digest IS NOT NULL AND failed_attempts < 5 FOR UPDATE
                """).param("key", key).param("now", now()).query(byte[].class).optional().orElse(null);
        if (expected == null) {
            return false;
        }
        if (!MessageDigest.isEqual(expected, otp(identity, browser, code))) {
            db.sql("UPDATE google_auth_attempts SET failed_attempts = failed_attempts + 1 WHERE proof_digest = :key")
                    .param("key", key).update();
            return false;
        }
        db.sql("DELETE FROM google_auth_attempts WHERE proof_digest = :key").param("key", key).update();
        return true;
    }

    static boolean validSecret(String value) {
        return value != null && value.matches("[A-Za-z0-9_-]{43}");
    }

    private byte[] key(UUID user, String nonce, String browser) {
        return secrets.rateKey("google-proof", (user == null ? "login" : "link:" + user) + ":" + nonce + ":" + browser);
    }

    private byte[] otp(GoogleCredentials.Identity identity, String browser, String code) {
        return secrets.rateKey("google-mailbox", identity.nonce() + ":" + browser + ":" + identity.subject()
                + ":" + identity.email() + ":" + code);
    }

    private OffsetDateTime now() {
        return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    public record Attempt(String nonce, String browser) {
        @Override
        public String toString() {
            return "Attempt[redacted]";
        }
    }
}
