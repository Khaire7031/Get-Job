package com.pdk.job.auth.service;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.function.Consumer;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import static org.junit.jupiter.api.Assertions.*;

class GoogleCredentialsTest {
    private static final String CLIENT = "fixture.apps.googleusercontent.com";
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static KeyPair trusted;
    private static KeyPair other;
    private static GoogleCredentials verifier;

    @BeforeAll
    static void setup() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        trusted = generator.generateKeyPair();
        other = generator.generateKeyPair();
        var decoder = NimbusJwtDecoder.withPublicKey((RSAPublicKey) trusted.getPublic()).build();
        var timestamps = new JwtTimestampValidator();
        timestamps.setClock(CLOCK);
        decoder.setJwtValidator(timestamps);
        verifier = new GoogleCredentials(CLIENT, CLOCK, decoder);
    }

    @Test
    void acceptsGoogleIssuersAndDeterminesEmailAuthority() throws Exception {
        var gmail = verifier.verify(sign(b -> {}, trusted, JWSAlgorithm.RS256)).orElseThrow();
        assertEquals("candidate@gmail.com", gmail.email());
        assertTrue(gmail.authoritative());
        assertTrue(verifier.verify(sign(b -> b.issuer("accounts.google.com").claim("hd", "example.com")
                .claim("email", "candidate@example.com"), trusted, JWSAlgorithm.RS256)).orElseThrow().authoritative());
        assertFalse(verifier.verify(sign(b -> b.claim("email", "candidate@example.com"),
                trusted, JWSAlgorithm.RS256)).orElseThrow().authoritative());
    }

    @Test
    void rejectsInvalidSignatureAndAlgorithm() throws Exception {
        assertTrue(verifier.verify(sign(b -> {}, other, JWSAlgorithm.RS256)).isEmpty());
        assertTrue(verifier.verify(sign(b -> {}, trusted, JWSAlgorithm.RS512)).isEmpty());
    }

    @Test
    void rejectsMalformedOrIncorrectlyTargetedClaims() throws Exception {
        List<Consumer<JWTClaimsSet.Builder>> cases = List.of(
                b -> b.issuer("https://other.example"),
                b -> b.audience("other.apps.googleusercontent.com"),
                b -> b.audience(List.of(CLIENT, "other.apps.googleusercontent.com")),
                b -> b.claim("azp", "other.apps.googleusercontent.com"),
                b -> b.expirationTime(Date.from(NOW)),
                b -> b.issueTime(Date.from(NOW.plusSeconds(31))),
                b -> b.issueTime(Date.from(NOW.minusSeconds(601))),
                b -> b.subject(null),
                b -> b.claim("email", "candidate"),
                b -> b.claim("email_verified", false),
                b -> b.claim("email_verified", "true"),
                b -> b.claim("nonce", null));
        for (var change : cases) {
            assertTrue(verifier.verify(sign(change, trusted, JWSAlgorithm.RS256)).isEmpty());
        }
        assertTrue(verifier.verify("malformed").isEmpty());
    }

    @Test
    void requiresClientConfigurationAndFailsClosedWhenDecoderIsUnavailable() {
        assertThrows(IllegalArgumentException.class, () -> new GoogleCredentials("", CLOCK));
        var unavailable = new GoogleCredentials(CLIENT, CLOCK, token -> {
            throw new JwtException("Signing keys unavailable");
        });
        assertTrue(unavailable.verify("a.b.c").isEmpty());
    }

    private static String sign(Consumer<JWTClaimsSet.Builder> change, KeyPair key, JWSAlgorithm algorithm) throws Exception {
        var claims = new JWTClaimsSet.Builder().issuer("https://accounts.google.com").audience(CLIENT)
                .subject("fixture-subject").issueTime(Date.from(NOW.minusSeconds(1))).expirationTime(Date.from(NOW.plusSeconds(60)))
                .claim("email", "Candidate@Gmail.com").claim("email_verified", true).claim("azp", CLIENT)
                .claim("name", "Fictional Candidate").claim("nonce", "a".repeat(43));
        change.accept(claims);
        var signed = new SignedJWT(new JWSHeader(algorithm), claims.build());
        signed.sign(new RSASSASigner((RSAPrivateKey) key.getPrivate()));
        return signed.serialize();
    }
}
