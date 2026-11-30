package com.pdk.job.auth.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;

import com.pdk.job.auth.config.JwtEnabled;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Component;

@Component
@JwtEnabled
public class JwtTokens {
    private final Clock clock;
    private final String issuer;
    private final String audience;
    private final Duration lifetime;
    private final JwtEncoder encoder;
    private final JwtDecoder decoder;

    public JwtTokens(Clock clock,
            @Value("${gjn.auth.jwt-signing-key:}") String encodedKey,
            @Value("${gjn.auth.otp-hmac-key:}") String encodedOtpKey,
            @Value("${gjn.auth.jwt-issuer:https://get-job-now.invalid/development}") String issuer,
            @Value("${gjn.auth.jwt-audience:get-job-now-api}") String audience,
            @Value("${gjn.auth.access-token-ttl:PT15M}") Duration lifetime) {
        byte[] material;
        byte[] otpMaterial;
        try {
            material = Base64.getDecoder().decode(encodedKey);
            otpMaterial = Base64.getDecoder().decode(encodedOtpKey);
        } catch (IllegalArgumentException ignored) {
            throw new IllegalArgumentException("Invalid JWT signing configuration.");
        }
        if (material.length < 32 || java.security.MessageDigest.isEqual(material, otpMaterial) || issuer.isBlank() || audience.isBlank()
                || lifetime.toSeconds() < 1 || lifetime.compareTo(Duration.ofMinutes(30)) > 0) {
            throw new IllegalArgumentException("Invalid JWT signing configuration.");
        }
        this.clock = clock;
        this.issuer = issuer;
        this.audience = audience;
        this.lifetime = lifetime;
        var key = new SecretKeySpec(material, "HmacSHA256");
        this.encoder = NimbusJwtEncoder.withSecretKey(key).algorithm(MacAlgorithm.HS256).build();
        var verifier = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        var timestamp = new JwtTimestampValidator(Duration.ZERO);
        timestamp.setClock(clock);
        verifier.setJwtValidator(new DelegatingOAuth2TokenValidator<>(timestamp, new JwtIssuerValidator(issuer),
                this::validateClaims));
        this.decoder = verifier;
    }

    public JwtDecoder decoder() {
        return decoder;
    }

    public Jwt issue(UUID user, UUID session) {
        Instant now = clock.instant().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        var claims = JwtClaimsSet.builder().issuer(issuer).audience(List.of(audience))
                .subject(user.toString()).issuedAt(now).expiresAt(now.plusSeconds(lifetime.toSeconds()))
                .id(UUID.randomUUID().toString()).claim("sid", session.toString()).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).type("JWT").build(), claims));
    }

    public long lifetimeSeconds() {
        return lifetime.toSeconds();
    }

    private OAuth2TokenValidatorResult validateClaims(Jwt token) {
        var audiences = token.getAudience();
        var issued = token.getIssuedAt();
        var expires = token.getExpiresAt();
        if (audiences != null && audiences.contains(audience) && issued != null && expires != null
                && !issued.isAfter(clock.instant()) && expires.isAfter(clock.instant())
                && expires.isAfter(issued) && !expires.isAfter(issued.plus(lifetime))
                && uuid(token.getSubject()) && uuid(token.getId()) && uuid(token.getClaims().get("sid"))) {
            return OAuth2TokenValidatorResult.success();
        }
        return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
    }

    private static boolean uuid(Object value) {
        if (value instanceof String text) {
            try {
                return UUID.fromString(text).toString().equals(text);
            } catch (IllegalArgumentException ignored) {
                return false;
            }
        }
        return false;
    }
}
