package com.codelens.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.codelens.testsupport.AuthSupport;
import com.codelens.testsupport.AuthSupport.Login;
import com.codelens.testsupport.FixtureClonerConfig;
import com.codelens.testsupport.Indexing;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/**
 * Two real users. User B guesses every ID that belongs to user A and must get 404 everywhere (never 200, never 403,
 * so A's IDs are not even confirmed to exist), while A's data stays untouched.
 */
@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@Import(FixtureClonerConfig.class)
@TestPropertySource(properties = {"codelens.auth.mode=jwt",
        "codelens.auth.jwt-secret=integration-test-secret-integration-test-secret",
        "codelens.embedding.provider=fake", "codelens.llm.provider=fake"})
class SecurityIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @Autowired MockMvc mvc;

    private final JsonMapper mapper = JsonMapper.builder().build();

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, Login user) {
        return Indexing.auth(b, user.accessToken());
    }

    @Test
    void userBCannotSeeOrChangeUserAsRepositoriesOrConversations() throws Exception {
        Login a = AuthSupport.register(mvc);
        Login b = AuthSupport.register(mvc);
        String repo = Indexing.submitAndWait(mvc, "sample-repo", a.accessToken());
        String conv = mapper.readTree(mvc.perform(as(post("/api/repos/" + repo + "/conversations")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"), a))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
        mvc.perform(as(post("/api/conversations/" + conv + "/messages").contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"Where is greet?\"}"), a)).andExpect(status().isOk());

        // B has nothing
        mvc.perform(as(get("/api/repos"), b)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));

        // B guesses A's IDs on every route that takes one
        mvc.perform(as(get("/api/repos/" + repo), b)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/repos/" + repo + "/tree"), b)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/repos/" + repo + "/files").param("path", "README.md"), b)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/repos/" + repo + "/status"), b)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/repos/" + repo + "/status/stream"), b)).andExpect(status().isNotFound());
        mvc.perform(as(post("/api/repos/" + repo + "/reindex"), b)).andExpect(status().isNotFound());
        mvc.perform(as(delete("/api/repos/" + repo), b)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/repos/" + repo + "/conversations"), b)).andExpect(status().isNotFound());
        mvc.perform(as(post("/api/repos/" + repo + "/conversations").contentType(MediaType.APPLICATION_JSON).content("{}"), b))
                .andExpect(status().isNotFound());
        mvc.perform(as(get("/api/conversations/" + conv), b)).andExpect(status().isNotFound());
        mvc.perform(as(delete("/api/conversations/" + conv), b)).andExpect(status().isNotFound());
        mvc.perform(as(post("/api/conversations/" + conv + "/messages").contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"hi\"}"), b)).andExpect(status().isNotFound());
        mvc.perform(as(post("/api/conversations/" + conv + "/messages").contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM).content("{\"content\":\"hi\"}"), b)).andExpect(status().isNotFound());

        // ...and A still has everything
        mvc.perform(as(get("/api/repos/" + repo), a)).andExpect(status().isOk());
        mvc.perform(as(get("/api/conversations/" + conv), a)).andExpect(status().isOk())
                .andExpect(jsonPath("$.messages.length()").value(2));
    }

    @Test
    void theSameRepositoryUrlCanBeRegisteredByTwoUsersIndependently() throws Exception {
        Login a = AuthSupport.register(mvc);
        Login b = AuthSupport.register(mvc);
        String ra = Indexing.submitAndWait(mvc, "shared-url-repo", a.accessToken());
        String rb = Indexing.submitAndWait(mvc, "shared-url-repo", b.accessToken());
        assertThat(ra).isNotEqualTo(rb);
        mvc.perform(as(delete("/api/repos/" + rb), b)).andExpect(status().isNoContent());
        mvc.perform(as(get("/api/repos/" + ra), a)).andExpect(status().isOk());
    }

    @Test
    void usageIsPerUser() throws Exception {
        Login a = AuthSupport.register(mvc);
        Login b = AuthSupport.register(mvc);
        String repo = Indexing.submitAndWait(mvc, "usage-repo", a.accessToken());
        String conv = mapper.readTree(mvc.perform(as(post("/api/repos/" + repo + "/conversations")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"), a))
                .andReturn().getResponse().getContentAsString()).get("id").asText();
        mvc.perform(as(post("/api/conversations/" + conv + "/messages").contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"Where is greet?\"}"), a)).andExpect(status().isOk());

        mvc.perform(as(get("/api/usage"), a)).andExpect(status().isOk())
                .andExpect(jsonPath("$.today.questions").value(1))
                .andExpect(jsonPath("$.repoCount").value(1));
        mvc.perform(as(get("/api/usage"), b)).andExpect(status().isOk())
                .andExpect(jsonPath("$.today.questions").value(0))
                .andExpect(jsonPath("$.repoCount").value(0));
        mvc.perform(get("/api/usage")).andExpect(status().isUnauthorized());

        // deleting the conversation must not give the question back
        mvc.perform(as(delete("/api/conversations/" + conv), a)).andExpect(status().isNoContent());
        mvc.perform(as(get("/api/usage"), a)).andExpect(jsonPath("$.today.questions").value(1));
    }

    @Test
    void metricsEndpointIsClosedWithoutTheMetricsPassword() throws Exception {
        mvc.perform(get("/actuator/prometheus")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/actuator/env")).andExpect(status().is4xxClientError());
    }
}
