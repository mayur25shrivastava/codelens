package com.codelens.retrieval;

import static org.assertj.core.api.Assertions.assertThat;

import com.codelens.llm.ChatResult;
import com.codelens.llm.LlmService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RerankerTest {

    private static RetrievedChunk c(String name) {
        return new RetrievedChunk(UUID.nameUUIDFromBytes(name.getBytes()), "f.java", 1, 2, name, "x".repeat(50), 0);
    }

    private final List<RetrievedChunk> cands = List.of(c("A"), c("B"), c("C"), c("D"));

    private static List<String> names(List<RetrievedChunk> l) {
        return l.stream().map(RetrievedChunk::symbolName).toList();
    }

    @Test
    void parsesOnlyValidDistinctNumbersFromTheFirstArray() {
        assertThat(Reranker.parse("Sure! [3, 1, 2]", 3)).containsExactly(2, 0, 1);
        assertThat(Reranker.parse("[3,3,9,0,1]", 3)).containsExactly(2, 0);
        assertThat(Reranker.parse("no array 1 2 3", 3)).isEmpty();
        assertThat(Reranker.parse("[99999999999999]", 3)).isEmpty();
        assertThat(Reranker.parse(null, 3)).isEmpty();
    }

    @Test
    void forgottenCandidatesKeepTheirOrderAtTheEnd() {
        assertThat(names(Reranker.apply(cands, List.of(2, 0)))).containsExactly("C", "A", "B", "D");
        assertThat(Reranker.apply(cands, List.of())).isEqualTo(cands);
    }

    @Test
    void rerankEndToEndAndFallbacks() {
        LlmService reply = (s, m) -> new ChatResult("[2,1]", 1, 1, "t");
        LlmService down = (s, m) -> {
            throw new IllegalStateException("down");
        };
        assertThat(names(new Reranker(reply, 600).rerank("q", cands))).containsExactly("B", "A", "C", "D");
        assertThat(new Reranker(down, 600).rerank("q", cands)).isEqualTo(cands);
        assertThat(new Reranker(reply, 600).rerank("q", List.of(cands.get(0)))).hasSize(1);
        assertThat(new Reranker(reply, 10).buildPrompt("q", List.of(c("A"))))
                .contains("[1] f.java:1-2 (A)").doesNotContain("x".repeat(11));
    }
}
