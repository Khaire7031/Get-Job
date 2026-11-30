package com.pdk.job.auth.controller;

import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;

import com.pdk.job.auth.config.RegistrationEnabled;
import com.pdk.job.auth.dto.AuthRequestBody;
import com.pdk.job.auth.dto.RegistrationRequest;
import com.pdk.job.auth.dto.VerifyEmailRequest;
import com.pdk.job.auth.service.AuthRateLimiter;
import com.pdk.job.auth.service.AuthRateLimiter.Action;
import com.pdk.job.auth.service.RegistrationService;
import com.pdk.job.auth.service.VerificationChallengeService;
import com.pdk.job.controller.ApiFailure;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@RegistrationEnabled
@RequestMapping("/api/auth")
public class AuthController {
    private static final String ATTEMPT_COOKIE = "__Host-gjn-registration";
    private final RegistrationService registration;
    private final VerificationChallengeService challenges;
    private final AuthRateLimiter limits;
    private final int minPasswordLength;

    public AuthController(RegistrationService registration, AuthRateLimiter limits,
            VerificationChallengeService challenges,
            @Value("${gjn.auth.min-password-length:12}") int minPasswordLength) {
        if (minPasswordLength < 12 || minPasswordLength > 128) {
            throw new IllegalArgumentException("Invalid registration password policy.");
        }
        this.registration = registration;
        this.challenges = challenges;
        this.limits = limits;
        this.minPasswordLength = minPasswordLength;
    }

    @PostMapping(value = "/register", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<RegistrationResponse> register(@RequestBody AuthRequestBody body,
            @CookieValue(name = ATTEMPT_COOKIE, required = false) String cookie,
            HttpServletRequest request, HttpServletResponse response) {
        var input = RegistrationRequest.parse(body.body(), minPasswordLength);
        boolean admitted = admit(Action.REGISTER, input.normalizedEmail(), request, response);
        String secret = browserSecret(cookie) == null ? challenges.newRegistrationSecret() : cookie;
        if (admitted) {
            process(() -> {
                registration.register(input, secret);
                return null;
            });
        }
        response.addHeader(HttpHeaders.SET_COOKIE, attemptCookie(secret, false).toString());
        return accepted("Registration request received. If eligible, a verification email may follow.");
    }

    @PostMapping(value = "/resend-otp", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<RegistrationResponse> resend(@RequestBody AuthRequestBody body,
            @CookieValue(name = ATTEMPT_COOKIE, required = false) String cookie,
            HttpServletRequest request, HttpServletResponse response) {
        String email = normalizedEmail(body.body(), Set.of("email"));
        if (admit(Action.RESEND, email, request, response)) {
            process(() -> {
                registration.resend(email, browserSecret(cookie));
                return null;
            });
        }
        return accepted("Verification request received. If eligible, a verification email may follow.");
    }

    @PostMapping(value = "/verify-email", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> verify(@RequestBody AuthRequestBody body,
            @CookieValue(name = ATTEMPT_COOKIE, required = false) String cookie,
            HttpServletRequest request, HttpServletResponse response) {
        var input = VerifyEmailRequest.parse(body.body());
        if (!admit(Action.VERIFY, input.normalizedEmail(), request, response)
                || !process(() -> registration.verify(input.normalizedEmail(), browserSecret(cookie), input.otp()))) {
            throw new ApiFailure(400, "invalid_verification", "The verification could not be completed.");
        }
        response.addHeader(HttpHeaders.SET_COOKIE, attemptCookie("", true).toString());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private static String browserSecret(String cookie) {
        return cookie != null && cookie.matches("[A-Za-z0-9_-]{43}") ? cookie : null;
    }

    private static ResponseCookie attemptCookie(String value, boolean clear) {
        return ResponseCookie.from(ATTEMPT_COOKIE, value).secure(true).httpOnly(true)
                .sameSite("Strict").path("/")
                .maxAge(clear ? java.time.Duration.ZERO : RegistrationService.ATTEMPT_LIFETIME).build();
    }

    private boolean admit(Action action, String email, HttpServletRequest request, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        if (!process(() -> limits.allowIp(request.getRemoteAddr()))) {
            response.setHeader(HttpHeaders.RETRY_AFTER, "3600");
            throw new ApiFailure(429, "rate_limited", "Too many authentication requests.");
        }
        return process(() -> limits.allowEmail(action, email));
    }

    private static String normalizedEmail(JsonNode body, Set<String> fields) {
        if (body == null || !body.isObject() || !fields.containsAll(body.propertyNames())) {
            throw new ApiFailure(400, "invalid_request", "Supply a JSON object with the supported fields.");
        }
        return RegistrationRequest.email(body).toLowerCase(Locale.ROOT);
    }

    private static <T> T process(Supplier<T> action) {
        try {
            return action.get();
        } catch (ApiFailure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new ApiFailure(503, "registration_unavailable", "Registration is temporarily unavailable.", failure);
        }
    }

    private static ResponseEntity<RegistrationResponse> accepted(String message) {
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).body(new RegistrationResponse(message));
    }

    public record RegistrationResponse(String message) {
    }
}
