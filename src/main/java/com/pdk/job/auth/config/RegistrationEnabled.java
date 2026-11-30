package com.pdk.job.auth.config;

import java.lang.annotation.*;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;

@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Profile("development & !production")
@ConditionalOnProperty(name = "gjn.auth.registration-enabled", havingValue = "true")
public @interface RegistrationEnabled {
}
