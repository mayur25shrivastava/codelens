# Evaluation Plan

Goal: produce **measured** numbers for retrieval and answer quality, and compare configurations. No number appears in the README unless a run produced it (run config, date, model names, and commit SHA are stored with each result).

## 1. Target repository

**Primary: `spring-projects/spring-petclinic`.** Small, Java, widely known (easy for you to verify answers and for interviewers to recognise), has controllers, services/repositories, config, tests, templates. Pin evaluation to a **specific commit SHA** so results are reproducible.
Limitation: it is small, so retrieval is easy; results will look better than on a large repo. **Stretch**: a second, larger Java or mixed-language repo (chosen with you in Phase 9) to avoid over-claiming. Candidate selection is deferred; I have not checked current repo sizes.

## 2. Question set (40-50)

Stored in `/eval/questions/<repo>.yaml`:

```yaml
- id: q012
  question: "Where is the Owner entity validated before saving?"
  category: locate        # locate | explain | multi-file | identifier | negative | followup
  expected_files:
    - path: src/main/java/.../OwnerController.java
      lines: [60, 85]      # optional range for finer metrics
  expected_answer_points:  # short facts a correct answer must contain
    - "uses @Valid / BindingResult"
  verified: true           # false until a human has confirmed against the pinned commit
  notes: ""
```

Target mix (about 45): 12 locate ("where is X"), 10 explain ("how does X work"), 8 multi-file/flow, 6 exact-identifier lookups, 5 negative (feature does not exist -> expected refusal), 4 follow-up pairs (tests rewriting).
**Authoring workflow**: I draft questions by reading the pinned checkout; you verify each against the code and flip `verified: true`. Headline metrics use **verified questions only**; unverified are reported separately. I will not mark anything verified myself.
Avoid leakage: questions are written from the code's behaviour, not by copying class names into the question for the identifier-free categories (otherwise keyword search trivially wins).

## 3. Metrics

Retrieval (computed at file level, and at chunk/line-range level where a range exists), per question then averaged:
- **Hit rate@k**: 1 if any expected file appears in top-k.
- **Recall@k**: fraction of expected files found in top-k.
- **MRR**: mean of 1 / rank of the first expected file.
- **Range overlap@k** (when range given): top-k contains a chunk overlapping the expected range.
- Latency per stage (p50/p95), tokens and estimated cost for rewrite/rerank/embedding calls.
k values reported: 1, 3, 5, 8, 10 (final-context k is the one that matters for answers).

Negative questions are scored separately: **correct refusal rate** (should return `grounded:false`) and **false-refusal rate** on positive questions.

Answer quality (optional, Phase 9 end, clearly labelled **LLM-judged**):
- **Groundedness**: judge model checks each claim against the retrieved chunks (supported / unsupported).
- **Citation validity**: deterministic (all citations in retrieved set) - not LLM-judged.
- **Answer-point coverage**: judge checks `expected_answer_points`.
Caveat to print in the report: judge scores are noisy and biased toward fluent answers; use judge model different from the answering model if possible; sample 10 judgments for manual spot-check and report agreement.

## 4. Configuration matrix

| Dimension | Values |
|---|---|
| Chunker | `line-v1`, `java-ast-v1` |
| Embedding header | on, off |
| Search | vector-only, keyword-only, hybrid (RRF) |
| Rerank | off, on (top-20) |
| Query rewrite | off, on (follow-up questions only) |
| k (final) | 3, 5, 8 |
| Embedding model | local default vs hosted (if budget allows) |

A full cross-product is wasteful. Plan: **one-factor-at-a-time** from a baseline (`line-v1`, header on, vector-only, no rerank, no rewrite, k=8), then a small number of combined "best guess" configs. Each run indexes the repo once per (chunker, header, embedding model) and reuses the index across query-time settings.

## 5. Runner design

CLI: `./eval/run.sh --repo petclinic --configs eval/configs/matrix.yaml --out eval/results/<timestamp>/`
- Ingests the pinned commit (or reuses an index keyed by config hash), runs each question against each config, stores raw retrieved IDs + metrics as JSON, then renders `report.md` (and HTML) with tables.
- Deterministic where possible: temperature 0, fixed seeds, recorded model identifiers. LLM steps remain nondeterministic; for rerank/rewrite, repeat 3 runs on a subset to report variance rather than pretending to be exact.
- With 45 questions, differences of a few points are within noise. The report states n and shows per-category breakdown; I will not describe a difference as an improvement unless it is consistent across categories or clearly larger than the repeat variance. No significance claims without a test.

## 6. Report contents

Setup (repo + SHA, models, dates), summary table (config x metric), per-category tables, failure analysis (list of missed questions and why: chunk boundary, vocabulary, multi-file), cost/latency table, limitations, and a "what changed next" list feeding Phase 10.

## 7. Cost control

Retrieval-only runs need only embedding calls (cheap/local). Rerank/rewrite/judge runs are limited to the chosen configs. Estimated token spend is printed before a run and requires `--yes` above a configured threshold.

## 8. As built (Phase 9)

- **Runner decision**: a Spring `CommandLineRunner` under profile `eval`, reusing the real `Retriever`, `QaService` and `IngestionPipeline`, rather than a standalone API client. Measuring the production code path is the point; the arithmetic lives in a Spring-free package so it can be tested without a database.
- **Index profiles**: one index per distinct (chunker, header) pair, stored as repo `eval/<repo>-<profile>` for the dev user and reused when READY at the same commit and embedding model (`--eval.reindex=true` forces a rebuild). Search mode, rerank, rewrite, k and merge are query-time and share an index.
- **Honesty rules enforced in code**: unverified questions are excluded unless `--eval.include-unverified=true` and then reported in a separate section; failed question runs count as misses and are reported; the report states that one question moves a rate by 100/n points and makes no significance claims; a run on a dirty checkout is refused.
- **Deviations from the plan**: no LLM judge; answer-point coverage is lexical; cost recorded for answers only; target read from a local checkout; keyword-only search required a new `keyword-only` flag; header-off required a pipeline constructor flag.
- **Status**: the question set is NOT authored and no run has been made. See `eval/questions/petclinic.yaml` for the authoring workflow.
