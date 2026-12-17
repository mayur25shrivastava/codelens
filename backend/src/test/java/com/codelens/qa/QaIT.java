package com.codelens.qa;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.codelens.testsupport.FixtureClonerConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/**
 * Ingest the fixture repo, then ask a question through the real controller, service, SQL vector search and
 * citation validation, with a fake LLM and fake embeddings. Proves the plumbing, not answer quality.
 */
@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@Import(FixtureClonerConfig.class)
@TestPropertySource(properties = {"codelens.embedding.provider=fake", "codelens.llm.provider=fake"})
class QaIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @Autowired MockMvc mvc;

    private final JsonMapper mapper = JsonMapper.builder().build();

    private JsonNode post(String url, String body, int expectedStatus) throws Exception {
        String json = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(url)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expectedStatus)).andReturn().getResponse().getContentAsString();
        return json.isEmpty() ? null : mapper.readTree(json);
    }

    private String indexedRepoId(String name) throws Exception {
        return com.codelens.testsupport.Indexing.submitAndWait(mvc, name);
    }

    @Test
    void askingReturnsAValidatedCitationAndPersistsTheConversation() throws Exception {
        String repoId = indexedRepoId("qa-repo");
        String convId = post("/api/repos/" + repoId + "/conversations", "{}", 201).get("id").asText();

        JsonNode answer = post("/api/conversations/" + convId + "/messages", "{\"content\":\"Where is greet defined?\"}", 200);
        org.assertj.core.api.Assertions.assertThat(answer.get("role").asText()).isEqualTo("assistant");
        org.assertj.core.api.Assertions.assertThat(answer.get("grounded").asBoolean()).isTrue();
        // the fake LLM wrote [1][9]; [9] does not exist among the sources and must be stripped
        org.assertj.core.api.Assertions.assertThat(answer.get("content").asText()).contains("[1]").doesNotContain("[9]");
        JsonNode citations = answer.get("citations");
        org.assertj.core.api.Assertions.assertThat(citations).hasSize(1);
        org.assertj.core.api.Assertions.assertThat(citations.get(0).get("path").asText()).isIn("README.md", "src/App.java");
        org.assertj.core.api.Assertions.assertThat(citations.get(0).get("startLine").asInt()).isGreaterThanOrEqualTo(1);

        mvc.perform(get("/api/conversations/" + convId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages.length()").value(2))
                .andExpect(jsonPath("$.messages[0].role").value("user"))
                .andExpect(jsonPath("$.title").value("Where is greet defined?"));
        mvc.perform(get("/api/repos/" + repoId + "/conversations")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(delete("/api/conversations/" + convId)).andExpect(status().isNoContent());
        mvc.perform(get("/api/conversations/" + convId)).andExpect(status().isNotFound());
    }

    @Test
    void validatesQuestionsAndUnknownIds() throws Exception {
        String repoId = indexedRepoId("qa-repo-2");
        String convId = post("/api/repos/" + repoId + "/conversations", "{}", 201).get("id").asText();
        post("/api/conversations/" + convId + "/messages", "{\"content\":\"   \"}", 400);
        post("/api/conversations/" + convId + "/messages", "{\"content\":\"" + "x".repeat(2001) + "\"}", 400);
        post("/api/conversations/00000000-0000-0000-0000-0000000000ff/messages", "{\"content\":\"hi\"}", 404);
        post("/api/repos/00000000-0000-0000-0000-0000000000ff/conversations", "{}", 404);
    }

    @Test
    void malformedIdsAreClientErrorsNotServerErrors() throws Exception {
        mvc.perform(get("/api/repos/not-a-uuid")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/conversations/not-a-uuid")).andExpect(status().isBadRequest());
    }

    @Test
    void treeAndFileEndpointsServeIndexedContent() throws Exception {
        String repoId = indexedRepoId("qa-repo-3");
        mvc.perform(get("/api/repos/" + repoId + "/tree")).andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("dir"))
                .andExpect(jsonPath("$.children.length()").value(org.hamcrest.Matchers.greaterThan(0)));
        mvc.perform(get("/api/repos/" + repoId + "/files").param("path", "README.md")).andExpect(status().isOk())
                .andExpect(jsonPath("$.lineCount").value(org.hamcrest.Matchers.greaterThan(0)));
        mvc.perform(get("/api/repos/" + repoId + "/files").param("path", "../../etc/passwd")).andExpect(status().isNotFound());
        mvc.perform(get("/api/repos/" + repoId + "/files").param("path", ".env")).andExpect(status().isNotFound());
        mvc.perform(get("/api/repos/" + repoId + "/files")).andExpect(status().isBadRequest());
    }
}
