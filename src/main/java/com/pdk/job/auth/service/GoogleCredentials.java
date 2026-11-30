package com.pdk.job.auth.service;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import com.pdk.job.auth.config.GoogleSignInEnabled;
import com.pdk.job.auth.dto.RegistrationRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

@Component
@GoogleSignInEnabled
public class GoogleCredentials {
    private final JwtDecoder decoder;
    private final String clientId;
    private final Clock clock;

    @Autowired
    public GoogleCredentials(@Value("${gjn.auth.google-sign-in-client-id:}") String clientId, Clock clock) {
        this(clientId, clock, googleDecoder());
    }

    GoogleCredentials(String clientId, Clock clock, JwtDecoder decoder) {
        if (!clientId.matches("[A-Za-z0-9-]+\\.apps\\.googleusercontent\\.com")) {
            throw new IllegalArgumentException("Configure a Google Sign-In web client ID.");
        }
        this.clientId = clientId;
        this.clock = clock;
        this.decoder = decoder;
    }

    private static JwtDecoder googleDecoder() {
        var transport = new SimpleClientHttpRequestFactory();
        transport.setConnectTimeout(Duration.ofSeconds(3));
        transport.setReadTimeout(Duration.ofSeconds(3));
        return NimbusJwtDecoder.withJwkSetUri("https://www.googleapis.com/oauth2/v3/certs")
                .jwsAlgorithm(SignatureAlgorithm.RS256).restOperations(new RestTemplate(transport)).build();
    }

    public Optional<Identity> verify(String token) {
        if (token == null || token.length() > 8192 || !token.matches("[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+")) {
            return Optional.empty();
        }
        try {
            return claims(decoder.decode(token));
        } catch (JwtException | IllegalArgumentException failure) {
            // Decoder exceptions can contain token data.
            return Optional.empty();
        }
    }

    private Optional<Identity> claims(Jwt jwt) {
        var now = clock.instant();
        var issued = jwt.getIssuedAt();
        var expiry = jwt.getExpiresAt();
        String issuer = text(jwt, "iss");
        if (!List.of("https://accounts.google.com", "accounts.google.com").contains(issuer)
                || !List.of(clientId).equals(jwt.getAudience())
                || jwt.hasClaim("azp") && !clientId.equals(jwt.getClaims().get("azp"))
                || expiry == null || !expiry.isAfter(now) || issued == null || !issued.isBefore(expiry)
                || issued.isAfter(now.plusSeconds(30)) || issued.isBefore(now.minus(Duration.ofMinutes(10)))) {
            return Optional.empty();
        }
        String subject = text(jwt, "sub");
        String email = text(jwt, "email");
        String nonce = text(jwt, "nonce");
        if (!subject.matches("[\\x21-\\x7E]{1,255}") || !RegistrationRequest.validEmail(email)
                || !Boolean.TRUE.equals(jwt.getClaims().get("email_verified")) || !GoogleAttempts.validSecret(nonce)) {
            return Optional.empty();
        }
        email = email.toLowerCase(Locale.ROOT);
        boolean authoritative = email.endsWith("@gmail.com") || !text(jwt, "hd").isBlank();
        return Optional.of(new Identity(subject, email, text(jwt, "name"), nonce, authoritative));
    }

    private static String text(Jwt jwt, String name) {
        return jwt.getClaims().get(name) instanceof String value ? value : "";
    }

    public record Identity(String subject, String email, String name, String nonce, boolean authoritative) {
        @Override
        public String toString() {
            return "Identity[redacted]";
        }
    }
}
