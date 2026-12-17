# API Specification

Base path `/api`. JSON unless stated. Documented live with springdoc OpenAPI at `/swagger-ui.html` (dev profile). IDs are UUIDs. Timestamps are ISO-8601 UTC.

## Conventions

**Auth** (Phase 8): `Authorization: Bearer <jwt>` on everything except `POST /api/auth/*` and `GET /api/health`. Before Phase 8, profile `dev` injects a fixed dev user and the header is ignored. All resource lookups are scoped to the caller; accessing another user's resource returns **404** (not 403) to avoid leaking existence.

**Error format** (all non-2xx):

```json
{
  "timestamp": "2026-12-04T11:20:00Z",
  "status": 422,
  "code": "INVALID_REPO_URL",
  "message": "Only public github.com repositories are supported.",
  "requestId": "0b6c1f0e-...",
  "details": [{"field": "url", "issue": "host not allowed"}]
}
```

Codes: `VALIDATION_FAILED`, `INVALID_REPO_URL`, `REPO_TOO_LARGE`, `REPO_NOT_READY`, `NOT_FOUND`, `UNAUTHENTICATED`, `RATE_LIMITED`, `QUOTA_EXCEEDED`, `PROVIDER_UNAVAILABLE`, `INTERNAL_ERROR`. Stack traces are never returned.

**Rate limit response**: `429` with `Retry-After: <seconds>` and `code=RATE_LIMITED` or `QUOTA_EXCEEDED`.

**Pagination**: `?page=0&size=20`, response `{items:[], page, size, total}`.

## Health

`GET /api/health` -> `200 {"status":"UP","version":"0.1.0","db":"UP"}`

## Auth (Phase 8)

Every `/api` route except those below needs `Authorization: Bearer <access token>`; a missing, invalid or expired token is `401 {"code":"UNAUTHENTICATED"}`. Public: `GET /api/health`, `POST /api/auth/register|login|refresh|logout`. In `dev` mode (`codelens.auth.mode=dev`, local use only) nothing needs a token and the register/login/refresh/logout routes do not exist.

- `POST /api/auth/register` `{ "email", "password" }` -> `201 { "user": {id,email,role}, "accessToken", "expiresInSeconds" }` + `Set-Cookie: cl_refresh=...`. `400 VALIDATION_FAILED` (bad email; password under 10 characters or over 72 bytes), `409 EMAIL_TAKEN`, `403 REGISTRATION_CLOSED`.
- `POST /api/auth/login` same body and answer (`200`). Wrong password and unknown email both give `401 INVALID_CREDENTIALS`.
- `POST /api/auth/refresh` (no body; the `cl_refresh` cookie is the credential) -> new access token and a new cookie. A refresh token works once; presenting an already-used one revokes the whole session (`401 INVALID_REFRESH`).
- `POST /api/auth/logout` -> `204`, revokes the session and clears the cookie.
- `GET /api/auth/me` -> `{ id, email, role, authMode: "jwt" | "dev" }`.

The access token is a 15-minute HS256 JWT. The refresh token is an opaque random value, stored only as a SHA-256 hash, sent only in an `HttpOnly; SameSite=Strict; Path=/api/auth` cookie (never in a response body). Passwords are hashed with BCrypt.

### Limits (429, with `Retry-After` seconds)
Per user, per minute (token bucket, in memory): questions `ask-per-minute` (10), changes `write-per-minute` (20), reads `read-per-minute` (300). Per client address: auth routes `auth-per-minute` (10); login also 5 per minute per email. Daily (UTC) quotas per user: questions and tokens (`QUOTA_EXCEEDED`, resets 00:00 UTC). The repository cap is `409 REPO_LIMIT_REACHED`. Error codes: `RATE_LIMITED`, `QUOTA_EXCEEDED`.

## Repositories

`POST /api/repos`
```json
{ "url": "https://github.com/spring-projects/spring-petclinic" }
```
- Phase 5+: returns immediately with `202 {"repo": {…repo object, status PENDING…}, "job": {…job object, status QUEUED…}}`; indexing runs on a background worker (JobRunr).
- Errors: `422 INVALID_REPO_URL`, `409` if already registered (returns existing id), `413 REPO_TOO_LARGE`, `429`.

`GET /api/repos` -> page of
```json
{
  "id": "…", "url": "https://github.com/…", "owner": "spring-projects", "name": "spring-petclinic",
  "defaultBranch": "main", "status": "READY", "lastIndexedCommitSha": "ab12…",
  "fileCount": 120, "chunkCount": 640, "errorMessage": null, "createdAt": "…"
}
```
`GET /api/repos/{id}` -> single object. `DELETE /api/repos/{id}` -> `204`.

`POST /api/repos/{id}/reindex` `{ "force": false }` (body optional) -> `202` same shape as submit. Default is **incremental**: the repo is re-cloned and only new, changed (by content hash) and removed files are processed; the repo stays `READY` and queryable meanwhile. It automatically becomes a full rebuild (repo `INDEXING`, old data cleared) when `force=true`, the repo is not `READY`, the embedding model changed, or the chunker version changed. `409 JOB_ACTIVE` if a job is already queued or running; `429 RATE_LIMITED` above `codelens.ingestion.max-active-jobs-per-user`.

`GET /api/repos/{id}/status` ->
```json
{ "status": "READY", "errorMessage": null,
  "job": { "jobId":"…", "status":"RUNNING", "stage":"EMBEDDING", "progressPct":42, "mode":"INCREMENTAL",
           "attempt":1, "filesDone":5, "filesTotal":12, "filesUnchanged":100, "filesRemoved":0, "error":null,
           "createdAt":"…", "startedAt":"…", "finishedAt":null } }
```
`job.status` is `QUEUED | RUNNING | SUCCEEDED | FAILED`; `job` is `null` if the repo has never had a job. `filesTotal` counts the files that needed embedding in this run. A failed re-index keeps the previous index usable: repo `status` stays `READY` and `errorMessage` says `Re-index failed: …`.

`GET /api/repos/{id}/status/stream`, `text/event-stream` (404 as JSON before streaming if the repo is not yours). It polls the job row once a second and sends an event only when something changed:
```
event: progress
data: {"status":"RUNNING","stage":"EMBEDDING","progressPct":42,"filesDone":5,"filesTotal":12,"mode":"INCREMENTAL"}

event: done
data: {"status":"READY","fileCount":120,"chunkCount":640,"mode":"INCREMENTAL","filesIndexed":2,"filesUnchanged":118,"filesRemoved":0}
```
`event: error` carries `{code:"INDEXING_FAILED",message}`. The stream ends after `done` or `error`. `: ping` comments every 15 s.


## Files (code viewer)

`GET /api/repos/{id}/tree` ->
```json
{ "path": "", "type": "dir", "children": [
  {"path": "src", "type": "dir", "children": [...]},
  {"path": "README.md", "type": "file", "size": 1204, "language": "markdown"}
]}
```
`GET /api/repos/{id}/files?path=src/main/java/App.java` ->
```json
{ "path": "src/main/java/App.java", "language": "java", "sizeBytes": 2210, "lineCount": 88, "content": "…" }
```
Path is looked up in the `files` table by exact match; it is never joined to a filesystem path. `404` if not indexed.

## Conversations & messages

`POST /api/repos/{id}/conversations` `{ "title": "optional" }` -> `201 {"id","repoId","title"}`. Requires repo `READY` else `409 REPO_NOT_READY`.
`GET /api/repos/{id}/conversations` -> list for the sidebar.
`GET /api/conversations/{id}` ->
```json
{ "id": "…", "repoId": "…", "title": "…", "messages": [
  { "id":"…", "role":"user", "content":"Where is auth handled?", "createdAt":"…" },
  { "id":"…", "role":"assistant", "content":"Authentication is handled in … [1]",
    "citations":[{"index":1,"chunkId":"…","path":"src/…/SecurityConfig.java","startLine":22,"endLine":58,"symbol":"SecurityConfig.filterChain"}],
    "usage":{"inputTokens":3100,"outputTokens":210,"model":"…"}, "latencyMs":4200 }
]}
```
`DELETE /api/conversations/{id}` -> `204`.

### Ask a question

`POST /api/conversations/{id}/messages`
Request: `{ "content": "Where is authentication handled?" }` (max length configurable, default 2000 chars).

- `Accept: application/json` (or none) -> `200` with the assistant message object above.
- `Accept: text/event-stream` -> SSE stream (Phase 4).

Request errors (`400` validation, `404`, `409 REPO_NOT_READY`, `429 RATE_LIMITED` when `codelens.llm.max-concurrent-requests` answers are already running) are returned as normal JSON error bodies **before** any stream starts, even when the client asked for `text/event-stream`.

Because browsers' `EventSource` cannot send POST bodies or an `Authorization` header, the client uses `fetch` and reads the stream manually.

**SSE events** (in order; every `data:` is one line of JSON):

```
event: start
data: {"conversationId":"…","userMessageId":"…"}

event: token
data: {"text":"Authentication is "}

event: token
data: {"text":"handled in the SecurityConfig class [1]."}

event: citations
data: {"citations":[{"index":1,"chunkId":"…","path":"…","startLine":22,"endLine":58,"symbol":"…"}],"dropped":0,"text":"<final answer text>"}

event: done
data: {"messageId":"…","usage":{"inputTokens":3100,"outputTokens":210,"model":"…"},"latencyMs":4200,"grounded":true,"status":"COMPLETE"}
```
- Tokens are raw model output. The `citations` event carries the **validated final text** (invented `[n]` markers removed); the client replaces what it streamed with it.
- `event: error` `{code,message}` may occur after `start`; the stream then ends. If some tokens were already produced, the partial answer is saved with `status=FAILED`.
- `grounded:false` with the fixed "couldn't find" text is sent when nothing was retrieved (or the optional confidence gate fired), without calling the LLM. The text is delivered as one `token` event.
- `dropped` is the number of model citations rejected by validation.
- **Cancel**: closing the connection stops server-side generation; the partial assistant message is saved with `status=CANCELLED` (empty partials are not saved). The user's question is saved as soon as the stream starts.
- History sent to the model contains only complete question/answer pairs, so a failed or cancelled turn never produces two user turns in a row.
- A comment line `: ping` is sent every 15 s to keep proxies from closing an idle connection. nginx must not buffer (`proxy_buffering off`, already set in `frontend/nginx.conf`).

## Admin / eval (Phase 9)

`POST /api/admin/eval/runs` (role ADMIN) `{ "config": {...} }` -> `202 {"runId"}`; `GET /api/admin/eval/runs/{id}`. The primary interface is the CLI; endpoints are optional.

## Usage (Phase 8)

`GET /api/usage?days=30` (1-90) -> `{ "limits": {maxQuestionsPerDay, maxTokensPerDay, maxReposPerUser}, "today": Day, "repoCount": 2, "daily": [Day] }` where `Day = {day, questions, inputTokens, outputTokens, costUsd}` (UTC days, newest first, empty days absent). The numbers come from an append-only ledger (`usage_events`), so deleting conversations does not change them. `costUsd` uses the price table in `codelens.pricing` and is 0 for models without a price (local models). Only the caller's own usage is returned. Token counts cover chat only, not embeddings.

## Metrics (Phase 8)

`GET /actuator/health` is public. `GET /actuator/prometheus` needs HTTP basic (user `prometheus`, password `CODELENS_METRICS_PASSWORD`); with no password set it is closed. Metrics: `codelens_qa_questions_total{outcome}`, `codelens_qa_retrieval_seconds`, `codelens_qa_generation_seconds`, `codelens_llm_tokens_total{type,model}`, `codelens_llm_cost_usd_total{model}`, `codelens_ratelimit_rejected_total{category}`, `codelens_quota_rejected_total{kind}`, `codelens_ingestion_jobs_total{status,mode}`, `codelens_ingestion_duration_seconds`, plus the standard JVM/HTTP ones.
