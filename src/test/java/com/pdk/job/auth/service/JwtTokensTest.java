package com.pdk.job.auth.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;

import static org.junit.jupiter.api.Assertions.*;

class JwtTokensTest {
    private static final Instant NOW = Instant.parse("2026-02-01T00:00:00Z");
    private static final String ISSUER = "https://issuer.example";
    private static final String AUDIENCE = "get-job-now-api";
    private static final UUID USER = UUID.randomUUID();
    private static final UUID SESSION = UUID.randomUUID();
    private static final byte[] KEY = new byte[64];
    private final JwtTokens tokens = configured(KEY, NOW);

    @Test
    void issuesSignedJwtWithBoundSessionAndNoRoleClaim() {
        var issued = tokens.issue(USER, SESSION);
        var parsed = tokens.decoder().decode(issued.getTokenValue());
        assertEquals(USER.toString(), parsed.getSubject());
        assertEquals(SESSION.toString(), parsed.getClaimAsString("sid"));
        assertEquals(NOW, parsed.getIssuedAt());
        assertEquals(NOW.plusSeconds(900), parsed.getExpiresAt());
        assertNotNull(parsed.getId());
        assertFalse(parsed.getClaims().containsKey("role"));
    }

    @Test
    void rejectsExpiredWrongSignatureAndUnsupportedAlgorithm() {
        var issued = tokens.issue(USER, SESSION).getTokenValue();
        assertThrows(JwtException.class, () -> configured(KEY, NOW.plusSeconds(900)).decoder().decode(issued));
        byte[] other = KEY.clone();
        other[0] = 1;
        assertThrows(JwtException.class, () -> configured(other, NOW).decoder().decode(issued));
        assertThrows(JwtException.class, () -> tokens.decoder().decode(
                sign(claims(ISSUER, AUDIENCE).claim("sid", SESSION.toString()).build(), MacAlgorithm.HS512)));
        assertThrows(JwtException.class, () -> tokens.decoder().decode("eyJhbGciOiJub25lIn0.e30."));
    }

    @Test
    void rejectsInvalidIssuerAudienceAndMissingOrMalformedRequiredClaims() {
        assertInvalid(claims("https://other.example", AUDIENCE).claim("sid", SESSION.toString()).build());
        assertInvalid(claims(ISSUER, "other-api").claim("sid", SESSION.toString()).build());
        assertInvalid(claims(ISSUER, AUDIENCE).build());
        assertInvalid(claims(ISSUER, AUDIENCE).claim("sid", true).build());
        assertInvalid(claims(ISSUER, AUDIENCE).id("not-a-uuid").claim("sid", SESSION.toString()).build());
        assertInvalid(claims(ISSUER, AUDIENCE).issuedAt(NOW.plusSeconds(1)).claim("sid", SESSION.toString()).build());
        assertInvalid(claims(ISSUER, AUDIENCE).expiresAt(NOW.plusSeconds(901)).claim("sid", SESSION.toString()).build());
    }

    @Test
    void rejectsShortMalformedAndReusedSigningKeys() {
        for (String material : List.of("!", "YQ==", Base64.getEncoder().encodeToString(KEY))) {
            assertThrows(IllegalArgumentException.class, () -> new JwtTokens(Clock.fixed(NOW, ZoneOffset.UTC),
                    material, material, ISSUER, AUDIENCE, Duration.ofMinutes(15)));
        }
    }

    @Test
    void rejectsInvalidIssuerAudienceAndLifetimeConfiguration() {
        String key = Base64.getEncoder().encodeToString(KEY);
        var clock = Clock.fixed(NOW, ZoneOffset.UTC);
        var ttl = Duration.ofMinutes(15);
        assertThrows(IllegalArgumentException.class, () -> new JwtTokens(clock, key, "", " ", AUDIENCE, ttl));
        assertThrows(IllegalArgumentException.class, () -> new JwtTokens(clock, key, "", ISSUER, " ", ttl));
        assertThrows(IllegalArgumentException.class, () -> new JwtTokens(clock, key, "", ISSUER, AUDIENCE, Duration.ZERO));
        assertThrows(IllegalArgumentException.class,
                () -> new JwtTokens(clock, key, "", ISSUER, AUDIENCE, Duration.ofMinutes(31)));
    }

    static JwtTokens configured(byte[] key, Instant now) {
        return new JwtTokens(Clock.fixed(now, ZoneOffset.UTC), Base64.getEncoder().encodeToString(key),
                "", ISSUER, AUDIENCE, Duration.ofMinutes(15));
    }

    private void assertInvalid(JwtClaimsSet claims) {
        assertThrows(JwtException.class, () -> tokens.decoder().decode(sign(claims, MacAlgorithm.HS256)));
    }

    private static JwtClaimsSet.Builder claims(String issuer, String audience) {
        return JwtClaimsSet.builder().issuer(issuer).audience(List.of(audience)).subject(USER.toString())
                .issuedAt(NOW).expiresAt(NOW.plusSeconds(900)).id(UUID.randomUUID().toString());
    }

    private static String sign(JwtClaimsSet claims, MacAlgorithm algorithm) {
        var key = new SecretKeySpec(KEY, algorithm == MacAlgorithm.HS256 ? "HmacSHA256" : "HmacSHA512");
        return NimbusJwtEncoder.withSecretKey(key).algorithm(algorithm).build()
                .encode(JwtEncoderParameters.from(JwsHeader.with(algorithm).type("JWT").build(), claims)).getTokenValue();
    }
}
