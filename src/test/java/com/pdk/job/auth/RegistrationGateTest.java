package com.pdk.job.auth;

import java.util.Base64;
import java.util.Map;

import com.pdk.job.auth.config.RegistrationConfig;
import com.pdk.job.auth.controller.AuthController;
import com.pdk.job.auth.repository.UserRepository;
import com.pdk.job.auth.service.RegistrationService;
import com.pdk.job.auth.service.AuthRateLimiter;
import com.pdk.job.auth.service.VerificationEmailDelivery;
import com.pdk.job.auth.service.VerificationEmailSender;
import com.pdk.job.auth.service.VerificationChallengeService;
import com.pdk.job.service.EmailService.PlatformMailSettings;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.simple.JdbcClient;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class RegistrationGateTest {
    @Test
    void startsOnlyWhenExplicitlyEnabledInDevelopment() {
        try (var disabled = context(false, "development");
             var production = context(true, "production");
             var mixed = context(true, "development", "production");
             var enabled = context(true, "development")) {
            assertTrue(disabled.getBeansOfType(AuthController.class).isEmpty());
            assertTrue(production.getBeansOfType(AuthController.class).isEmpty());
            assertTrue(mixed.getBeansOfType(AuthController.class).isEmpty());
            assertNotNull(enabled.getBean(AuthController.class));
        }
    }

    private AnnotationConfigApplicationContext context(boolean enable, String... profiles) {
        var context = new AnnotationConfigApplicationContext();
        context.getEnvironment().setActiveProfiles(profiles);
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("auth-test", Map.of(
                "gjn.auth.registration-enabled", Boolean.toString(enable),
                "gjn.auth.otp-hmac-key", Base64.getEncoder().encodeToString(new byte[32]))));
        context.getBeanFactory().setConversionService(
                org.springframework.boot.convert.ApplicationConversionService.getSharedInstance());
        context.registerBean(UserRepository.class, () -> mock(UserRepository.class));
        context.registerBean(JdbcClient.class, () -> mock(JdbcClient.class));
        context.register(PlatformMailSettings.class, RegistrationConfig.class, VerificationChallengeService.class,
                RegistrationService.class, AuthRateLimiter.class, VerificationEmailDelivery.class, VerificationEmailSender.class, AuthController.class);
        context.refresh();
        return context;
    }
}
