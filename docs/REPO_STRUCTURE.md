# Repository Structure & Conventions

## Monorepo layout

```
codelens/
├─ backend/                  Spring Boot app (Maven)
│  ├─ pom.xml
│  ├─ mvnw, .mvn/
│  └─ src/
│     ├─ main/java/com/codelens/
│     │  ├─ CodeLensApplication.java
│     │  ├─ auth/            controller, service, repository, dto, security config
│     │  ├─ repo/
│     │  ├─ ingestion/
│     │  ├─ chunking/
│     │  ├─ retrieval/
│     │  ├─ qa/
│     │  ├─ llm/
│     │  ├─ eval/            (Phase 9: pure core + EvalRunner, profile "eval")
│     │  └─ common/          errors, config properties, web filters, util
│     ├─ main/resources/
│     │  ├─ application.yml, application-dev.yml, application-ollama.yml, application-hosted.yml
│     │  └─ db/migration/    V1__baseline.sql ...
│     └─ test/java/...       unit tests + integration tests (*IT)
│        └─ resources/fixtures/   sample repos, hostile fixtures
├─ frontend/                 React + Vite + TS
│  ├─ package.json, vite.config.ts, tailwind.config.*
│  └─ src/
│     ├─ api/                typed API client, SSE reader
│     ├─ components/         ui primitives, chat, code viewer, repo list
│     ├─ pages/              RepoListPage, RepoPage (chat + viewer), UsagePage
│     ├─ hooks/              TanStack Query hooks
│     ├─ lib/                markdown, formatting
│     └─ test/
├─ infra/
│  ├─ scripts/               package-phase.sh
│  ├─ compose.prod.yml       (Phase 10)
│  └─ observability/         prometheus.yml, grafana provisioning (optional profile)
├─ docker-compose.yml        dev compose (db, backend, frontend) at repo root
├─ eval/
│  ├─ questions/             petclinic.yaml ...
│  ├─ configs/               matrix.yaml
│  ├─ results/               generated reports (committed selectively)
│  └─ run.sh
├─ docs/                     the Phase 0 documents + later INTERVIEW_NOTES.md, DEMO_SCRIPT.md
├─ .github/workflows/        ci.yml
├─ .env.example
├─ .gitignore
├─ CHANGELOG.md
└─ README.md
```
Phase 1 note: the dev compose file lives at the repo root (so `.env` is picked up automatically); each app has its own `Dockerfile` (`backend/Dockerfile`, `frontend/Dockerfile`, `frontend/nginx.conf`). The Maven wrapper could not be generated offline in Phase 1; run `mvn wrapper:wrapper` once locally if you want `mvnw` committed.

## Backend conventions

- Package by feature, then layer inside the feature: `controller`, `service`, `repository`, `dto`, `model`. Cross-feature calls go through the other feature's **service interface** only.
- DTOs are Java `record`s; entities are never returned from controllers.
- Constructor injection only; no field `@Autowired`.
- Configuration via `@ConfigurationProperties` records under prefix `codelens.*` (e.g. `codelens.ingestion.max-files`, `codelens.embedding.dimensions`, `codelens.retrieval.*`, `codelens.llm.*`). No magic numbers in code; every limit in `application.yml` with an env override.
- Providers behind interfaces: `EmbeddingService`, `LlmService`, `Chunker`, `VectorSearch`, `KeywordSearch`, `Reranker`, `QueryRewriter`. Each has a deterministic fake for tests.
- Errors: a small exception hierarchy (`ApiException(code, status)`) mapped by one `@RestControllerAdvice` to the standard error body.
- Logging: SLF4J; request ID in MDC via filter (`X-Request-Id` accepted/generated and returned); never log file contents, secrets, or full prompts at INFO (DEBUG only, off by default).
- SQL in repositories only; named parameters; Flyway migrations are append-only (never edit an applied migration).
- Naming: `*Service`, `*Repository`, `*Controller`, `*Properties`; tests `*Test` (unit), `*IT` (Testcontainers, run via failsafe).
- Formatting: Spotless or google-java-format check in CI (decided in Phase 1).

## Frontend conventions

- TypeScript `strict`; no `any` without a comment.
- Server state via TanStack Query; local UI state via React state; no global store unless needed.
- API types hand-written initially, optionally generated from OpenAPI in Phase 10.
- Components small and presentational where possible; SSE logic isolated in `api/sse.ts` + one hook.
- ESLint + Prettier; Vitest + React Testing Library for: SSE reader, chat message rendering with citations, citation click -> viewer navigation.
- Accessibility basics: keyboard-focusable citation chips, labels on inputs.

## Testing strategy

| Level | Tool | Notes |
|---|---|---|
| Unit | JUnit 5, Mockito | chunkers, filters, URL validator, RRF, packer, prompt builder, citation validator |
| Integration | Testcontainers (`pgvector/pgvector` pg16 image), WireMock | repositories, migrations, ingestion pipeline with fake embeddings, SSE endpoint with stubbed LLM |
| Frontend | Vitest + RTL | key components |
| E2E (manual, scripted) | docker compose + sample repo | documented in each Phase Report |
All CI tests are free and deterministic (no real provider calls). Real-provider checks are manual and labelled as such.

## Git & process

- Trunk-based with short-lived branches per phase or feature; conventional commit messages (`feat:`, `fix:`, `docs:`, `test:`, `chore:`).
- `CHANGELOG.md` updated per phase (Keep a Changelog format).
- Phase zips are produced by a script (`infra/scripts/package-phase.sh <N> <name>`, added in Phase 1) that excludes `node_modules`, `target`, `build`, `dist`, `.git`, `.env`, IDE folders, and clone caches.

## Environment variables (initial list; finalized in Phase 1)

`DB_URL`, `DB_USER`, `DB_PASSWORD`, `SPRING_PROFILES_ACTIVE`, `CODELENS_EMBEDDING_DIMENSIONS`, `CODELENS_EMBEDDING_PROVIDER`, `CODELENS_LLM_PROVIDER`, `OLLAMA_BASE_URL`, `OPENAI_API_KEY` / `ANTHROPIC_API_KEY` / `GEMINI_API_KEY` (only those used), `JWT_SECRET` (Phase 8), `CODELENS_MAX_REPO_FILES` etc.
