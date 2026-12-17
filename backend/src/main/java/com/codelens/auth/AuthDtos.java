package com.codelens.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/** API shapes for authentication (docs/API_SPEC.md). */
public final class AuthDtos {

    private AuthDtos() {}

    public record RegisterRequest(@NotBlank @Size(max = 254) String email, @NotBlank @Size(max = 200) String password) {}

    public record LoginRequest(@NotBlank @Size(max = 254) String email, @NotBlank @Size(max = 200) String password) {}

    public record UserResponse(UUID id, String email, String role) {}

    /** The refresh token is NOT in the body: it travels only in an HttpOnly cookie. */
    public record AuthResponse(UserResponse user, String accessToken, long expiresInSeconds) {}

    /** authMode tells the web app whether a login screen exists ("jwt") or not ("dev"). */
    public record MeResponse(UUID id, String email, String role, String authMode) {}
}
