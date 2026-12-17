package com.codelens.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.codelens.testsupport.AuthSupport;
import com.codelens.testsupport.AuthSupport.Login;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/** Register, login, refresh rotation, logout and route protection against a real database, in jwt mode. */
@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {"codelens.auth.mode=jwt",
        "codelens.auth.jwt-secret=integration-test-secret-integration-test-secret",
        "codelens.embedding.provider=fake", "codelens.llm.provider=fake"})
class AuthIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @Autowired MockMvc mvc;

    private static String json(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }

    @Test
    void registrationReturnsAnAccessTokenAndAHardenedRefreshCookieButNeverTheRefreshTokenInTheBody() throws Exception {
        String email = AuthSupport.uniqueEmail().toUpperCase();
        var res = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json(email, AuthSupport.PASSWORD)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.user.email").value(email.toLowerCase()))
                .andExpect(jsonPath("$.user.role").value("USER"))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andReturn().getResponse();
        String setCookie = res.getHeader("Set-Cookie");
        assertThat(setCookie).contains("cl_refresh=", "HttpOnly", "SameSite=Strict", "Path=/api/auth");
        assertThat(res.getContentAsString()).doesNotContain("password");
    }

    @Test
    void badRegistrationsAreRejected() throws Exception {
        Login first = AuthSupport.register(mvc);
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json(first.email().toUpperCase(), AuthSupport.PASSWORD)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EMAIL_TAKEN"));
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json(AuthSupport.uniqueEmail(), "short")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json("not-an-email", AuthSupport.PASSWORD)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void wrongPasswordAndUnknownUserGetTheSameAnswer() throws Exception {
        Login user = AuthSupport.register(mvc);
        String wrongPassword = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json(user.email(), "wrong password here")))
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        String unknownUser = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json(AuthSupport.uniqueEmail(), "wrong password here")))
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        assertThat(wrongPassword).contains("INVALID_CREDENTIALS");
        assertThat(unknownUser).contains("INVALID_CREDENTIALS");
        assertThat(AuthSupport.login(mvc, user.email(), AuthSupport.PASSWORD).accessToken()).isNotBlank();
    }

    @Test
    void apiRoutesNeedAValidTokenButHealthIsPublic() throws Exception {
        Login user = AuthSupport.register(mvc);
        mvc.perform(get("/api/repos")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(get("/api/repos").header("Authorization", "Bearer garbage")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/repos").header("Authorization", "Bearer " + user.accessToken() + "x"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/repos").header("Authorization", "Bearer " + user.accessToken()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/health")).andExpect(status().isOk());
        mvc.perform(get("/api/health").header("Authorization", "Bearer garbage")).andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + user.accessToken()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(user.email()))
                .andExpect(jsonPath("$.authMode").value("jwt"));
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void refreshRotatesAndAReplayedTokenKillsTheWholeSession() throws Exception {
        Login user = AuthSupport.register(mvc);
        Cookie first = user.refreshCookie();

        Login second = AuthSupport.parse(user.email(), mvc.perform(post("/api/auth/refresh").cookie(first))
                .andExpect(status().isOk()).andReturn().getResponse());
        assertThat(second.accessToken()).isNotBlank();
        assertThat(second.refreshCookie().getValue()).isNotEqualTo(first.getValue());

        // replaying the first (already used) token is refused and revokes the newer one as well
        mvc.perform(post("/api/auth/refresh").cookie(first)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH"));
        mvc.perform(post("/api/auth/refresh").cookie(second.refreshCookie())).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/refresh")).andExpect(status().isUnauthorized());
    }

    @Test
    void logoutRevokesTheSessionAndClearsTheCookie() throws Exception {
        Login user = AuthSupport.register(mvc);
        var res = mvc.perform(post("/api/auth/logout").cookie(user.refreshCookie()))
                .andExpect(status().isNoContent()).andReturn().getResponse();
        assertThat(res.getHeader("Set-Cookie")).contains("cl_refresh=", "Max-Age=0");
        mvc.perform(post("/api/auth/refresh").cookie(user.refreshCookie())).andExpect(status().isUnauthorized());
    }
}
