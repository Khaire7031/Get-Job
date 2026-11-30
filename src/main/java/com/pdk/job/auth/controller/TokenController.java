package com.pdk.job.auth.controller;

import java.time.Duration;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;

import com.pdk.job.auth.config.JwtEnabled;
import com.pdk.job.auth.dto.AuthRequestBody;
import com.pdk.job.auth.dto.AuthenticatedUser;
import com.pdk.job.auth.dto.RegistrationRequest;
import com.pdk.job.auth.service.AuthRateLimiter;
import com.pdk.job.auth.service.RefreshSessions;
import com.pdk.job.controller.ApiFailure;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@JwtEnabled
@RequestMapping("/api/auth")
public class TokenController {
    private static final String REFRESH_COOKIE = "__Host-gjn-refresh";
    private final RefreshSessions sessions;
    private final AuthRateLimiter limits;
    private final CookieCsrfTokenRepository csrf;

    public TokenController(RefreshSessions sessions, AuthRateLimiter limits, CookieCsrfTokenRepository csrf) {
        this.sessions = sessions;
        this.limits = limits;
        this.csrf = csrf;
    }

    @GetMapping("/csrf")
    public ResponseEntity<CsrfResponse> csrf(@RequestAttribute("_csrf") CsrfToken token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new CsrfResponse(token.getHeaderName(), token.getToken()));
    }

    @PostMapping(value = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccessResponse> login(@RequestBody AuthRequestBody input, HttpServletRequest request,
            HttpServletResponse response) {
        JsonNode body = input.body();
        if (body == null || !body.isObject() || !Set.of("email", "password").containsAll(body.propertyNames())) {
            throw new ApiFailure(400, "invalid_request", "Supply email and password.");
        }
        String email = RegistrationRequest.email(body).toLowerCase(Locale.ROOT);
        String password = RegistrationRequest.password(body, 1);
        limitIp(request, response);
        if (!process(() -> limits.allowEmail(AuthRateLimiter.Action.LOGIN, email))) {
            throw invalidCredentials();
        }
        var grant = process(() -> sessions.login(email, password)).orElseThrow(TokenController::invalidCredentials);
        csrf.saveToken(null, request, response);
        return granted(grant);
    }

    @PostMapping("/refresh")
    public ResponseEntity<AccessResponse> refresh(@CookieValue(name = REFRESH_COOKIE, required = false) String cookie,
            HttpServletRequest request, HttpServletResponse response) {
        limitIp(request, response);
        var grant = process(() -> sessions.refresh(cookie));
        if (grant.isEmpty()) {
            response.addHeader(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString());
            throw new ApiFailure(401, "authentication_required", "Authentication is required.");
        }
        return granted(grant.get());
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@CookieValue(name = REFRESH_COOKIE, required = false) String cookie,
            HttpServletRequest request, HttpServletResponse response) {
        process(() -> {
            sessions.logout(cookie);
            return null;
        });
        csrf.saveToken(null, request, response);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString()).build();
    }

    @GetMapping("/me")
    public ResponseEntity<AuthenticatedUser> currentUser(@AuthenticationPrincipal AuthenticatedUser user) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(user);
    }

    private void limitIp(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        if (!process(() -> limits.allowIp(request.getRemoteAddr()))) {
            response.setHeader(HttpHeaders.RETRY_AFTER, "3600");
            throw new ApiFailure(429, "rate_limited", "Too many authentication requests.");
        }
    }

    private static <T> T process(Supplier<T> operation) {
        try {
            return operation.get();
        } catch (RuntimeException failure) {
            throw new ApiFailure(503, "authentication_unavailable", "Authentication is temporarily unavailable.", failure);
        }
    }

    static ApiFailure invalidCredentials() {
        return new ApiFailure(401, "invalid_credentials", "Invalid credentials.");
    }

    static ResponseEntity<AccessResponse> granted(RefreshSessions.Grant grant) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, cookie(grant.refreshToken(), grant.cookieLifetime()).toString())
                .body(new AccessResponse(grant.accessToken(), "Bearer", grant.expiresIn(), grant.user()));
    }

    private static ResponseCookie cookie(String value, Duration lifetime) {
        return ResponseCookie.from(REFRESH_COOKIE, value).httpOnly(true).secure(true).sameSite("Strict")
                .path("/").maxAge(lifetime).build();
    }

    public record CsrfResponse(String headerName, String token) {
        @Override
        public String toString() {
            return "CsrfResponse[redacted]";
        }
    }

    public record AccessResponse(String accessToken, String tokenType, long expiresIn, AuthenticatedUser user) {
        @Override
        public String toString() {
            return "AccessResponse[redacted]";
        }
    }
}
