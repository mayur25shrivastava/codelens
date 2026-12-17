package com.codelens.retrieval;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Reciprocal Rank Fusion: score(chunk) = sum over lists of weight / (k + rank), rank starting at 1. Only ranks are
 * used, so cosine similarities and keyword ranks never need to be made comparable.
 */
public final class Rrf {

    private Rrf() {}

    public static List<RetrievedChunk> fuse(List<List<RetrievedChunk>> lists, double[] weights, int k, int limit) {
        Map<UUID, Double> score = new LinkedHashMap<>();
        Map<UUID, RetrievedChunk> chunk = new LinkedHashMap<>();
        for (int li = 0; li < lists.size(); li++) {
            double w = weights != null && li < weights.length ? weights[li] : 1.0;
            List<RetrievedChunk> list = lists.get(li);
            for (int r = 0; r < list.size(); r++) {
                RetrievedChunk c = list.get(r);
                score.merge(c.chunkId(), w / (k + r + 1), Double::sum);
                // keep the instance that carries a real cosine similarity (the vector hit) when both lists have it
                chunk.merge(c.chunkId(), c, (old, cur) -> cur.similarity() > old.similarity() ? cur : old);
            }
        }
        List<UUID> order = new ArrayList<>(score.keySet());
        order.sort((a, b) -> Double.compare(score.get(b), score.get(a))); // stable: ties keep first-seen order
        List<RetrievedChunk> out = new ArrayList<>();
        for (UUID id : order) {
            if (out.size() >= limit) {
                break;
            }
            out.add(chunk.get(id));
        }
        return List.copyOf(out);
    }
}
