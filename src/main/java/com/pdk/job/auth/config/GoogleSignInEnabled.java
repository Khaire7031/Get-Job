package com.pdk.job.auth.config;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;

@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Profile("development & !production")
@ConditionalOnProperty(name = {"gjn.auth.registration-enabled", "gjn.auth.jwt-enabled",
        "gjn.auth.google-sign-in-enabled"}, havingValue = "true")
public @interface GoogleSignInEnabled {
}
