package com.pdk.job.auth.config;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import java.util.concurrent.Executor;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.slf4j.LoggerFactory;

import com.pdk.job.auth.controller.TokenController;
import com.pdk.job.auth.controller.PasswordRecoveryController;
import com.pdk.job.auth.service.PasswordRecovery;
import com.pdk.job.auth.service.VerificationChallengeService;
import com.pdk.job.auth.dto.AuthenticatedUser;
import com.pdk.job.auth.service.AuthRateLimiter;
import com.pdk.job.auth.service.JwtTokens;
import com.pdk.job.auth.service.RefreshSessions;
import com.pdk.job.controller.ApiExceptionHandler;
import com.pdk.job.controller.JobPostController;
import com.pdk.job.controller.JobImportController;
import com.pdk.job.dto.JobImport;
import com.pdk.job.dto.PublicJob;
import com.pdk.job.service.JobPostService.JobIngestionService;
import com.pdk.job.controller.EmailController;
import com.pdk.job.profile.ProfileController;
import com.pdk.job.profile.ProfileStore;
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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
    @Autowired private JobIngestionService ingestion;
    @Autowired private EmailService email;
    @Autowired private PasswordRecovery recovery;
    @Autowired private VerificationChallengeService challenges;
    @Autowired private ProfileStore profiles;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        reset(sessions, limits, jobs, email, recovery, challenges, profiles);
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
        var now = approvedPublication(job);
        when(jobs.now()).thenReturn(now);
        when(jobs.discover(0, 50)).thenReturn(new JobPostService.Discovery(List.of(PublicJob.summary(job, now)), 1));
        when(jobs.publicDetail(job.getId())).thenAnswer(call -> PublicJob.detail(job, now));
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
        when(jobs.discover(0, 50)).thenReturn(new JobPostService.Discovery(List.of(), 0));
        mvc.perform(get("/api/job-posts")).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/job-posts/{id}", job.getId())).andExpect(status().isOk())
                .andExpect(header().string("X-Robots-Tag", "noindex, nofollow"))
                .andExpect(jsonPath("$.applicationAvailable").value(false));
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

    @Test
    void protectsAllAdminJobMutationsWithCurrentBearerAuthorization() throws Exception {
        String path = "/api/admin/job-posts/" + UUID.randomUUID();
        String candidate = credential("CANDIDATE");
        String admin = credential("ADMIN");
        String revoked = "Bearer " + jwt.issue(UUID.randomUUID(), UUID.randomUUID()).getTokenValue();
        for (var request : List.of(put(path), patch(path + "/status"), delete(path))) {
            mvc.perform(request).andExpect(status().isUnauthorized());
        }
        for (var request : List.of(put(path), patch(path + "/status"), delete(path))) {
            mvc.perform(request.header("Authorization", candidate)).andExpect(status().isForbidden());
        }
        for (var request : List.of(put(path), patch(path + "/status"), delete(path))) {
            mvc.perform(request.header("Authorization", revoked)).andExpect(status().isUnauthorized());
        }
        verifyNoInteractions(jobs);
        mvc.perform(delete(path).header("Authorization", admin)).andExpect(status().isPreconditionRequired());
        mvc.perform(post(path).header("Authorization", admin)).andExpect(status().isForbidden());
        mvc.perform(put(path + "/status").header("Authorization", admin)).andExpect(status().isForbidden());
    }

    private String credential(String role) {
        var user = new AuthenticatedUser(UUID.randomUUID(), "Fictional Candidate", EMAIL, role, true);
        return credential(user);
    }

    private String credential(AuthenticatedUser user) {
        var session = UUID.randomUUID();
        when(sessions.currentUser(user.id(), session)).thenReturn(Optional.of(user));
        return "Bearer " + jwt.issue(user.id(), session).getTokenValue();
    }

    @Test
    void profileRequiresTheCurrentVerifiedCandidateSession() throws Exception {
        var path = ProfileController.PATH;
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(put(path).contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
        var user = account();
        var inactive = "Bearer " + jwt.issue(user.id(), UUID.randomUUID()).getTokenValue();
        mvc.perform(get(path).header("Authorization", inactive)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).header("Authorization", credential("ADMIN"))).andExpect(status().isForbidden());
        mvc.perform(get(path).header("Authorization", credential(
                new AuthenticatedUser(user.id(), user.fullName(), user.email(), user.role(), false))))
                .andExpect(status().isForbidden());
        verifyNoInteractions(profiles);
    }

    @Test
    void profileEmptyCreateReplaceAndConflictUseTheAuthenticatedOwner() throws Exception {
        var path = ProfileController.PATH;
        var user = account();
        var auth = credential(user);
        var id = UUID.randomUUID();
        var firstTag = "\"profile-" + id + "-0\"";
        var time = java.time.OffsetDateTime.parse("2026-01-01T00:00:00Z");
        when(profiles.create(eq(user.id()), any()))
                .thenAnswer(call -> Optional.of(new ProfileStore.Saved(id, time, time, 0, call.getArgument(1))))
                .thenReturn(Optional.empty());
        when(profiles.replace(eq(user.id()), eq(id), eq(0L), any()))
                .thenAnswer(call -> Optional.of(new ProfileStore.Saved(id, time, time, 1, call.getArgument(3))))
                .thenReturn(Optional.empty());
        mvc.perform(get(path).header("Authorization", auth)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("ETag", "\"profile-empty\""))
                .andExpect(jsonPath("$.userId").value(user.id().toString()))
                .andExpect(jsonPath("$.email").value(EMAIL))
                .andExpect(jsonPath("$.profileId").isEmpty())
                .andExpect(jsonPath("$.completionPercentage").value(20))
                .andExpect(jsonPath("$.missingRequiredFields").value(contains("phone", "resume")));
        verify(profiles).find(user.id());
        verifyNoMoreInteractions(profiles);

        mvc.perform(put(path).header("Authorization", auth).contentType("application/json").content("{}"))
                .andExpect(status().isPreconditionRequired());
        mvc.perform(profilePut(auth, "\"profile-empty\"", """
                        {"phone":"+91 (555) 123-4567","experienceLevel":"FRESHER","totalExperienceMonths":0,
                         "skills":[" Java ","JAVA","SQL"],"certifications":[" Sample ","sample"]}
                        """))
                .andExpect(status().isOk()).andExpect(header().string("ETag", firstTag))
                .andExpect(jsonPath("$.profile.phone").value("+915551234567"))
                .andExpect(jsonPath("$.profile.skills").value(contains("Java", "SQL")))
                .andExpect(jsonPath("$.profile.certifications").value(hasSize(1)))
                .andExpect(jsonPath("$.profile.certifications[0]").value("Sample"))
                .andExpect(jsonPath("$.completionPercentage").value(60))
                .andExpect(jsonPath("$.profileReady").value(true))
                .andExpect(jsonPath("$.applicationReady").value(false));
        mvc.perform(profilePut(auth, "\"profile-empty\"", "{}")).andExpect(status().isPreconditionFailed());
        mvc.perform(profilePut(auth, firstTag, "{}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.profile.phone").isEmpty())
                .andExpect(jsonPath("$.profile.skills").isEmpty())
                .andExpect(jsonPath("$.profile.certifications").isEmpty());
        mvc.perform(profilePut(auth, firstTag, "{}")).andExpect(status().isPreconditionFailed());
        mvc.perform(profilePut(credential("CANDIDATE"), firstTag, "{}")).andExpect(status().isPreconditionFailed());
    }

    @Test
    void profileRejectsInvalidValuesUnknownFieldsAndOversizedRequests() throws Exception {
        var auth = credential("CANDIDATE");
        var empty = "\"profile-empty\"";
        for (String body : List.of("{\"userId\":\"someone-else\"}", "{\"email\":null}",
                "{\"skills\":[],\"skills\":[]}", "{} {}", "{\"role\":\"ADMIN\"}")) {
            mvc.perform(profilePut(auth, empty, body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid_request"));
        }
        var body = """
                {"phone":"5554567890","graduationYear":1850,"experienceLevel":"FRESHER","totalExperienceMonths":1,
                 "linkedin":"https://linkedin.com.example/test","github":"https://user@github.com/test",
                 "portfolio":"javascript:alert(1)","skills":[%s],"experienceSummary":"%s"}
                """.formatted(String.join(",", java.util.Collections.nCopies(31, "\"Java\"")), "x".repeat(501));
        mvc.perform(profilePut(auth, empty, body))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.code").value("invalid_fields"))
                .andExpect(jsonPath("$.errors[*].field").value(containsInAnyOrder("phone", "graduationYear",
                        "totalExperienceMonths", "linkedin", "github", "portfolio", "skills", "experienceSummary")));
        mvc.perform(profilePut(auth, empty, " ".repeat(128 * 1024 + 1))).andExpect(status().is(413));
        verifyNoInteractions(profiles);
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder profilePut(
            String auth, String tag, String body) {
        return put(ProfileController.PATH).header("Authorization", auth).header("If-Match", tag)
                .contentType("application/json").content(body);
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
    void inactiveHrAndUnsupportedRolesCannotUseBearerRoutes() throws Exception {
        for (String role : List.of("HR", "SUPER_ADMIN")) {
            String bearer = credential(role);
            for (String path : List.of("/api/auth/me", "/api/admin/job-posts", ProfileController.PATH)) {
                mvc.perform(get(path).header("Authorization", bearer)).andExpect(status().isUnauthorized());
            }
        }
        String candidate = credential("CANDIDATE");
        mvc.perform(get("/api/hr/jobs").header("Authorization", candidate)).andExpect(status().isUnauthorized());
        var csrf = csrf();
        mvc.perform(patch("/api/auth/me").secure(true).cookie(csrf.cookie()).header("X-CSRF-TOKEN", csrf.header())
                        .header("Authorization", candidate).contentType("application/json").content("{\"role\":\"ADMIN\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("forbidden"));
        verifyNoInteractions(jobs, profiles);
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

    @Test
    void recoveryRequiresCsrfAndRejectsCrossOriginRequests() throws Exception {
        String[] endpoints = {"forgot-password", "resend-reset-otp", "verify-reset-otp", "reset-password"};
        for (String endpoint : endpoints) {
            mvc.perform(post("/api/auth/" + endpoint).secure(true))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("csrf_invalid"));
            mvc.perform(options("/api/auth/" + endpoint).secure(true).header("Origin", "https://other.example")
                            .header("Access-Control-Request-Method", "POST"))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(recovery);
    }

    @Test
    void startsRecoveryWithoutDisclosingEligibilityAndKeepsBrowserBindingOnResend() throws Exception {
        var csrf = csrf();
        String browserSecret = "c".repeat(43);
        when(challenges.newRegistrationSecret()).thenReturn(browserSecret);
        var first = mvc.perform(recoveryPost("forgot-password", csrf,
                        "{\"email\":\" Candidate@EXAMPLE.COM \"}"))
                .andExpect(status().isAccepted()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(cookie().httpOnly("__Host-gjn-reset-browser", true))
                .andExpect(cookie().secure("__Host-gjn-reset-browser", true)).andReturn().getResponse();
        Cookie browser = first.getCookie("__Host-gjn-reset-browser");
        mvc.perform(recoveryPost("resend-reset-otp", csrf, "{\"email\":\"candidate@example.com\"}")
                        .cookie(browser)).andExpect(status().isAccepted())
                .andExpect(content().string(first.getContentAsString()))
                .andExpect(cookie().value("__Host-gjn-reset-browser", browserSecret));
        when(limits.allowEmail(AuthRateLimiter.Action.RESET_DELIVERY, "unknown@example.com")).thenReturn(false);
        mvc.perform(recoveryPost("forgot-password", csrf, "{\"email\":\"unknown@example.com\"}"))
                .andExpect(status().isAccepted()).andExpect(content().string(first.getContentAsString()));
        verify(recovery).request(EMAIL, browserSecret, false);
        verify(recovery).request(EMAIL, browserSecret, true);
        verifyNoMoreInteractions(recovery);
    }

    @Test
    void verificationAndResetUseDedicatedCookiesWithoutStartingASession() throws Exception {
        var csrf = csrf();
        var browser = new Cookie("__Host-gjn-reset-browser", "c".repeat(43));
        var grant = new Cookie("__Secure-gjn-reset-authorization", "d".repeat(43));
        when(recovery.verify(EMAIL, browser.getValue(), "000042"))
                .thenReturn(Optional.of(new PasswordRecovery.Authorization(grant.getValue(), Duration.ofMinutes(5))));
        String verifyBody = "{\"email\":\"candidate@example.com\",\"otp\":\"000042\"}";
        mvc.perform(recoveryPost("verify-reset-otp", csrf, verifyBody))
                .andExpect(status().isUnauthorized());
        mvc.perform(recoveryPost("verify-reset-otp", csrf, verifyBody).cookie(browser))
                .andExpect(status().isOk()).andExpect(jsonPath("$.accessToken").doesNotExist())
                .andExpect(cookie().value(grant.getName(), grant.getValue()))
                .andExpect(cookie().httpOnly(grant.getName(), true))
                .andExpect(cookie().secure(grant.getName(), true))
                .andExpect(cookie().maxAge(grant.getName(), 300))
                .andExpect(cookie().path(grant.getName(), "/api/auth/reset-password"))
                .andExpect(header().string("Set-Cookie", containsString("SameSite=Strict")))
                .andExpect(content().string(not(containsString(grant.getValue()))));

        String password = "Fictional New Password";
        String resetBody = "{\"newPassword\":\"" + password + "\"}";
        mvc.perform(recoveryPost("reset-password", csrf, resetBody).cookie(browser))
                .andExpect(status().isUnauthorized());
        mvc.perform(recoveryPost("reset-password", csrf, "{\"newPassword\":\"short\"}").cookie(browser, grant))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid_password"));
        when(recovery.reset(browser.getValue(), grant.getValue(), password)).thenReturn(
                PasswordRecovery.Result.REUSED_PASSWORD, PasswordRecovery.Result.SUCCESS, PasswordRecovery.Result.INVALID);
        mvc.perform(recoveryPost("reset-password", csrf, resetBody).cookie(browser, grant))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("password_reused"));
        mvc.perform(recoveryPost("reset-password", csrf, resetBody).cookie(browser, grant))
                .andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Password reset complete. Sign in again."))
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andExpect(cookie().maxAge(browser.getName(), 0)).andExpect(cookie().maxAge(grant.getName(), 0));
        mvc.perform(recoveryPost("reset-password", csrf, resetBody).cookie(browser, grant))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(sessions);
    }

    @Test
    void rejectsMalformedRecoveryRequestsAndKeepsThrottledRequestsGeneric() throws Exception {
        var csrf = csrf();
        var browser = new Cookie("__Host-gjn-reset-browser", "x".repeat(43));
        var wrongBrowser = new Cookie(browser.getName(), "short");
        String address = "{\"email\":\"candidate@example.com\"}";
        String proof = "{\"email\":\"candidate@example.com\",\"otp\":\"000042\"}";
        mvc.perform(recoveryPost("forgot-password", csrf, "[]"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid_request"));
        mvc.perform(recoveryPost("forgot-password", csrf, "{\"email\":\"candidate@example.com\",\"role\":\"ADMIN\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid_request"));
        mvc.perform(recoveryPost("verify-reset-otp", csrf, "{\"email\":\"candidate@example.com\",\"otp\":123456}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid_otp"));
        mvc.perform(recoveryPost("resend-reset-otp", csrf, address).cookie(wrongBrowser))
                .andExpect(status().isAccepted()).andExpect(header().doesNotExist("Set-Cookie"));
        when(limits.allowEmail(AuthRateLimiter.Action.RESET_VERIFY, EMAIL)).thenReturn(false);
        mvc.perform(recoveryPost("verify-reset-otp", csrf, proof).cookie(browser))
                .andExpect(status().isUnauthorized());
        when(limits.allowIp(anyString())).thenReturn(false);
        mvc.perform(recoveryPost("forgot-password", csrf, address).cookie(browser))
                .andExpect(status().isAccepted()).andExpect(cookie().value(browser.getName(), browser.getValue()));
        mvc.perform(recoveryPost("verify-reset-otp", csrf, proof).cookie(browser))
                .andExpect(status().isUnauthorized());
        mvc.perform(recoveryPost("reset-password", csrf, "{\"newPassword\":\"Fictional New Password\"}").cookie(browser))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(recovery);
    }

    @Test
    void recoveryWorkerFailureKeepsResponseGenericWhileProofStorageFailureIsSanitized() throws Exception {
        var csrf = csrf();
        var browser = new Cookie("__Host-gjn-reset-browser", "x".repeat(43));
        doThrow(new IllegalStateException("private failure")).when(recovery).request(EMAIL, browser.getValue(), false);
        mvc.perform(recoveryPost("forgot-password", csrf, "{\"email\":\"candidate@example.com\"}").cookie(browser))
                .andExpect(status().isAccepted()).andExpect(content().string(not(containsString("private failure"))));
        when(recovery.verify(EMAIL, browser.getValue(), "000042")).thenThrow(new IllegalStateException("private failure"));
        mvc.perform(recoveryPost("verify-reset-otp", csrf,
                        "{\"email\":\"candidate@example.com\",\"otp\":\"000042\"}").cookie(browser))
                .andExpect(status().isServiceUnavailable()).andExpect(content().string(not(containsString("private failure"))));
    }

    @Test
    void mvcDebugLogsRedactRecoveryCredentials() throws Exception {
        var logger = (Logger) LoggerFactory.getLogger(
                "org.springframework.web.servlet.mvc.method.annotation.RequestResponseBodyMethodProcessor");
        var previous = logger.getLevel();
        var capture = new ListAppender<ILoggingEvent>();
        capture.start();
        logger.addAppender(capture);
        logger.setLevel(Level.DEBUG);
        try {
            var csrf = csrf();
            mvc.perform(recoveryPost("verify-reset-otp", csrf,
                            "{\"email\":\"candidate@example.com\",\"otp\":\"023584\"}"))
                    .andExpect(status().isUnauthorized());
            mvc.perform(recoveryPost("reset-password", csrf,
                            "{\"newPassword\":\"Fictional debug-test password\"}"))
                    .andExpect(status().isUnauthorized());
            var messages = capture.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
            assertTrue(messages.stream().anyMatch(line -> line.contains("AuthRequestBody[redacted]")));
            assertFalse(messages.stream().anyMatch(line -> line.contains("023584") || line.contains("debug-test")));
        } finally {
            logger.detachAppender(capture);
            logger.setLevel(previous);
            capture.stop();
        }
    }

    @Test
    void importAndReviewRequireCurrentAdministratorAuthorization() throws Exception {
        String root = "/api/admin/job-posts";
        String contentPath = root + "/" + UUID.randomUUID() + "/public-content";
        String candidate = credential("CANDIDATE");
        String inactive = "Bearer " + jwt.issue(UUID.randomUUID(), UUID.randomUUID()).getTokenValue();
        for (var request : List.of(post(root + "/import/preview"), post(root + "/import"), put(contentPath))) {
            mvc.perform(request.contentType("application/json")).andExpect(status().isUnauthorized());
            mvc.perform(request.header("Authorization", candidate)).andExpect(status().isForbidden());
        }
        for (var request : List.of(post(root + "/import/preview"), post(root + "/import"), put(contentPath))) {
            mvc.perform(request.contentType("application/json").header("Authorization", inactive))
                    .andExpect(status().isUnauthorized());
        }
        verifyNoInteractions(ingestion, jobs);
    }

    @Test
    void importRejectsMalformedAndOversizedBodiesAndUsesNoStore() throws Exception {
        String root = "/api/admin/job-posts/import";
        String admin = credential("ADMIN");
        for (String input : List.of("", "null", "[]", "{}", "{\"jobs\":null}", "{\"jobs\":{}}",
                "{\"jobs\":[", "{\"jobs\":[]}{}", "{\"jobs\":[],\"jobs\":[]}", "{\"jobs\":[],\"id\":1}")) {
            mvc.perform(post(root + "/preview").header("Authorization", admin)
                    .contentType("application/json").content(input)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("invalid_import_request"));
        }
        mvc.perform(post(root).header("Authorization", admin).contentType("application/json")
                .content(" ".repeat(2 * 1024 * 1024 + 1))).andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.code").value("import_too_large"));
        verifyNoInteractions(ingestion);
        var summary = new JobImport.Summary(1, 1, 0, 0, 0, 0, 0);
        when(ingestion.process(any(), eq(true))).thenReturn(new JobImport.Response(summary,
                List.of(new JobImport.Row(1, JobImport.Outcome.READY))));
        mvc.perform(post(root + "/preview").header("Authorization", admin).contentType("application/json")
                .content("{\"jobs\":[{\"jobTitle\":\"Engineer\",\"companyName\":\"Example Labs\"}]}"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.summary.ready").value(1))
                .andExpect(jsonPath("$.results[0].outcome").value("READY"))
                .andExpect(jsonPath("$.results[0].jobId").doesNotExist());
    }

    @Test
    void importCapsTheStreamWhenContentLengthIsUnknown() throws Exception {
        var request = mock(jakarta.servlet.http.HttpServletRequest.class);
        when(request.getContentLengthLong()).thenReturn(-1L);
        byte[] oversized = new byte[2 * 1024 * 1024 + 1];
        var stream = new org.springframework.mock.web.DelegatingServletInputStream(
                new java.io.ByteArrayInputStream(oversized));
        when(request.getInputStream()).thenReturn(stream);
        var controller = new JobImportController(ingestion, JsonMapper.builder().build());
        var problem = assertThrows(com.pdk.job.controller.ApiFailure.class, () -> controller.execute(request));
        assertEquals(413, problem.status());
        assertEquals("import_too_large", problem.code());
        verifyNoInteractions(ingestion);
    }

    @Test
    void reviewUsesVersionAndOnlyPublicDetailIncludesApprovedContent() throws Exception {
        var job = new JobPost();
        job.setId(UUID.randomUUID());
        job.setVersion(2);
        job.setStatus("DRAFT");
        job.setJobTitle("Engineer");
        job.setCompanyName("Example Labs");
        job.setJobDescription("private@example.com");
        job.setPublicJobDescription("Build Spring services.");
        job.setPublicApplicationInstructions("Submit a resume through the portal.");
        job.setPublicApplicationUrl("https://careers.example.com/jobs/engineer");
        when(jobs.getJobPostById(job.getId())).thenReturn(job);
        when(jobs.publicDetail(job.getId())).thenThrow(
                new com.pdk.job.controller.ApiFailure(404, "job_not_found", "Job unavailable."));
        when(jobs.reviewPublicContent(eq(job.getId()), eq(1L), any())).thenReturn(job);
        String path = "/api/admin/job-posts/" + job.getId() + "/public-content";
        String admin = credential("ADMIN");
        String body = """
                {"publicJobDescription":"Build Spring services.",
                 "publicApplicationInstructions":"Submit a resume through the portal."}
                """;
        mvc.perform(put(path).header("Authorization", admin).contentType("application/json").content(body))
                .andExpect(status().isPreconditionRequired());
        mvc.perform(put(path).header("Authorization", admin).header("If-Match", "\"1\"")
                .contentType("application/json").content(body.replace("{", "{\"approvedBy\":\"fake\",")))
                .andExpect(status().isBadRequest());
        mvc.perform(put(path).header("Authorization", admin).header("If-Match", "\"1\"")
                .contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(header().string("ETag", "\"2\""))
                .andExpect(jsonPath("$.publicJobDescription").value("Build Spring services."));
        mvc.perform(get("/api/job-posts/{id}", job.getId())).andExpect(status().isNotFound());
        job.setStatus("ACTIVE");
        var now = approvedPublication(job);
        doReturn(PublicJob.detail(job, now)).when(jobs).publicDetail(job.getId());
        when(jobs.discover(0, 50)).thenReturn(new JobPostService.Discovery(List.of(PublicJob.summary(job, now)), 1));
        mvc.perform(get("/api/job-posts/{id}", job.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.publicApplicationUrl").value(job.getPublicApplicationUrl()))
                .andExpect(jsonPath("$.jobDescription").doesNotExist());
        mvc.perform(get("/api/job-posts")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].publicJobDescription").doesNotExist());
    }

    private static java.time.Instant approvedPublication(JobPost job) {
        var published = java.time.Instant.parse("2026-11-01T12:00:00Z");
        job.setPublishedAt(published);
        job.setPublicVisibleAt(published.plus(java.time.Duration.ofHours(72)));
        job.setPublicJobDescription("Build Spring services.");
        job.setPublicApplicationInstructions("Submit a resume.");
        return job.getPublicVisibleAt();
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder recoveryPost(
            String path, Bootstrap csrf, String body) {
        return post("/api/auth/" + path).secure(true).contentType("application/json").content(body)
                .cookie(csrf.cookie()).header("X-CSRF-TOKEN", csrf.header());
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
    @Import({ApiSecurityConfig.class, TokenController.class, PasswordRecoveryController.class, ApiExceptionHandler.class,
            JobPostController.class, JobImportController.class, EmailController.class, ProfileController.class})
    static class Web {
        @Bean RefreshSessions refreshSessions() { return mock(RefreshSessions.class); }
        @Bean PasswordRecovery passwordRecovery() { return mock(PasswordRecovery.class); }
        @Bean VerificationChallengeService verificationChallengeService() { return mock(VerificationChallengeService.class); }
        @Bean Executor passwordRecoveryExecutor() { return Runnable::run; }
        @Bean AuthRateLimiter authRateLimiter() { return mock(AuthRateLimiter.class); }
        @Bean JobIngestionService ingestion() { return mock(JobIngestionService.class); }
        @Bean JsonMapper jsonMapper() { return JsonMapper.builder().build(); }
        @Bean JobPostService jobPostService() { return mock(JobPostService.class); }
        @Bean EmailService emailService() { return mock(EmailService.class); }
        @Bean ProfileStore profileStore() { return mock(ProfileStore.class); }
        @Bean JwtTokens jwtTokens() {
            var clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
            return new JwtTokens(clock, Base64.getEncoder().encodeToString(new byte[32]), "",
                    "https://issuer.example", "api", Duration.ofMinutes(15));
        }
    }
}
