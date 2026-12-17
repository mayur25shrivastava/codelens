package com.codelens.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.codelens.common.web.RequestIdFilter;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestIdFilterTest {

    private final RequestIdFilter filter = new RequestIdFilter();

    @Test
    void generatesIdWhenAbsent() throws Exception {
        MockHttpServletResponse response = run(null);
        assertThat(response.getHeader(RequestIdFilter.HEADER)).isNotBlank();
    }

    @Test
    void echoesSafeIncomingId() throws Exception {
        MockHttpServletResponse response = run("abc-123_X.y");
        assertThat(response.getHeader(RequestIdFilter.HEADER)).isEqualTo("abc-123_X.y");
    }

    @Test
    void replacesUnsafeIncomingId() throws Exception {
        MockHttpServletResponse response = run("bad id\nwith newline");
        assertThat(response.getHeader(RequestIdFilter.HEADER)).isNotEqualTo("bad id\nwith newline").isNotBlank();
    }

    @Test
    void clearsMdcAfterRequest() throws Exception {
        run("abc");
        assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isNull();
    }

    private MockHttpServletResponse run(String incomingId) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/health");
        if (incomingId != null) {
            request.addHeader(RequestIdFilter.HEADER, incomingId);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }
}
