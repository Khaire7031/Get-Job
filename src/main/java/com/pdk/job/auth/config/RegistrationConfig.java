package com.pdk.job.auth.config;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.Map;

import com.pdk.job.service.EmailService.AuthorizedGmailClient;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration(proxyBeanMethods = false)
@RegistrationEnabled
public class RegistrationConfig {
    @Bean
    PasswordEncoder registrationPasswordEncoder() {
        return new DelegatingPasswordEncoder("argon2id-v1",
                Map.of("argon2id-v1", new Argon2PasswordEncoder(16, 32, 1, 19456, 2)));
    }

    @Bean
    Clock registrationClock() {
        return Clock.systemUTC();
    }

    @Bean
    SecureRandom registrationRandom() {
        return new SecureRandom();
    }

    @Bean
    AuthorizedGmailClient authorizedGmailClient() {
        return new AuthorizedGmailClient();
    }

    @Bean
    ThreadPoolTaskExecutor passwordRecoveryExecutor() {
        return boundedExecutor("password-recovery-");
    }

    @Bean
    ThreadPoolTaskExecutor verificationEmailExecutor() {
        return boundedExecutor("verification-email-");
    }

    private static ThreadPoolTaskExecutor boundedExecutor(String prefix) {
        var executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(32);
        executor.setThreadNamePrefix(prefix);
        return executor;
    }
}
