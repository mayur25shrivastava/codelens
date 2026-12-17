package com.codelens.qa;

import static org.assertj.core.api.Assertions.assertThat;

import com.codelens.llm.ChatMessage;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class HistoryBuilderTest {

    private static MessageRow m(String role, String text, String status) {
        return new MessageRow(UUID.randomUUID(), role, text, "[]", null, null, null, status, OffsetDateTime.now());
    }

    private final List<MessageRow> rows = List.of(
            m("user", "q1", "COMPLETE"), m("assistant", "a1", "COMPLETE"),
            m("user", "q2-unanswered", "COMPLETE"),
            m("user", "q3", "COMPLETE"), m("assistant", "part", "CANCELLED"),
            m("user", "q4", "COMPLETE"), m("assistant", "a4", "COMPLETE"));

    @Test
    void keepsOnlyCompleteQuestionAnswerPairs() {
        assertThat(HistoryBuilder.build(rows, 6).stream().map(ChatMessage::content))
                .containsExactly("q1", "a1", "q4", "a4");
    }

    @Test
    void keepsNewestPairsWithinTheLimit() {
        assertThat(HistoryBuilder.build(rows, 2).stream().map(ChatMessage::content)).containsExactly("q4", "a4");
        assertThat(HistoryBuilder.build(rows, 0)).isEmpty();
        assertThat(HistoryBuilder.build(List.of(), 6)).isEmpty();
    }

    @Test
    void dropsOldestPairsUntilWithinTheCharacterBudget() {
        var long1 = List.of(m("user", "q1", "COMPLETE"), m("assistant", "a".repeat(100), "COMPLETE"),
                m("user", "q2", "COMPLETE"), m("assistant", "b".repeat(100), "COMPLETE"));
        assertThat(HistoryBuilder.build(long1, 6, 1000)).hasSize(4);
        assertThat(HistoryBuilder.build(long1, 6, 150).stream().map(ChatMessage::content).toList())
                .containsExactly("q2", "b".repeat(100));
        assertThat(HistoryBuilder.build(long1, 6, 10)).hasSize(2); // never splits a pair; newest pair is kept
    }
}
