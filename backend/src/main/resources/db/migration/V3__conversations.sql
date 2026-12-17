-- Conversations and messages (docs/DATA_MODEL.md). Citations and usage are stored as JSONB.
CREATE TABLE conversations (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    repo_id    uuid        NOT NULL REFERENCES repositories (id) ON DELETE CASCADE,
    title      text,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX conversations_user_repo_idx ON conversations (user_id, repo_id, created_at DESC);

CREATE TABLE messages (
    id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    seq             bigint GENERATED ALWAYS AS IDENTITY, -- insertion order; created_at is identical within one transaction
    conversation_id uuid        NOT NULL REFERENCES conversations (id) ON DELETE CASCADE,
    role            text        NOT NULL CHECK (role IN ('user', 'assistant')),
    content         text        NOT NULL,
    citations       jsonb       NOT NULL DEFAULT '[]'::jsonb,
    token_usage     jsonb,
    status          text        NOT NULL DEFAULT 'COMPLETE' CHECK (status IN ('COMPLETE', 'CANCELLED', 'FAILED')),
    grounded        boolean,
    latency_ms      integer,
    created_at      timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX messages_conversation_idx ON messages (conversation_id, seq);
