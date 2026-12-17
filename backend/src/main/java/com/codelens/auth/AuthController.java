package com.codelens.auth;

import com.codelens.auth.AuthDtos.AuthResponse;
import com.codelens.auth.AuthDtos.LoginRequest;
import com.codelens.auth.AuthDtos.RegisterRequest;
import com.codelens.auth.AuthDtos.UserResponse;
import com.codelens.common.config.CodeLensProperties;
import com.codelens.ratelimit.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public endpoints (see SecurityConfig). Every call is rate limited per client address, and login also per email, so
 * passwords cannot be guessed quickly. The refresh token lives in an HttpOnly, SameSite=Strict cookie scoped to this path.
 */
@RestController
@RequestMapping("/api/auth")
@ConditionalOnProperty(prefix = "codelens.auth", name = "mode", havingValue = "jwt", matchIfMissing = true)
public class AuthController {

    static final String COOKIE = "cl_refresh";

    private final AuthService auth;
    private final RateLimiter limiter;
    private final CodeLensProperties props;

    public AuthController(AuthService auth, RateLimiter limiter, CodeLensProperties props) {
        this.auth = auth;
        this.limiter = limiter;
        this.props = props;
    }

    @PostMapping("/register")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest body, HttpServletRequest req) {
        limiter.acquireOrThrow("auth:" + req.getRemoteAddr(), props.limits().authPerMinute());
        return respond(HttpStatus.CREATED, auth.register(body.email(), body.password()));
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest body, HttpServletRequest req) {
        limiter.acquireOrThrow("auth:" + req.getRemoteAddr(), props.limits().authPerMinute());
        String email = Credentials.normalizeEmail(body.email());
        if (email != null) {
            limiter.acquireOrThrow("login:" + email, 5);
        }
        return respond(HttpStatus.OK, auth.login(body.email(), body.password()));
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse> refresh(@CookieValue(name = COOKIE, required = false) String token,
                                                HttpServletRequest req) {
        limiter.acquireOrThrow("auth:" + req.getRemoteAddr(), props.limits().authPerMinute() * 6);
        return respond(HttpStatus.OK, auth.refresh(token));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@CookieValue(name = COOKIE, required = false) String token) {
        auth.logout(token);
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString()).build();
    }

    private ResponseEntity<AuthResponse> respond(HttpStatus status, AuthService.Session s) {
        AuthResponse body = new AuthResponse(new UserResponse(s.user().id(), s.user().email(), s.user().role()),
                s.access().value(), s.access().expiresInSeconds());
        return ResponseEntity.status(status)
                .header(HttpHeaders.SET_COOKIE, cookie(s.refreshToken(), Duration.ofDays(props.auth().refreshTtlDays())).toString())
                .body(body);
    }

    private ResponseCookie cookie(String value, Duration maxAge) {
        return ResponseCookie.from(COOKIE, value)
                .httpOnly(true)
                .secure(props.auth().cookieSecure())
                .sameSite("Strict")
                .path("/api/auth")
                .maxAge(maxAge)
                .build();
    }
}
