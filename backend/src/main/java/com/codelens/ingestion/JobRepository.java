package com.codelens.ingestion;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL for ingestion_jobs. */
@Repository
public class JobRepository {

    private static final String COLUMNS = "id, repo_id, status, stage, progress_pct, force, mode, attempt, files_total, "
            + "files_done, files_unchanged, files_removed, error, created_at, started_at, finished_at";

    private static final RowMapper<JobRow> MAPPER = JobRepository::map;

    private final JdbcClient jdbc;

    public JobRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Throws DuplicateKeyException if the repository already has a queued or running job. */
    public UUID insertQueued(UUID repoId, boolean force) {
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into ingestion_jobs (id, repo_id, status, force) values (:id, :repo, 'QUEUED', :force)")
                .param("id", id)
                .param("repo", repoId)
                .param("force", force)
                .update();
        return id;
    }

    public Optional<JobRow> findById(UUID id) {
        return jdbc.sql("select " + COLUMNS + " from ingestion_jobs where id = :id")
                .param("id", id)
                .query(MAPPER)
                .optional();
    }

    public Optional<JobRow> latestForRepo(UUID repoId) {
        return jdbc.sql("select " + COLUMNS + " from ingestion_jobs where repo_id = :repo "
                        + "order by created_at desc, id limit 1")
                .param("repo", repoId)
                .query(MAPPER)
                .optional();
    }

    /** Number of queued/running jobs across the user's repositories. */
    public int countActiveForUser(UUID userId) {
        return jdbc.sql("select count(*) from ingestion_jobs j join repositories r on r.id = j.repo_id "
                        + "where r.created_by = :user and j.status in ('QUEUED', 'RUNNING')")
                .param("user", userId)
                .query(Integer.class)
                .single();
    }

    /** QUEUED -> RUNNING. A job found already RUNNING was interrupted (restart): the attempt counter goes up. */
    public void markRunning(UUID id) {
        jdbc.sql("update ingestion_jobs set attempt = attempt + 1, status = 'RUNNING', "
                        + "started_at = coalesce(started_at, now()), error = null where id = :id")
                .param("id", id)
                .update();
    }

    public void setMode(UUID id, String mode) {
        jdbc.sql("update ingestion_jobs set mode = :mode where id = :id").param("id", id).param("mode", mode).update();
    }

    public void updateProgress(UUID id, Stage stage, int pct, int filesDone, int filesTotal) {
        jdbc.sql("update ingestion_jobs set stage = :stage, progress_pct = :pct, files_done = :done, "
                        + "files_total = :total where id = :id")
                .param("id", id)
                .param("stage", stage.name())
                .param("pct", pct)
                .param("done", filesDone)
                .param("total", filesTotal)
                .update();
    }

    public void markSucceeded(UUID id, int filesUnchanged, int filesRemoved) {
        jdbc.sql("update ingestion_jobs set status = 'SUCCEEDED', stage = null, progress_pct = 100, "
                        + "files_unchanged = :unchanged, files_removed = :removed, finished_at = now(), error = null "
                        + "where id = :id")
                .param("id", id)
                .param("unchanged", filesUnchanged)
                .param("removed", filesRemoved)
                .update();
    }

    public void markFailed(UUID id, String error) {
        jdbc.sql("update ingestion_jobs set status = 'FAILED', error = :error, finished_at = now() where id = :id")
                .param("id", id)
                .param("error", error)
                .update();
    }

    private static JobRow map(ResultSet rs, int n) throws SQLException {
        return new JobRow(
                rs.getObject("id", UUID.class),
                rs.getObject("repo_id", UUID.class),
                rs.getString("status"),
                rs.getString("stage"),
                rs.getInt("progress_pct"),
                rs.getBoolean("force"),
                rs.getString("mode"),
                rs.getInt("attempt"),
                rs.getInt("files_total"),
                rs.getInt("files_done"),
                rs.getInt("files_unchanged"),
                rs.getInt("files_removed"),
                rs.getString("error"),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("started_at", OffsetDateTime.class),
                rs.getObject("finished_at", OffsetDateTime.class));
    }
}
