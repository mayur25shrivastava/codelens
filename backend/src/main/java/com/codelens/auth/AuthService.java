package com.codelens.auth;

import com.codelens.auth.JwtService.AccessToken;
import com.codelens.auth.RefreshTokenRepository.Consumed;
import com.codelens.auth.UserRepository.UserRow;
import com.codelens.common.config.CodeLensProperties;
import com.codelens.common.error.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Register, login, refresh and logout. Access tokens are short-lived JWTs; the refresh token is an opaque random
 * value that is stored hashed, used once (rotation), and revoked as a whole session if an old one is replayed.
 */
@Service
@ConditionalOnProperty(prefix = "codelens.auth", name = "mode", havingValue = "jwt", matchIfMissing = true)
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    /** Result of a successful sign-in: who, the access token, and the raw refresh token for the cookie. */
    public record Session(UserRow user, AccessToken access, String refreshToken) {}

    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final JwtService jwt;
    private final PasswordEncoder encoder;
    private final CodeLensProperties.Auth cfg;
    private final SecureRandom random = new SecureRandom();
    /** Compared against when the email is unknown, so "no such user" and "wrong password" take equally long. */
    private final String dummyHash;

    public AuthService(UserRepository users, RefreshTokenRepository refreshTokens, JwtService jwt,
                       PasswordEncoder encoder, CodeLensProperties props) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.jwt = jwt;
        this.encoder = encoder;
        this.cfg = props.auth();
        this.dummyHash = encoder.encode("not-a-real-password");
    }

    public Session register(String rawEmail, String password) {
        if (!cfg.registrationOpen()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "REGISTRATION_CLOSED", "Registration is closed.");
        }
        String email = Credentials.normalizeEmail(rawEmail);
        if (email == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Enter a valid email address.");
        }
        String problem = Credentials.passwordProblem(password, email);
        if (problem != null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", problem);
        }
        UserRow user;
        try {
            user = users.insert(email, encoder.encode(password));
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "EMAIL_TAKEN", "An account with this email already exists.");
        }
        return startSession(user, UUID.randomUUID());
    }

    public Session login(String rawEmail, String password) {
        String email = Credentials.normalizeEmail(rawEmail);
        UserRow user = email == null ? null : users.findByEmail(email).orElse(null);
        boolean ok = encoder.matches(password == null ? "" : password, user == null ? dummyHash : user.passwordHash());
        if (user == null || !ok) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Wrong email or password.");
        }
        refreshTokens.deleteLongExpired(); // cheap housekeeping so the table does not grow forever
        return startSession(user, UUID.randomUUID());
    }

    public Session refresh(String presentedToken) {
        if (presentedToken == null || presentedToken.isBlank()) {
            throw invalidRefresh();
        }
        String hash = sha256(presentedToken);
        Consumed used = refreshTokens.consume(hash).orElse(null);
        if (used == null) {
            refreshTokens.familyOfUsed(hash).ifPresent(family -> {
                log.warn("A used refresh token was presented again; revoking the whole session");
                refreshTokens.revokeFamily(family);
            });
            throw invalidRefresh();
        }
        UserRow user = users.findById(used.userId()).orElse(null);
        if (user == null) {
            refreshTokens.revokeFamily(used.familyId());
            throw invalidRefresh();
        }
        return startSession(user, used.familyId());
    }

    public void logout(String presentedToken) {
        if (presentedToken != null && !presentedToken.isBlank()) {
            refreshTokens.familyOf(sha256(presentedToken)).ifPresent(refreshTokens::revokeFamily);
        }
    }

    private Session startSession(UserRow user, UUID familyId) {
        byte[] raw = new byte[32];
        random.nextBytes(raw);
        String refreshToken = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        refreshTokens.insert(user.id(), familyId, sha256(refreshToken),
                OffsetDateTime.now(ZoneOffset.UTC).plusDays(cfg.refreshTtlDays()));
        return new Session(user, jwt.issue(user.id(), user.email(), user.role()), refreshToken);
    }

    private static ApiException invalidRefresh() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH", "Your session has expired. Sign in again.");
    }

    static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
