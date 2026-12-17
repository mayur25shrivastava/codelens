-- Domain-level view of indexing jobs (JobRunr keeps its own jobrunr_* tables). See docs/DATA_MODEL.md.
CREATE TABLE ingestion_jobs (
    id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    repo_id         uuid        NOT NULL REFERENCES repositories (id) ON DELETE CASCADE,
    status          text        NOT NULL DEFAULT 'QUEUED' CHECK (status IN ('QUEUED', 'RUNNING', 'SUCCEEDED', 'FAILED')),
    stage           text        CHECK (stage IN ('CLONING', 'SCANNING', 'EMBEDDING', 'FINALIZING')),
    progress_pct    integer     NOT NULL DEFAULT 0 CHECK (progress_pct BETWEEN 0 AND 100),
    force           boolean     NOT NULL DEFAULT false,
    mode            text        CHECK (mode IN ('FULL', 'INCREMENTAL')),
    attempt         integer     NOT NULL DEFAULT 0,
    files_total     integer     NOT NULL DEFAULT 0,
    files_done      integer     NOT NULL DEFAULT 0,
    files_unchanged integer     NOT NULL DEFAULT 0,
    files_removed   integer     NOT NULL DEFAULT 0,
    error           text,
    created_at      timestamptz NOT NULL DEFAULT now(),
    started_at      timestamptz,
    finished_at     timestamptz
);

CREATE INDEX ingestion_jobs_repo_idx ON ingestion_jobs (repo_id, created_at DESC);

-- At most one active job per repository: a second submit or re-index while one is queued/running is rejected.
CREATE UNIQUE INDEX ingestion_jobs_one_active_idx ON ingestion_jobs (repo_id) WHERE status IN ('QUEUED', 'RUNNING');
