package com.pdk.job.auth.controller;

import java.time.Duration;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;

import com.pdk.job.auth.config.JwtEnabled;
import com.pdk.job.auth.dto.AuthRequestBody;
import com.pdk.job.auth.dto.RegistrationRequest;
import com.pdk.job.auth.service.AuthRateLimiter;
import com.pdk.job.auth.service.AuthRateLimiter.Action;
import com.pdk.job.auth.service.PasswordRecovery;
import com.pdk.job.auth.service.VerificationChallengeService;
import com.pdk.job.controller.ApiFailure;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@JwtEnabled
@RequestMapping("/api/auth")
public class PasswordRecoveryController {
    private static final Logger LOG = LoggerFactory.getLogger(PasswordRecoveryController.class);
    private static final String BROWSER = "__Host-gjn-reset-browser";
    private static final String GRANT = "__Secure-gjn-reset-authorization";
    private static final String GRANT_PATH = "/api/auth/reset-password";
    private final PasswordRecovery recovery;
    private final VerificationChallengeService challenges;
    private final AuthRateLimiter limits;
    private final int minimum;
    private final Executor requests;

    public PasswordRecoveryController(PasswordRecovery recovery, VerificationChallengeService challenges,
            AuthRateLimiter limits, @Qualifier("passwordRecoveryExecutor") Executor requests,
            @Value("${gjn.auth.min-password-length:12}") int minimum) {
        this.recovery = recovery;
        this.challenges = challenges;
        this.limits = limits;
        this.minimum = minimum;
        this.requests = requests;
    }

    @PostMapping(path = "/forgot-password", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Notice> forgot(@RequestBody AuthRequestBody input,
            @CookieValue(name = BROWSER, required = false) String browser, HttpServletRequest request) {
        return requestCode(input, browser, request.getRemoteAddr(), false);
    }

    @PostMapping(path = "/resend-reset-otp", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Notice> resend(@RequestBody AuthRequestBody input,
            @CookieValue(name = BROWSER, required = false) String browser, HttpServletRequest request) {
        return requestCode(input, browser, request.getRemoteAddr(), true);
    }

    private ResponseEntity<Notice> requestCode(AuthRequestBody input, String browser, String remoteAddress, boolean resend) {
        String email = email(body(input, Set.of("email")));
        var result = ResponseEntity.accepted().cacheControl(CacheControl.noStore());
        boolean admitted = process(() -> limits.allowIp(remoteAddress)
                && limits.allowEmail(Action.RESET_DELIVERY, email));
        if (!resend && !validSecret(browser)) {
            browser = challenges.newRegistrationSecret();
        }
        if (validSecret(browser)) {
            result.header(HttpHeaders.SET_COOKIE, cookie(BROWSER, browser, "/", Duration.ofHours(1)));
        }
        if (admitted && validSecret(browser)) {
            enqueue(email, browser, resend);
        }
        return result.body(new Notice("If password recovery is available, a verification code may be sent."));
    }

    @PostMapping(path = "/verify-reset-otp", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Notice> verify(@RequestBody AuthRequestBody input,
            @CookieValue(name = BROWSER, required = false) String browser, HttpServletRequest request) {
        var body = body(input, Set.of("email", "otp"));
        String email = email(body);
        String code = RegistrationRequest.string(body, "otp");
        if (!code.matches("[0-9]{6}")) {
            throw new ApiFailure(400, "invalid_otp", "Supply a six-digit verification code.");
        }
        if (!process(() -> limits.allowIp(request.getRemoteAddr())
                && limits.allowEmail(Action.RESET_VERIFY, email)) || !validSecret(browser)) {
            throw invalid();
        }
        var grant = process(() -> recovery.verify(email, browser, code)).orElseThrow(PasswordRecoveryController::invalid);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, cookie(GRANT, grant.secret(), GRANT_PATH, grant.lifetime()))
                .body(new Notice("Verification complete. Submit a new password."));
    }

    @PostMapping(path = "/reset-password", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Notice> reset(@RequestBody AuthRequestBody input,
            @CookieValue(name = BROWSER, required = false) String browser,
            @CookieValue(name = GRANT, required = false) String grant, HttpServletRequest request) {
        String password = RegistrationRequest.password(body(input, Set.of("newPassword")), "newPassword", minimum);
        if (!process(() -> limits.allowIp(request.getRemoteAddr())) || !validSecret(browser) || !validSecret(grant)) {
            throw invalid();
        }
        return switch (process(() -> recovery.reset(browser, grant, password))) {
            case INVALID -> throw invalid();
            case REUSED_PASSWORD -> throw new ApiFailure(400, "password_reused", "Choose a different password.");
            case SUCCESS -> ResponseEntity.ok().cacheControl(CacheControl.noStore())
                    .header(HttpHeaders.SET_COOKIE, cookie(BROWSER, "", "/", Duration.ZERO),
                            cookie(GRANT, "", GRANT_PATH, Duration.ZERO))
                    .body(new Notice("Password reset complete. Sign in again."));
        };
    }

    private void enqueue(String email, String browser, boolean resend) {
        // Account lookup stays outside the public response path.
        try {
            requests.execute(() -> {
                try {
                    recovery.request(email, browser, resend);
                } catch (RuntimeException failure) {
                    LOG.warn("Password recovery request could not be processed.");
                }
            });
        } catch (RejectedExecutionException rejected) {
            LOG.warn("Password recovery queue is unavailable.");
        }
    }

    private static JsonNode body(AuthRequestBody input, Set<String> fields) {
        var body = input.body();
        if (body == null || !body.isObject() || !fields.containsAll(body.propertyNames())) {
            throw new ApiFailure(400, "invalid_request", "Supply a JSON object with the supported fields.");
        }
        return body;
    }

    private static String email(JsonNode body) {
        return RegistrationRequest.email(body).toLowerCase(Locale.ROOT);
    }

    private static boolean validSecret(String value) {
        return value != null && value.matches("[A-Za-z0-9_-]{43}");
    }

    private static String cookie(String name, String value, String path, Duration lifetime) {
        return ResponseCookie.from(name, value).secure(true).httpOnly(true).sameSite("Strict")
                .path(path).maxAge(lifetime).build().toString();
    }

    private static ApiFailure invalid() {
        return new ApiFailure(401, "invalid_reset_proof", "The password recovery proof is invalid or expired.");
    }

    private static <T> T process(Supplier<T> operation) {
        try {
            return operation.get();
        } catch (RuntimeException failure) {
            throw new ApiFailure(503, "authentication_unavailable", "Authentication is temporarily unavailable.", failure);
        }
    }

    public record Notice(String message) {
    }
}
