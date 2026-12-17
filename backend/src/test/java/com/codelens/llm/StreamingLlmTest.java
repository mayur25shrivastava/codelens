package com.codelens.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class StreamingLlmTest {

    @Test
    void retriesWhenNothingWasEmittedYet() {
        int[] calls = {0};
        List<Long> sleeps = new ArrayList<>();
        LlmService flaky = new LlmService() {
            public ChatResult chat(String s, List<ChatMessage> m) { return null; }
            public ChatResult streamChat(String s, List<ChatMessage> m, TokenSink sink) {
                if (calls[0]++ < 1) throw new LlmException(true, "503");
                sink.accept("ok");
                return new ChatResult("ok", 1, 1, "m");
            }
        };
        ChatResult r = new RetryingLlmService(flaky, 3, sleeps::add).streamChat("s", List.of(), t -> true);
        assertThat(r.text()).isEqualTo("ok");
        assertThat(calls[0]).isEqualTo(2);
    }

    @Test
    void neverRetriesAfterTokensWereEmitted() {
        int[] calls = {0};
        LlmService broken = new LlmService() {
            public ChatResult chat(String s, List<ChatMessage> m) { return null; }
            public ChatResult streamChat(String s, List<ChatMessage> m, TokenSink sink) {
                calls[0]++;
                sink.accept("partial");
                throw new LlmException(true, "reset");
            }
        };
        assertThatThrownBy(() -> new RetryingLlmService(broken, 3, x -> {}).streamChat("s", List.of(), t -> true))
                .isInstanceOf(LlmException.class);
        assertThat(calls[0]).isEqualTo(1);
    }

    @Test
    void fakeStreamsWordByWordAndStopsOnRequest() {
        FakeLlmService fake = new FakeLlmService(0);
        List<ChatMessage> ctx = List.of(new ChatMessage("user", "<context>\n<source id=\"1\" path=\"a\" lines=\"1-2\">\nx\n</source>\n</context>"));
        List<String> tokens = new ArrayList<>();
        ChatResult full = fake.streamChat("s", ctx, tokens::add);
        assertThat(tokens.size()).isGreaterThan(10);
        assertThat(String.join("", tokens)).isEqualTo(full.text());
        tokens.clear();
        fake.streamChat("s", ctx, t -> { tokens.add(t); return tokens.size() < 3; });
        assertThat(tokens).hasSize(3);
    }

    @Test
    void defaultStreamChatFallsBackToOneToken() {
        LlmService plain = (s, m) -> new ChatResult("whole", 1, 1, "m");
        List<String> tokens = new ArrayList<>();
        plain.streamChat("s", List.of(), tokens::add);
        assertThat(tokens).containsExactly("whole");
    }
}
