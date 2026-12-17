package com.codelens.qa;

import com.codelens.qa.QaDtos.Usage;
import java.util.List;
import java.util.UUID;

/** Receives the events of one streamed answer. Implementations must never throw. */
public interface AnswerStream {

    void start(UUID conversationId, UUID userMessageId);

    void token(String text);

    /** Final validated text (markers the model invented are removed) plus the citations built from stored chunks. */
    void citations(List<Citation> citations, int dropped, String text);

    void done(UUID messageId, Usage usage, int latencyMs, boolean grounded, String status);

    void error(String code, String message);
}
