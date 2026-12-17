# Architecture

## 1. System context

```mermaid
flowchart LR
    U[User / Browser] -->|HTTPS, SSE| FE[React SPA]
    FE -->|REST + SSE| BE[CodeLens Backend<br/>Spring Boot]
    BE -->|JDBC| DB[(PostgreSQL 16<br/>+ pgvector)]
    BE -->|git clone depth=1| GH[GitHub<br/>public repos]
    BE -->|chat + embeddings| LLM[LLM / Embedding Provider<br/>Claude, OpenAI, Gemini, or Ollama]
```

## 2. Component diagram (backend)

```mermaid
flowchart TB
    subgraph API[Web layer]
        AC[auth controller]
        RC[repo controller]
        QC[qa controller - SSE]
    end
    subgraph ING[ingestion]
        IJ[IngestionJob handler]
        CL[CloneService - JGit]
        FF[FileFilter / SecretFilter]
        IP[IngestionPipeline]
    end
    subgraph CHK[chunking]
        CI[Chunker interface]
        LC[LineChunker]
        JC[JavaAstChunker]
    end
    subgraph RET[retrieval]
        VS[VectorSearch]
        KS[KeywordSearch - tsvector]
        FU[RRF Fusion]
        RR[Reranker]
        QR[QueryRewriter]
        CB[ContextBudgeter]
    end
    subgraph QA[qa]
        QS[QaService]
        PB[PromptBuilder]
        CV[CitationValidator]
    end
    subgraph LLMP[llm]
        ES[EmbeddingService]
        LS[LlmService]
        TC[Token / cost tracker]
    end
    DB[(Postgres + pgvector)]

    RC --> IJ --> CL --> FF --> IP
    IP --> CI
    CI --> LC
    CI --> JC
    IP --> ES
    IP --> DB
    QC --> QS --> QR --> RET
    QS --> PB --> LS
    QS --> CV
    VS --> DB
    KS --> DB
    VS --> FU
    KS --> FU --> RR --> CB --> PB
    ES --> TC
    LS --> TC
    AC --> DB
```

## 3. Ingestion sequence

```mermaid
sequenceDiagram
    actor U as User
    participant API as Repo API
    participant J as Job queue
    participant W as Ingestion worker
    participant GH as GitHub
    participant E as EmbeddingService
    participant DB as Postgres

    U->>API: POST /api/repos {url}
    API->>API: validate + normalize URL, quota check
    API->>DB: insert repository (PENDING), ingestion_job
    API->>J: enqueue job
    API-->>U: 202 {repoId, jobId}
    J->>W: run job
    W->>DB: status=INDEXING
    W->>GH: shallow clone (depth=1, timeout, size cap)
    W->>W: scan + filter files (skip list, secrets, size)
    loop per file (hash changed?)
        W->>W: chunk (AST or line)
        W->>E: embed batch (retry/backoff)
        E-->>W: vectors
        W->>DB: upsert file + chunks (one tx)
        W-->>U: progress via SSE
    end
    W->>DB: delete files no longer present
    W->>DB: status=READY, last_indexed_commit_sha
    W->>W: delete temp dir
```

Phase 5: the request only registers the repo and a job row, then enqueues a JobRunr job and returns 202. A worker runs the flow and writes stage/progress to `ingestion_jobs`; the UI follows it over SSE (the stream polls that row).

## 4. Q&A sequence

```mermaid
sequenceDiagram
    actor U as User
    participant API as QA API (SSE)
    participant R as Retrieval
    participant DB as Postgres
    participant L as LlmService

    U->>API: POST /conversations/{id}/messages {content}
    API->>DB: save user message
    API->>R: retrieve(repoId, question, history)
    R->>R: rewrite query (if follow-up)
    R->>DB: vector top-N + keyword top-N (repo scoped)
    R->>R: RRF fuse -> rerank -> dedupe/merge -> pack to budget
    R-->>API: ranked chunks (+ scores)
    alt evidence weak
        API-->>U: event: token "I couldn't find this in the indexed code" + done
    else
        API->>L: stream(prompt with delimited context)
        loop tokens
            L-->>API: token
            API-->>U: event: token
        end
        API->>API: parse + validate citations against retrieved set
        API->>DB: save assistant message, citations, usage, latency
        API-->>U: event: citations, event: done {usage}
    end
```

## 5. Components

- **Web layer**: thin controllers; DTOs only; global exception handler produces the standard error body.
- **auth**: users, password hashing, JWT filter. Dev profile uses a fixed dev user until Phase 8.
- **repo**: repository registration, status, metadata, tree/file-content endpoints (served from DB).
- **ingestion**: clone, filter, orchestrate chunk -> embed -> persist; job handler and progress reporting.
- **chunking**: `Chunker` interface; `LineChunker` default; `JavaAstChunker` for `.java`; chosen per file by `ChunkerRegistry` with fallback.
- **retrieval**: pure functions where possible (fusion, packing) so they are unit-testable; each stage toggleable.
- **qa**: conversation orchestration, prompt building, citation parsing/validation, SSE emission.
- **llm**: our `EmbeddingService`/`LlmService` interfaces; Spring AI adapters behind them; token and cost accounting.
- **eval**: runner and metrics, reusing retrieval services (Phase 9).
- **common**: errors, config properties, request-ID filter, utilities.

Layering rule: controller -> service -> repository; no controller touches a repository; no feature package reaches into another's repository (call the other's service).

## 6. Threading

Spring MVC on virtual threads (Java 21). SSE handlers run on a virtual thread and block on the LLM stream. Ingestion runs on a bounded worker pool (JobRunr workers in Phase 5; `@Async` bounded executor before that). Embedding calls are batched and rate-limited per provider config.
