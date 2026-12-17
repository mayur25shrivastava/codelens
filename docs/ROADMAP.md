# CodeLens Roadmap

Codebase Q&A assistant (RAG over GitHub repos). Java 21 / Spring Boot / Postgres+pgvector / React.

## Assumptions (defaults I chose; tell me if any is wrong)

1. **Spring Boot line**: the brief says Boot 3.x. Web search on 2026-12-04 showed the current stable Spring AI (2.x) targets Spring Boot 4.x, while Spring AI 1.x targets Boot 3.x. **Default: Spring Boot 3.5.x + Spring AI 1.1.x.** Exact patch versions must be verified at the start of Phase 1 (not pinned here because I have not confirmed them). See TECH_DECISIONS ADR-003 and the open question in the Phase Report.
2. **Build tool**: Maven (ADR-001).
3. **Web stack**: Spring MVC + `SseEmitter` on virtual threads (ADR-002).
4. **Embedding dimension**: 768, configured once, used by the migration and the embedding provider (ADR-008).
5. **Hosted LLM**: provider-agnostic. Dev default is Ollama (free). One hosted provider (Claude or OpenAI) is chosen in Phase 3. Note: Anthropic has no first-party embeddings model, so hosted embeddings come from OpenAI/Gemini/Voyage even if chat is Claude.
6. **Auth timing**: the brief puts auth in Phase 8. To avoid retrofitting ownership checks, the schema has `created_by` / `user_id` from Phase 1, and Phases 2-7 run behind a single seeded dev user (`dev-user`, auth disabled by profile `dev`). Real JWT arrives in Phase 8.
7. **Public repos only** until optional private-repo work after Phase 8.
8. **Effort model**: 2-3 focused hours per weekday, so about 12 hours/week. A "day" below means one such weekday session.
9. **Eval target repo**: `spring-projects/spring-petclinic` (small, Java, well known). A second, non-Java repo is a stretch goal (EVAL_PLAN).

## Milestone summary

| Phase | Name | Effort (days) | Cumulative | Milestone |
|---|---|---|---|---|
| 0 | Roadmap & design | 2 | 2 | Docs approved |
| 1 | Scaffolding & infra | 3 | 5 | `docker compose up` green, CI green |
| 2 | Ingestion MVP (sync) | 5 | 10 | Repo -> chunks + embeddings in DB |
| 3 | Q&A MVP (non-streaming) | 5 | 15 | **First working end-to-end** (API + basic UI) |
| 4 | Streaming & code viewer | 5 | 20 | **First DEMO-READY version** |
| 5 | Async ingestion, progress, re-index | 6 | 26 | Background jobs + live progress |
| 6 | Structure-aware chunking (AST) | 5 | 31 | Java method/class chunks |
| 7 | Hybrid search, rerank, rewriting | 7 | 38 | All techniques toggleable |
| 8 | Auth, limits, cost, observability | 7 | 45 | Multi-user, 429s, usage page |
| 9 | Evaluation harness | 6 | 51 | Measured numbers + report |
| 10 | Hardening, deploy, polish | 6 | 57 | README, deploy guide, demo script |

Total about 57 working days (about 11-12 calendar weeks at weekday pace). Estimates carry roughly +-30% uncertainty; Phases 5, 7 and 9 are the most likely to slip.

**Demo-ready checkpoint: end of Phase 4.** A recruiter-facing demo (submit repo, streamed cited answer, click citation opens code) is possible then, even with the weaker retrieval. If job-search timing is tight, you can start sharing the project after Phase 4 and keep improving.

**Suggested cut line if time runs short**: Phases 0-4, then 9 (eval, using whatever retrieval exists), then 7 (hybrid only), then 8 (minimal auth). Phase 5 (JobRunr) and Phase 6 (AST) are the best "depth" signals, so drop rerank/rewriting before dropping those.

---

## Phase 1 - Project scaffolding & infrastructure

- **Goal**: a runnable skeleton everything else plugs into.
- **In scope**: monorepo layout; Spring Boot app (health endpoint, global exception handler with the standard error format, config properties structure, springdoc OpenAPI); React+Vite+TS+Tailwind with router and placeholder layout; Docker Compose (pgvector/pgvector:pg16, backend, frontend); `.env.example`; Flyway V1 (extension, `users`, `repositories`); GitHub Actions CI; Testcontainers boot test against real pgvector; `CHANGELOG.md`.
- **Out of scope**: any ingestion, LLM, auth logic.
- **Tasks**: verify current Spring Boot / Spring AI / pgvector image versions; create modules; configure Flyway + `spring.jpa.hibernate.ddl-auto=validate` (or JDBC-only, see ADR); request-ID filter + JSON-ish logging pattern; frontend health widget calling `/api/health`; CI matrix for backend and frontend.
- **Deliverables**: repo skeleton, compose file, CI workflow, zip.
- **Acceptance**: `docker compose up` brings all three services up; UI shows backend health; CI green; boot test passes.
- **Risks**: Boot/Spring AI version mismatch (mitigated by verifying first); Testcontainers needs Docker in CI (GitHub-hosted runners have it).
- **Dependencies**: Phase 0 approval.

## Phase 2 - Ingestion MVP (synchronous; made asynchronous in Phase 5)

- **Goal**: submit a URL, get files + chunks + embeddings in Postgres.
- **In scope**: URL validation/normalization; JGit shallow clone to temp dir; file walker with skip list, secret-file filter, size limits; language detection by extension; `Chunker` interface + line chunker; `EmbeddingService` interface over Spring AI with batching and retry; content hashing; status transitions PENDING -> INDEXING -> READY/FAILED; temp dir cleanup; migrations V2 (`files`, `chunks`, indexes).
- **Out of scope**: async, progress, incremental re-index, AST chunking.
- **Tasks**: `RepoUrlValidator`; `CloneService` (depth=1, timeout, size cap, no symlink follow); `FileFilter`; `LineChunker`; `IngestionPipeline`; `EmbeddingService` + Ollama/OpenAI profiles; `ChunkRepository` (JDBC batch insert with pgvector); tests.
- **Deliverables**: working `POST /api/repos` (blocks until done), tests with stubbed embeddings.
- **Acceptance**: a small public repo ends `READY` with file and chunk counts and non-null embeddings.
- **Risks**: embedding provider rate limits; vector type binding in JDBC (use pgvector-java or Spring AI store, decided in Phase 2 spike). Large repos block the HTTP thread (accepted until Phase 5; hard limits keep it bounded).
- **Dependencies**: Phase 1.

## Phase 3 - Q&A MVP (non-streaming)

- **Goal**: ask a question, get a grounded, cited answer.
- **In scope**: question embedding; vector top-k scoped to `repo_id`; prompt builder with delimited context; `LlmService` over Spring AI ChatClient; citation extraction + server-side validation; similarity-threshold "not found" path; `conversations`/`messages` tables (V3); minimal React UI (submit repo, status, chat box, citation chips).
- **Out of scope**: streaming, code viewer, hybrid search.
- **Tasks**: `PromptBuilder` (+ injection-resistant template); `CitationValidator`; `QaService`; `POST /api/conversations/{id}/messages` returning JSON; UI.
- **Acceptance**: 5 sample questions on a sample repo give cited, plausible answers; an off-topic question returns the "couldn't find" response; prompt-injection fixture test passes.
- **Risks**: model emits malformed citations (mitigate with structured citation format + validator + fallback); weak retrieval blamed on the LLM (deferred to eval).
- **Dependencies**: Phase 2.

## Phase 4 - Streaming & code viewer UI

- **Goal**: the demo-quality UX.
- **In scope**: SSE token stream + final `citations`/`usage` event; incremental markdown rendering; file tree + file content endpoints; read-only code viewer that jumps to and highlights cited lines; history sidebar; stop/cancel; loading/error states.
- **Out of scope**: auth, hybrid search.
- **Tasks**: `SseEmitter` on virtual threads with cancel on disconnect; fetch-based SSE reader (needed later for Authorization header); Monaco vs highlighter decision (default: Monaco, lazy loaded); file-content endpoint with path-traversal guard (files are served from DB, not disk).
- **Acceptance**: tokens appear smoothly; clicking a citation opens the file at the range; history survives refresh; cancel stops server-side generation.
- **Risks**: SSE through proxies buffering (set headers, disable nginx buffering); Monaco bundle size.
- **Dependencies**: Phase 3.

## Phase 5 - Async ingestion, progress & incremental re-indexing

- **Goal**: indexing off the request thread, observable, cheap to repeat.
- **In scope**: JobRunr (ADR-005) with retries, bounded workers, job states; `ingestion_jobs` progress; SSE progress stream; re-index using `last_indexed_commit_sha` + per-file `content_hash` (skip unchanged, delete removed, re-embed only changed chunks); limits/timeouts; retry/resume of failed jobs.
- **Tasks**: introduce `IngestionJob` handler; stage-based progress (CLONING, SCANNING, CHUNKING, EMBEDDING); idempotent per-file transaction; `POST /api/repos/{id}/reindex`; JobRunr dashboard behind dev profile only.
- **Acceptance**: a larger repo indexes in background with live progress; re-index of an unchanged repo completes in seconds with zero embedding calls (measured, reported); killing the app mid-job and restarting resumes or retries cleanly.
- **Risks**: JobRunr version/licence details (verify; Pro features are not needed); partial-state bugs (mitigate with per-file transactions + integration tests).
- **Dependencies**: Phase 2 (can run in parallel with 3/4 if desired, but I recommend after 4 so a demo exists first).

## Phase 6 - Structure-aware chunking

- **Goal**: chunks that align to code boundaries.
- **In scope**: `JavaAstChunker` (JavaParser): class/method/constructor chunks with symbol name/type, signature, parent class, imports summary; oversized-method splitting; fallback to line chunker on parse failure or non-Java; embedding text includes path + symbol context; citations show symbol; `chunker_version` recorded so re-index knows to re-chunk.
- **Out of scope**: tree-sitter (documented as future work unless time remains).
- **Acceptance**: fixture-based unit tests; DB shows symbol metadata; a before/after chunk-quality comparison on petclinic (counts, boundary alignment, no mid-method splits). Retrieval impact is measured in Phase 9, not claimed here.
- **Risks**: JavaParser language-level support for newest syntax (configure language level; fallback covers failures).
- **Dependencies**: Phase 2/5.

## Phase 7 - Retrieval quality

- **Goal**: better retrieval, each technique independently switchable.
- **In scope**: `tsvector` keyword search; RRF fusion; reranker (default: LLM-based listwise rerank on top-N, justified by zero extra infra; cost tracked); query rewriting from history; context budgeting (token-aware packing, de-dup overlapping chunks, merge adjacent chunks).
- **Config flags**: `retrieval.hybrid.enabled`, `retrieval.rerank.enabled`, `retrieval.rewrite.enabled`, `retrieval.k`, `retrieval.rrf.k`, `retrieval.budget.tokens`.
- **Acceptance**: unit tests for RRF, packing and de-dup; every flag toggles behaviour; metrics for per-stage latency.
- **Risks**: tokenization mismatch between providers (use conservative estimator + safety margin); rerank latency/cost.
- **Dependencies**: Phases 3, 6.
- **As built**: all stages and flags done except (a) per-stage latency metrics, which move to Phase 8 observability (Phase 7 only logs stage counts at debug level), and (b) token-aware packing, which is a characters/3.5 estimate. Flag names are `retrieval.hybrid`, `rewrite`, `rerank`, `rrf-k`, `top-k`, `context-max-chars`.

## Phase 8 - Auth, multi-user, limits, cost & observability

- **Goal**: safe to expose to more than one user.
- **In scope**: register/login, JWT (access + refresh decision in ADR at phase start), optional GitHub OAuth2 login; ownership checks everywhere (repos, conversations, messages, files); Bucket4j limits; quotas for repos/questions/tokens; cost tracking per message/user; usage page; Micrometer metrics; optional Prometheus/Grafana compose profile; request-ID logs; security tests.
- **Acceptance**: user A cannot read/modify user B's data (tests, including by guessing IDs); limit breaches return 429 with `Retry-After`; injection and URL-validation tests pass.
- **Risks**: retrofitting auth into SSE (handled by fetch-based SSE from Phase 4); in-memory Bucket4j limits are per-instance (documented; Redis only if multi-instance is demonstrated, see ADR-010 note).
- **Dependencies**: Phases 4, 5.
- **As built**: everything except GitHub OAuth (optional, not built) and Bucket4j (hand-written token bucket, ADR-010 update). Refresh tokens rotate with replay detection; usage uses an append-only ledger so deleting chats cannot reset quotas; Prometheus/Grafana are a compose profile.

## Phase 9 - Evaluation harness (BUILT in 0.9.0; question set and first run still to do by the author)

- **Goal**: measured, reproducible retrieval/answer quality.
- **In scope**: `/eval` CLI (Java module reusing backend services, or standalone runner calling the API; decided in Phase 9 kickoff); question set YAML (40-50, each flagged `verified: true/false`); configs matrix; Recall@k, MRR, hit-rate@k, latency, token cost; optional LLM-as-judge groundedness (labelled as judge-scored); Markdown/HTML report in `/eval/results`.
- **Acceptance**: one command reproduces the report; only measured numbers appear; unverified questions are excluded from headline numbers or reported separately.
- **Risks**: question-set quality dominates results (you review/verify); nondeterminism in LLM steps (fix temperature, record model + date).
- **Dependencies**: Phases 6, 7 (can start question authoring earlier, in parallel).

## Phase 10 - Hardening, deployment & portfolio polish (BUILT in 1.0.0; see CHANGELOG for what was and was not verified)

- **Goal**: strangers can run it; you can defend it.
- **In scope**: fixes from eval findings; performance pass (HNSW params, batch sizes, pool sizes); multi-stage prod images; prod compose; deployment guide (single VPS and one managed-Postgres option with pgvector, verified at the time); final README with measured eval table; `INTERVIEW_NOTES.md`; 2-3 minute demo script and recording checklist.
- **Acceptance**: clone -> running in under 15 minutes following the README (timed on a clean machine/container).
- **Risks**: free-tier hosting limits on RAM/Postgres extensions (verify pgvector availability before committing to a host).
- **Dependencies**: all prior.

---

## Cross-cutting risks

| Risk | Impact | Mitigation |
|---|---|---|
| Spring AI API churn | Rework | Own interfaces (`EmbeddingService`, `LlmService`, `VectorSearch`); verify docs each phase |
| Embedding/LLM cost | Budget | Ollama in dev, stubs in tests, content-hash skipping, per-user quotas |
| Scope creep | Schedule | Cut line above; each phase has explicit out-of-scope |
| Eval question bias | Credibility | Mark verified/unverified; include hard and negative questions |
