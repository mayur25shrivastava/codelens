# Security & Threat Model

Assets: user accounts and sessions, API keys (LLM/embeddings), server resources (CPU, disk, memory, spend), other users' indexed code, host filesystem and network.
Trust boundary: **everything inside a cloned repository is untrusted input**, as are user-supplied URLs and questions.

## Threats and mitigations

| # | Threat | Vector | Mitigations | Phase |
|---|---|---|---|---|
| T1 | **Prompt injection** | Code/comments/README with instructions aimed at the LLM (exfiltrate system prompt, change behaviour, fake citations) | Delimited `<context>` with escaping of closing tags; system rule that context is data; no tools/function-calling given to the model (nothing to hijack); citations built server-side from DB; output never rendered as HTML (markdown sanitized on client); injection fixture tests | 3, 4, 8 |
| T2 | **SSRF via clone URL** | `url` pointing at internal hosts, `file://`, `ssh://`, redirects, `github.com@evil.com` tricks | Strict parser: scheme `https`, host exactly `github.com` (after IDN/lowercase normalization), no userinfo, no port, path must match `/<owner>/<repo>` with allowed charset; we construct the clone URL ourselves from owner/name rather than passing user input through; reject `.git` suffix variants consistently; JGit configured to not follow redirects to other hosts (verify behaviour in Phase 2 test) | 2 |
| T3 | **Path traversal / symlink escape** | Malicious repo with symlinks to `/etc/passwd`, `..` paths, huge directory depth | Do not follow symlinks (walk with `NOFOLLOW_LINKS`, skip symlink entries); resolve real path and require it stays under the temp root; ignore `.git`; files served to users come from DB by exact path match, never from disk | 2, 4 |
| T4 | **Resource exhaustion** | Giant repo, zip-bomb-like content, millions of files, slow clone | `depth=1`; clone timeout; max repo size/files/file size; max indexed bytes; bounded worker pool; per-user concurrent-job limit; temp dir quota and guaranteed cleanup (finally + startup sweeper) | 2, 5, 8 |
| T5 | **Secret leakage** | Repo contains `.env`, keys; indexed then returned to the (or another) user | Secret-file and content filters (RAG_DESIGN s1); never embed or store; per-user data isolation so a user's repo is only visible to them; logs never print file contents | 2, 8 |
| T6 | **Cost/abuse attacks** | Spamming questions/repos to burn provider budget | Bucket4j rate limits; per-user quotas (repos, questions, tokens); max question length; max output tokens; content-hash skipping; global kill-switch config; spend alert metric | 8 |
| T7 | **Broken access control (IDOR)** | Guessing repo/conversation UUIDs | Ownership check in every service method (via `userId` param, not just controller); 404 on foreign resources; cross-user tests for every endpoint | 8 |
| T8 | **Auth weaknesses** | Weak passwords, token theft, brute force | BCrypt/Argon2; password min length; login rate limit; short-lived JWT; secrets from env; HTTPS-only deployment guidance; no tokens in URLs or logs | 8, 10 |
| T9 | **API key exposure** | Keys in git, logs, error messages | Env vars only; `.env` gitignored; `.env.example` with placeholders; log scrubbing; CI secret scan step (e.g. gitleaks) | 1, 10 |
| T10 | **XSS via model/code output** | Repo content with `<script>` rendered in UI | React escaping by default; markdown renderer without raw HTML; code viewer treats content as text; CSP header in prod | 4, 10 |
| T11 | **Injection into SQL** | Search terms, paths | Parameterized queries only (`JdbcClient` named params); `tsquery` built via `websearch_to_tsquery`/`plainto_tsquery`, never string-concatenated | 2, 7 |
| T12 | **Dependency/supply chain** | Vulnerable libs | Dependabot or periodic `mvn versions` / `npm audit` in CI (report-only at first) | 1, 10 |
| T13 | **DoS via SSE** | Many open streams | Max concurrent streams per user; timeouts; cancel on disconnect; virtual threads keep cost low but not zero | 4, 8 |
| T14 | **Data retention/privacy** | Indexed code of private repos (later) sent to a third-party LLM | Public repos only initially; UI states that code excerpts are sent to the configured provider; Ollama option keeps data local; private-repo support requires explicit opt-in and token handling design (separate ADR) | 8+ |

## Defence-in-depth notes

- The LLM is given **no tools**, so a successful injection can at worst produce a misleading answer, not take actions. This is a deliberate design constraint; adding tool use would require a new threat review.
- Citations shown to users are derived from retrieval results; an injected "see file X" cannot create a link to an arbitrary path.
- Prompt-injection defences reduce, but do not eliminate, risk. The README will say so rather than claim immunity.
- Clone sandboxing: the process should run as a non-root user in the container with a read-only root filesystem except for the temp dir (Phase 10). Network egress allowlist (github.com + provider) is recommended for prod deployment but not enforced by the app.

## Security test list (accumulated)

- URL validator: table-driven tests with at least 30 hostile URLs (userinfo tricks, unicode lookalikes, `http`, other hosts, trailing dots, encoded slashes).
- File walker: fixture repo with symlink to outside, `..` names, deeply nested dirs, oversized file, binary file.
- Secrets: fixture files must not appear in chunks table.
- Prompt: fixture chunk with injection text and a closing-tag spoof; assert delimiters intact, citations validated, refusal behaviour kept (with stubbed LLM returning an obedient/malicious output to prove validator behaviour; real-LLM behaviour is checked manually and reported as such).
- AuthZ: for every endpoint, user B gets 404 on user A's resource.
- Rate limit: 429 with `Retry-After`.

## Phase 10 review (hardening pass)

Reviewed by reading the code and configuration, not by penetration testing. Not run: dynamic scans, dependency scans beyond `npm audit`, Docker image scans.

| Area | Finding | Action |
|---|---|---|
| Client address behind proxies | Per-address auth limits used the socket address, which behind nginx/Caddy is the proxy for every user. | `prod` profile sets `server.forward-headers-strategy=native`; Tomcat trusts forwarded headers only from private-range proxies (T6, T8). Not tested against a real proxy chain. |
| Unsafe production config | Dev auth mode, insecure cookie, default DB password or short JWT secret could reach production silently. | `ProdSettingsGuard` refuses to start under the `prod` profile (unit-tested logic). |
| Published ports | Dev compose publishes db and backend ports. | `docker-compose.prod.yml` publishes only Caddy 80/443. |
| Container hardening | Backend ran with a writable root filesystem. | Prod backend: read-only root, tmpfs `/tmp` for clones, all capabilities dropped, no-new-privileges, memory limit (T4). Not run. |
| Browser hardening | No security headers on the UI. | CSP, nosniff, frame denial, referrer and permissions policy in nginx; HSTS in Caddy (T10). The CSP was loaded in headless Chromium against the built login page with zero violations; other pages (code viewer, usage) were not exercised. |
| Swagger / API docs | Enabled in dev. | Disabled in `prod`. |
| SQL | String concatenation found only for constant column lists; all values bound as parameters (T11). | None needed. |
| Secrets in logs | Searched for log lines with tokens, passwords, keys: none found. | None needed. |
| CORS | Not configured; UI and API share an origin through nginx. | None needed. |
| Supply chain | Only `npm audit` in CI. | Added Dependabot (Maven, npm, Docker, Actions), least-privilege workflow permissions (T12). |

Known remaining gaps: access tokens cannot be revoked before they expire (15 minutes); no email verification or password reset; rate limits are in memory and per instance; no automated image or dependency scanning of the backend; prompt injection is reduced, not eliminated (T1).

