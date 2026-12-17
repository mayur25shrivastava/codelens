package com.codelens.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class StreamParsersTest {

    private static BufferedReader r(String s) {
        return new BufferedReader(new StringReader(s));
    }

    @Test
    void ollamaNdjson() throws IOException {
        String nd = "{\"message\":{\"role\":\"assistant\",\"content\":\"Hel\"},\"done\":false}\n\n"
                + "{\"message\":{\"content\":\"lo\"},\"done\":false}\n"
                + "{\"message\":{\"content\":\"\"},\"done\":true,\"prompt_eval_count\":42,\"eval_count\":7}\n";
        List<String> got = new ArrayList<>();
        StreamOutcome o = StreamParsers.ollama(r(nd), t -> got.add(t));
        assertThat(o.text()).isEqualTo("Hello");
        assertThat(got).containsExactly("Hel", "lo");
        assertThat(o.inputTokens()).isEqualTo(42);
        assertThat(o.outputTokens()).isEqualTo(7);
        assertThat(o.stoppedEarly()).isFalse();
    }

    @Test
    void ollamaStopsWhenSinkRefuses() throws IOException {
        String nd = "{\"message\":{\"content\":\"a\"}}\n{\"message\":{\"content\":\"b\"}}\n";
        StreamOutcome o = StreamParsers.ollama(r(nd), t -> false);
        assertThat(o.stoppedEarly()).isTrue();
        assertThat(o.text()).isEqualTo("a");
    }

    @Test
    void ollamaErrorLineDoesNotLeakProviderDetail() {
        assertThatThrownBy(() -> StreamParsers.ollama(r("{\"error\":\"model not found\"}\n"), t -> true))
                .isInstanceOf(LlmException.class)
                .hasMessageNotContaining("not found");
        assertThatThrownBy(() -> StreamParsers.ollama(r("not json\n"), t -> true)).isInstanceOf(LlmException.class);
    }

    @Test
    void openAiSse() throws IOException {
        String oa = "data: {\"choices\":[{\"delta\":{\"role\":\"assistant\",\"content\":\"\"}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{\"content\":\"Hi\"}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{\"content\":\" there\"}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\n"
                + "data: {\"choices\":[],\"usage\":{\"prompt_tokens\":11,\"completion_tokens\":3}}\n\n"
                + "data: [DONE]\n\n";
        StreamOutcome o = StreamParsers.openAi(r(oa), t -> true);
        assertThat(o.text()).isEqualTo("Hi there");
        assertThat(o.inputTokens()).isEqualTo(11);
        assertThat(o.outputTokens()).isEqualTo(3);
        assertThat(StreamParsers.openAi(r(oa), t -> false).stoppedEarly()).isTrue();
        assertThat(StreamParsers.openAi(r(": keepalive\n\ndata: {\"choices\":[{\"delta\":{\"content\":\"x\"}}]}\n\ndata: [DONE]\n"), t -> true).text())
                .isEqualTo("x");
    }

    @Test
    void anthropicSse() throws IOException {
        String an = "event: message_start\ndata: {\"type\":\"message_start\",\"message\":{\"usage\":{\"input_tokens\":25,\"output_tokens\":1}}}\n\n"
                + "event: ping\ndata: {\"type\":\"ping\"}\n\n"
                + "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"Hello\"}}\n\n"
                + "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\" world\"}}\n\n"
                + "event: message_delta\ndata: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"},\"usage\":{\"output_tokens\":15}}\n\n";
        StreamOutcome o = StreamParsers.anthropic(r(an), t -> true);
        assertThat(o.text()).isEqualTo("Hello world");
        assertThat(o.inputTokens()).isEqualTo(25);
        assertThat(o.outputTokens()).isEqualTo(15);
        assertThat(StreamParsers.anthropic(r(an), t -> false).text()).isEqualTo("Hello");
        assertThatThrownBy(() -> StreamParsers.anthropic(
                r("event: error\ndata: {\"type\":\"error\",\"error\":{\"type\":\"overloaded_error\"}}\n\n"), t -> true))
                .isInstanceOf(LlmException.class);
    }
}
