package com.pdk.job.auth.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import com.pdk.job.auth.config.RegistrationEnabled;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
@RegistrationEnabled
public class AuthRateLimiter {
    public enum Action { REGISTER, RESEND, VERIFY, LOGIN, GOOGLE_LINK, GOOGLE_MAILBOX, RESET_DELIVERY, RESET_VERIFY }

    private final JdbcClient db;
    private final Clock clock;
    private final VerificationChallengeService challenges;
    private final int ipLimit;
    private final int emailLimit;

    public AuthRateLimiter(JdbcClient db, Clock clock, VerificationChallengeService challenges,
            @Value("${gjn.auth.requests-per-ip-hour:60}") int ipLimit,
            @Value("${gjn.auth.requests-per-email-action-hour:20}") int emailLimit) {
        if (ipLimit < 1 || emailLimit < 1) {
            throw new IllegalArgumentException("Invalid authentication request limits.");
        }
        this.db = db;
        this.clock = clock;
        this.challenges = challenges;
        this.ipLimit = ipLimit;
        this.emailLimit = emailLimit;
    }

    public boolean allowIp(String address) {
        return take("ip", address, ipLimit);
    }

    public boolean allowEmail(Action action, String email) {
        return take("email:" + action.name(), email, action == Action.GOOGLE_MAILBOX ? Math.min(5, emailLimit) : emailLimit);
    }

    // One auto-committed statement per admission. A rejected request never rolls back a prior admission.
    private boolean take(String scope, String value, int limit) {
        OffsetDateTime now = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        return db.sql("""
                INSERT INTO auth_abuse_counters (bucket_key, expires_at, request_count)
                VALUES (:key, :expiry, 1)
                ON CONFLICT (bucket_key) DO UPDATE SET
                    expires_at = CASE WHEN auth_abuse_counters.expires_at <= :now
                        THEN excluded.expires_at ELSE auth_abuse_counters.expires_at END,
                    request_count = CASE WHEN auth_abuse_counters.expires_at <= :now
                        THEN 1 ELSE auth_abuse_counters.request_count + 1 END
                WHERE auth_abuse_counters.expires_at <= :now OR auth_abuse_counters.request_count < :limit
                """).param("key", challenges.rateKey(scope, value)).param("expiry", now.plusHours(1))
                .param("now", now).param("limit", limit).update() == 1;
    }
}
