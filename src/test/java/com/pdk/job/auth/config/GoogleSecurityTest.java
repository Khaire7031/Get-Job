package com.pdk.job.auth.config;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.pdk.job.auth.controller.GoogleAuthController;
import com.pdk.job.auth.dto.AuthenticatedUser;
import com.pdk.job.auth.service.*;
import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringJUnitWebConfig(GoogleSecurityTest.Web.class)
@ActiveProfiles("development")
@TestPropertySource(properties = {"gjn.auth.registration-enabled=true", "gjn.auth.jwt-enabled=true",
        "gjn.auth.google-sign-in-enabled=true"})
class GoogleSecurityTest {
    private static final String GOOGLE = "/api/auth/google";
    private static final String ORIGIN = "https://localhost";
    private static final String NONCE = "a".repeat(43);
    private static final String BROWSER = "b".repeat(43);
    private static final String EMAIL = "candidate@gmail.com";
    private static final String BODY = "{\"credential\":\"fixture-token\"}";
    private static final String LINK_BODY = "{\"credential\":\"fixture-token\",\"password\":\"fixture-password\"}";
    private static final GoogleCredentials.Identity IDENTITY =
            new GoogleCredentials.Identity("fixture", EMAIL, "Candidate", NONCE, true);

    @Autowired private WebApplicationContext context;
    @Autowired private GoogleAttempts attempts;
    @Autowired private GoogleAccounts accounts;
    @Autowired private GoogleCredentials credentials;
    @Autowired private RefreshSessions sessions;
    @Autowired private AuthRateLimiter limits;
    @Autowired private JwtTokens jwt;
    private MockMvc mvc;
    private Cookie csrf;
    private String csrfHeader;

    @BeforeEach
    void setup() throws Exception {
        reset(attempts, accounts, credentials, sessions, limits);
        when(limits.allowIp(anyString())).thenReturn(true);
        when(limits.allowEmail(any(), anyString())).thenReturn(true);
        when(credentials.verify("fixture-token")).thenReturn(Optional.of(IDENTITY));
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
        var response = mvc.perform(get("/api/auth/csrf").secure(true)).andReturn().getResponse();
        csrf = response.getCookie("__Host-gjn-csrf");
        csrfHeader = JsonMapper.builder().build().readTree(response.getContentAsString()).get("token").stringValue();
    }

    @Test
    void attemptUsesSecureCookieAndRequiresSameOriginAndCsrf() throws Exception {
        when(attempts.begin(null)).thenReturn(new GoogleAttempts.Attempt(NONCE, BROWSER));
        mvc.perform(request(GOOGLE + "/attempt")).andExpect(status().isOk()).andExpect(jsonPath("$.nonce").value(NONCE))
                .andExpect(header().string("Set-Cookie", allOf(containsString("__Host-gjn-google-login="),
                        containsString("Secure"), containsString("HttpOnly"), containsString("SameSite=Strict"))));
        mvc.perform(sameOrigin(GOOGLE + "/attempt"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("csrf_invalid"));
        mvc.perform(post(GOOGLE + "/attempt").secure(true).cookie(csrf).header("X-CSRF-TOKEN", csrfHeader))
                .andExpect(status().isForbidden());
        mvc.perform(options(GOOGLE).secure(true).header("Origin", "https://other.example")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden()).andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
        verify(attempts).begin(null);
    }

    @Test
    void signInReturnsStandardGrantAndRejectsReplay() throws Exception {
        var user = candidate();
        when(attempts.claim(null, NONCE, BROWSER)).thenReturn(true, false);
        when(accounts.signIn(IDENTITY, false))
                .thenReturn(new RefreshSessions.Grant("fixture-jwt", "r".repeat(43), Duration.ofHours(24), 900, user));
        mvc.perform(request(GOOGLE).cookie(browser("login")).content(BODY))
                .andExpect(status().isOk()).andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(900)).andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andExpect(header().stringValues("Set-Cookie", hasItem(containsString("__Host-gjn-refresh="))));
        mvc.perform(request(GOOGLE).cookie(browser("login")).content(BODY))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("invalid_credentials"));
        mvc.perform(request(GOOGLE).content(BODY)).andExpect(status().isUnauthorized());
        mvc.perform(request(GOOGLE).content("{\"credential\":\"fixture-token\",\"role\":\"ADMIN\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(request(GOOGLE).cookie(browser("login"))
                        .content("{\"credential\":\"fixture-token\",\"role\":\"HR\"}"))
                .andExpect(status().isUnauthorized());
        verify(accounts).signIn(IDENTITY, false);
    }

    @Test
    void thirdPartyRegistrationWaitsForMailboxCode() throws Exception {
        var identity = new GoogleCredentials.Identity("third-party", "candidate@example.com", "Candidate", NONCE, false);
        when(credentials.verify("fixture-token")).thenReturn(Optional.of(identity));
        when(attempts.claim(null, NONCE, BROWSER)).thenReturn(true);
        mvc.perform(request(GOOGLE).cookie(browser("login")).content(BODY))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.code").value("mailbox_verification_required"));
        verify(attempts).sendMailboxCode(null, identity, BROWSER, "Candidate");
        verify(accounts, never()).signIn(any(), anyBoolean());
        mvc.perform(request(GOOGLE).cookie(browser("login")).content(
                "{\"credential\":\"fixture-token\",\"code\":\"000000\"}")).andExpect(status().isUnauthorized());
    }

    @Test
    void linkingRequiresLiveBearerCsrfAndAccountBoundProof() throws Exception {
        String path = GOOGLE + "/link";
        mvc.perform(request(path).cookie(browser("link")).content(LINK_BODY)).andExpect(status().isUnauthorized());
        var user = candidate();
        var session = UUID.randomUUID();
        String bearer = "Bearer " + jwt.issue(user.id(), session).getTokenValue();
        when(sessions.currentUser(user.id(), session)).thenReturn(Optional.of(user));
        mvc.perform(sameOrigin(path).header("Authorization", bearer)
                        .cookie(browser("link")).contentType("application/json").content(LINK_BODY))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("csrf_invalid"));
        when(attempts.begin(user.id())).thenReturn(new GoogleAttempts.Attempt(NONCE, BROWSER));
        mvc.perform(request(path + "/attempt").header("Authorization", bearer)).andExpect(status().isOk());
        when(attempts.claim(user.id(), NONCE, BROWSER)).thenReturn(true);
        mvc.perform(request(path).header("Authorization", bearer).cookie(browser("link")).content(LINK_BODY))
                .andExpect(status().isNoContent());
        verify(accounts).link(user, IDENTITY, "fixture-password", false);
    }

    @Test
    void mailboxContinuationIssuesStandardSessionOnlyAfterProof() throws Exception {
        var identity = new GoogleCredentials.Identity("third-party", "candidate@example.com", "Candidate", NONCE, false);
        when(credentials.verify("fixture-token")).thenReturn(Optional.of(identity));
        when(attempts.confirmMailbox(null, identity, BROWSER, "000042")).thenReturn(true, false);
        when(accounts.signIn(identity, true)).thenReturn(
                new RefreshSessions.Grant("fixture-jwt", "r".repeat(43), Duration.ofHours(24), 900, candidate()));
        String body = "{\"credential\":\"fixture-token\",\"code\":\"000042\"}";
        mvc.perform(request(GOOGLE).cookie(browser("login")).content(body)).andExpect(status().isOk());
        mvc.perform(request(GOOGLE).cookie(browser("login")).content(body)).andExpect(status().isUnauthorized());
        verify(accounts).signIn(identity, true);
    }

    @Test
    void enforcesPersistentQuotasAndRejectsMalformedRequestsAndStorageFailure() throws Exception {
        mvc.perform(request(GOOGLE).content("[]")).andExpect(status().isUnauthorized());
        mvc.perform(request(GOOGLE).content("{\"credential\":\"bad-token\"}")).andExpect(status().isUnauthorized());
        when(limits.allowIp(anyString())).thenReturn(false);
        mvc.perform(request(GOOGLE + "/attempt")).andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "3600"));
        verifyNoInteractions(attempts);
        when(limits.allowIp(anyString())).thenReturn(true);
        when(attempts.begin(null)).thenThrow(new org.springframework.dao.DataAccessResourceFailureException("private storage"));
        mvc.perform(request(GOOGLE + "/attempt")).andExpect(status().isServiceUnavailable())
                .andExpect(content().string(not(containsString("private storage"))));
        var identity = new GoogleCredentials.Identity("third-party", "candidate@example.com", "Candidate", NONCE, false);
        when(credentials.verify("fixture-token")).thenReturn(Optional.of(identity));
        when(attempts.claim(null, NONCE, BROWSER)).thenReturn(true);
        when(limits.allowEmail(AuthRateLimiter.Action.GOOGLE_MAILBOX, identity.email())).thenReturn(false);
        mvc.perform(request(GOOGLE).cookie(browser("login")).content(BODY)).andExpect(status().isUnauthorized());
        verify(attempts, never()).sendMailboxCode(any(), any(), any(), any());
    }

    @Test
    void permitsAdminLinkAttemptButRejectsDifferentMailboxAndAppliesPasswordRateLimit() throws Exception {
        var user = candidate();
        var session = UUID.randomUUID();
        String bearer = "Bearer " + jwt.issue(user.id(), session).getTokenValue();
        var admin = new AuthenticatedUser(user.id(), user.fullName(), user.email(), "ADMIN", true);
        when(sessions.currentUser(user.id(), session)).thenReturn(Optional.of(admin));
        when(attempts.begin(user.id())).thenReturn(new GoogleAttempts.Attempt(NONCE, BROWSER));
        mvc.perform(request(GOOGLE + "/link/attempt").header("Authorization", bearer))
                .andExpect(status().isOk());
        var other = new GoogleCredentials.Identity("other", "other@gmail.com", "Other", NONCE, true);
        when(credentials.verify("fixture-token")).thenReturn(Optional.of(other), Optional.of(IDENTITY));
        mvc.perform(request(GOOGLE + "/link").header("Authorization", bearer).cookie(browser("link")).content(LINK_BODY))
                .andExpect(status().isUnauthorized());
        when(limits.allowEmail(AuthRateLimiter.Action.GOOGLE_LINK, EMAIL)).thenReturn(false);
        mvc.perform(request(GOOGLE + "/link").header("Authorization", bearer).cookie(browser("link")).content(LINK_BODY))
                .andExpect(status().isUnauthorized());
        verify(attempts).begin(user.id());
        verifyNoMoreInteractions(attempts);
        verifyNoInteractions(accounts);
    }

    private MockHttpServletRequestBuilder request(String path) {
        return sameOrigin(path).cookie(csrf).header("X-CSRF-TOKEN", csrfHeader)
                .contentType("application/json");
    }

    @Test
    void mvcDebugLogsRedactGoogleCredentialAndPassword() throws Exception {
        var logger = (Logger) LoggerFactory.getLogger(
                "org.springframework.web.servlet.mvc.method.annotation.RequestResponseBodyMethodProcessor");
        var capture = new ListAppender<ILoggingEvent>();
        var previous = logger.getLevel();
        capture.start();
        logger.addAppender(capture);
        logger.setLevel(Level.DEBUG);
        try {
            var user = candidate();
            var session = UUID.randomUUID();
            when(sessions.currentUser(user.id(), session)).thenReturn(Optional.of(user));
            mvc.perform(request(GOOGLE + "/link")
                            .header("Authorization", "Bearer " + jwt.issue(user.id(), session).getTokenValue())
                            .cookie(browser("link")).content(LINK_BODY))
                    .andExpect(status().isUnauthorized());
            var messages = capture.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
            assertTrue(messages.stream().anyMatch(message -> message.contains("AuthRequestBody[redacted]")));
            assertFalse(messages.stream().anyMatch(message ->
                    message.contains("fixture-token") || message.contains("fixture-password")));
        } finally {
            logger.setLevel(previous);
            logger.detachAppender(capture);
            capture.stop();
        }
    }

    private static MockHttpServletRequestBuilder sameOrigin(String path) {
        return post(ORIGIN + ":443" + path).secure(true).header("Origin", ORIGIN);
    }

    private static Cookie browser(String purpose) {
        return new Cookie("__Host-gjn-google-" + purpose, BROWSER);
    }

    private static AuthenticatedUser candidate() {
        return new AuthenticatedUser(UUID.randomUUID(), "Candidate", EMAIL, "CANDIDATE", true);
    }

    @Configuration(proxyBeanMethods = false)
    @Import({TokenSecurityTest.Web.class, GoogleAuthController.class})
    static class Web {
        @Bean GoogleAttempts googleAttempts() { return mock(GoogleAttempts.class); }
        @Bean GoogleAccounts googleAccounts() { return mock(GoogleAccounts.class); }
        @Bean GoogleCredentials googleCredentials() { return mock(GoogleCredentials.class); }
    }
}
