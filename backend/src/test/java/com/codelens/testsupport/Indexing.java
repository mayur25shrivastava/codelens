package com.codelens.testsupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** Test helpers for the asynchronous indexing API: submit, then poll the status until the job finishes. */
public final class Indexing {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private Indexing() {}

    /** Submits https://github.com/example/{name}, expects 202, returns the repo id. */
    public static String submit(MockMvc mvc, String name) throws Exception {
        return submit(mvc, name, null);
    }

    /** Same, as the user owning the given bearer access token (null = no Authorization header). */
    public static String submit(MockMvc mvc, String name, String bearer) throws Exception {
        String json = mvc.perform(auth(post("/api/repos"), bearer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://github.com/example/" + name + "\"}"))
                .andReturn().getResponse().getContentAsString();
        JsonNode body = MAPPER.readTree(json);
        assertThat(body.has("repo")).as("response was: %s", json).isTrue();
        return body.get("repo").get("id").asText();
    }

    /** Polls GET /status until the latest job is SUCCEEDED or FAILED (30 s limit) and returns the status body. */
    public static JsonNode awaitJob(MockMvc mvc, String repoId, String jobId) throws Exception {
        return awaitJob(mvc, repoId, jobId, null);
    }

    public static JsonNode awaitJob(MockMvc mvc, String repoId, String jobId, String bearer) throws Exception {
        long deadline = System.currentTimeMillis() + 30_000;
        JsonNode last = null;
        while (System.currentTimeMillis() < deadline) {
            last = MAPPER.readTree(mvc.perform(auth(get("/api/repos/" + repoId + "/status"), bearer))
                    .andReturn().getResponse().getContentAsString());
            JsonNode job = last.get("job");
            if (job != null && !job.isNull() && (jobId == null || job.get("jobId").asText().equals(jobId))) {
                String status = job.get("status").asText();
                if (status.equals("SUCCEEDED") || status.equals("FAILED")) {
                    return last;
                }
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Indexing did not finish within 30 s. Last status: " + last);
    }

    /** Submits, waits, and asserts the job succeeded. */
    public static String submitAndWait(MockMvc mvc, String name) throws Exception {
        return submitAndWait(mvc, name, null);
    }

    public static String submitAndWait(MockMvc mvc, String name, String bearer) throws Exception {
        String id = submit(mvc, name, bearer);
        JsonNode status = awaitJob(mvc, id, null, bearer);
        assertThat(status.get("job").get("status").asText()).as("job: %s", status).isEqualTo("SUCCEEDED");
        return id;
    }

    /** Adds "Authorization: Bearer ..." when a token is given. */
    public static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder auth(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder b, String bearer) {
        return bearer == null ? b : b.header("Authorization", "Bearer " + bearer);
    }
}
