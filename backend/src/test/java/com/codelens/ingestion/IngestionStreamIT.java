package com.codelens.ingestion;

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
import org.junit.jupiter.api.AfterEach;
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

/** Progress over a real SSE connection. */
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(FixtureClonerConfig.class)
@TestPropertySource(properties = {"codelens.embedding.provider=fake", "codelens.llm.provider=fake"})
class IngestionStreamIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @Value("${local.server.port}") int port;

    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper mapper = JsonMapper.builder().build();

    @AfterEach
    void reset() {
        FixtureClonerConfig.reset();
    }

    record Event(String name, JsonNode data) {}

    private String submit(String name) throws Exception {
        HttpResponse<String> res = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/repos"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"url\":\"https://github.com/example/" + name + "\"}")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(res.statusCode()).isEqualTo(202);
        return mapper.readTree(res.body()).get("repo").get("id").asText();
    }

    private List<Event> readStream(String repoId) throws Exception {
        HttpResponse<Stream<String>> res = http.send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/api/repos/" + repoId + "/status/stream"))
                .header("Accept", "text/event-stream").GET().build(), HttpResponse.BodyHandlers.ofLines());
        assertThat(res.statusCode()).isEqualTo(200);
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
        return events;
    }

    @Test
    void streamsProgressThenDone() throws Exception {
        FixtureClonerConfig.mutator = dir -> {
            try {
                Thread.sleep(1200); // make the job observable while it is still running
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        List<Event> events = readStream(submit("stream-progress"));
        assertThat(events).isNotEmpty();
        assertThat(events.get(0).name()).isEqualTo("progress");
        Event last = events.get(events.size() - 1);
        assertThat(last.name()).isEqualTo("done");
        assertThat(last.data().get("status").asText()).isEqualTo("READY");
        assertThat(last.data().get("fileCount").asInt()).isEqualTo(2);
        int previous = -1;
        for (Event e : events) {
            if (e.name().equals("progress")) {
                int pct = e.data().get("progressPct").asInt();
                assertThat(pct).isGreaterThanOrEqualTo(previous); // never goes backwards
                previous = pct;
            }
        }
    }

    @Test
    void streamsAnErrorWhenIndexingFails() throws Exception {
        FixtureClonerConfig.mutator = dir -> { throw new IllegalStateException("boom"); };
        List<Event> events = readStream(submit("stream-failure"));
        Event last = events.get(events.size() - 1);
        assertThat(last.name()).isEqualTo("error");
        assertThat(last.data().get("code").asText()).isEqualTo("INDEXING_FAILED");
    }

    @Test
    void unknownRepoIsAJson404BeforeAnyStream() throws Exception {
        HttpResponse<String> res = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port
                + "/api/repos/00000000-0000-0000-0000-0000000000ff/status/stream"))
                .header("Accept", "text/event-stream").GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(res.statusCode()).isEqualTo(404);
        assertThat(res.headers().firstValue("Content-Type").orElse("")).contains("application/json");
    }
}
