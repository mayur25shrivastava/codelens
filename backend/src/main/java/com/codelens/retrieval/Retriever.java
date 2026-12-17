package com.codelens.retrieval;

import com.codelens.common.config.CodeLensProperties;
import com.codelens.llm.ChatMessage;
import com.codelens.llm.EmbeddingBatcher;
import com.codelens.llm.LlmService;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * The retrieval pipeline (docs/RAG_DESIGN.md section 4): [rewrite] -> embed -> vector top-N -> [keyword top-N ->
 * RRF] -> [LLM rerank] -> top-k -> [merge adjacent]. Every bracketed stage is behind a flag in
 * {@code codelens.retrieval} so Phase 9 can measure each one on its own.
 */
@Service
public class Retriever {

    private static final Logger log = LoggerFactory.getLogger(Retriever.class);

    private final EmbeddingBatcher embeddings;
    private final VectorSearch vectorSearch;
    private final KeywordSearch keywordSearch;
    private final QueryRewriter rewriter;
    private final Reranker reranker;
    private final CodeLensProperties.Retrieval cfg;

    public Retriever(EmbeddingBatcher embeddings, VectorSearch vectorSearch, KeywordSearch keywordSearch,
                     LlmService llm, CodeLensProperties props) {
        this.embeddings = embeddings;
        this.vectorSearch = vectorSearch;
        this.keywordSearch = keywordSearch;
        this.cfg = props.retrieval();
        this.rewriter = new QueryRewriter(llm);
        this.reranker = new Reranker(llm, cfg.rerankSnippetChars());
    }

    public RetrievalResult retrieve(UUID repoId, String question, List<ChatMessage> history) {
        String query = cfg.rewrite() ? rewriter.rewrite(question, history) : question;
        if (cfg.keywordOnly()) {
            return keywordOnly(repoId, query);
        }
        float[] vector = embeddings.embedAll(List.of(query)).get(0);

        int pool = cfg.rerank() ? Math.max(cfg.rerankCandidates(), cfg.topK()) : cfg.topK();
        int vectorN = cfg.hybrid() ? Math.max(cfg.vectorCandidates(), pool) : pool;
        List<RetrievedChunk> vec = vectorSearch.search(repoId, vector, vectorN);
        double best = vec.isEmpty() ? 0.0 : vec.get(0).similarity();

        List<RetrievedChunk> candidates;
        int keywordHits = 0;
        if (cfg.hybrid()) {
            List<RetrievedChunk> kw = keywordSearch.search(repoId, query, cfg.keywordCandidates());
            keywordHits = kw.size();
            candidates = Rrf.fuse(List.of(vec, kw), new double[] {1.0, cfg.keywordWeight()}, cfg.rrfK(), pool);
        } else {
            candidates = vec.size() > pool ? vec.subList(0, pool) : vec;
        }
        if (cfg.rerank()) {
            candidates = reranker.rerank(query, candidates);
        }
        List<RetrievedChunk> top = candidates.size() > cfg.topK() ? candidates.subList(0, cfg.topK()) : candidates;
        if (cfg.mergeAdjacent()) {
            top = ContextMerger.merge(top, cfg.maxMergedChars());
        }
        log.debug("Retrieval: query='{}' vector={} keyword={} final={}", query, vec.size(), keywordHits, top.size());
        return new RetrievalResult(List.copyOf(top), best, query);
    }

    /** Eval-only ablation: lexical search alone, no embedding call. Confidence is reported as 1.0 so the gate never fires. */
    private RetrievalResult keywordOnly(UUID repoId, String query) {
        int pool = cfg.rerank() ? Math.max(cfg.rerankCandidates(), cfg.topK()) : cfg.topK();
        List<RetrievedChunk> kw = keywordSearch.search(repoId, query, Math.max(cfg.keywordCandidates(), pool));
        List<RetrievedChunk> candidates = kw.size() > pool ? kw.subList(0, pool) : kw;
        if (cfg.rerank()) {
            candidates = reranker.rerank(query, candidates);
        }
        List<RetrievedChunk> top = candidates.size() > cfg.topK() ? candidates.subList(0, cfg.topK()) : candidates;
        if (cfg.mergeAdjacent()) {
            top = ContextMerger.merge(top, cfg.maxMergedChars());
        }
        return new RetrievalResult(List.copyOf(top), 1.0, query);
    }
}
