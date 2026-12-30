package com.study.yagoomap.global.config;

import com.study.yagoomap.global.error.ApiException;
import com.study.yagoomap.global.error.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.io.IOException;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * IP 별 분당 호출 제한. 로그인은 실패한 횟수만 센다.
 * ponytail: 인스턴스 메모리에 저장한다. 서버를 2대 이상으로 늘리면 Redis 카운터로 옮긴다.
 */
class RateLimitFilter extends OncePerRequestFilter {

    static final int LOGIN_FAILURES_PER_MINUTE = 10;
    private static final long WINDOW_MS = 60_000;
    private static final int CLEANUP_THRESHOLD = 10_000;

    private static final PathPatternRequestMatcher.Builder PATH = PathPatternRequestMatcher.withDefaults();
    private static final List<Rule> RULES = List.of(
            new Rule("report", 5, PATH.matcher(HttpMethod.POST, "/api/reports")),
            new Rule("review", 5, PATH.matcher(HttpMethod.POST, "/api/places/*/reviews")),
            new Rule("image-bulk", 10, PATH.matcher(HttpMethod.POST, "/api/images/bulk")),
            new Rule("image", 60, PATH.matcher(HttpMethod.GET, "/api/images/**"))
    );

    private final ConcurrentMap<String, Window> windows = new ConcurrentHashMap<>();
    private final HandlerExceptionResolver exceptionResolver;
    private final Clock clock;

    RateLimitFilter(HandlerExceptionResolver exceptionResolver, Clock clock) {
        this.exceptionResolver = exceptionResolver;
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String ip = request.getRemoteAddr();
        String loginKey = "login:" + ip;
        boolean loginAttempt = request.getHeader(HttpHeaders.AUTHORIZATION) != null;

        if (loginAttempt && currentCount(loginKey) >= LOGIN_FAILURES_PER_MINUTE) {
            reject(request, response);
            return;
        }
        for (Rule rule : RULES) {
            if (rule.matcher().matches(request) && increment(rule.name() + ":" + ip) > rule.limit()) {
                reject(request, response);
                return;
            }
        }

        chain.doFilter(request, response);

        if (loginAttempt && response.getStatus() == HttpServletResponse.SC_UNAUTHORIZED) {
            increment(loginKey);
        }
    }

    private int currentCount(String key) {
        Window window = windows.get(key);
        return window == null || window.expired(clock.millis()) ? 0 : window.count();
    }

    private int increment(String key) {
        long now = clock.millis();
        if (windows.size() > CLEANUP_THRESHOLD) {
            windows.values().removeIf(window -> window.expired(now));
        }
        return windows.compute(key, (ignored, window) -> window == null || window.expired(now)
                ? new Window(now, 1)
                : new Window(window.startedAt(), window.count() + 1)).count();
    }

    private void reject(HttpServletRequest request, HttpServletResponse response) {
        response.setStatus(ErrorCode.TOO_MANY_REQUESTS.status().value());
        response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(WINDOW_MS / 1000));
        exceptionResolver.resolveException(request, response, null, new ApiException(ErrorCode.TOO_MANY_REQUESTS));
    }

    private record Rule(String name, int limit, RequestMatcher matcher) {
    }

    private record Window(long startedAt, int count) {
        boolean expired(long now) {
            return now - startedAt >= WINDOW_MS;
        }
    }
}
