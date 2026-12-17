package com.codelens.retrieval;

import static org.assertj.core.api.Assertions.assertThat;

import com.codelens.llm.ChatMessage;
import com.codelens.testsupport.FixtureClonerConfig;
import com.codelens.testsupport.Indexing;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/**
 * Keyword search and the full retrieval pipeline against real Postgres (fixture repo, fake embeddings, fake LLM).
 * Rewrite and rerank are switched on here to prove the pipeline survives a model that does not follow the format.
 * Proves plumbing and the repo scoping of the SQL, not retrieval quality (that is Phase 9).
 */
@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@Import(FixtureClonerConfig.class)
@TestPropertySource(properties = {"codelens.embedding.provider=fake", "codelens.llm.provider=fake",
        "codelens.retrieval.rewrite=true", "codelens.retrieval.rerank=true"})
class HybridRetrievalIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @Autowired MockMvc mvc;
    @Autowired KeywordSearch keywordSearch;
    @Autowired Retriever retriever;

    @Test
    void keywordSearchFindsAnIdentifierInsideADottedSymbolAndIsScopedToTheRepo() throws Exception {
        UUID repo = UUID.fromString(Indexing.submitAndWait(mvc, "sample-repo-keyword"));

        List<RetrievedChunk> hits = keywordSearch.search(repo, "where is the greet function?", 10);
        assertThat(hits).isNotEmpty();
        assertThat(hits.get(0).path()).isEqualTo("src/App.java");
        assertThat(hits.get(0).content()).contains("greet");

        assertThat(keywordSearch.search(UUID.randomUUID(), "greet", 10)).isEmpty();
        assertThat(keywordSearch.search(repo, "the of a", 10)).isEmpty();
        assertThat(keywordSearch.search(repo, "'; drop table chunks; --", 10)).isEmpty();
    }

    @Test
    void fullPipelineWithRewriteAndRerankFlagsReturnsChunksEvenIfTheModelIgnoresTheFormat() throws Exception {
        UUID repo = UUID.fromString(Indexing.submitAndWait(mvc, "sample-repo-pipeline"));
        List<ChatMessage> history = List.of(new ChatMessage("user", "What does App do?"),
                new ChatMessage("assistant", "It has a main method."));

        RetrievalResult r = retriever.retrieve(repo, "and what about greet?", history);

        assertThat(r.chunks()).isNotEmpty();
        assertThat(r.chunks()).allSatisfy(c -> assertThat(c.startLine()).isLessThanOrEqualTo(c.endLine()));
        assertThat(r.searchQuery()).isNotBlank();
    }
}
