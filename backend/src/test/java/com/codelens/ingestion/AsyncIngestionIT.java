package com.codelens.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.codelens.testsupport.FixtureClonerConfig;
import com.codelens.testsupport.Indexing;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/** Real JobRunr worker + real Postgres: 202 on submit, progress on the job row, incremental and failed re-index. */
@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@Import(FixtureClonerConfig.class)
@TestPropertySource(properties = {"codelens.embedding.provider=fake", "codelens.llm.provider=fake"})
class AsyncIngestionIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;

    private final JsonMapper mapper = JsonMapper.builder().build();

    @AfterEach
    void resetFixture() {
        FixtureClonerConfig.reset();
    }

    private JsonNode reindex(String repoId, String body, int expected) throws Exception {
        String json = mvc.perform(post("/api/repos/" + repoId + "/reindex").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
        return mapper.readTree(json);
    }

    private List<String> chunkIds(String repoId, String path) {
        return jdbc.sql("select c.id::text from chunks c join files f on f.id = c.file_id "
                        + "where f.repo_id = :id::uuid and f.path = :path order by c.start_line")
                .param("id", repoId).param("path", path).query(String.class).list();
    }

    @Test
    void submitReturns202WithAQueuedJobThatFinishes() throws Exception {
        String json = mvc.perform(post("/api/repos").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://github.com/example/async-repo\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.job.jobId").exists())
                .andReturn().getResponse().getContentAsString();
        String repoId = mapper.readTree(json).get("repo").get("id").asText();

        JsonNode done = Indexing.awaitJob(mvc, repoId, null);
        JsonNode job = done.get("job");
        assertThat(job.get("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(job.get("progressPct").asInt()).isEqualTo(100);
        assertThat(job.get("mode").asText()).isEqualTo("FULL");
        assertThat(job.get("attempt").asInt()).isEqualTo(1);
        assertThat(job.get("filesTotal").asInt()).isEqualTo(2);
        assertThat(done.get("status").asText()).isEqualTo("READY");
    }

    @Test
    void incrementalReindexOnlyEmbedsChangedFilesAndKeepsTheRest() throws Exception {
        String repoId = Indexing.submitAndWait(mvc, "incremental-repo");
        List<String> readmeBefore = chunkIds(repoId, "README.md");
        List<String> appBefore = chunkIds(repoId, "src/App.java");
        assertThat(readmeBefore).isNotEmpty();

        // a "new commit": App.java changes, NOTES.md is added, README.md is untouched
        FixtureClonerConfig.commitSha = "def456";
        FixtureClonerConfig.mutator = dir -> {
            try {
                Files.writeString(dir.resolve("src/App.java"), "class App { void changed() {} }\n");
                Files.writeString(dir.resolve("NOTES.md"), "# Notes\nsome new notes\n");
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
        };
        String jobId = reindex(repoId, "{}", 202).get("job").get("jobId").asText();
        JsonNode job = Indexing.awaitJob(mvc, repoId, jobId).get("job");

        assertThat(job.get("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(job.get("mode").asText()).isEqualTo("INCREMENTAL");
        assertThat(job.get("filesTotal").asInt()).isEqualTo(2);      // App.java (changed) + NOTES.md (new)
        assertThat(job.get("filesUnchanged").asInt()).isEqualTo(1);  // README.md
        assertThat(chunkIds(repoId, "README.md")).isEqualTo(readmeBefore);      // same rows: not re-embedded
        assertThat(chunkIds(repoId, "src/App.java")).isNotEqualTo(appBefore);   // replaced
        assertThat(chunkIds(repoId, "NOTES.md")).isNotEmpty();
        mvc.perform(get("/api/repos/" + repoId)).andExpect(jsonPath("$.lastIndexedCommitSha").value("def456"))
                .andExpect(jsonPath("$.fileCount").value(3));

        // another commit: README.md is deleted upstream
        FixtureClonerConfig.mutator = dir -> {
            try {
                Files.writeString(dir.resolve("src/App.java"), "class App { void changed() {} }\n");
                Files.writeString(dir.resolve("NOTES.md"), "# Notes\nsome new notes\n");
                Files.delete(dir.resolve("README.md"));
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
        };
        String jobId2 = reindex(repoId, "{}", 202).get("job").get("jobId").asText();
        JsonNode job2 = Indexing.awaitJob(mvc, repoId, jobId2).get("job");
        assertThat(job2.get("filesTotal").asInt()).isZero();
        assertThat(job2.get("filesRemoved").asInt()).isEqualTo(1);
        assertThat(chunkIds(repoId, "README.md")).isEmpty();
    }

    @Test
    void forceReindexRebuildsEverything() throws Exception {
        String repoId = Indexing.submitAndWait(mvc, "force-repo");
        List<String> before = chunkIds(repoId, "README.md");
        String jobId = reindex(repoId, "{\"force\":true}", 202).get("job").get("jobId").asText();
        JsonNode job = Indexing.awaitJob(mvc, repoId, jobId).get("job");
        assertThat(job.get("mode").asText()).isEqualTo("FULL");
        assertThat(job.get("filesTotal").asInt()).isEqualTo(2);
        assertThat(chunkIds(repoId, "README.md")).isNotEmpty().isNotEqualTo(before);
    }

    @Test
    void aFailedReindexKeepsThePreviousIndexUsable() throws Exception {
        String repoId = Indexing.submitAndWait(mvc, "keep-repo");
        List<String> before = chunkIds(repoId, "README.md");

        FixtureClonerConfig.mutator = dir -> { throw new IllegalStateException("clone exploded"); };
        String jobId = reindex(repoId, "{}", 202).get("job").get("jobId").asText();
        JsonNode status = Indexing.awaitJob(mvc, repoId, jobId);

        assertThat(status.get("job").get("status").asText()).isEqualTo("FAILED");
        assertThat(status.get("job").get("error").asText()).doesNotContain("exploded"); // internals are not leaked
        assertThat(status.get("status").asText()).isEqualTo("READY");
        assertThat(status.get("errorMessage").asText()).startsWith("Re-index failed");
        assertThat(chunkIds(repoId, "README.md")).isEqualTo(before);
    }

    @Test
    void aFailedFirstIndexMarksTheRepoFailedAndLeavesNothingBehind() throws Exception {
        FixtureClonerConfig.mutator = dir -> { throw new IllegalStateException("clone exploded"); };
        String repoId = Indexing.submit(mvc, "broken-repo");
        JsonNode status = Indexing.awaitJob(mvc, repoId, null);
        assertThat(status.get("job").get("status").asText()).isEqualTo("FAILED");
        assertThat(status.get("status").asText()).isEqualTo("FAILED");
        assertThat(jdbc.sql("select count(*) from files where repo_id = :id::uuid").param("id", repoId)
                .query(Integer.class).single()).isZero();

        // a FAILED repo can simply be submitted again
        FixtureClonerConfig.reset();
        String again = Indexing.submitAndWait(mvc, "broken-repo");
        mvc.perform(get("/api/repos/" + again)).andExpect(jsonPath("$.status").value("READY"));
    }

    @Test
    void reindexWhileAJobIsActiveIsRejected() throws Exception {
        FixtureClonerConfig.mutator = dir -> {
            try {
                Thread.sleep(1500); // keep the first job running long enough to collide with it
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        String repoId = Indexing.submit(mvc, "busy-repo");
        reindex(repoId, "{}", 409);
        Indexing.awaitJob(mvc, repoId, null);
    }

    @Test
    void reindexOfUnknownOrForeignRepoIs404AndDeletingMidJobDoesNotBreakTheWorker() throws Exception {
        reindex("00000000-0000-0000-0000-0000000000ff", "{}", 404);

        FixtureClonerConfig.mutator = dir -> {
            try {
                Thread.sleep(800);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        String repoId = Indexing.submit(mvc, "deleted-midway");
        mvc.perform(delete("/api/repos/" + repoId)).andExpect(status().isNoContent());
        Thread.sleep(2500); // let the worker run into the missing repo
        FixtureClonerConfig.reset();
        Indexing.submitAndWait(mvc, "after-delete"); // worker is still healthy
    }
}
