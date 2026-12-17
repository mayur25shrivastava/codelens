package com.codelens.retrieval;

import com.codelens.llm.VectorLiteral;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Cosine-similarity search over one repository's chunks. The repo filter is part of the SQL, so a query can
 * never return another repo's code. Note: HNSW with a restrictive filter can return fewer than k rows;
 * see docs/DATA_MODEL.md (still open after Phase 7; keyword search in the hybrid mode partly covers it).
 */
@Repository
public class VectorSearch {

    private final JdbcClient jdbc;

    public VectorSearch(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<RetrievedChunk> search(UUID repoId, float[] queryVector, int k) {
        return jdbc.sql("select c.id, f.path, c.start_line, c.end_line, c.symbol_name, c.content, "
                        + "1 - (c.embedding <=> :q::vector) as similarity "
                        + "from chunks c join files f on f.id = c.file_id "
                        + "where c.repo_id = :repo "
                        + "order by c.embedding <=> :q::vector limit :k")
                .param("q", VectorLiteral.of(queryVector))
                .param("repo", repoId)
                .param("k", k)
                .query((rs, n) -> new RetrievedChunk(
                        rs.getObject("id", UUID.class),
                        rs.getString("path"),
                        rs.getInt("start_line"),
                        rs.getInt("end_line"),
                        rs.getString("symbol_name"),
                        rs.getString("content"),
                        rs.getDouble("similarity")))
                .list();
    }
}
