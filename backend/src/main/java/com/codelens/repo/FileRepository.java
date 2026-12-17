package com.codelens.repo;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Read access to indexed files. Paths are matched exactly against the database, never against a filesystem. */
@Repository
public class FileRepository {

    public record FileContent(String path, String language, long sizeBytes, String content) {}

    private final JdbcClient jdbc;

    public FileRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<FileEntry> listEntries(UUID repoId) {
        return jdbc.sql("select path, size_bytes, language from files where repo_id = :repo order by path")
                .param("repo", repoId)
                .query((rs, n) -> new FileEntry(rs.getString("path"), rs.getLong("size_bytes"), rs.getString("language")))
                .list();
    }

    public Optional<FileContent> find(UUID repoId, String path) {
        return jdbc.sql("select path, language, size_bytes, content from files where repo_id = :repo and path = :path")
                .param("repo", repoId)
                .param("path", path)
                .query((rs, n) -> new FileContent(rs.getString("path"), rs.getString("language"),
                        rs.getLong("size_bytes"), rs.getString("content")))
                .optional();
    }
}
