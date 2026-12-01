package com.pdk.job.auth.config;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.pdk.job.auth.controller.TokenController;
import com.pdk.job.auth.dto.AuthenticatedUser;
import com.pdk.job.auth.service.AuthRateLimiter;
import com.pdk.job.auth.service.JwtTokens;
import com.pdk.job.auth.service.RefreshSessions;
import com.pdk.job.controller.ApiExceptionHandler;
import com.pdk.job.controller.JobPostController;
import com.pdk.job.controller.EmailController;
import com.pdk.job.entity.JobPost;
import com.pdk.job.service.JobPostService.JobPostService;
import com.pdk.job.service.EmailService.EmailService;
import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import tools.jackson.databind.json.JsonMapper;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringJUnitWebConfig(TokenSecurityTest.Web.class)
@ActiveProfiles("development")
@TestPropertySource(properties = {"gjn.auth.registration-enabled=true", "gjn.auth.jwt-enabled=true"})
class TokenSecurityTest {
    private static final String EMAIL = "candidate@example.com";
    private static final String PASSWORD = "Fictional Password";
    private static final String LOGIN = "{\"email\":\"Candidate@EXAMPLE.COM\",\"password\":\"Fictional Password\"}";
    private static final Cookie REFRESH = new Cookie("__Host-gjn-refresh", "a".repeat(43));
    @Autowired private WebApplicationContext context;
    @Autowired private RefreshSessions sessions;
    @Autowired private AuthRateLimiter limits;
    @Autowired private JwtTokens jwt;
    @Autowired private JobPostService jobs;
    @Autowired private EmailService email;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        reset(sessions, limits, jobs, email);
        when(limits.allowIp(anyString())).thenReturn(true);
        when(limits.allowEmail(any(), anyString())).thenReturn(true);
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
    }

    @Test
    void publicJobsAreAnonymousAndAdminRecordsPreservePrivateFields() throws Exception {
        var job = new JobPost();
        job.setId(UUID.randomUUID());
        job.setStatus("ACTIVE");
        job.setJobTitle("Engineer");
        job.setHrEmail("recruiter@example.com");
        job.setAdditionalContacts("private");
        job.setOriginalPostText("raw private text");
        job.setJobDescription("Contact recruiter@example.com or +1 555 123 4567");
        when(jobs.getAllJobPosts()).thenReturn(List.of(job));
        when(jobs.getJobPostById(job.getId())).thenReturn(job);
        mvc.perform(get("/api/job-posts")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].jobTitle").value("Engineer"))
                .andExpect(jsonPath("$[0].hrEmail").doesNotExist())
                .andExpect(jsonPath("$[0].additionalContacts").doesNotExist());
        mvc.perform(get("/api/job-posts/{id}", job.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.originalPostText").doesNotExist())
                .andExpect(jsonPath("$.jobDescription").doesNotExist());
        String admin = credential("ADMIN");
        mvc.perform(get("/api/admin/job-posts").header("Authorization", admin)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store")).andExpect(jsonPath("$[0].hrEmail").value("recruiter@example.com"));
        mvc.perform(get("/api/admin/job-posts/{id}", job.getId()).header("Authorization", admin)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store")).andExpect(jsonPath("$.additionalContacts").value("private"));
        job.setStatus("CLOSED");
        mvc.perform(get("/api/job-posts")).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/job-posts/{id}", job.getId())).andExpect(status().isNotFound());
    }

    @Test
    void enforcesBearerAndCurrentRolesBeforeCallingEndpoints() throws Exception {
        String candidate = credential("CANDIDATE");
        String admin = credential("ADMIN");
        String detail = "/api/admin/job-posts/" + UUID.randomUUID();
        mvc.perform(get("/api/admin/job-posts")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/job-posts").header("Authorization", "Bearer invalid")).andExpect(status().isUnauthorized());
        mvc.perform(get(detail).header("Authorization", candidate)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("forbidden"));
        mvc.perform(get("/api/admin/job-posts").header("Authorization", candidate)).andExpect(status().isForbidden());
        mvc.perform(post("/api/job-posts")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/job-posts").header("Authorization", candidate)).andExpect(status().isForbidden());
        mvc.perform(post("/email/send")).andExpect(status().isUnauthorized());
        mvc.perform(post("/email/send").header("Authorization", admin)).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/promote-admin").header("Authorization", admin)).andExpect(status().isUnauthorized());
        verifyNoInteractions(jobs, email);
        when(jobs.createJobPost(any())).thenReturn(new JobPost());
        mvc.perform(post("/api/job-posts").header("Authorization", admin).contentType("application/json")
                .content("{\"jobTitle\":\"Engineer\",\"companyName\":\"Example Labs\"}")).andExpect(status().isCreated());
    }

    @Test
    void candidateApplicationUsesServerIdentityAndRevokedSessionCannotAccessAdmin() throws Exception {
        String candidate = credential("CANDIDATE");
        var application = new org.springframework.mock.web.MockPart("application",
                """
                {"jobId":"00000000-0000-4000-8000-000000000001","candidateName":"Other Name",
                 "candidateEmail":"candidate@example.com","phone":"+919000000000","replySharingConsent":true}
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        application.getHeaders().setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        when(email.sendApplicationEmail(any(), any())).thenReturn("sent");
        var resume = new org.springframework.mock.web.MockPart("resume", "fixture.pdf", new byte[1]);
        resume.getHeaders().setContentType(org.springframework.http.MediaType.APPLICATION_PDF);
        mvc.perform(multipart("/email/send").part(application, resume)
                .header("Authorization", candidate)).andExpect(status().isOk());
        verify(email).sendApplicationEmail(argThat(dto -> "Fictional Candidate".equals(dto.getCandidateName())
                && EMAIL.equals(dto.getCandidateEmail())), any());
        var id = UUID.randomUUID();
        var sid = UUID.randomUUID();
        mvc.perform(get("/api/admin/job-posts").header("Authorization", "Bearer " + jwt.issue(id, sid).getTokenValue()))
                .andExpect(status().isUnauthorized());
    }

    private String credential(String role) {
        var user = new AuthenticatedUser(UUID.randomUUID(), "Fictional Candidate", EMAIL, role, true);
        var session = UUID.randomUUID();
        when(sessions.currentUser(user.id(), session)).thenReturn(Optional.of(user));
        return "Bearer " + jwt.issue(user.id(), session).getTokenValue();
    }

    @Test
    void signedRoleClaimCannotOverrideCurrentCandidateRoleAndExpiredTokenIsRejected() throws Exception {
        var user = account();
        var sid = UUID.randomUUID();
        when(sessions.currentUser(user.id(), sid)).thenReturn(Optional.of(user));
        var live = jwt.issue(user.id(), sid);
        var key = new javax.crypto.spec.SecretKeySpec(new byte[32], "HmacSHA256");
        var encoder = org.springframework.security.oauth2.jwt.NimbusJwtEncoder.withSecretKey(key).build();
        var claims = org.springframework.security.oauth2.jwt.JwtClaimsSet.builder()
                .claims(values -> values.putAll(live.getClaims())).claim("role", "ADMIN").build();
        var headers = org.springframework.security.oauth2.jwt.JwsHeader.with(
                org.springframework.security.oauth2.jose.jws.MacAlgorithm.HS256).build();
        var parameters = org.springframework.security.oauth2.jwt.JwtEncoderParameters.from(headers, claims);
        mvc.perform(get("/api/admin/job-posts").header("Authorization", "Bearer " + encoder.encode(parameters).getTokenValue()))
                .andExpect(status().isForbidden());
        var expired = claims.getIssuedAt().minusSeconds(1);
        var expiredClaims = org.springframework.security.oauth2.jwt.JwtClaimsSet.builder()
                .claims(values -> values.putAll(claims.getClaims())).issuedAt(expired.minusSeconds(10))
                .expiresAt(expired).build();
        mvc.perform(get("/api/admin/job-posts").header("Authorization", "Bearer " + encoder.encode(
                        org.springframework.security.oauth2.jwt.JwtEncoderParameters.from(headers, expiredClaims)).getTokenValue()))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(jobs);
    }

    @Test
    void googleRoutesAreDisabledByDefault() throws Exception {
        var csrf = csrf();
        for (String suffix : List.of("", "/attempt", "/link", "/link/attempt")) {
            mvc.perform(post("/api/auth/google" + suffix).secure(true).cookie(csrf.cookie())
                    .header("X-CSRF-TOKEN", csrf.header())).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void loginUsesCsrfAndReturnsNoRefreshSecretInJson() throws Exception {
        var csrf = csrf();
        var user = account();
        when(sessions.login(EMAIL, PASSWORD)).thenReturn(Optional.of(grant(user)));
        mvc.perform(post("/api/auth/login").secure(true).header("X-CSRF-TOKEN", csrf.header()).cookie(csrf.cookie())
                        .contentType("application/json").content(LOGIN))
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.email").value(EMAIL))
                .andExpect(jsonPath("$.tokenType").value("Bearer")).andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(jsonPath("$.accessToken").value("access-placeholder"))
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andExpect(header().stringValues("Set-Cookie", hasItem(allOf(containsString("__Host-gjn-refresh="),
                        containsString("Path=/"), containsString("Secure"), containsString("HttpOnly"),
                        containsString("SameSite=Strict")))))
                .andExpect(result -> assertNull(result.getRequest().getSession(false)));
        verify(sessions).login(EMAIL, PASSWORD);
    }

    @Test
    void rejectsMissingCsrfAndCrossOriginRequests() throws Exception {
        mvc.perform(post("/api/auth/refresh").secure(true).cookie(REFRESH)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("csrf_invalid"));
        mvc.perform(options("/api/auth/login").secure(true).header("Origin", "https://other.example")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden()).andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
        verifyNoInteractions(sessions);
    }

    @Test
    void loginThrottlingAndBadCredentialsAreControlled() throws Exception {
        var csrf = csrf();
        when(sessions.login(EMAIL, PASSWORD)).thenReturn(Optional.empty());
        var request = post("/api/auth/login").secure(true).header("X-CSRF-TOKEN", csrf.header()).cookie(csrf.cookie())
                .contentType("application/json").content(LOGIN);
        mvc.perform(request).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("invalid_credentials"));
        when(limits.allowEmail(AuthRateLimiter.Action.LOGIN, EMAIL)).thenReturn(false);
        mvc.perform(request).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("invalid_credentials"));
        when(limits.allowIp(anyString())).thenReturn(false);
        mvc.perform(request).andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After", "3600"));
        verify(sessions).login(EMAIL, PASSWORD);
    }

    @Test
    void refreshRotatesCookieAndLogoutClearsIt() throws Exception {
        var csrf = csrf();
        when(sessions.refresh(REFRESH.getValue())).thenReturn(Optional.of(grant(account())), Optional.empty());
        var request = post("/api/auth/refresh").secure(true).header("X-CSRF-TOKEN", csrf.header()).cookie(csrf.cookie(), REFRESH);
        mvc.perform(request).andExpect(status().isOk()).andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andExpect(header().string("Set-Cookie", containsString("b".repeat(43))));
        mvc.perform(request).andExpect(status().isUnauthorized())
                .andExpect(header().string("Set-Cookie", containsString("Max-Age=0")));
        mvc.perform(post("/api/auth/logout").secure(true).header("X-CSRF-TOKEN", csrf.header()).cookie(csrf.cookie(), REFRESH))
                .andExpect(status().isNoContent())
                .andExpect(header().stringValues("Set-Cookie", hasItem(allOf(containsString("__Host-gjn-refresh="),
                        containsString("Max-Age=0")))));
        verify(sessions).logout(REFRESH.getValue());
    }

    @Test
    void meConsultsLiveSessionForEveryValidBearerToken() throws Exception {
        var user = account();
        UUID session = UUID.randomUUID();
        String token = jwt.issue(user.id(), session).getTokenValue();
        when(sessions.currentUser(user.id(), session)).thenReturn(Optional.of(user), Optional.empty());
        mvc.perform(get("/api/auth/me").secure(true).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.emailVerified").value(true));
        mvc.perform(get("/api/auth/me").secure(true).header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("authentication_required"));
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        verify(sessions, times(2)).currentUser(user.id(), session);
    }

    @Test
    void protectedRequestsFailClosedWhenStateLookupIsUnavailable() throws Exception {
        var user = account();
        UUID session = UUID.randomUUID();
        String token = jwt.issue(user.id(), session).getTokenValue();
        when(sessions.currentUser(user.id(), session))
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("private storage details"));
        mvc.perform(get("/api/auth/me").secure(true).header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("authentication_required"))
                .andExpect(content().string(not(containsString("private storage details"))));
    }

    private Bootstrap csrf() throws Exception {
        var result = mvc.perform(get("/api/auth/csrf").secure(true)).andExpect(status().isOk())
                .andExpect(jsonPath("$.headerName").value("X-CSRF-TOKEN")).andReturn().getResponse();
        return new Bootstrap(result.getCookie("__Host-gjn-csrf"),
                JsonMapper.builder().build().readTree(result.getContentAsString()).get("token").stringValue());
    }

    private static AuthenticatedUser account() {
        return new AuthenticatedUser(UUID.randomUUID(), "Fictional Candidate", EMAIL, "CANDIDATE", true);
    }

    private static RefreshSessions.Grant grant(AuthenticatedUser user) {
        return new RefreshSessions.Grant("access-placeholder", "b".repeat(43), Duration.ofHours(24), 900, user);
    }

    private record Bootstrap(Cookie cookie, String header) {
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebMvc
    @Import({ApiSecurityConfig.class, TokenController.class, ApiExceptionHandler.class, JobPostController.class, EmailController.class})
    static class Web {
        @Bean RefreshSessions refreshSessions() { return mock(RefreshSessions.class); }
        @Bean AuthRateLimiter authRateLimiter() { return mock(AuthRateLimiter.class); }
        @Bean JobPostService jobPostService() { return mock(JobPostService.class); }
        @Bean EmailService emailService() { return mock(EmailService.class); }
        @Bean JwtTokens jwtTokens() {
            var clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
            return new JwtTokens(clock, Base64.getEncoder().encodeToString(new byte[32]), "",
                    "https://issuer.example", "api", Duration.ofMinutes(15));
        }
    }
}
