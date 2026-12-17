package com.codelens.qa;

import static org.assertj.core.api.Assertions.assertThat;

import com.codelens.testsupport.FixtureClonerConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/** Real HTTP server, real SSE over the wire, fake LLM with a per-token delay. */
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(FixtureClonerConfig.class)
@TestPropertySource(properties = {
        "codelens.embedding.provider=fake", "codelens.llm.provider=fake", "codelens.llm.fake-delay-ms=100"})
class StreamingIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @Value("${local.server.port}") int port;

    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper mapper = JsonMapper.builder().build();

    record Event(String name, JsonNode data) {}

    private String base() {
        return "http://localhost:" + port;
    }

    private JsonNode postJson(String path, String body, int expected) throws Exception {
        HttpResponse<String> res = http.send(HttpRequest.newBuilder(URI.create(base() + path))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(res.statusCode()).isEqualTo(expected);
        return res.body().isEmpty() ? null : mapper.readTree(res.body());
    }

    private JsonNode getJson(String path) throws Exception {
        HttpResponse<String> res = http.send(HttpRequest.newBuilder(URI.create(base() + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        return mapper.readTree(res.body());
    }

    private String conversation(String repoName) throws Exception {
        String repoId = postJson("/api/repos", "{\"url\":\"https://github.com/example/" + repoName + "\"}", 202)
                .get("repo").get("id").asText();
        for (int i = 0; i < 300; i++) { // indexing is asynchronous: wait until the repository is ready
            if ("READY".equals(getJson("/api/repos/" + repoId).get("status").asText())) {
                break;
            }
            Thread.sleep(100);
        }
        return postJson("/api/repos/" + repoId + "/conversations", "{}", 201).get("id").asText();
    }

    private HttpRequest askRequest(String convId, String question) {
        return HttpRequest.newBuilder(URI.create(base() + "/api/conversations/" + convId + "/messages"))
                .header("Content-Type", "application/json").header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString("{\"content\":\"" + question + "\"}")).build();
    }

    @Test
    void streamsEventsInOrderAndPersistsTheAnswer() throws Exception {
        String convId = conversation("stream-repo");
        HttpResponse<Stream<String>> res = http.send(askRequest(convId, "Where is greet defined?"),
                HttpResponse.BodyHandlers.ofLines());
        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(res.headers().firstValue("Content-Type").orElse("")).startsWith("text/event-stream");

        List<Event> events = new ArrayList<>();
        String name = null;
        try (Stream<String> lines = res.body()) {
            for (String line : (Iterable<String>) lines::iterator) {
                if (line.startsWith("event:")) {
                    name = line.substring(6).strip();
                } else if (line.startsWith("data:") && name != null) {
                    events.add(new Event(name, mapper.readTree(line.substring(5).strip())));
                    name = null;
                }
            }
        }
        List<String> names = events.stream().map(Event::name).toList();
        assertThat(names.get(0)).isEqualTo("start");
        assertThat(names.get(names.size() - 1)).isEqualTo("done");
        assertThat(names).contains("token", "citations");
        assertThat(names.indexOf("citations")).isGreaterThan(names.lastIndexOf("token"));

        Event citations = events.stream().filter(e -> e.name().equals("citations")).findFirst().orElseThrow();
        assertThat(citations.data().get("dropped").asInt()).isEqualTo(1); // the fake model cites [9], which does not exist
        assertThat(citations.data().get("citations")).hasSize(1);
        assertThat(citations.data().get("text").asText()).contains("[1]").doesNotContain("[9]");
        Event done = events.get(events.size() - 1);
        assertThat(done.data().get("status").asText()).isEqualTo("COMPLETE");
        assertThat(done.data().get("grounded").asBoolean()).isTrue();

        JsonNode conv = getJson("/api/conversations/" + convId);
        assertThat(conv.get("messages")).hasSize(2);
        assertThat(conv.get("messages").get(1).get("status").asText()).isEqualTo("COMPLETE");
        assertThat(conv.get("messages").get(1).get("id").asText()).isEqualTo(done.data().get("messageId").asText());
    }

    @Test
    void validationErrorsAreJsonNotStreams() throws Exception {
        String convId = conversation("stream-repo-2");
        HttpResponse<String> res = http.send(HttpRequest.newBuilder(URI.create(base() + "/api/conversations/" + convId + "/messages"))
                .header("Content-Type", "application/json").header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString("{\"content\":\"   \"}")).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(res.statusCode()).isEqualTo(400);
        assertThat(res.headers().firstValue("Content-Type").orElse("")).contains("application/json");
        assertThat(mapper.readTree(res.body()).get("code").asText()).isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void closingTheStreamCancelsGenerationAndSavesThePartialAnswer() throws Exception {
        String convId = conversation("stream-repo-3");
        HttpResponse<Stream<String>> res = http.send(askRequest(convId, "Where is greet defined?"),
                HttpResponse.BodyHandlers.ofLines());
        try (Stream<String> lines = res.body()) {
            for (String line : (Iterable<String>) lines::iterator) {
                if (line.startsWith("event:") && line.contains("token")) {
                    break; // client stops after the first token
                }
            }
        }
        String status = null;
        for (int i = 0; i < 100 && !"CANCELLED".equals(status); i++) {
            Thread.sleep(100);
            JsonNode messages = getJson("/api/conversations/" + convId).get("messages");
            if (messages.size() == 2) {
                status = messages.get(1).get("status").asText();
            }
        }
        assertThat(status).isEqualTo("CANCELLED");
    }
}
