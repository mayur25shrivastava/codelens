-- Baseline: pgvector extension, users, repositories. See docs/DATA_MODEL.md.
-- CREATE EXTENSION needs a sufficiently privileged role; the pgvector docker image's default user is a superuser.
CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE users (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    email         text        NOT NULL UNIQUE,
    password_hash text        NOT NULL,
    role          text        NOT NULL DEFAULT 'USER' CHECK (role IN ('USER', 'ADMIN')),
    created_at    timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE repositories (
    id                      uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    url                     text        NOT NULL,
    owner                   text        NOT NULL,
    name                    text        NOT NULL,
    default_branch          text,
    last_indexed_commit_sha text,
    embedding_model         text,
    status                  text        NOT NULL DEFAULT 'PENDING'
                            CHECK (status IN ('PENDING', 'INDEXING', 'READY', 'FAILED')),
    error_message           text,
    file_count              integer     NOT NULL DEFAULT 0,
    chunk_count             integer     NOT NULL DEFAULT 0,
    created_by              uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    created_at              timestamptz NOT NULL DEFAULT now(),
    updated_at              timestamptz NOT NULL DEFAULT now(),
    UNIQUE (created_by, url)
);

CREATE INDEX repositories_created_by_idx ON repositories (created_by);
