package com.codelens.ingestion;

import com.codelens.llm.VectorLiteral;
import java.sql.Types;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL for files and chunks. Vectors are bound as pgvector text literals cast with ?::vector. */
@Repository
public class FileChunkRepository {

    /** One chunk ready to store, with its vector and embedding-text hash. */
    public record ChunkToStore(
            int startLine,
            int endLine,
            String content,
            String symbolName,
            String symbolType,
            String contentHash,
            float[] embedding) {}

    private static final String INSERT_CHUNK = "insert into chunks (repo_id, file_id, start_line, end_line, content, "
            + "symbol_name, symbol_type, language, content_hash, chunker_version, embedding) "
            + "values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::vector)";

    private final JdbcClient jdbc;
    private final JdbcTemplate template;

    public FileChunkRepository(JdbcClient jdbc, JdbcTemplate template) {
        this.jdbc = jdbc;
        this.template = template;
    }

    public UUID insertFile(UUID repoId, ScannedFile f) {
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into files (id, repo_id, path, language, size_bytes, content_hash, content) "
                        + "values (:id, :repo, :path, :lang, :size, :hash, :content)")
                .param("id", id)
                .param("repo", repoId)
                .param("path", f.path())
                .param("lang", f.language())
                .param("size", f.sizeBytes())
                .param("hash", f.contentHash())
                .param("content", f.content())
                .update();
        return id;
    }

    public void insertChunks(UUID repoId, UUID fileId, String language, String chunkerVersion, List<ChunkToStore> chunks) {
        template.batchUpdate(INSERT_CHUNK, chunks, 100, (ps, c) -> {
            ps.setObject(1, repoId);
            ps.setObject(2, fileId);
            ps.setInt(3, c.startLine());
            ps.setInt(4, c.endLine());
            ps.setString(5, c.content());
            ps.setString(6, c.symbolName());
            ps.setString(7, c.symbolType());
            ps.setString(8, language);
            ps.setString(9, c.contentHash());
            ps.setString(10, chunkerVersion);
            ps.setObject(11, VectorLiteral.of(c.embedding()), Types.OTHER);
        });
    }

    /** Removes all indexed data for a repo (chunks go with their files via ON DELETE CASCADE). */
    public void deleteAllForRepo(UUID repoId) {
        jdbc.sql("delete from files where repo_id = :repo").param("repo", repoId).update();
    }

    /** path -> content hash of every indexed file, for incremental re-indexing. */
    public java.util.Map<String, String> fileHashes(UUID repoId) {
        java.util.Map<String, String> out = new java.util.HashMap<>();
        jdbc.sql("select path, content_hash from files where repo_id = :repo")
                .param("repo", repoId)
                .query((rs, n) -> {
                    out.put(rs.getString("path"), rs.getString("content_hash"));
                    return null;
                })
                .list();
        return out;
    }

    public java.util.Set<String> chunkerVersions(UUID repoId) {
        return new java.util.HashSet<>(jdbc.sql("select distinct chunker_version from chunks where repo_id = :repo")
                .param("repo", repoId)
                .query(String.class)
                .list());
    }

    public void deleteFileByPath(UUID repoId, String path) {
        jdbc.sql("delete from files where repo_id = :repo and path = :path")
                .param("repo", repoId)
                .param("path", path)
                .update();
    }

    public int countFiles(UUID repoId) {
        return jdbc.sql("select count(*) from files where repo_id = :repo")
                .param("repo", repoId)
                .query(Integer.class)
                .single();
    }

    public int countChunks(UUID repoId) {
        return jdbc.sql("select count(*) from chunks where repo_id = :repo")
                .param("repo", repoId)
                .query(Integer.class)
                .single();
    }
}
