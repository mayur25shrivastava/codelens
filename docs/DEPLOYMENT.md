# Deployment

Status of this guide: written from the compose files and checked with `docker compose config` (variables and syntax). **It has not been run end to end**: the build environment had no Docker daemon. Treat the first deployment as the test, and note the 15-minute clone-to-running target in the roadmap is unmeasured.

## Option A: one VPS (recommended)

Needs: a Linux host with Docker (Compose v2), 2 GB RAM or more, a domain whose DNS record points at it, ports 80 and 443 open.

```bash
git clone <your fork> codelens && cd codelens
cp .env.prod.example .env.prod          # fill in every empty value; openssl rand -base64 36 for secrets
docker compose --env-file .env.prod -f docker-compose.prod.yml up -d --build
docker compose --env-file .env.prod -f docker-compose.prod.yml ps     # backend becomes "healthy" after about a minute
```
Open `https://<CODELENS_DOMAIN>`. To try it on one machine first, set `CODELENS_DOMAIN=localhost` (Caddy issues a local certificate; your browser will warn).

What the production stack does differently from the dev compose file:
- Only Caddy publishes ports. The database, backend and frontend are on the internal network only.
- `SPRING_PROFILES_ACTIVE=prod`: Swagger off, graceful shutdown, forwarded headers honoured from private-range proxies only (so per-address rate limits see real client addresses), and a startup guard that **refuses to start** if auth is `dev`, the cookie is not `Secure`, the database password is a default or short, or the JWT secret is under 32 characters.
- Backend container: read-only root filesystem (clones go to a 2 GB tmpfs), all capabilities dropped, `no-new-privileges`, 1.5 GB memory limit.
- Security headers on the UI (CSP, nosniff, frame denial, referrer policy) and HSTS from Caddy.

Model providers: the defaults assume Ollama on the host. On a small VPS that is usually too slow or too big; use a hosted provider (`CODELENS_*_PROVIDER`, `_BASE_URL`, `_API_KEY` in `.env.prod`) and set the quotas (`CODELENS_MAX_*`) to a spend you accept. **Changing the embedding model or dimensions requires re-indexing every repository** (vectors from different models are not comparable) and a migration if the dimension changes (docs/DATA_MODEL.md).

Operations:
- Backup: `infra/scripts/backup-db.sh` (gzip `pg_dump`); restore command is in the script header. Test a restore before relying on it.
- Update: `git pull && docker compose --env-file .env.prod -f docker-compose.prod.yml up -d --build`. Flyway migrates on start.
- Logs: `docker compose ... logs -f backend`. Metrics: set `CODELENS_METRICS_PASSWORD` and scrape `/actuator/prometheus` over the internal network (not reachable from the internet, see the note below).
- Closing signups: `CODELENS_REGISTRATION_OPEN=false`.

Note on metrics: nginx proxies only `/api/`, so `/actuator/*` is not reachable from the internet. The observability profile exists only in the dev compose file; it is not wired into the production file. To scrape in production, add Prometheus to `docker-compose.prod.yml` on the same network and use the basic-auth user `prometheus` with `CODELENS_METRICS_PASSWORD` (see `infra/observability/prometheus.yml`).

## Option B: managed Postgres

The app needs the `vector` extension (`CREATE EXTENSION vector` is run by migration V1; the database role needs permission to create it). Checked on 2026-12-03 from the providers' own pages, not by deploying:
- Neon: "`pgvector` is available on every Neon plan with no add-on required" ([Neon FAQ](https://neon.com/faqs/enable-pgvector-extension)). For HNSW index builds it advises keeping `maintenance_work_mem` under 50 to 60 percent of compute RAM.
- Supabase: lists pgvector among its one-click extensions ([Supabase](https://supabase.com/solutions/hosted-postgres)). The page did not state free-plan limits or whether free projects pause; check before depending on it.

To use one: remove the `db` service from the compose file, point `DB_URL` (`jdbc:postgresql://host/db?sslmode=require`), `DB_USER`, `DB_PASSWORD` at it. The startup guard still requires a 12+ character password. Free tiers can pause or throttle: the JobRunr queue lives in this database, so a paused database stalls indexing.

## Performance notes (nothing here was measured)

- HNSW index: `m=16, ef_construction=64` (V2 migration). Queries use pgvector's default `hnsw.ef_search = 40`, and an HNSW query returns at most `ef_search` rows: keep `retrieval.vector-candidates` (default 30) and `rerank-candidates` (20) at or below 40, or raise `ef_search`.
- Database pool: `DB_POOL_SIZE` (default 10). Requests run on virtual threads, so the pool, not the thread count, is the concurrency limit for database work. Streaming answers do not hold a connection while the model generates.
- Embedding batch size and concurrency (`codelens.embedding.batch-size`, `CODELENS_INGESTION_MAX_CONCURRENT`) are unchanged defaults. Tuning them without the eval numbers would be guessing; run `eval/run.sh` first.
