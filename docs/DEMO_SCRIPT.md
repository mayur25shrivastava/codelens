# Demo script (about 3 minutes)

## Before recording (checklist)
- [ ] Run it fresh: `docker compose up --build`, account created, a model provider working (a slow local model makes a bad demo; use a fast hosted one or pre-warm Ollama).
- [ ] Index the demo repo once beforehand so you can show both the progress view (re-index) and instant Q&A.
- [ ] Have 4 questions ready and tested: one **locate**, one **explain**, one **multi-file**, one the repo cannot answer (**negative**).
- [ ] Browser zoom 125 percent, dark mode off, notifications off, a clean profile with no other tabs.
- [ ] If you have a recorded eval run, have `report.md` open. If not, do not show numbers.

## Script
1. **0:00 Hook (15 s).** "Ask a question about any public GitHub repo and get an answer that points at the exact lines."
2. **0:15 Index (30 s).** Paste the URL, show the live progress (clone, chunk, embed). Say what happens: AST chunking for Java, vectors in pgvector.
3. **0:45 Locate (30 s).** Ask where something is defined. Click the citation: the code viewer opens at the cited lines. Say: "Citations are validated against what was retrieved."
4. **1:15 Explain, streamed (30 s).** Ask a how-does-it-work question. Point at tokens streaming and multiple citations.
5. **1:45 Follow-up (20 s).** Ask a pronoun follow-up ("what calls it?"). Mention rewrite is optional and off by default because it costs a model call.
6. **2:05 Honesty (20 s).** Ask the unanswerable question. The answer says it could not find it. "It refuses instead of inventing."
7. **2:25 Engineering (25 s).** Show the Usage page (quotas, cost), then `eval/run.sh` and the report structure. Say: "Every retrieval choice is a flag I can measure."
8. **2:50 Close (10 s).** Stack, repo link.

## If something fails live
- Model slow: narrate the architecture while it streams; do not apologise.
- Wrong answer: use it. Show that the citations let you check it, which is the point of the product.
