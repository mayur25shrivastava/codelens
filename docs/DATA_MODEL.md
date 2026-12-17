# Data Model

PostgreSQL 16 + pgvector. Migrations with Flyway, one file per phase that changes the schema (`V1__baseline.sql`, `V2__files_chunks.sql`, `V3__conversations.sql`, `V4__ingestion_jobs.sql`, `V5__chunk_metadata.sql`, `V6__fts.sql`, `V7__usage.sql`, `V8__eval.sql`).

## ER diagram

```mermaid
erDiagram
    users ||--o{ repositories : owns
    users ||--o{ conversations : has
    repositories ||--o{ ingestion_jobs : has
    repositories ||--o{ files : contains
    repositories ||--o{ conversations : scoped_to
    files ||--o{ chunks : split_into
    repositories ||--o{ chunks : denormalized_scope
    conversations ||--o{ messages : contains
    eval_runs ||--o{ eval_results : has
    eval_questions ||--o{ eval_results : answered_in

    users {
        uuid id PK
        text email UK
        text password_hash
        text role
        timestamptz created_at
    }
    repositories {
        uuid id PK
        text url
        text owner
        text name
        text default_branch
        text last_indexed_commit_sha
        text embedding_model
        text status
        text error_message
        int file_count
        int chunk_count
        uuid created_by FK
        timestamptz created_at
        timestamptz updated_at
    }
    ingestion_jobs {
        uuid id PK
        uuid repo_id FK
        text status
        text stage
        int progress_pct
        int attempt
        timestamptz started_at
        timestamptz finished_at
        text error
    }
    files {
        uuid id PK
        uuid repo_id FK
        text path
        text language
        bigint size_bytes
        text content_hash
        text content
    }
    chunks {
        uuid id PK
        uuid repo_id FK
        uuid file_id FK
        int start_line
        int end_line
        text content
        text symbol_name
        text symbol_type
        text language
        text content_hash
        text chunker_version
        vector embedding
        tsvector tsv
    }
    conversations {
        uuid id PK
        uuid user_id FK
        uuid repo_id FK
        text title
        timestamptz created_at
    }
    messages {
        uuid id PK
        uuid conversation_id FK
        text role
        text content
        jsonb citations
        jsonb token_usage
        text status
        int latency_ms
        timestamptz created_at
    }
    eval_questions {
        uuid id PK
        text question
        text expected_answer
        jsonb expected_files
        boolean verified
    }
    eval_runs {
        uuid id PK
        jsonb config
        timestamptz started_at
        timestamptz finished_at
    }
    eval_results {
        uuid id PK
        uuid run_id FK
        uuid question_id FK
        jsonb retrieved
        jsonb metrics
    }
```

## Table notes

- **repositories**: unique `(created_by, url)` so a user cannot register the same repo twice (re-index instead). `status` in `PENDING | INDEXING | READY | FAILED` (CHECK constraint). `url` stored normalized (`https://github.com/<owner>/<name>`).
- **ingestion_jobs** (V4, as built): `status` in `QUEUED | RUNNING | SUCCEEDED | FAILED`; `stage` in `CLONING | SCANNING | EMBEDDING | FINALIZING` (chunking and embedding are interleaved per file, so they share EMBEDDING); `mode` `FULL | INCREMENTAL`; `progress_pct`, `files_total/done/unchanged/removed`, `attempt` (goes up when a job interrupted by a restart is picked up again), `error`. A partial unique index allows at most one QUEUED/RUNNING job per repository. JobRunr keeps its own `jobrunr_*` tables (created automatically); ours is the domain-level view the UI reads. The JobRunr payload holds only our job id.
- **Incremental re-index**: per file, `files.content_hash` decides. Unchanged files keep their chunks and vectors untouched; changed files are replaced atomically (one transaction per file); files that disappeared are deleted. Not yet done: reusing vectors of unchanged chunks inside a changed file.
- **files**: unique `(repo_id, path)`. `content` is stored (text files only, size-capped) so the code viewer and chunk-merging never touch the clone, which is deleted after indexing. `content_hash` is SHA-256 of the content; drives incremental re-index.
- **chunks**: `repo_id` is intentionally denormalized from `files` so retrieval filters on one indexed column without a join. `content_hash` is SHA-256 of the **embedding text** (path + symbol context + code), so a chunker or format change correctly invalidates it. `chunker_version` (e.g. `line-v1`, `java-ast-v1`) lets re-index detect chunker upgrades. `tsv` is a generated column (see below).
- **messages**: `status` in `COMPLETE | CANCELLED | FAILED` (V3). `citations` is a JSON array of `{path, startLine, endLine, symbol?, chunkId}`; `token_usage` is `{inputTokens, outputTokens, model}`.
- **eval_***: Phase 9 only.

## DDL sketch (key parts)

```sql
CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE chunks (
  id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  repo_id        uuid NOT NULL REFERENCES repositories(id) ON DELETE CASCADE,
  file_id        uuid NOT NULL REFERENCES files(id) ON DELETE CASCADE,
  start_line     int  NOT NULL,
  end_line       int  NOT NULL,
  content        text NOT NULL,
  symbol_name    text,
  symbol_type    text,
  language       text,
  content_hash   text NOT NULL,
  chunker_version text NOT NULL,
  embedding      vector(768) NOT NULL,   -- dimension is a build-time config, see below
  tsv            tsvector GENERATED ALWAYS AS (
                   to_tsvector('simple', coalesce(symbol_name,'') || ' ' || content)
                 ) STORED,
  CHECK (start_line >= 1 AND end_line >= start_line)
);

CREATE INDEX chunks_repo_idx   ON chunks (repo_id);
CREATE INDEX chunks_file_idx   ON chunks (file_id);
CREATE INDEX chunks_tsv_idx    ON chunks USING gin (tsv);
CREATE INDEX chunks_embed_hnsw ON chunks USING hnsw (embedding vector_cosine_ops)
  WITH (m = 16, ef_construction = 64);
```

`gen_random_uuid()` is built in from PostgreSQL 13. The `'simple'` text-search configuration is used on purpose: English stemming mangles identifiers (`getUserById`). Identifier splitting (camelCase/snake_case into extra tokens) is a Phase 7 experiment, not assumed to help until measured.

**As built (Phase 2)**: `V2__files_chunks.sql` uses a Flyway placeholder `${embeddingDimensions}` for `vector(N)`, bound to `CODELENS_EMBEDDING_DIMENSIONS` in `application.yml`; `EmbeddingDimensionCheck` fails startup if the column and the configured dimension disagree. The `files.content` column stores the full text of each indexed file.

## HNSW vs IVFFlat

| | HNSW | IVFFlat |
|---|---|---|
| Training step | None; works on an empty table | Needs data first to build lists; poor if built on little data |
| Recall/speed | Generally better recall at a given latency | Faster build, smaller index, lower recall unless `probes` is raised |
| Inserts | Index updates incrementally | Lists drift as data changes |
| Memory | Larger | Smaller |

**Decision: HNSW with cosine distance.** Our table starts empty and grows per repo, which is the worst case for IVFFlat. Expected scale is tens to hundreds of thousands of chunks, where HNSW memory is fine. Defaults `m=16`, `ef_construction=64`; query-time `hnsw.ef_search` is a config value (start 40-100) tuned in Phase 10 from measured recall/latency. These are starting values, not tuned results.

**Filtered search caveat**: every query filters `repo_id = ?`. With an approximate index, a restrictive filter can return fewer than k rows. Mitigations to evaluate in Phase 7: raise `ef_search`, and use pgvector's iterative index scans if available in the version we run (verify pgvector image version in Phase 1). At portfolio scale, an exact fallback (`SET LOCAL enable_indexscan = off` for small repos) is also acceptable. The Phase 7 integration test checks that a small repo in a larger table still returns k results.

## Embedding dimension strategy

- One config value `codelens.embedding.dimensions` (default **768**). The migration column type and the provider request must agree; a startup check compares the configured value with `vector_dims` of the column (via `pg_attribute`/`atttypmod`) and **fails fast** on mismatch.
- 768 is chosen because common free/hosted options can produce it (a local Ollama model with 768 dims; hosted models that support requested/truncated dimensions). Provider model facts must be verified in Phase 2 before relying on this.
- **Changing models (re-embed procedure)**: (1) set new model + dimension in config; (2) add migration `ALTER TABLE chunks ALTER COLUMN embedding TYPE vector(N)` after truncating embeddings, or create a new column `embedding_v2`; (3) mark all repos `NEEDS_REEMBED`; (4) run re-index with `force=true` (ignores content hash); (5) swap index; (6) drop old column. The `embedding_model` name is stored in `repositories.embedding_model` (added in V2) so mixed-model data is detectable and never queried together.
- Vectors from different models are never comparable; the model name is part of the cache/re-index key.

## Retention and deletion

`DELETE /api/repos/{id}` cascades to files, chunks, jobs; conversations are deleted with the repo (their citations would dangle). Deleted-repo cleanup runs in one transaction.

## V5 (Phase 7)
`chunks.tsv` is rebuilt as `to_tsvector('simple', translate(symbol_name || ' ' || content, '._/', '   '))` so identifiers inside dotted or underscored names are searchable; the GIN index is recreated. Existing rows are recomputed by the migration.

## V6 (Phase 8)
`refresh_tokens(id, user_id, family_id, token_hash UNIQUE, expires_at, revoked_at, created_at)`: one row per issued refresh token; `family_id` groups the rotations of one login session. Only the SHA-256 hash is stored. `usage_events(id, user_id, created_at, input_tokens, output_tokens, model, cost_usd, outcome)`: append-only, one row per question, deliberately not linked to conversations so deleting a conversation cannot reset a quota. Indexed by `(user_id, created_at desc)`.
