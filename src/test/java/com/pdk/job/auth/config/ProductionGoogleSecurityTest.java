package com.pdk.job.auth.config;

import com.pdk.job.auth.service.AuthRateLimiter;
import com.pdk.job.auth.service.GoogleAttempts;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import static com.pdk.job.auth.config.ApiSecurityConfig.BETA_PROXY_HEADER;
import static com.pdk.job.auth.config.ProductionCandidateSecurityTest.PROXY_SECRET;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringJUnitWebConfig(GoogleSecurityTest.Web.class)
@ActiveProfiles("production")
@TestPropertySource(properties = {
        "gjn.auth.production-candidate-enabled=true", "gjn.auth.production-browser-origin=https://ui.example",
        "gjn.auth.production-beta-proxy-secret=" + PROXY_SECRET,
        "gjn.auth.registration-enabled=true", "gjn.auth.jwt-enabled=true", "gjn.auth.otp-delivery-enabled=true",
        "gjn.auth.google-sign-in-enabled=true", "google.oauth.client-id=test", "google.oauth.client-secret=test",
        "google.oauth.refresh-token=test", "email.sender=sender@example.invalid", "server.forward-headers-strategy=none"})
class ProductionGoogleSecurityTest {
    @Autowired private WebApplicationContext context;
    @Autowired private GoogleAttempts attempts;
    @Autowired private AuthRateLimiter limits;

    @Test
    void onlyTrustedProxyOriginWithCsrfCanStartGoogleSignIn() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
        var csrf = mvc.perform(get("/api/auth/csrf").header(BETA_PROXY_HEADER, PROXY_SECRET))
                .andExpect(status().isOk()).andReturn().getResponse();
        var cookie = csrf.getCookie("__Host-gjn-csrf");
        String token = JsonMapper.builder().build().readTree(csrf.getContentAsString()).get("token").stringValue();
        for (String path : new String[]{"", "/attempt", "/link", "/link/attempt"}) {
            mvc.perform(post("/api/auth/google" + path).secure(true).header("Origin", "https://ui.example")
                            .cookie(cookie).header("X-CSRF-TOKEN", token))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("forbidden"));
        }
        String path = "/api/auth/google/attempt";
        mvc.perform(post(path).header(BETA_PROXY_HEADER, PROXY_SECRET).header("Origin", "https://other.example")
                        .cookie(cookie).header("X-CSRF-TOKEN", token))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("forbidden"));
        mvc.perform(post(path).header(BETA_PROXY_HEADER, PROXY_SECRET).header("Origin", "https://ui.example"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("csrf_invalid"));

        String nonce = "n".repeat(43);
        when(limits.allowIp(anyString())).thenReturn(true);
        when(attempts.begin(null)).thenReturn(new GoogleAttempts.Attempt(nonce, "b".repeat(43)));
        mvc.perform(post(path).header(BETA_PROXY_HEADER, PROXY_SECRET).header("Origin", "https://ui.example")
                        .cookie(cookie).header("X-CSRF-TOKEN", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.nonce").value(nonce))
                .andExpect(cookie().secure("__Host-gjn-google-login", true))
                .andExpect(cookie().httpOnly("__Host-gjn-google-login", true));
        verify(attempts).begin(null);
    }
}
