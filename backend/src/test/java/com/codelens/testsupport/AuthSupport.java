package com.codelens.testsupport;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

/** Test helpers for jwt-mode tests: register users and keep their access token and refresh cookie. */
public final class AuthSupport {

    public static final String PASSWORD = "correct horse battery staple";
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    public record Login(String email, String accessToken, Cookie refreshCookie, JsonNode body) {}

    private AuthSupport() {}

    public static String uniqueEmail() {
        return "user-" + UUID.randomUUID() + "@example.com";
    }

    public static Login register(MockMvc mvc) throws Exception {
        String email = uniqueEmail();
        return parse(email, mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}")).andReturn().getResponse());
    }

    public static Login login(MockMvc mvc, String email, String password) throws Exception {
        return parse(email, mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}")).andReturn().getResponse());
    }

    public static Login parse(String email, MockHttpServletResponse res) throws Exception {
        String text = res.getContentAsString();
        JsonNode body = text.isEmpty() ? null : MAPPER.readTree(text);
        String token = body != null && body.has("accessToken") ? body.get("accessToken").asText() : null;
        return new Login(email, token, res.getCookie("cl_refresh"), body);
    }
}
