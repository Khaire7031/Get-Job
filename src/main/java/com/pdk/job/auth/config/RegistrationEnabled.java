package com.pdk.job.auth.config;

import java.lang.annotation.*;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Conditional;

@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Conditional(AuthenticationProfile.class)
@ConditionalOnProperty(name = "gjn.auth.registration-enabled", havingValue = "true")
public @interface RegistrationEnabled {
}
