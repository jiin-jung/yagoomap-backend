package com.study.yagoomap.global.config;

import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.filter.CorsFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.time.Clock;

/**
 * 관리자 계정 하나(spring.security.user)로 HTTP Basic 인증을 적용한다.
 * 조회는 기본 공개, 쓰기는 기본 차단 — 공개할 쓰기 API 는 아래 목록에 직접 추가해야 한다.
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver
    ) throws Exception {
        return http
                .cors(Customizer.withDefaults())
                // CORS 뒤에 두어 429 응답도 프론트에서 읽을 수 있게 한다.
                .addFilterAfter(new RateLimitFilter(exceptionResolver, Clock.systemUTC()), CorsFilter.class)
                // 브라우저는 Basic 인증 정보도 자동 전송하지만, 허용되지 않은 Origin 의 요청은 위 CORS 필터가 403 으로 거부한다.
                // ponytail: Origin 허용 목록에만 의존한다. 허용 출처를 넓히면 CSRF 토큰 도입.
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(Customizer.withDefaults())
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/api/admin/**", "/admin.html", "/admin.js").authenticated()
                        .requestMatchers(HttpMethod.POST,
                                "/api/reports",
                                "/api/places/*/reviews",
                                "/api/events",
                                "/api/active-users",
                                "/api/images/bulk").permitAll()
                        .requestMatchers(HttpMethod.GET, "/**").permitAll()
                        .requestMatchers(HttpMethod.HEAD, "/**").permitAll()
                        .anyRequest().authenticated())
                .build();
    }
}
