package com.codelens.retrieval;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Full-text (keyword) search over one repository's chunks using the generated {@code tsv} column
 * ('simple' config, symbol name + content, dots and underscores treated as word breaks since V5). Catches exact
 * identifiers that embeddings blur. Terms are OR-ed; ts_rank_cd rewards chunks where terms occur close together.
 */
@Repository
public class KeywordSearch {

    private final JdbcClient jdbc;

    public KeywordSearch(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<RetrievedChunk> search(UUID repoId, String question, int k) {
        String tsQuery = QueryTerms.toTsQuery(question);
        if (tsQuery == null) {
            return List.of();
        }
        return jdbc.sql("select c.id, f.path, c.start_line, c.end_line, c.symbol_name, c.content "
                        + "from chunks c join files f on f.id = c.file_id, to_tsquery('simple', :q) as query "
                        + "where c.repo_id = :repo and c.tsv @@ query "
                        + "order by ts_rank_cd(c.tsv, query) desc, c.id limit :k")
                .param("q", tsQuery)
                .param("repo", repoId)
                .param("k", k)
                .query((rs, n) -> new RetrievedChunk(
                        rs.getObject("id", UUID.class),
                        rs.getString("path"),
                        rs.getInt("start_line"),
                        rs.getInt("end_line"),
                        rs.getString("symbol_name"),
                        rs.getString("content"),
                        0.0))
                .list();
    }
}
