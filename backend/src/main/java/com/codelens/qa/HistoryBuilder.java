package com.codelens.qa;

import com.codelens.llm.ChatMessage;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns stored messages into chat history for the model: only complete question/answer pairs, so unanswered
 * questions (a failed or cancelled attempt) never produce two user turns in a row. Newest pairs are kept.
 */
public final class HistoryBuilder {

    private HistoryBuilder() {}

    /** As {@link #build(List, int)}, then drops the oldest pairs until the total text is within maxChars. */
    public static List<ChatMessage> build(List<MessageRow> rows, int maxMessages, int maxChars) {
        List<ChatMessage> history = build(rows, maxMessages);
        int start = 0;
        int total = history.stream().mapToInt(m -> m.content().length()).sum();
        while (start + 2 < history.size() && total > maxChars) { // always keep the newest pair
            total -= history.get(start).content().length() + history.get(start + 1).content().length();
            start += 2;
        }
        return List.copyOf(history.subList(start, history.size()));
    }

    /** rows must be oldest first. maxMessages counts individual messages (2 per pair). */
    public static List<ChatMessage> build(List<MessageRow> rows, int maxMessages) {
        List<ChatMessage> pairs = new ArrayList<>();
        for (int i = 0; i + 1 < rows.size(); i++) {
            MessageRow q = rows.get(i);
            MessageRow a = rows.get(i + 1);
            if ("user".equals(q.role()) && "assistant".equals(a.role()) && "COMPLETE".equals(a.status())) {
                pairs.add(new ChatMessage("user", q.content()));
                pairs.add(new ChatMessage("assistant", a.content()));
                i++;
            }
        }
        int keep = Math.min(pairs.size(), (maxMessages / 2) * 2);
        return List.copyOf(pairs.subList(pairs.size() - keep, pairs.size()));
    }
}
