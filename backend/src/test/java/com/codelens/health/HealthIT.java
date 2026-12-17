package com.codelens.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/**
 * Boots the whole app against a REAL pgvector Postgres (needs Docker). Runs via `mvn verify` (failsafe).
 * Proves: Flyway V1 applies, the vector extension works, and /api/health reports the DB as UP.
 */
@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {"codelens.embedding.provider=fake", "codelens.llm.provider=fake"})
class HealthIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Test
    void healthEndpointReportsUpAndEchoesRequestId() throws Exception {
        mvc.perform(get("/api/health").header("X-Request-Id", "it-123"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Request-Id", "it-123"))
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.db").value("UP"));
    }

    @Test
    void flywayCreatedBaselineTablesAndVectorExtension() {
        List<String> tables = jdbc.sql("select table_name from information_schema.tables where table_schema = 'public'")
                .query(String.class)
                .list();
        assertThat(tables).contains("users", "repositories", "files", "chunks");

        Integer ext = jdbc.sql("select count(*) from pg_extension where extname = 'vector'")
                .query(Integer.class)
                .single();
        assertThat(ext).isEqualTo(1);
    }

    @Test
    void vectorDistanceWorks() {
        Double distance = jdbc.sql("select '[1,0,0]'::vector <=> '[0,1,0]'::vector")
                .query(Double.class)
                .single();
        assertThat(distance).isEqualTo(1.0); // orthogonal vectors: cosine distance 1
    }

    @Test
    void unknownRouteUsesStandardErrorBody() throws Exception {
        mvc.perform(get("/api/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }
}
