package com.codelens.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.codelens.testsupport.FixtureClonerConfig;
import com.codelens.testsupport.Indexing;
import java.util.List;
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

/**
 * End to end against real pgvector: fixture repo (no network) -> files, chunks, embeddings, READY.
 * Uses fake hash embeddings, so this proves plumbing and storage, not retrieval quality.
 */
@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@Import(FixtureClonerConfig.class)
@TestPropertySource(properties = {"codelens.embedding.provider=fake", "codelens.llm.provider=fake"})
class IngestionPipelineIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;

    @Test
    void submittingARepoStoresFilesChunksAndEmbeddingsAndMarksReady() throws Exception {
        String id = Indexing.submitAndWait(mvc, "sample-repo");
        mvc.perform(get("/api/repos/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.fileCount").value(2))
                .andExpect(jsonPath("$.lastIndexedCommitSha").value("abc123"));

        List<String> paths = jdbc.sql("select path from files where repo_id = :id::uuid order by path")
                .param("id", id).query(String.class).list();
        assertThat(paths).containsExactly("README.md", "src/App.java"); // .env and node_modules excluded

        Integer chunks = jdbc.sql("select count(*) from chunks where repo_id = :id::uuid and embedding is not null")
                .param("id", id).query(Integer.class).single();
        assertThat(chunks).isGreaterThanOrEqualTo(2);

        String model = jdbc.sql("select embedding_model from repositories where id = :id::uuid")
                .param("id", id).query(String.class).single();
        assertThat(model).startsWith("fake-hash-");

        // Java files are chunked by structure, with the combined chunker version stored on every chunk
        Integer astChunks = jdbc.sql("select count(*) from chunks c join files f on f.id = c.file_id "
                        + "where f.repo_id = :id::uuid and f.path = 'src/App.java' and c.symbol_name like 'App.%' "
                        + "and c.chunker_version = 'java-ast-v1+line-v1'")
                .param("id", id).query(Integer.class).single();
        assertThat(astChunks).isPositive();

        Integer secretHits = jdbc.sql("select count(*) from chunks where repo_id = :id::uuid and content like '%super-secret-value%'")
                .param("id", id).query(Integer.class).single();
        assertThat(secretHits).isZero();

        // vector search works against what we stored
        Integer nearest = jdbc.sql("select count(*) from (select id from chunks where repo_id = :id::uuid order by embedding <=> "
                        + "(select embedding from chunks where repo_id = :id::uuid limit 1) limit 3) t")
                .param("id", id).query(Integer.class).single();
        assertThat(nearest).isPositive();
    }

    @Test
    void duplicateSubmissionIsConflictAndInvalidUrlIsUnprocessable() throws Exception {
        String body = "{\"url\":\"https://github.com/example/dup-repo\"}";
        mvc.perform(post("/api/repos").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isAccepted());
        mvc.perform(post("/api/repos").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REPO_EXISTS"));
        mvc.perform(post("/api/repos").contentType(MediaType.APPLICATION_JSON).content("{\"url\":\"http://evil.com/a/b\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_REPO_URL"));
        mvc.perform(post("/api/repos").contentType(MediaType.APPLICATION_JSON).content("{\"url\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void deleteRemovesRepoAndItsChunks() throws Exception {
        String id = Indexing.submitAndWait(mvc, "to-delete");

        mvc.perform(get("/api/repos/" + id)).andExpect(status().isOk());
        mvc.perform(delete("/api/repos/" + id)).andExpect(status().isNoContent());
        mvc.perform(get("/api/repos/" + id)).andExpect(status().isNotFound());
        Integer left = jdbc.sql("select count(*) from chunks where repo_id = :id::uuid").param("id", id)
                .query(Integer.class).single();
        assertThat(left).isZero();
    }
}
