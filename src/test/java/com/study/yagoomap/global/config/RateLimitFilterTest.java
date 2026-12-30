package com.study.yagoomap.global.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RateLimitFilterTest {

    private final Clock clock = mock(Clock.class);
    private final RateLimitFilter filter = new RateLimitFilter((request, response, handler, exception) -> null, clock);

    @Test
    void limitsReportsPerIpAndRecoversAfterOneMinute() throws Exception {
        when(clock.millis()).thenReturn(0L);
        for (int i = 0; i < 5; i++) {
            assertThat(call("POST", "/api/reports", "1.1.1.1", null, 200)).isEqualTo(200);
        }
        assertThat(call("POST", "/api/reports", "1.1.1.1", null, 200)).isEqualTo(429);
        assertThat(call("POST", "/api/reports", "2.2.2.2", null, 200)).isEqualTo(200);
        assertThat(call("GET", "/api/places", "1.1.1.1", null, 200)).isEqualTo(200);

        when(clock.millis()).thenReturn(60_000L);
        assertThat(call("POST", "/api/reports", "1.1.1.1", null, 200)).isEqualTo(200);
    }

    @Test
    void countsOnlyFailedLogins() throws Exception {
        when(clock.millis()).thenReturn(0L);
        for (int i = 0; i < 20; i++) {
            assertThat(call("GET", "/api/admin/dashboard", "1.1.1.1", "Basic ok", 200)).isEqualTo(200);
        }
        for (int i = 0; i < RateLimitFilter.LOGIN_FAILURES_PER_MINUTE; i++) {
            assertThat(call("GET", "/api/admin/dashboard", "1.1.1.1", "Basic bad", 401)).isEqualTo(401);
        }
        assertThat(call("GET", "/api/admin/dashboard", "1.1.1.1", "Basic ok", 200)).isEqualTo(429);
        assertThat(call("GET", "/api/places", "1.1.1.1", null, 200)).isEqualTo(200);
    }

    private int call(String method, String path, String ip, String authorization, int downstreamStatus) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.setRemoteAddr(ip);
        if (authorization != null) {
            request.addHeader("Authorization", authorization);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain(new jakarta.servlet.http.HttpServlet() {
            @Override
            protected void service(jakarta.servlet.http.HttpServletRequest req, jakarta.servlet.http.HttpServletResponse res) {
                res.setStatus(downstreamStatus);
            }
        }));
        return response.getStatus();
    }
}
