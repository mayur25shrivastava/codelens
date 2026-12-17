-- Files and chunks (docs/DATA_MODEL.md). The vector dimension comes from the Flyway placeholder
-- embeddingDimensions, which is bound to codelens.embedding.dimensions in application.yml.
CREATE TABLE files (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    repo_id      uuid   NOT NULL REFERENCES repositories (id) ON DELETE CASCADE,
    path         text   NOT NULL,
    language     text   NOT NULL,
    size_bytes   bigint NOT NULL,
    content_hash text   NOT NULL,
    content      text   NOT NULL,
    UNIQUE (repo_id, path)
);

CREATE TABLE chunks (
    id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    repo_id         uuid NOT NULL REFERENCES repositories (id) ON DELETE CASCADE,
    file_id         uuid NOT NULL REFERENCES files (id) ON DELETE CASCADE,
    start_line      integer NOT NULL,
    end_line        integer NOT NULL,
    content         text NOT NULL,
    symbol_name     text,
    symbol_type     text,
    language        text,
    content_hash    text NOT NULL,
    chunker_version text NOT NULL,
    embedding       vector(${embeddingDimensions}) NOT NULL,
    tsv             tsvector GENERATED ALWAYS AS (to_tsvector('simple', coalesce(symbol_name, '') || ' ' || content)) STORED,
    CHECK (start_line >= 1 AND end_line >= start_line)
);

CREATE INDEX chunks_repo_idx ON chunks (repo_id);
CREATE INDEX chunks_file_idx ON chunks (file_id);
CREATE INDEX chunks_tsv_idx ON chunks USING gin (tsv);
CREATE INDEX chunks_embedding_hnsw ON chunks USING hnsw (embedding vector_cosine_ops) WITH (m = 16, ef_construction = 64);
