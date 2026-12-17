# Changelog

All notable changes per phase. Format based on Keep a Changelog.

## [1.0.0] - Phase 10: Hardening, deployment and polish - 2026-12-08
### Added
- `docker-compose.prod.yml` + `.env.prod.example` + `infra/caddy/Caddyfile`: Caddy with automatic HTTPS in front, only ports 80/443 published, required secrets (compose stops if one is missing), read-only backend container, dropped capabilities, memory limit, healthchecks, restart policies.
- `prod` profile: forwarded-header handling (private-range proxies only), graceful shutdown, Swagger off, configurable DB pool; `ProdSettingsGuard` refuses to start with dev auth, an insecure cookie, a default or short DB password, or a short JWT secret.
- UI security headers (CSP, nosniff, frame denial, referrer/permissions policy) in nginx; HSTS in Caddy.
- `infra/scripts/backup-db.sh`; CI job validating scripts (shellcheck), both compose files, and the production image builds; Dependabot for Maven, npm, Docker and Actions; least-privilege workflow permissions.
- Docs: `DEPLOYMENT.md` (VPS and managed Postgres, pgvector availability checked against Neon and Supabase pages), `INTERVIEW_NOTES.md`, `DEMO_SCRIPT.md`, SECURITY.md Phase 10 review table, ADR-013; README rewritten with a "what it does" section.
### Not done
- **No performance tuning**: nothing was measured, so no defaults were changed; DEPLOYMENT.md notes the `hnsw.ef_search` (40) ceiling on candidate counts.
- **No measured eval table in the README**: no eval run exists (petclinic questions unauthored, no pinned commit). The README says so.
- **The "clone to running in 15 minutes" acceptance test was not run.**
### Verified in this build
- Both compose files pass `docker compose config` (and the prod file fails with a clear message when secrets are missing). CSP loaded in headless Chromium against the built login page: zero violations. `ProdSettings` logic and the new YAML parse. Frontend build passes.
### Not verified
- No Docker daemon: images were not built, the prod stack was never started, the healthcheck command, Caddyfile and read-only/tmpfs setup are untested. Spring/JUnit code (`ProdSettingsGuard`, `ProdSettingsTest`, everything since Phase 1) was never compiled or run; the first real `mvn verify` is the main outstanding risk.

## [0.9.0] - Phase 9: Evaluation harness - 2026-12-08
### Added
- `eval/run.sh`: one command that checks out the pinned target commit, indexes it once per index profile, runs every configuration over every verified question, and writes `eval/results/<timestamp>-<label>/results.json` (all raw per-question data) and `report.md`. `--answers` also generates and scores answers; `--smoke` runs a tiny end-to-end check on the bundled fixture; `--render results.json` re-renders a report with no database or network.
- Pure, Spring-free core in `com.codelens.eval` (question parser, scorer, aggregator, config matrix, cost plan, report renderer, results JSON); `EvalRunner` (profile `eval`) is the only Spring-touching class.
- Metrics: hit@1/3/5/k, recall@k, MRR, range-overlap@k (where a question gives lines), retrieval latency p50/p95; with answers: correct-refusal rate, false-refusal rate, citation hit rate, lexical answer-point coverage, answer latency, tokens, cost.
- `eval/configs/matrix.yaml`: baseline plus one-factor variations (chunker, header, search, rerank, rewrite, k, merge) and two labelled combinations. Rewrite/rerank configurations are repeated (`--eval.repeat`, default 3) and reported as mean with min to max.
- Cost control: the run prints how many chat-model calls it will make and refuses above 50 unless `--yes`.
- Ablation switches in the product code: `codelens.retrieval.keyword-only` (skip embedding and vector search) and an embedding-header flag on `IngestionPipeline` (`EmbeddingTextBuilder.build(..., header)`); defaults unchanged.
### Not built / deviations
- **No benchmark numbers are included.** No run was possible in the build environment (no database, no model provider, no Docker). Nothing in the repository claims a measured result.
- **The petclinic question set is not authored.** `eval/questions/petclinic.yaml` is an empty list with the schema and authoring workflow; `eval/TARGET` has no pinned commit yet. Questions must be written against the real checkout and verified by a human. `eval/questions/smoke.yaml` (3 unverified questions about the fixture) exists only to exercise the harness.
- No LLM judge. Answer-point coverage is a lexical check. Token cost is recorded for answers only (not rewrite/rerank/embedding calls).
- The target is read from a local checkout (copied without `.git`) because the normal shallow cloner cannot pin a SHA.
### Notes
- Verified in a javac harness (71 checks on synthetic data, including the YAML loader, the shipped matrix, JSON round trip and report rendering). New/changed Spring and JUnit code was parse-checked and its imports resolved, but NOT compiled against Spring or run; JUnit tests (`EvalCoreTest`, header on/off) were written but not run.

## [0.8.0] - Phase 8: Auth, multi-user, limits, cost and observability - 2026-12-07
### Added
- Accounts: `POST /api/auth/register|login|refresh|logout`, `GET /api/auth/me`. 15-minute JWT access tokens; rotating refresh token in an HttpOnly, SameSite=Strict cookie, stored hashed, with replay detection (ADR-012). BCrypt passwords, generic login errors, constant-time-ish login for unknown emails.
- Every `/api` route now requires a bearer token (health and the auth routes excepted). Ownership was already enforced in every query; `SecurityIT` proves user B gets 404 on every ID of user A.
- Rate limits (per user: ask / write / read; per address: auth; per email: login) and daily quotas (questions, tokens) with `429` and `Retry-After`; repository cap (`409 REPO_LIMIT_REACHED`).
- Usage ledger `usage_events` (`V6`), cost per answer from a configurable price table, `GET /api/usage`, and a Usage page in the UI.
- Micrometer metrics on `/actuator/prometheus` (HTTP basic, closed unless a password is set), request-ID plus user-ID in log lines, optional `docker compose --profile observability` with Prometheus and a Grafana dashboard.
- UI: login/register page, protected routes, silent token refresh (one shared refresh for parallel requests), sign out, usage page. 53 Vitest tests (11 new).
### Changed
- `codelens.auth.mode` now defaults to `jwt`; `dev` (no login) is opt-in. `CODELENS_JWT_SECRET` (32+ characters) is required in jwt mode; there is no default.
- The "too many concurrent answers" 429 now carries `Retry-After`.
- Backend tests default to dev mode via `src/test/resources/application.properties`; the new ITs switch to jwt.
### Notes
- As before, Spring code, JUnit and Testcontainers tests were NOT compiled or run (no Maven Central, no Docker). Pure logic (credentials, token bucket, request classification, quota day) ran in a harness: 46 checks. The refresh-token rotation SQL, the usage query and the V6 migration ran on a local Postgres 16 (without pgvector). Frontend typecheck, 53 tests, build and `npm audit` (0 vulnerabilities) passed.
- Unverified in this build: Spring Security 6 behaviour for SSE re-dispatch (handled with `dispatcherTypeMatchers(ASYNC, ERROR).permitAll()`), the Nimbus `ImmutableSecret` encoder wiring, the Prometheus/Grafana image tags.
- Deviation: hand-written token bucket instead of Bucket4j (ADR-010). Not built: GitHub OAuth login, email verification, password reset, admin UI, embedding-token accounting.
- Limits are per server instance (in memory). The per-email login limit lets someone lock out a known email for a minute at a time.

## [0.7.0] - Phase 7: Hybrid retrieval, rewrite, rerank, context budgeting - 2026-12-06
### Added
- Hybrid search: Postgres full-text (`tsvector`) keyword search plus vector search, fused with Reciprocal Rank Fusion (`score = sum weight/(k+rank)`, k=60). Catches exact identifiers that embeddings blur. Flag `codelens.retrieval.hybrid` (`CODELENS_HYBRID`, default true).
- `V5__tsv_word_breaks.sql`: the keyword index now treats `.`, `_` and `/` as word breaks. Without it Postgres reads `Owner.addPet` as one token and a search for "owner" misses it (checked on a real Postgres 16; the migration itself was run there against a stand-in table without pgvector).
- Query rewriting for follow-up questions (one extra LLM call, only when the chat has history). Used for retrieval only; the answering model still sees the user's own words. Flag `CODELENS_REWRITE`, default false.
- Optional LLM rerank (one listwise call over the top 20 candidates; the reply is parsed as numbers only, so text planted in a repo can at worst reorder candidates). Flag `CODELENS_RERANK`, default false.
- Context budgeting: chunks of the same file that overlap or touch are merged into one exact block (cap `max-merged-chars`), contained chunks are dropped, and chat history is capped by `history-max-chars` (oldest pairs dropped first).
- `Retriever` service owns the whole pipeline; `QaService` just calls it. Confidence gate (`min-similarity`, still off by default) now uses the best vector similarity.
- Tests: QueryTermsTest, RrfTest, ContextMergerTest, QueryRewriterTest, RerankerTest, HistoryBuilderTest additions, `HybridRetrievalIT`.
### Changed
- `QaService` no longer talks to `VectorSearch`/`EmbeddingBatcher` for retrieval.
### Notes
- As before, Spring code and JUnit/Testcontainers tests were NOT compiled or run (no Maven Central, no Docker). Pure logic ran in a harness: 46 checks passed. The keyword SQL and the V5 expression ran on a local Postgres 16.
- Defaults are my judgement, not measurements: hybrid on, rewrite and rerank off (they cost an extra LLM call each). Phase 9 should decide.
- Not done: path-name matching in keyword search; pgvector filtered-HNSW recall tuning (`ef_search` / iterative scan); token-accurate budgeting (still characters / 3.5).

## [0.6.0] - Phase 6: JavaParser AST chunking - 2026-12-06
### Added
- `JavaAstChunker`: Java files are chunked by structure. One chunk per method/constructor (with its Javadoc and annotations), a class header chunk (declaration, Javadoc, fields, member signatures list), an imports chunk, and a "fields" chunk for fields declared after methods. Nested types get symbols like `Outer.Inner.method`. Tiny adjacent methods (< `small-method-lines`, default 5) are merged; oversized methods are split on statement boundaries, then blank lines, then lines. Chunk content is always the exact source lines, so citations stay valid.
- `RoutingChunker`: Java goes to the AST chunker, everything else to the line chunker. Stored `chunker_version` is `java-ast-v1+line-v1`, so existing indexes rebuild automatically on the next re-index (Phase 5 rule); Q&A on the old index keeps working until then.
- `CodeChunk.signature`: embedded (as a `Signature:` line) to help retrieval, never shown to the model or cited.
- Fallback to the line chunker on parse failure, parser exceptions or stack overflow, and files with no type declarations (e.g. `package-info.java`).
- Config: `codelens.chunking.java-ast` (`CODELENS_CHUNK_JAVA_AST`, default true) lets Phase 9 A/B the two chunkers; `small-method-lines`.
- Tests: `JavaAstChunkerTest`, `EmbeddingTextBuilderTest`; `IngestionPipelineIT` asserts symbol names and the new chunker version.
### Notes
- Backend Spring code and JUnit/Testcontainers tests were NOT compiled or run (Maven Central blocked, no Docker). The chunker logic ran in a harness against JavaParser 3.17.0 (bundled in this sandbox's Gradle): 252 checks passed, including a run over 109 of this project's own sources.
- `pom.xml` pins JavaParser 3.27.0, which I could not download or exercise. Verify it builds; 3.17.0 cannot parse records or newer pattern syntax (those files fell back to the line chunker in my harness; 3.27 should parse them).
- Known limits: records and compact constructors are treated as plain members; imports are not repeated in headers; vectors of unchanged chunks inside a changed file are not reused; no tree-sitter (other languages still use line windows).

## [0.5.0] - Phase 5: Async ingestion, progress, incremental re-index - 2026-12-06
### Added
- Background indexing with JobRunr (jobs persisted in the same Postgres). `POST /api/repos` now returns `202` with the repo and a queued job; `V4__ingestion_jobs.sql` tracks status, stage, progress, mode and file counts, with at most one active job per repo.
- `GET /api/repos/{id}/status` and `GET /api/repos/{id}/status/stream` (SSE: `progress`, `done`, `error`).
- `POST /api/repos/{id}/reindex`: incremental by file content hash (unchanged files keep their chunks and vectors; changed files are replaced atomically; removed files deleted), or full with `force` / model change / chunker change / non-READY repo. The repo stays queryable during an incremental run.
- Failure handling: a failed first/full index leaves nothing behind (repo FAILED); a failed re-index keeps the previous index (repo stays READY with a "Re-index failed" note). Crash recovery: an interrupted job is picked up again (attempt +1).
- Per-user cap on queued/running jobs (`codelens.ingestion.max-active-jobs-per-user`, 429).
- UI: live progress bar (stage, files done/total) in the repo list and on the repo page, "Update index" and "Rebuild from scratch" buttons, error display, and progress that survives a page refresh. 42 Vitest tests.
### Changed
- `IngestionPipeline.run` takes a progress listener and a force flag and reports its mode; empty files are not stored.
- Shared `SseSender` (thread-safe SSE writer) used by answer streaming and status streaming; executor bean renamed `streamExecutor`.
### Notes
- As before, Spring/JobRunr-dependent backend code, JUnit tests and Testcontainers tests were NOT compiled or run (Maven Central blocked, no Docker). Pure logic (progress mapping, re-index planning) ran in a harness: 13 checks passed. Frontend typecheck, tests, build and audit passed.
- JobRunr is pinned to 7.0.0 (the only Boot-3 starter version I could confirm). Check Maven Central and bump.
- The JobRunr dashboard is disabled (no auth until Phase 8).
- Not yet done: reusing vectors of unchanged chunks inside a changed file; webhook-driven re-index.

## [0.4.0] - Phase 4: Streaming + code viewer - 2026-12-05
### Added
- SSE answers: `POST /api/conversations/{id}/messages` with `Accept: text/event-stream` streams `start`, `token`, `citations`, `done`/`error` events with a 15 s heartbeat; JSON stays the default. Validation errors are plain JSON before any stream starts.
- Streaming for all LLM adapters (Ollama NDJSON, OpenAI-compatible SSE, Anthropic SSE) via `LlmService.streamChat` and `StreamParsers`; retries only happen before the first token is emitted.
- Cancellation: closing the connection stops generation; partial answers are saved as `CANCELLED` (or `FAILED` on provider errors). Concurrency cap `codelens.llm.max-concurrent-requests` (429 `RATE_LIMITED`).
- `GET /api/repos/{id}/tree` and `GET /api/repos/{id}/files?path=` (served from the database, exact path match).
- Frontend: incremental markdown rendering (no raw HTML, safe links), clickable `[n]` markers and citation chips that open the code viewer at the cited range, file tree, read-only code viewer with line numbers and range highlight, history sidebar (open, new, delete), open chat kept in `?c=` so it survives a refresh, Stop button, loading/error states. 31 Vitest tests.
### Changed
- Conversation history sent to the model now contains only complete question/answer pairs (`HistoryBuilder`).
- Framework 4xx errors (bad UUID, unsupported media type, missing parameter) now return their own 4xx status instead of 500; error bodies are always JSON.
- `messages` rows are written with client-generated ids; the user question is stored before generation starts.
### Notes
- As in earlier phases, Spring-dependent backend code, JUnit tests and Testcontainers tests were NOT compiled or run (Maven Central blocked, no Docker). Pure logic (stream parsers, retry-on-stream, fake LLM, file tree, history pairing) ran in a harness: 28 checks passed. Frontend typecheck, tests, build and audit all ran and passed.
- The three streaming wire formats were written from memory of the providers' public docs and are unverified against live APIs.
- No syntax colouring in the code viewer yet (line numbers and range highlight only).

## [0.3.0] - Phase 3: Q&A MVP (non-streaming) - 2026-12-05
### Added
- Conversations and messages (`V3__conversations.sql`), `POST/GET/DELETE` conversation endpoints and `POST /api/conversations/{id}/messages` (JSON).
- Repo-scoped cosine vector search (`VectorSearch`), `ContextPacker` (budget, containment de-dup, whole-line truncation), `PromptBuilder` (delimited untrusted context, tag neutralisation), `CitationValidator` (server-side validation, code-span aware, citations built from stored chunks), "not found" handling.
- `LlmService` with Ollama, OpenAI-compatible and Anthropic adapters, retry decorator, and a fake; configurable via `codelens.llm.*`.
- Refuses to answer if the repo was indexed with a different embedding model than the one now configured.
- React UI: submit repo with progress/errors, repo list with status and delete, repo page with chat, sample questions, citation chips, "unverified" warning, Vitest tests (9 passing).
### Notes
- Spring-dependent backend code, JUnit tests and Testcontainers tests were NOT compiled or run (Maven Central blocked, no Docker). Pure Q&A logic was executed through a harness (29 checks passed); frontend typecheck, tests, build and audit all ran and passed.
- The confidence gate is off by default (needs Phase 9 calibration).

## [0.2.0] - Phase 2: Ingestion MVP (synchronous) - 2026-12-05
### Added
- `POST/GET/DELETE /api/repos`: strict GitHub URL allowlist validator, JGit shallow clone (depth=1, wall-clock timeout, temp dir always deleted), file scanner (skip list, secret files and content, binary/non-UTF-8, size/count/byte limits, symlinks never followed), language detection, SHA-256 content hashing.
- `Chunker` interface + `LineChunker` (window/overlap/max-chars, prefers blank-line breaks).
- `EmbeddingService` interface with Ollama and OpenAI-compatible adapters and a deterministic fake; `EmbeddingBatcher` (batching, exponential-backoff retry, response validation).
- Flyway `V2__files_chunks.sql` (files, chunks with HNSW + GIN indexes; dimension from placeholder), startup dimension check, dev user (auth mode `dev`).
- Concurrency cap on simultaneous indexing; failed indexing removes partial data and marks the repo FAILED.
### Changed
- Exceptions: `CodeLensException` base (plain int status) so domain code stays free of Spring types.
### Notes
- Spring-dependent code and all JUnit/Testcontainers tests were NOT compiled or run in the authoring environment (Maven Central blocked, no Docker). Pure logic (URL validator, filter, scanner, chunker, batcher) was executed through a separate harness: 109 checks passed.

## [0.1.0] - Phase 1: Scaffolding & infrastructure - 2026-12-04
### Added
- Spring Boot 3.5 backend skeleton: `/api/health`, global exception handler with the standard error body, request-ID filter (MDC + `X-Request-Id`), validated `codelens.*` config properties, springdoc OpenAPI (dev profile only), feature package layout.
- Flyway `V1__baseline.sql`: `vector` extension, `users`, `repositories`.
- Unit tests (exception handler, request-ID filter) and a Testcontainers integration test against `pgvector/pgvector:pg16`.
- React 18 + Vite + TypeScript + Tailwind frontend: router, placeholder layout, TanStack Query health badge, Vitest tests.
- Docker Compose (db, backend, frontend/nginx), Dockerfiles, `.env.example`.
- GitHub Actions CI (backend `mvn verify`, frontend typecheck/test/build/audit).
- `infra/scripts/package-phase.sh`.
### Notes
- Backend was NOT compiled or run in the authoring environment (see Phase 1 report).
