# Technical Decisions (ADRs)

Status of all ADRs: **Proposed** (pending your approval). Version numbers are deliberately not pinned here; they are verified at the start of the phase that introduces the dependency.

---

## ADR-001: Maven vs Gradle
- **Context**: Java 21 monorepo backend; interview audience is mostly Spring/Maven shops.
- **Options**: Maven; Gradle (Kotlin DSL).
- **Decision**: **Maven** (wrapper `mvnw` to be generated and committed locally; it could not be generated offline in Phase 1).
- **Consequences**: Verbose XML but universally understood, very predictable, first-class Spring Boot parent/BOM and Testcontainers support. Gradle's faster incremental builds are not a bottleneck at this size. Reconsider only if build time becomes painful.

## ADR-002: Spring MVC vs WebFlux
- **Context**: Needs SSE streaming of LLM tokens, blocking JDBC, and clear code you can explain.
- **Options**: MVC + `SseEmitter` on virtual threads; WebFlux (reactive).
- **Decision**: **Spring MVC with virtual threads** (`spring.threads.virtual.enabled=true`).
- **Consequences**: Blocking JDBC/JGit code stays simple; virtual threads make one-thread-per-stream cheap. We forgo reactive backpressure; the LLM client stream is adapted to emitter writes manually. Caveat: do not hold JDBC connections while streaming tokens (fetch context, release, then stream). Pinning issues with `synchronized` in older libraries are checked in Phase 4 load test.

## ADR-003: Spring AI vs direct SDKs; Spring Boot line
- **Context**: Brief requires Spring AI behind our own interfaces. Search on 2026-12-04 indicated Spring AI 2.x is current stable and depends on Spring Boot 4.x, whereas Spring AI 1.x pairs with Boot 3.x.
- **Options**: (a) Boot 3.5.x + Spring AI 1.1.x; (b) Boot 4.x + Spring AI 2.x; (c) direct provider SDKs.
- **Decision**: **(a) by default**, to honour "Spring Boot 3.x" in the brief. Spring AI is wrapped by `EmbeddingService`, `LlmService`, and our own `VectorSearch` (SQL we write, since we need hybrid search and `repo_id` filters). Spring AI's `VectorStore` abstraction is **not** used for chunk storage because our `chunks` table has custom columns, a generated `tsv`, and hybrid queries.
- **Consequences**: We use Spring AI mainly for `ChatClient`/`EmbeddingModel` provider portability (Ollama/OpenAI/Anthropic/Gemini). If you prefer the newest line, switching to (b) is a Phase 1 decision with little code impact because of our wrapper interfaces. **Needs your confirmation.** Exact versions and class names must be verified against current docs in Phase 1.

**Phase 2 update (deviation)**: Maven Central was unreachable in the authoring session, so Spring AI 1.1.x versions and class names could not be verified. Instead of guessing at its API, Phase 2 implements `EmbeddingService` with two thin adapters over Spring's `RestClient` (Ollama `/api/embed`, OpenAI-compatible `/v1/embeddings`) plus a deterministic fake. Because everything depends only on our interface, a Spring AI adapter can replace or sit beside these later. Chat (Phase 3) will revisit this once versions can be verified.

**Phase 3 update**: chat uses the same pattern as embeddings. `LlmService` has thin `RestClient` adapters for Ollama (`/api/chat`), OpenAI-compatible (`/v1/chat/completions`) and Anthropic (`/v1/messages`), wrapped in a retry-with-backoff decorator, plus a fake for tests. All three wire formats were written from memory of their public docs and are **unverified against the live APIs**.

**Phase 4 update**: streaming uses the same adapters (`streamChat`). Ollama is read as NDJSON, OpenAI-compatible and Anthropic as SSE `data:` lines. These wire formats are unverified against the live APIs. Free default: Ollama running locally (`llama3.1` is the configured default name and has not been checked against Ollama's current library; set `CODELENS_LLM_MODEL` to any model you have pulled).

## ADR-004: pgvector vs alternatives
- **Context**: Need vectors, metadata, relational data, and keyword search together; single-user to small-scale.
- **Options**: pgvector; dedicated vector DB (Qdrant/Weaviate/Pinecone); Elasticsearch/OpenSearch.
- **Decision**: **PostgreSQL + pgvector**.
- **Consequences**: One datastore, transactional consistency between files/chunks/embeddings, SQL for hybrid search and filters, easy local setup. Gives up specialised features (quantization at scale, sharding). Scaling story in INTERVIEW_NOTES (Phase 10): read replicas, partition by repo, or move vectors to a dedicated store behind `VectorSearch`.

## ADR-005: `@Async` vs JobRunr vs RabbitMQ
- **Context**: Ingestion is long-running, needs retries, progress, restart safety, and a bounded pool.
- **Options**: `@Async` + bounded `ThreadPoolTaskExecutor`; JobRunr (DB-backed jobs); RabbitMQ.
- **Decision**: `@Async` bounded executor for Phases 2-4; **JobRunr in Phase 5**. RabbitMQ rejected.
- **Consequences**: JobRunr reuses Postgres (no new infra), gives persistent jobs, retries, dashboard, and Micrometer metrics. RabbitMQ adds an operational component with no benefit at one-service scale. JobRunr is dual-licensed (LGPL open-source core; paid Pro features such as priority queues); we use only the open-source core. Verify the current Spring Boot 3 starter coordinates and version in Phase 5; my search results for this were inconclusive/stale and I did not rely on them.

**Phase 5 update (as built)**: JobRunr via `jobrunr-spring-boot-3-starter`, pinned to **7.0.0** because that is the only Boot-3 starter version I could confirm exists; the docs show 9.1.0 for the Boot 4 starter and core 9.0.2 is on Maven Central, so a newer Boot-3 starter very likely exists: check and bump `jobrunr.version`. Only the small `JobRequest` / `JobRequestHandler` / `JobRequestScheduler` API is used (documented, no lambda bytecode analysis). The handler never throws for indexing errors, so JobRunr's automatic retries never silently re-run a slow, possibly paid, embedding job; the user re-indexes explicitly. Orphaned jobs after a crash are re-delivered by JobRunr and resume (attempt counter +1). The JobRunr dashboard is disabled because it has no authentication before Phase 8. Worker count = `codelens.ingestion.max-concurrent`.

## ADR-006: Chunking strategy
- **Context**: Chunk quality limits retrieval quality.
- **Options**: fixed-size line windows with overlap; AST/structure-aware; whole-file; semantic (embedding-based) splitting.
- **Decision**: Phase 2 **line chunker** (default ~60 lines, 10 overlap, max chars cap); Phase 6 **JavaParser AST chunker** for Java with fallback; tree-sitter documented as future work. Semantic splitting rejected (cost, unclear benefit for code).
- **Consequences**: Two chunkers give a real, measurable comparison in Phase 9. `chunker_version` is stored per chunk. Details in RAG_DESIGN.
- **Update (Phase 6)**: implemented with `javaparser-core` 3.27.0 (pinned; not build-verified in the authoring sandbox, logic tested on 3.17.0). Flag `codelens.chunking.java-ast` allows disabling it. Tree-sitter remains future work for other languages.

## ADR-007: Hybrid fusion method
- **Context**: Combine vector and keyword rankings whose scores are not comparable.
- **Options**: weighted score sum (needs normalization); Reciprocal Rank Fusion (RRF); learned fusion.
- **Decision**: **RRF**, `score = sum(1 / (k + rank_i))` with `k=60` default (config), optional per-list weights.
- **Consequences**: No score normalization; robust and easy to explain. Loses score magnitude information. Parameters tuned only via Phase 9 results.
- **Update (Phase 7)**: implemented in `Rrf` with k=60 and an optional keyword weight (default 1.0). Fusion works on ranks only; chunks found by both lists rise to the top.

## ADR-008: Embedding model choice and dimension
- **Context**: Need a free local option for dev and a hosted option for demo; one fixed `vector(N)`.
- **Options**: local Ollama embedding model; OpenAI embeddings; Gemini embeddings; Voyage (Anthropic-recommended partner).
- **Decision**: Standardize on **768 dimensions**. Dev default: a 768-dim local Ollama embedding model. Hosted: a provider/model that supports a 768-dim output. The concrete model names are decided in Phase 2 after checking each provider's current docs (I have not verified current model names and will not guess).
- **Consequences**: A smaller dimension lowers storage/latency at some possible quality cost; this is a measurable trade-off in Phase 9 if time permits. See DATA_MODEL for the re-embed procedure.

## ADR-009: SSE vs WebSocket
- **Context**: Server-to-client token streaming and progress updates; client-to-server is plain REST.
- **Options**: SSE; WebSocket.
- **Decision**: **SSE**.
- **Consequences**: Simpler, works over plain HTTP, auto-reconnect semantics, easy with proxies. One-directional, which matches our need. We use `fetch` streaming instead of `EventSource` because we POST a body and send an Authorization header.

## ADR-010: Redis
- **Decision**: **Not used** unless a concrete need appears. In-memory token-bucket limits are per-instance and acceptable for a single-instance deployment; if multi-instance deployment is demonstrated, Bucket4j's JDBC/Redis backends become relevant and this ADR is revisited.

## ADR-011: Database access
- **Context**: Custom pgvector/tsvector SQL, batch inserts.
- **Options**: JPA/Hibernate; Spring JDBC (`JdbcClient`); jOOQ.
- **Decision**: **Spring Data JPA for simple CRUD aggregates (users, repositories, conversations); `JdbcClient` for chunks, vector and keyword search.** Hibernate `ddl-auto=validate` (Flyway owns schema). **Phase 2 update**: JPA is not used at all so far. Repositories, files and chunks are all plain `JdbcClient` SQL with explicit row mappers; it is simpler, has no entity-mapping surprises, and every query is visible. JPA can be revisited if entity graphs appear in Phase 8.
- **Consequences**: Two access styles, but each used where it is strongest. Avoids fighting Hibernate over `vector`/`tsvector` types.

## ADR-012: Authentication token approach (decided at Phase 8 kickoff)
- **Context**: Several users on one server; the SPA uses `fetch` streaming (SSE), so it can send an Authorization header.
- **Options**: server sessions with a cookie; access-only JWT; short access JWT + rotating refresh token; third-party identity provider.
- **Decision**: **15-minute HS256 access JWT (Spring Security resource server, Nimbus) + opaque refresh token** stored only as a SHA-256 hash, rotated on every use, with theft detection (a replayed token revokes its whole session). The refresh token is in an `HttpOnly; SameSite=Strict` cookie scoped to `/api/auth`; the access token lives only in browser memory (not localStorage). BCrypt for passwords. No CSRF tokens, because API calls use a bearer header and the one cookie is SameSite=Strict and only sent to the auth routes. The signing secret has no default; the app will not start in jwt mode without 32+ characters.
- **Consequences**: A stolen access token is valid up to 15 minutes (no revocation list). HS256 means any service that verifies tokens can also forge them, fine for one backend; switch to RS256 if tokens are ever verified elsewhere. GitHub OAuth login is not built (it was optional); email + password only. A `dev` mode (no login, one fixed user) exists for local use and the older tests and must not be used on a public server. Behind a reverse proxy the client address for auth limits needs `server.forward-headers-strategy` (Phase 10).

**Phase 8 update to ADR-010 (deviation)**: rate limits use a small hand-written token bucket (`TokenBucket`, `RateLimiter`, about 80 lines, unit-tested with a fake clock) instead of Bucket4j. I could not download or verify a Bucket4j version in this build, and the in-memory single-instance case needs nothing more. If limits must be shared across instances, Bucket4j with a JDBC or Redis backend is the way to go and this ADR is revisited. Daily quotas do not use buckets: they count rows in the append-only `usage_events` ledger.

## ADR-013: Production topology (decided at Phase 10 kickoff)
- **Context**: Strangers should be able to run it on one cheap host with HTTPS, and the setup has to be explainable.
- **Options**: platform-as-a-service per component; Kubernetes; a single host with Docker Compose.
- **Decision**: **Docker Compose on one host: Caddy (automatic HTTPS) -> nginx (static UI, `/api` proxy, security headers) -> Spring Boot -> Postgres/pgvector**, only Caddy published, secrets required by compose, unsafe settings rejected at startup.
- **Consequences**: Simple and cheap; single point of failure, no horizontal scaling, in-memory rate limits. Two proxies is one more than strictly necessary: Caddy owns TLS, nginx owns the SPA fallback and SSE settings. Managed Postgres is supported by configuration (docs/DEPLOYMENT.md) but not exercised.

