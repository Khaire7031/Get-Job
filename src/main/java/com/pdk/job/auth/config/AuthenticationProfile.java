package com.pdk.job.auth.config;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.core.type.AnnotatedTypeMetadata;

public final class AuthenticationProfile implements Condition {
    public static boolean production(Environment environment) {
        return environment.acceptsProfiles(Profiles.of("production"));
    }

    static boolean candidateEnabled(Environment environment) {
        return production(environment)
                && environment.getProperty("gjn.auth.production-candidate-enabled", Boolean.class, false);
    }

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        var environment = context.getEnvironment();
        return candidateEnabled(environment)
                || environment.acceptsProfiles(Profiles.of("development & !production & !staging"));
    }
}
