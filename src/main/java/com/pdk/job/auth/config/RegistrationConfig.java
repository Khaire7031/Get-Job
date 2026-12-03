package com.pdk.job.auth.config;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;

import com.pdk.job.service.EmailService.AuthorizedGmailClient;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration(proxyBeanMethods = false)
@RegistrationEnabled
public class RegistrationConfig {
    @Bean
    PasswordEncoder registrationPasswordEncoder(Environment environment) {
        var delegate = new DelegatingPasswordEncoder("argon2id-v1",
                Map.of("argon2id-v1", new Argon2PasswordEncoder(16, 32, 1, 19456, 2)));
        if (!AuthenticationProfile.production(environment)) {
            return delegate;
        }
        return new PasswordEncoder() {
            private final Semaphore permits = new Semaphore(2);

            @Override
            public String encode(CharSequence rawPassword) {
                return bounded(() -> delegate.encode(rawPassword));
            }

            @Override
            public boolean matches(CharSequence rawPassword, String encodedPassword) {
                return bounded(() -> delegate.matches(rawPassword, encodedPassword));
            }

            private <T> T bounded(Supplier<T> operation) {
                if (!permits.tryAcquire()) {
                    throw new com.pdk.job.controller.ApiFailure(503, "authentication_unavailable",
                            "Authentication is temporarily unavailable.");
                }
                try {
                    return operation.get();
                } finally {
                    permits.release();
                }
            }
        };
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
