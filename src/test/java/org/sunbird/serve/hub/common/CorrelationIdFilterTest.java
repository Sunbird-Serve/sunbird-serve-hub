package org.sunbird.serve.hub.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import jakarta.servlet.FilterChain;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class CorrelationIdFilterTest {

    private final CorrelationIdFilter filter = new CorrelationIdFilter();

    private String runWith(String headerValue, AtomicReference<String> mdcSeenInChain) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/serve-hub/x");
        if (headerValue != null) {
            request.addHeader(CorrelationIdFilter.HEADER, headerValue);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);
        doAnswer(inv -> {
            mdcSeenInChain.set(MDC.get(CorrelationIdFilter.MDC_KEY));
            return null;
        }).when(chain).doFilter(any(), any());

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
        assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).as("MDC cleared after request").isNull();
        return response.getHeader(CorrelationIdFilter.HEADER);
    }

    @Test
    void generatesIdWhenAbsent() throws Exception {
        AtomicReference<String> seen = new AtomicReference<>();
        String id = runWith(null, seen);
        assertThat(id).matches("[0-9a-f-]{36}");
        assertThat(seen.get()).isEqualTo(id);
    }

    @Test
    void reusesSafeSuppliedId() throws Exception {
        AtomicReference<String> seen = new AtomicReference<>();
        assertThat(runWith("abc-123_XYZ.456", seen)).isEqualTo("abc-123_XYZ.456");
        assertThat(seen.get()).isEqualTo("abc-123_XYZ.456");
    }

    @Test
    void replacesUnsafeSuppliedIds() throws Exception {
        for (String bad : new String[] {"short", "has space in it 123", "<script>alert(1)</script>",
                "x".repeat(65), "line\r\nInjected: header"}) {
            AtomicReference<String> seen = new AtomicReference<>();
            String id = runWith(bad, seen);
            assertThat(id).isNotEqualTo(bad).matches("[0-9a-f-]{36}");
        }
    }
}
