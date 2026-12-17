package com.codelens.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;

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
        assertThat(decoded.getIssuer().toString()).isEqualTo(JwtService.ISSUER);
        assertThat(t.expiresInSeconds()).isEqualTo(900);
    }

    @Test
    void tamperedExpiredAndForeignTokensAreRejected() {
        JwtService jwt = new JwtService(SECRET, Duration.ofMinutes(15));
        String token = jwt.issue(user, "a@b.co", "USER").value();
        String tampered = token.substring(0, token.length() - 3) + (token.endsWith("AAA") ? "BBB" : "AAA");
        assertThatThrownBy(() -> jwt.decoder().decode(tampered)).isInstanceOf(JwtException.class);

        JwtService expired = new JwtService(SECRET, Duration.ofMinutes(-5));
        assertThatThrownBy(() -> expired.decoder().decode(expired.issue(user, "a@b.co", "USER").value()))
                .isInstanceOf(JwtException.class);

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
