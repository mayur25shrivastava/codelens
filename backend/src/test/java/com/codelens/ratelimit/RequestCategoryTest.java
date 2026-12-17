package com.codelens.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RequestCategoryTest {

    @Test
    void classifiesRequestsIntoLimitBuckets() {
        assertThat(RequestCategory.of("POST", "/api/conversations/abc/messages")).isEqualTo(RequestCategory.ASK);
        assertThat(RequestCategory.of("POST", "/api/conversations/abc/messages/")).isEqualTo(RequestCategory.ASK);
        assertThat(RequestCategory.of("GET", "/api/conversations/abc/messages")).isEqualTo(RequestCategory.READ);
        assertThat(RequestCategory.of("POST", "/api/repos")).isEqualTo(RequestCategory.WRITE);
        assertThat(RequestCategory.of("DELETE", "/api/repos/x")).isEqualTo(RequestCategory.WRITE);
        assertThat(RequestCategory.of("GET", "/api/repos/x/status/stream")).isEqualTo(RequestCategory.READ);
        assertThat(RequestCategory.of("POST", "/api/conversations/a/b/messages")).isEqualTo(RequestCategory.WRITE);
    }

    @Test
    void healthAuthAndNonApiPathsAreNotLimitedHere() {
        assertThat(RequestCategory.of("GET", "/api/health")).isEqualTo(RequestCategory.NONE);
        assertThat(RequestCategory.of("POST", "/api/auth/login")).isEqualTo(RequestCategory.NONE);
        assertThat(RequestCategory.of("GET", "/actuator/health")).isEqualTo(RequestCategory.NONE);
        assertThat(RequestCategory.of("GET", null)).isEqualTo(RequestCategory.NONE);
    }
}
