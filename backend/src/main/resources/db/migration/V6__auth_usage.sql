-- Phase 8: refresh tokens (rotating, stored only as SHA-256 hashes) and an index for per-day usage queries.
CREATE TABLE refresh_tokens (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    family_id   uuid        NOT NULL,            -- one login session; all rotations share it
    token_hash  text        NOT NULL UNIQUE,     -- SHA-256 hex of the opaque token; the token itself is never stored
    expires_at  timestamptz NOT NULL,
    revoked_at  timestamptz,
    created_at  timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX refresh_tokens_user_idx ON refresh_tokens (user_id);
CREATE INDEX refresh_tokens_family_idx ON refresh_tokens (family_id);

-- Append-only usage ledger: one row per question asked. It is NOT tied to conversations, so deleting a
-- conversation cannot be used to reset a daily quota.
CREATE TABLE usage_events (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id       uuid          NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    created_at    timestamptz   NOT NULL DEFAULT now(),
    input_tokens  integer       NOT NULL DEFAULT 0,
    output_tokens integer       NOT NULL DEFAULT 0,
    model         text,
    cost_usd      numeric(12,6) NOT NULL DEFAULT 0,
    outcome       text          NOT NULL DEFAULT 'answered'
);

CREATE INDEX usage_events_user_time_idx ON usage_events (user_id, created_at DESC);
