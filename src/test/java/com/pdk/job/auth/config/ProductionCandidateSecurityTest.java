package com.pdk.job.auth.config;

import com.pdk.job.auth.controller.TokenController;
import com.pdk.job.auth.controller.GoogleAuthController;
import com.pdk.job.auth.dto.AuthenticatedUser;
import com.pdk.job.auth.service.AuthRateLimiter;
import com.pdk.job.auth.service.JwtTokens;
import com.pdk.job.auth.service.RefreshSessions;
import com.pdk.job.controller.BaseController;
import com.pdk.job.profile.ProfileController;
import jakarta.servlet.Filter;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static com.pdk.job.auth.config.ApiSecurityConfig.BETA_PROXY_HEADER;

@SpringJUnitWebConfig(ProductionCandidateSecurityTest.Web.class)
@ActiveProfiles("production")
@TestPropertySource(properties = {
        "gjn.auth.production-candidate-enabled=true", "gjn.auth.production-browser-origin=https://ui.example",
        "gjn.auth.production-beta-proxy-secret=" + ProductionCandidateSecurityTest.PROXY_SECRET,
        "gjn.auth.registration-enabled=true", "gjn.auth.jwt-enabled=true", "gjn.auth.otp-delivery-enabled=true",
        "google.oauth.client-id=test", "google.oauth.client-secret=test", "google.oauth.refresh-token=test",
        "email.sender=sender@example.invalid", "server.forward-headers-strategy=none"})
class ProductionCandidateSecurityTest {
    static final String PROXY_SECRET = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    @Autowired private WebApplicationContext context;
    @Autowired private JwtTokens jwt;
    @Autowired private RefreshSessions sessions;

    @Test
    void googleControllerIsAbsentWhileCandidateCsrfIsAvailable() {
        var mappings = context.getBean("requestMappingHandlerMapping", RequestMappingHandlerMapping.class);
        assertFalse(mappings.getHandlerMethods().values().stream()
                .anyMatch(handler -> handler.getBeanType() == GoogleAuthController.class));
    }

    @Test
    void explicitActivationRequiresOriginAndCsrfWithoutOpeningOtherFeatures() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
        mvc.perform(get("/health")).andExpect(status().isOk());
        mvc.perform(get("/api/auth/csrf")).andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/register").header("Origin", "https://ui.example"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/auth/csrf").header(BETA_PROXY_HEADER, "incorrect"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/auth/csrf").header(BETA_PROXY_HEADER, PROXY_SECRET, PROXY_SECRET))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/auth/csrf").header(BETA_PROXY_HEADER, PROXY_SECRET)).andExpect(status().isOk())
                .andExpect(cookie().secure("__Host-gjn-csrf", true))
                .andExpect(cookie().httpOnly("__Host-gjn-csrf", true));
        mvc.perform(post("/api/auth/login").header(BETA_PROXY_HEADER, PROXY_SECRET)
                        .header("X-Forwarded-Host", "ui.example"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("forbidden"));
        mvc.perform(post("/api/auth/login").header(BETA_PROXY_HEADER, PROXY_SECRET)
                        .header("Origin", "https://other.example"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/login").header(BETA_PROXY_HEADER, PROXY_SECRET)
                        .header("Origin", "https://ui.example"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("csrf_invalid"));
        mvc.perform(options("/api/auth/login").header(BETA_PROXY_HEADER, PROXY_SECRET).header("Origin", "https://ui.example")
                .header("Access-Control-Request-Method", "POST")).andExpect(status().isForbidden());
        mvc.perform(get("/api/job-posts")).andExpect(status().isUnauthorized());

        var user = UUID.randomUUID();
        var session = UUID.randomUUID();
        var header = "Bearer " + jwt.issue(user, session).getTokenValue();
        when(sessions.currentUser(user, session)).thenReturn(Optional.of(
                new AuthenticatedUser(user, "Example", "candidate@example.invalid", "CANDIDATE", true)));
        mvc.perform(get("/api/auth/me").header("Authorization", header)).andExpect(status().isForbidden());
        mvc.perform(get("/api/auth/me").header(BETA_PROXY_HEADER, PROXY_SECRET)
                        .header("Authorization", header)).andExpect(status().isOk());
        mvc.perform(get(ProfileController.PATH).header("Authorization", header)).andExpect(status().isUnauthorized());
        mvc.perform(put(ProfileController.PATH).header("Authorization", header)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/job-posts").header("Authorization", header)).andExpect(status().isForbidden());
        mvc.perform(post("/email/send").header("Authorization", header)).andExpect(status().isForbidden());
        when(sessions.currentUser(user, session)).thenReturn(Optional.of(
                new AuthenticatedUser(user, "Example", "admin@example.invalid", "ADMIN", true)));
        mvc.perform(get("/api/auth/me").header(BETA_PROXY_HEADER, PROXY_SECRET)
                        .header("Authorization", header)).andExpect(status().isUnauthorized());
    }

    @Test
    void enablingCandidateAuthenticationWithIncompleteConfigurationFailsClosed() {
        var env = new MockEnvironment().withProperty("gjn.auth.production-candidate-enabled", "true");
        env.setActiveProfiles("production");
        assertThrows(IllegalStateException.class, () -> new ApiSecurityConfig().apiCors(env));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebMvc
    @Import({ApiSecurityConfig.class, BaseController.class, TokenController.class, GoogleAuthController.class})
    static class Web {
        @Bean RefreshSessions refreshSessions() { return mock(RefreshSessions.class); }
        @Bean AuthRateLimiter authRateLimiter() { return mock(AuthRateLimiter.class); }
        @Bean JwtTokens jwtTokens() {
            return new JwtTokens(Clock.systemUTC(), Base64.getEncoder().encodeToString(new byte[32]), "",
                    "https://issuer.example", "api", Duration.ofMinutes(15));
        }
    }
}
