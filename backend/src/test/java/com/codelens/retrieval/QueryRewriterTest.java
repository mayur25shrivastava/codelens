package com.codelens.retrieval;

import static org.assertj.core.api.Assertions.assertThat;

import com.codelens.llm.ChatMessage;
import com.codelens.llm.ChatResult;
import com.codelens.llm.LlmService;
import java.util.List;
import org.junit.jupiter.api.Test;

class QueryRewriterTest {

    private static LlmService replying(String text) {
        return (system, messages) -> new ChatResult(text, 1, 1, "t");
    }

    private final List<ChatMessage> history = List.of(new ChatMessage("user", "What does Owner do?"),
            new ChatMessage("assistant", "It holds pets.".repeat(100)));

    @Test
    void cleansTheModelReplyToOneQuery() {
        assertThat(QueryRewriter.clean("\"Query: owner pet add\"\n")).isEqualTo("owner pet add");
        assertThat(QueryRewriter.clean("\n  `Standalone search query: foo bar`  \nsecond")).isEqualTo("foo bar");
        assertThat(QueryRewriter.clean("x".repeat(500))).hasSize(300);
        assertThat(QueryRewriter.clean("  ")).isEmpty();
        assertThat(QueryRewriter.clean(null)).isEmpty();
    }

    @Test
    void usesTheRewriteButFallsBackToTheOriginalQuestionOnAnyProblem() {
        assertThat(new QueryRewriter(replying("Owner pets")).rewrite("and its tests?", history)).isEqualTo("Owner pets");
        assertThat(new QueryRewriter(replying(" ")).rewrite("and its tests?", history)).isEqualTo("and its tests?");
        LlmService down = (s, m) -> {
            throw new IllegalStateException("down");
        };
        assertThat(new QueryRewriter(down).rewrite("and its tests?", history)).isEqualTo("and its tests?");
        assertThat(new QueryRewriter(down).rewrite("first question", List.of())).isEqualTo("first question");
    }

    @Test
    void promptContainsRecentHistoryTruncatedAndTheQuestion() {
        String prompt = QueryRewriter.buildPrompt("and its tests?", history);
        assertThat(prompt).contains("User: What does Owner do?", "...", "Latest question: and its tests?");
        assertThat(prompt.length()).isLessThan(1200);
    }
}
