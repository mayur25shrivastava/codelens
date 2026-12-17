package com.codelens.auth;

import static org.assertj.core.api.Assertions.assertThat;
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

/** Rate limits and quotas: breaches are 429 with a Retry-After header (or 409 for the repository cap). */
@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@Import(FixtureClonerConfig.class)
@TestPropertySource(properties = {"codelens.auth.mode=jwt",
        "codelens.auth.jwt-secret=integration-test-secret-integration-test-secret",
        "codelens.embedding.provider=fake", "codelens.llm.provider=fake",
        "codelens.limits.ask-per-minute=2", "codelens.limits.max-repos-per-user=1"})
class LimitsIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @Autowired MockMvc mvc;

    private final JsonMapper mapper = JsonMapper.builder().build();

    private String conversation(Login user, String repo) throws Exception {
        return mapper.readTree(mvc.perform(Indexing.auth(post("/api/repos/" + repo + "/conversations")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"), user.accessToken()))
                .andReturn().getResponse().getContentAsString()).get("id").asText();
    }

    private org.springframework.test.web.servlet.ResultActions ask(Login user, String conv) throws Exception {
        return mvc.perform(Indexing.auth(post("/api/conversations/" + conv + "/messages")
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"Where is greet?\"}"), user.accessToken()));
    }

    @Test
    void askingTooFastIsRateLimitedPerUserWithRetryAfter() throws Exception {
        Login a = AuthSupport.register(mvc);
        Login b = AuthSupport.register(mvc);
        String repoA = Indexing.submitAndWait(mvc, "limits-a", a.accessToken());
        String repoB = Indexing.submitAndWait(mvc, "limits-b", b.accessToken());
        String convA = conversation(a, repoA);
        String convB = conversation(b, repoB);

        ask(a, convA).andExpect(status().isOk());
        ask(a, convA).andExpect(status().isOk());
        var third = ask(a, convA).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED")).andReturn().getResponse();
        assertThat(Long.parseLong(third.getHeader("Retry-After"))).isGreaterThanOrEqualTo(1);

        ask(b, convB).andExpect(status().isOk()); // another user is unaffected
    }

    @Test
    void theRepositoryCapReturns409() throws Exception {
        Login user = AuthSupport.register(mvc);
        Indexing.submitAndWait(mvc, "cap-one", user.accessToken());
        mvc.perform(Indexing.auth(post("/api/repos").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://github.com/example/cap-two\"}"), user.accessToken()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REPO_LIMIT_REACHED"));
    }

    @Test
    void loginAttemptsForOneEmailAreLimited() throws Exception {
        Login user = AuthSupport.register(mvc);
        int tooMany = 0;
        for (int i = 0; i < 8; i++) {
            var res = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"" + user.email() + "\",\"password\":\"definitely wrong password\"}"))
                    .andReturn().getResponse();
            if (res.getStatus() == 429) {
                tooMany++;
                assertThat(res.getHeader("Retry-After")).isNotBlank();
            } else {
                assertThat(res.getStatus()).isEqualTo(401);
            }
        }
        assertThat(tooMany).isGreaterThanOrEqualTo(1);
    }
}
