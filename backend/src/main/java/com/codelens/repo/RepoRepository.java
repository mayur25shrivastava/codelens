package com.codelens.repo;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL for the repositories table. Every read/write that takes a user is scoped by created_by (IDOR guard). */
@Repository
public class RepoRepository {

    private static final String COLUMNS = "id, url, owner, name, default_branch, last_indexed_commit_sha, "
            + "embedding_model, status, error_message, file_count, chunk_count, created_at";

    private static final RowMapper<RepoRow> MAPPER = RepoRepository::map;

    private final JdbcClient jdbc;

    public RepoRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public UUID insertPending(UUID userId, NormalizedRepoUrl url) {
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into repositories (id, url, owner, name, status, created_by) "
                        + "values (:id, :url, :owner, :name, 'PENDING', :user)")
                .param("id", id)
                .param("url", url.url())
                .param("owner", url.owner())
                .param("name", url.name())
                .param("user", userId)
                .update();
        return id;
    }

    public Optional<RepoRow> findByUserAndUrl(UUID userId, String url) {
        return jdbc.sql("select " + COLUMNS + " from repositories where created_by = :user and url = :url")
                .param("user", userId)
                .param("url", url)
                .query(MAPPER)
                .optional();
    }

    public Optional<RepoRow> findForUser(UUID userId, UUID id) {
        return jdbc.sql("select " + COLUMNS + " from repositories where id = :id and created_by = :user")
                .param("id", id)
                .param("user", userId)
                .query(MAPPER)
                .optional();
    }

    /** Unscoped lookup for background jobs, which run without a calling user. Never expose this to controllers. */
    public Optional<RepoRow> findById(UUID id) {
        return jdbc.sql("select " + COLUMNS + " from repositories where id = :id")
                .param("id", id)
                .query(MAPPER)
                .optional();
    }

    public List<RepoRow> listForUser(UUID userId) {
        return jdbc.sql("select " + COLUMNS + " from repositories where created_by = :user order by created_at desc")
                .param("user", userId)
                .query(MAPPER)
                .list();
    }

    public boolean deleteForUser(UUID userId, UUID id) {
        return jdbc.sql("delete from repositories where id = :id and created_by = :user")
                        .param("id", id)
                        .param("user", userId)
                        .update()
                > 0;
    }

    public void markIndexing(UUID id, String embeddingModel) {
        jdbc.sql("update repositories set status = 'INDEXING', error_message = null, embedding_model = :model, "
                        + "updated_at = now() where id = :id")
                .param("id", id)
                .param("model", embeddingModel)
                .update();
    }

    public void markReady(UUID id, String commitSha, String defaultBranch, int fileCount, int chunkCount) {
        jdbc.sql("update repositories set status = 'READY', error_message = null, last_indexed_commit_sha = :sha, "
                        + "default_branch = :branch, file_count = :files, chunk_count = :chunks, updated_at = now() "
                        + "where id = :id")
                .param("id", id)
                .param("sha", commitSha)
                .param("branch", defaultBranch)
                .param("files", fileCount)
                .param("chunks", chunkCount)
                .update();
    }

    /** A failed re-index keeps the previous index usable: status stays READY, the message is shown to the user. */
    public void markReindexFailed(UUID id, String message) {
        jdbc.sql("update repositories set error_message = :msg, updated_at = now() where id = :id")
                .param("id", id)
                .param("msg", message)
                .update();
    }

    public void markFailed(UUID id, String message) {
        jdbc.sql("update repositories set status = 'FAILED', error_message = :msg, updated_at = now() where id = :id")
                .param("id", id)
                .param("msg", message)
                .update();
    }

    private static RepoRow map(ResultSet rs, int rowNum) throws SQLException {
        return new RepoRow(
                rs.getObject("id", UUID.class),
                rs.getString("url"),
                rs.getString("owner"),
                rs.getString("name"),
                rs.getString("default_branch"),
                rs.getString("last_indexed_commit_sha"),
                rs.getString("embedding_model"),
                rs.getString("status"),
                rs.getString("error_message"),
                rs.getInt("file_count"),
                rs.getInt("chunk_count"),
                rs.getObject("created_at", OffsetDateTime.class));
    }
}
