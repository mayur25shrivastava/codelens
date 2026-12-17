package com.codelens.auth;

import com.codelens.common.config.CodeLensProperties;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;

/**
 * Issues and verifies short-lived access tokens (HS256, signed with codelens.auth.jwt-secret). The app refuses to
 * start in jwt mode without a long enough secret, so there is no insecure default to forget about.
 */
@Service
@ConditionalOnProperty(prefix = "codelens.auth", name = "mode", havingValue = "jwt", matchIfMissing = true)
public class JwtService {

    public static final String ISSUER = "codelens";
    static final int MIN_SECRET_CHARS = 32;

    public record AccessToken(String value, long expiresInSeconds) {}

    private final JwtEncoder encoder;
    private final NimbusJwtDecoder decoder;
    private final Duration ttl;

    @org.springframework.beans.factory.annotation.Autowired
    public JwtService(CodeLensProperties props) {
        this(props.auth().jwtSecret(), Duration.ofMinutes(props.auth().accessTtlMinutes()));
    }

    JwtService(String secret, Duration ttl) {
        if (secret == null || secret.length() < MIN_SECRET_CHARS) {
            throw new IllegalStateException("codelens.auth.jwt-secret (env CODELENS_JWT_SECRET) must be at least "
                    + MIN_SECRET_CHARS + " characters. Generate one with: openssl rand -base64 48");
        }
        SecretKey key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        this.decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        this.decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(ISSUER)); // signature, expiry, issuer
        this.ttl = ttl;
    }

    public AccessToken issue(UUID userId, String email, String role) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject(userId.toString())
                .issuedAt(now)
                .expiresAt(now.plus(ttl))
                .claim("email", email)
                .claim("role", role)
                .build();
        String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        return new AccessToken(token, ttl.toSeconds());
    }

    public JwtDecoder decoder() {
        return decoder;
    }
}