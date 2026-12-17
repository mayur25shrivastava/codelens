package com.codelens.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/** Daily question quota: the third question of the day is 429 with Retry-After, and deleting history does not reset it. */
@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@Import(FixtureClonerConfig.class)
@TestPropertySource(properties = {"codelens.auth.mode=jwt",
        "codelens.auth.jwt-secret=integration-test-secret-integration-test-secret",
        "codelens.embedding.provider=fake", "codelens.llm.provider=fake",
        "codelens.limits.max-questions-per-day=2"})
class QuotaIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @Autowired MockMvc mvc;

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void thirdQuestionOfTheDayIsRefusedAndDeletingTheConversationDoesNotHelp() throws Exception {
        Login user = AuthSupport.register(mvc);
        String repo = Indexing.submitAndWait(mvc, "quota-repo", user.accessToken());
        String conv = mapper.readTree(mvc.perform(Indexing.auth(post("/api/repos/" + repo + "/conversations")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"), user.accessToken()))
                .andReturn().getResponse().getContentAsString()).get("id").asText();
        String url = "/api/conversations/" + conv + "/messages";
        String body = "{\"content\":\"Where is greet?\"}";

        for (int i = 0; i < 2; i++) {
            mvc.perform(Indexing.auth(post(url).contentType(MediaType.APPLICATION_JSON).content(body), user.accessToken()))
                    .andExpect(status().isOk());
        }
        var refused = mvc.perform(Indexing.auth(post(url).contentType(MediaType.APPLICATION_JSON).content(body),
                        user.accessToken()))
                .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"))
                .andReturn().getResponse();
        assertThat(Long.parseLong(refused.getHeader("Retry-After"))).isBetween(1L, 86400L);

        mvc.perform(Indexing.auth(delete("/api/conversations/" + conv), user.accessToken())).andExpect(status().isNoContent());
        String conv2 = mapper.readTree(mvc.perform(Indexing.auth(post("/api/repos/" + repo + "/conversations")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"), user.accessToken()))
                .andReturn().getResponse().getContentAsString()).get("id").asText();
        mvc.perform(Indexing.auth(post("/api/conversations/" + conv2 + "/messages")
                        .contentType(MediaType.APPLICATION_JSON).content(body), user.accessToken()))
                .andExpect(status().isTooManyRequests());
    }
}
