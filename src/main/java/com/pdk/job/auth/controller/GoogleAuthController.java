package com.pdk.job.auth.controller;

import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.pdk.job.auth.config.GoogleSignInEnabled;
import com.pdk.job.auth.config.ApiSecurityConfig;
import com.pdk.job.auth.dto.AuthRequestBody;
import com.pdk.job.auth.dto.AuthenticatedUser;
import com.pdk.job.auth.dto.RegistrationRequest;
import com.pdk.job.auth.service.AuthRateLimiter;
import com.pdk.job.auth.service.GoogleAccounts;
import com.pdk.job.auth.service.GoogleAttempts;
import com.pdk.job.auth.service.GoogleCredentials;
import com.pdk.job.controller.ApiFailure;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.cors.CorsUtils;
import tools.jackson.databind.JsonNode;

import static com.pdk.job.auth.controller.TokenController.invalidCredentials;

@RestController
@GoogleSignInEnabled
@RequestMapping("/api/auth/google")
public class GoogleAuthController {
    private static final String LOGIN = "__Host-gjn-google-login";
    private static final String LINK = "__Host-gjn-google-link";
    private final GoogleCredentials credentials;
    private final GoogleAttempts attempts;
    private final GoogleAccounts accounts;
    private final AuthRateLimiter limits;
    private final CookieCsrfTokenRepository csrf;

    public GoogleAuthController(GoogleCredentials credentials, GoogleAttempts attempts, GoogleAccounts accounts,
            AuthRateLimiter limits, CookieCsrfTokenRepository csrf) {
        this.credentials = credentials;
        this.attempts = attempts;
        this.accounts = accounts;
        this.limits = limits;
        this.csrf = csrf;
    }

    @PostMapping("/attempt")
    public ResponseEntity<NonceResponse> loginAttempt(HttpServletRequest request, HttpServletResponse response) {
        guard(request, response);
        return issue(null, LOGIN);
    }

    @PostMapping("/link/attempt")
    public ResponseEntity<NonceResponse> linkAttempt(@AuthenticationPrincipal AuthenticatedUser user,
            HttpServletRequest request, HttpServletResponse response) {
        guard(request, response);
        return issue(accountId(user), LINK);
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> signIn(@RequestBody AuthRequestBody input,
            @CookieValue(name = LOGIN, required = false) String browser,
            HttpServletRequest request, HttpServletResponse response) {
        guard(request, response);
        JsonNode body = input.body();
        var identity = verify(body, Set.of("credential", "code"));
        if (!prove(null, identity, browser, body, () -> accounts.owner(identity.subject()).isEmpty(),
                () -> GoogleAccounts.displayName(identity))) {
            return mailboxRequired(LOGIN, browser);
        }
        var grant = accounts.signIn(identity, body.has("code"));
        clear(LOGIN, response);
        csrf.saveToken(null, request, response);
        return TokenController.granted(grant);
    }

    @PostMapping(value = "/link", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> link(@AuthenticationPrincipal AuthenticatedUser user, @RequestBody AuthRequestBody input,
            @CookieValue(name = LINK, required = false) String browser, HttpServletRequest request,
            HttpServletResponse response) {
        guard(request, response);
        UUID id = accountId(user);
        JsonNode body = input.body();
        var identity = verify(body, Set.of("credential", "code", "password"));
        if (!identity.email().equalsIgnoreCase(user.email())) {
            throw invalidCredentials();
        }
        String password = RegistrationRequest.password(body, 1);
        if (!limits.allowEmail(AuthRateLimiter.Action.GOOGLE_LINK, identity.email())) {
            throw invalidCredentials();
        }
        if (!prove(id, identity, browser, body, () -> true, user::fullName)) {
            return mailboxRequired(LINK, browser);
        }
        accounts.link(user, identity, password, body.has("code"));
        clear(LINK, response);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private ResponseEntity<NonceResponse> issue(UUID user, String cookie) {
        var attempt = attempts.begin(user);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, cookie(cookie, attempt.browser(), GoogleAttempts.LIFETIME).toString())
                .body(new NonceResponse(attempt.nonce()));
    }

    private GoogleCredentials.Identity verify(JsonNode body, Set<String> fields) {
        if (body == null || !body.isObject() || !fields.containsAll(body.propertyNames())) {
            throw invalidCredentials();
        }
        return credentials.verify(RegistrationRequest.string(body, "credential"))
                .orElseThrow(TokenController::invalidCredentials);
    }

    private boolean prove(UUID user, GoogleCredentials.Identity identity, String browser, JsonNode body,
            java.util.function.BooleanSupplier needsMailbox, java.util.function.Supplier<String> name) {
        if (body.has("code")) {
            if (!attempts.confirmMailbox(user, identity, browser, RegistrationRequest.string(body, "code"))) {
                throw invalidCredentials();
            }
            return true;
        }
        if (!attempts.claim(user, identity.nonce(), browser)) {
            throw invalidCredentials();
        }
        if (!identity.authoritative() && needsMailbox.getAsBoolean()) {
            if (!limits.allowEmail(AuthRateLimiter.Action.GOOGLE_MAILBOX, identity.email())) {
                throw invalidCredentials();
            }
            attempts.sendMailboxCode(user, identity, browser, name.get());
            return false;
        }
        return true;
    }

    private void guard(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        boolean verifiedProxyOrigin = Boolean.TRUE.equals(request.getAttribute(ApiSecurityConfig.VERIFIED_BROWSER_ORIGIN));
        if (!verifiedProxyOrigin && (!request.isSecure() || request.getHeader(HttpHeaders.ORIGIN) == null
                || CorsUtils.isCorsRequest(request))) {
            throw new ApiFailure(403, "forbidden", "A same-origin HTTPS request is required.");
        }
        if (!limits.allowIp(request.getRemoteAddr())) {
            response.setHeader(HttpHeaders.RETRY_AFTER, "3600");
            throw new ApiFailure(429, "rate_limited", "Too many authentication requests.");
        }
    }

    private static UUID accountId(AuthenticatedUser user) {
        if (user == null || !user.emailVerified()) {
            throw invalidCredentials();
        }
        return user.id();
    }

    private static ResponseEntity<Map<String, String>> mailboxRequired(String name, String browser) {
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, cookie(name, browser, GoogleAttempts.LIFETIME).toString())
                .body(Map.of("code", "mailbox_verification_required"));
    }

    private static void clear(String name, HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie(name, "", Duration.ZERO).toString());
    }

    private static ResponseCookie cookie(String name, String value, Duration lifetime) {
        return ResponseCookie.from(name, value).httpOnly(true).secure(true).sameSite("Strict")
                .path("/").maxAge(lifetime).build();
    }

    public record NonceResponse(String nonce) {
        @Override
        public String toString() {
            return "NonceResponse[redacted]";
        }
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<ProblemDetail> unavailable() {
        var problem = ProblemDetail.forStatus(HttpStatus.SERVICE_UNAVAILABLE);
        problem.setProperty("code", "authentication_unavailable");
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).cacheControl(CacheControl.noStore()).body(problem);
    }
}
