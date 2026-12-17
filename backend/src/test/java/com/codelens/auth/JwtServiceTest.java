package com.codelens.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

class JwtServiceTest {

    private static final String SECRET = "unit-test-secret-unit-test-secret-0123456789";
    private final UUID user = UUID.randomUUID();

    @Test
    void issuedTokensVerifyAndCarryTheUserAndRole() {
        JwtService jwt = new JwtService(SECRET, Duration.ofMinutes(15));
        JwtService.AccessToken t = jwt.issue(user, "a@b.co", "USER");
        Jwt decoded = jwt.decoder().decode(t.value());
        assertThat(decoded.getSubject()).isEqualTo(user.toString());
        assertThat(decoded.getClaimAsString("role")).isEqualTo("USER");
        assertThat(decoded.getClaimAsString("iss")).isEqualTo(JwtService.ISSUER);
        assertThat(t.expiresInSeconds()).isEqualTo(900);
    }

    @Test
    void tamperedExpiredAndForeignTokensAreRejected() {
        JwtService jwt = new JwtService(SECRET, Duration.ofMinutes(15));
        String token = jwt.issue(user, "a@b.co", "USER").value();
        String tampered = token.substring(0, token.length() - 3) + (token.endsWith("AAA") ? "BBB" : "AAA");
        assertThatThrownBy(() -> jwt.decoder().decode(tampered)).isInstanceOf(JwtException.class);

        // an already-expired token signed with the right key (JwtService itself refuses a negative TTL)
SecretKey key = new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
Instant past = Instant.now().minus(Duration.ofMinutes(10));
JwtClaimsSet claims = JwtClaimsSet.builder().issuer(JwtService.ISSUER).subject(user.toString())
        .issuedAt(past).expiresAt(past.plus(Duration.ofMinutes(5))).build();
String expired = new NimbusJwtEncoder(new ImmutableSecret<>(key))
        .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
assertThatThrownBy(() -> jwt.decoder().decode(expired)).isInstanceOf(JwtException.class);

        JwtService other = new JwtService("another-secret-another-secret-0123456789ab", Duration.ofMinutes(15));
        assertThatThrownBy(() -> jwt.decoder().decode(other.issue(user, "a@b.co", "USER").value()))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void refusesToStartWithAMissingOrShortSecret() {
        assertThatThrownBy(() -> new JwtService("", Duration.ofMinutes(1))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new JwtService("too-short", Duration.ofMinutes(1)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("CODELENS_JWT_SECRET");
        assertThatThrownBy(() -> new JwtService(null, Duration.ofMinutes(1))).isInstanceOf(IllegalStateException.class);
    }
}
