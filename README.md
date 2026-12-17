# CodeLens

Codebase Q&A assistant: submit a GitHub repo URL, ask questions in natural language, get answers grounded in the real code with file-and-line citations. Built with Java 21 / Spring Boot, PostgreSQL + pgvector, and React.

**Status: feature-complete (Phase 10 of 10).** The evaluation harness is built, but **no evaluation run has been recorded yet**, so this README makes no accuracy claims; see [Evaluation](#evaluation-phase-9).

## What it does

1. Sign in, paste a public GitHub URL. The server clones it (limits on size, files, time), splits files into chunks (Java by method via an AST parser, everything else by line windows), embeds them and stores them in Postgres with pgvector.
2. Ask a question. Retrieval combines vector and full-text search (fused with Reciprocal Rank Fusion), optionally rewrites follow-ups and reranks; the model answers only from the retrieved code.
3. Answers stream in token by token. Every citation (`file:lines`) is validated against what was retrieved, so the UI cannot show a citation for code that was never provided. If nothing relevant is found, the answer says so.

Design and decisions: [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md), [`docs/RAG_DESIGN.md`](docs/RAG_DESIGN.md), [`docs/TECH_DECISIONS.md`](docs/TECH_DECISIONS.md), [`docs/SECURITY.md`](docs/SECURITY.md). Talking points: [`docs/INTERVIEW_NOTES.md`](docs/INTERVIEW_NOTES.md). Demo plan: [`docs/DEMO_SCRIPT.md`](docs/DEMO_SCRIPT.md). Deploying: [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md).

## Run (Docker)

```bash
cp .env.example .env
# set CODELENS_JWT_SECRET in .env (required): openssl rand -base64 48
docker compose up --build
```
- UI: http://localhost:3000, create an account on the first visit (shows backend + DB health in the header)
- API health: http://localhost:8080/api/health
- Swagger UI (dev profile): http://localhost:8080/swagger-ui.html

## Calling the API with curl (Phase 8)
The curl examples below need an access token (skip this if you run with `CODELENS_AUTH_MODE=dev`):
```bash
TOKEN=$(curl -s -X POST localhost:8080/api/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"you@example.com","password":"your password"}' | python3 -c 'import sys,json;print(json.load(sys.stdin)["accessToken"])')
# then add:  -H "Authorization: Bearer $TOKEN"   to each call (tokens last 15 minutes)
```

## Try ingestion (Phase 2)

Embeddings need a provider. Easiest free path: install [Ollama](https://ollama.com), pull an embedding model (`ollama pull nomic-embed-text`), and keep `CODELENS_EMBEDDING_PROVIDER=ollama`. For a plumbing-only smoke test with no model, set `CODELENS_EMBEDDING_PROVIDER=fake` (vectors have no meaning).

```bash
curl -s -X POST localhost:8080/api/repos -H 'Content-Type: application/json' \
  -d '{"url":"https://github.com/spring-projects/spring-petclinic"}'      # 202 immediately; indexing runs in the background
curl -s localhost:8080/api/repos
```

## Ask questions (Phase 3)

Open http://localhost:3000, index a repo, click it once it shows READY, and ask. You need both an embedding model and a chat model: with Ollama, `ollama pull nomic-embed-text` and `ollama pull llama3.1` (or set `CODELENS_LLM_MODEL` to one you have). For Claude or OpenAI set `CODELENS_LLM_PROVIDER`, `CODELENS_LLM_MODEL` and `CODELENS_LLM_API_KEY` in `.env`. Embeddings are separate: Anthropic has no embeddings API, so combine Claude chat with Ollama or OpenAI embeddings.

API: `POST /api/repos/{id}/conversations`, then `POST /api/conversations/{id}/messages {"content":"..."}` (JSON answer; add `-H 'Accept: text/event-stream'` to stream, see `docs/API_SPEC.md`).

## Streaming and code viewer (Phase 4)

```bash
curl -N -X POST localhost:8080/api/conversations/<id>/messages \
  -H 'Content-Type: application/json' -H 'Accept: text/event-stream' -d '{"content":"Where is main?"}'
```
In the UI: Stop cancels generation, `[n]` markers and source chips open the file at the cited lines, the Files tab browses the indexed code, the Chats tab lists saved conversations (the open one is in the URL as `?c=`).

**Free chat model**: the default is a local Ollama model, no API key. Pull whichever model you like and set `CODELENS_LLM_MODEL` to its name.

## Accounts, limits, usage, metrics (Phase 8)
- **Login**: email and password. The backend refuses to start without `CODELENS_JWT_SECRET` (32+ characters). For a private, single-user local run you can set `CODELENS_AUTH_MODE=dev` to skip login entirely; never do that on a server others can reach. Set `CODELENS_REGISTRATION_OPEN=false` to close sign-up once your accounts exist, and `CODELENS_COOKIE_SECURE=true` behind HTTPS.
- **Limits**: per-minute rate limits and daily question/token quotas (`CODELENS_MAX_*`), `429` with `Retry-After`. Usage page at `/usage`; add prices under `codelens.pricing` to see cost for paid models (local models show no cost).
- **Metrics (optional)**: set `CODELENS_METRICS_PASSWORD` and `GRAFANA_ADMIN_PASSWORD` in `.env`, write the same metrics password to `infra/observability/secrets/metrics_password`, then `docker compose --profile observability up`. Prometheus: http://localhost:9090, Grafana: http://localhost:3001 (dashboard "CodeLens").

## Evaluation (Phase 9)

`eval/run.sh` reproduces the evaluation report: it indexes a pinned commit once per index profile, runs the configurations in `eval/configs/matrix.yaml` over the verified questions in `eval/questions/`, and writes `results.json` and `report.md` to `eval/results/`.

```bash
docker compose up -d postgres          # plus your embedding/chat provider from .env
eval/run.sh --smoke                    # tiny end-to-end check, NOT a benchmark
eval/run.sh                            # retrieval-only, full matrix (needs eval/TARGET commit + verified questions)
eval/run.sh --answers --yes            # also answers (chat-model calls; --yes confirms the estimated cost)
eval/run.sh --render eval/results/<run>/results.json   # re-render the report offline
```

Status: the harness is built, but the petclinic question set is not written yet and no run has been recorded, so this README contains no accuracy numbers on purpose. Numbers belong here only after a run is committed under `eval/results/`. Authoring workflow: see the header of `eval/questions/petclinic.yaml`.

## Retrieval stages (Phase 7)
Questions are answered from hybrid search: Postgres full-text plus vector search, fused with Reciprocal Rank Fusion, then neighbouring chunks of a file are merged into one block. Two optional stages cost an extra LLM call each and are off by default: `CODELENS_REWRITE=true` (rewrites follow-up questions) and `CODELENS_RERANK=true` (LLM reranking). `CODELENS_HYBRID=false` gives vector-only search. Defaults are unmeasured: the Phase 9 harness exists, but no evaluation run has been recorded yet.

## Java AST chunking (Phase 6)
Java files are split by structure (one chunk per method or constructor, a class header chunk, imports, nested types as `Outer.Inner.method`); other languages still use line windows. Set `CODELENS_CHUNK_JAVA_AST=false` to turn it off. Because the chunker version changed, repos indexed earlier are rebuilt automatically on their next "Update index"; until then Q&A keeps working on the old chunks.

## Async indexing and re-index (Phase 5)

```bash
curl -s localhost:8080/api/repos/<id>/status                       # stage, progress, counts
curl -N -H 'Accept: text/event-stream' localhost:8080/api/repos/<id>/status/stream
curl -s -X POST localhost:8080/api/repos/<id>/reindex -H 'Content-Type: application/json' -d '{"force":false}'
```
"Update index" in the UI re-embeds only new/changed/removed files; "Rebuild from scratch" re-embeds everything. Jobs are stored in Postgres (JobRunr), so queued work survives a restart. Worker count: `CODELENS_INGESTION_MAX_CONCURRENT` (default 2).

## Run (without Docker for the apps)

```bash
docker compose up -d db                  # Postgres + pgvector on localhost:5432
cd backend && mvn spring-boot:run        # needs Java 21 + Maven 3.9+
cd frontend && npm ci && npm run dev     # http://localhost:5173, proxies /api to :8080
```

## Deploy
See [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md): `docker-compose.prod.yml` puts Caddy (automatic HTTPS) in front, publishes nothing else, refuses to start with unsafe settings, and needs `.env.prod` (from `.env.prod.example`).

## Test

```bash
cd backend  && mvn test       # unit tests, no Docker needed
cd backend  && mvn verify     # + Testcontainers integration tests (needs Docker)
cd frontend && npm test && npm run build
```

## Layout

`backend/` Spring Boot · `frontend/` React + Vite + TS · `docs/` design docs · `infra/` scripts · `eval/` evaluation harness. See [`docs/REPO_STRUCTURE.md`](docs/REPO_STRUCTURE.md).

Never commit `.env` or API keys.
