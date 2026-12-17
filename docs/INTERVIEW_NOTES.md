# Interview notes: CodeLens

Honest framing first: this is a solo portfolio project. The evaluation harness is built but **no run has been recorded yet**; do not quote accuracy numbers until `eval/results/` holds a committed run. Everything below is about design decisions you can defend, not results.

## 30-second pitch
"CodeLens answers questions about a GitHub repo with citations to exact file and line ranges. The interesting parts are that every citation is validated against what was actually retrieved, that retrieval is hybrid (vector plus full-text), and that I built an evaluation harness so each retrieval choice can be measured on its own instead of assumed."

## Architecture in one breath
React SPA -> nginx -> Spring Boot (virtual threads) -> Postgres 16 with pgvector. Indexing runs as persistent background jobs (JobRunr, same Postgres). Embedding and chat providers sit behind my own interfaces, so Ollama, OpenAI or Anthropic are configuration. Caddy terminates TLS in production.

## Decisions worth defending (ADRs in docs/TECH_DECISIONS.md)
- **Own interfaces over a framework abstraction** (`EmbeddingService`, `LlmService`): the AI library landscape churns; the adapters are small RestClient classes that can be swapped and unit-tested.
- **pgvector in the existing Postgres, not a vector database**: one datastore, transactional deletes with the chunks, hybrid search in one SQL engine. Trade-off: scaling past a single node needs more thought.
- **Hybrid search with Reciprocal Rank Fusion**: scores from vector and full-text are not comparable; ranks are. RRF needs no score calibration. Whether it beats vector-only on this data is what the eval measures.
- **Java AST chunking**: methods are the natural unit of code. Fallback to line windows on any parse failure so one weird file cannot break indexing. Retrieval benefit is unmeasured.
- **Validated citations**: the model's `[n]` markers are checked against the retrieved sources; invalid ones are dropped, and code fences and `items[2]` are not mistaken for citations.
- **Prompt injection stance**: repository content is untrusted; the model has no tools, so the worst case is a misleading answer, not an action. This reduces risk and does not eliminate it, and the docs say so.
- **Auth**: 15-minute JWT plus rotating opaque refresh token stored only as a hash, with replay detection that revokes the whole session (ADR-012). Honest cost: a stolen access token lives up to 15 minutes.
- **Hand-written token bucket instead of Bucket4j** (ADR-010 update): about 80 lines, fully unit-tested, one fewer dependency; in-memory, so per instance.
- **Append-only usage ledger** for quotas and cost, instead of counters that can drift.

## The evaluation story (the strongest thing to talk about)
- One-factor-at-a-time matrix from a baseline, so a difference can be attributed.
- Questions carry `verified: true/false`; unverified ones never reach the headline.
- The report states that one question moves a hit rate by 100/n points and makes no significance claim. Rewrite and rerank are repeated because LLM steps are not deterministic.
- Pure scoring core with no Spring, so the arithmetic is unit-tested without a database or a model.
- If asked "what were the results": say plainly that the harness is done and the first recorded run is the next step, then say what you would expect to learn, not what you found.

## Questions to expect, and straight answers
- *How do you know retrieval works?* The harness measures hit@k, recall, MRR and range overlap against verified questions; I will have numbers after the first run. Until then I have unit tests on the pieces, not a quality claim.
- *What breaks at scale?* Single Postgres node, in-memory rate limits per instance, HNSW build memory, one embedding provider's rate limits. First fix: externalise the limiter and add a read replica or partition by repo.
- *What would you do next?* Run and publish the eval, calibrate the confidence gate (`min-similarity`, currently off because the right threshold is model-specific), add an LLM judge for faithfulness (labelled as judge-scored), support private repos (needs a different data-handling story).
- *Security?* SSRF-safe URL parsing, no symlink following, size/time limits, ownership checked in every query, per-user quotas, secret-file filtering, CSP and read-only container in production. Known gaps: no email verification or password reset, access tokens are not revocable before expiry.

## Things I could not verify (say so if asked)
Spring and JUnit code was written without compiling in the build environment; the first real `mvn verify`, the Docker builds, the model-provider wire formats and the production compose stack are the places surprises can appear. Fix those first when you run it.
