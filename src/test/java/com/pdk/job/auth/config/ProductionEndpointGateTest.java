package com.pdk.job.auth.config;

import com.pdk.job.controller.BaseController;
import com.pdk.job.profile.ProfileController;
import com.pdk.job.profile.ProfileStore;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringJUnitWebConfig(ProductionEndpointGateTest.Web.class)
@ActiveProfiles("production")
@TestPropertySource(properties = {"gjn.auth.registration-enabled=true", "gjn.auth.jwt-enabled=true",
        "gjn.auth.admin-password-recovery-enabled=true", "gjn.auth.legacy-development-endpoints-enabled=true", "gjn.auth.google-sign-in-enabled=true"})
class ProductionEndpointGateTest {
    @Autowired private WebApplicationContext context;

    @Test
    void healthIsPublicAndDevelopmentFlagsDoNotEnableOtherEndpoints() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
        mvc.perform(get("/health")).andExpect(status().isOk())
                .andExpect(content().string("Welcome to GetJobNow Application!"));
        mvc.perform(head("/health")).andExpect(status().isOk());
        mvc.perform(get("/health").header("Origin", "https://untrusted.example"))
                .andExpect(status().isForbidden()).andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
        for (String path : new String[]{"/api/job-posts", "/api/job-posts/sample", "/api/admin/job-posts",
                "/api/admin/job-posts/sample", "/api/auth/me", "/api/auth/csrf", "/unknown"}) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("authentication_required"));
        }
        for (String path : new String[]{"/api/job-posts", "/email/send", "/api/auth/login", "/api/auth/register",
                "/api/auth/resend-otp", "/api/auth/verify-email", "/api/auth/refresh", "/api/auth/logout",
                "/api/auth/forgot-password", "/api/auth/resend-reset-otp", "/api/auth/verify-reset-otp", "/api/auth/reset-password",
                "/api/auth/google", "/api/auth/google/attempt", "/api/auth/google/link", "/api/auth/google/link/attempt",
                "/api/admin/job-posts/import", "/api/admin/job-posts/import/preview"}) {
            mvc.perform(post(path)).andExpect(status().isUnauthorized());
        }
        mvc.perform(put("/api/admin/job-posts/sample/public-content")).andExpect(status().isUnauthorized());
        mvc.perform(get(ProfileController.PATH)).andExpect(status().isUnauthorized());
        mvc.perform(put(ProfileController.PATH)).andExpect(status().isUnauthorized());
        org.junit.jupiter.api.Assertions.assertTrue(context.getBeansOfType(ProfileController.class).isEmpty());
        org.junit.jupiter.api.Assertions.assertTrue(context.getBeansOfType(ProfileStore.class).isEmpty());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebMvc
    @Import({ApiSecurityConfig.class, BaseController.class, ProfileController.class, ProfileStore.class})
    static class Web {
    }
}
