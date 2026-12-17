package com.codelens.auth;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Refresh tokens are stored only as SHA-256 hashes. Rotation is one atomic UPDATE, so a token works once. */
@Repository
public class RefreshTokenRepository {

    public record Consumed(UUID userId, UUID familyId) {}

    private final JdbcClient jdbc;

    public RefreshTokenRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID userId, UUID familyId, String tokenHash, OffsetDateTime expiresAt) {
        jdbc.sql("insert into refresh_tokens (user_id, family_id, token_hash, expires_at) "
                        + "values (:u, :f, :h, :x)")
                .param("u", userId).param("f", familyId).param("h", tokenHash).param("x", expiresAt).update();
    }

    /** Marks a live token as used and returns its owner; empty if unknown, expired or already used. */
    public Optional<Consumed> consume(String tokenHash) {
        return jdbc.sql("update refresh_tokens set revoked_at = now() "
                        + "where token_hash = :h and revoked_at is null and expires_at > now() "
                        + "returning user_id, family_id")
                .param("h", tokenHash)
                .query((rs, n) -> new Consumed(rs.getObject("user_id", UUID.class), rs.getObject("family_id", UUID.class)))
                .optional();
    }

    /** Family of a token that exists but was already used or revoked (a replayed token means theft or a bug). */
    public Optional<UUID> familyOfUsed(String tokenHash) {
        return jdbc.sql("select family_id from refresh_tokens where token_hash = :h and revoked_at is not null")
                .param("h", tokenHash).query(UUID.class).optional();
    }

    public Optional<UUID> familyOf(String tokenHash) {
        return jdbc.sql("select family_id from refresh_tokens where token_hash = :h")
                .param("h", tokenHash).query(UUID.class).optional();
    }

    public void revokeFamily(UUID familyId) {
        jdbc.sql("update refresh_tokens set revoked_at = now() where family_id = :f and revoked_at is null")
                .param("f", familyId).update();
    }

    public int deleteLongExpired() {
        return jdbc.sql("delete from refresh_tokens where expires_at < now() - interval '1 day'").update();
    }
}
