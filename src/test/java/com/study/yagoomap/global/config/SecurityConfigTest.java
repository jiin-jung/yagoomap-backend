package com.study.yagoomap.global.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:yagoomap-security-test;MODE=MySQL;DATABASE_TO_LOWER=TRUE")
class SecurityConfigTest {

    @Autowired
    private MockMvc mockMvc;

    @ParameterizedTest
    @CsvSource({
            "GET, /admin.html",
            "GET, /admin.js",
            "GET, /api/admin/dashboard",
            "GET, /api/admin/reports",
            "GET, /api/admin/stats",
            "POST, /api/admin/reports/1/approve",
            "POST, /api/admin/games/sync",
            "PUT, /api/admin/notice",
            "POST, /api/places",
            "PATCH, /api/places/1",
            "DELETE, /api/places/1",
            "DELETE, /api/places/1/reviews/1",
            "POST, /api/crawl-candidates/bulk"
    })
    void adminEndpointsRequireLogin(String method, String path) throws Exception {
        mockMvc.perform(request(HttpMethod.valueOf(method), path)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    /** 인증을 통과해 컨트롤러 검증(400)까지 도달하는지로 공개 여부를 확인한다. */
    @ParameterizedTest
    @CsvSource({"/api/reports", "/api/places/1/reviews", "/api/events", "/api/active-users", "/api/images/bulk"})
    void publicWritesStayOpen(String path) throws Exception {
        mockMvc.perform(request(HttpMethod.POST, path)
                        .contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest());
    }

    @ParameterizedTest
    @CsvSource({"/api/places", "/api/place-filters", "/api/games/today", "/api/notice", "/index.html"})
    void publicReadsStayOpen(String path) throws Exception {
        mockMvc.perform(get(path)).andExpect(status().isOk());
    }

    @Test
    void adminLoginWorksAndWrongPasswordFails() throws Exception {
        mockMvc.perform(get("/api/admin/dashboard").with(httpBasic("admin", "test-password")))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/admin/dashboard").with(httpBasic("admin", "wrong")))
                .andExpect(status().isUnauthorized());
    }

    /** 본문 없는 관리자 POST 는 preflight 가 없으므로, 다른 사이트의 폼 전송이 CORS 필터에서 막히는지 확인한다. */
    @Test
    void crossSiteFormPostIsRejectedEvenWithCredentials() throws Exception {
        mockMvc.perform(request(HttpMethod.POST, "/api/admin/games/sync")
                        .with(httpBasic("admin", "test-password"))
                        .header("Origin", "https://evil.example")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED))
                .andExpect(status().isForbidden());
    }

    @Test
    void preflightPassesOnlyForAllowedOrigin() throws Exception {
        mockMvc.perform(options("/api/admin/notice")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "PUT")
                        .header("Access-Control-Request-Headers", "authorization,content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
        mockMvc.perform(options("/api/admin/notice")
                        .header("Origin", "https://evil.example")
                        .header("Access-Control-Request-Method", "PUT"))
                .andExpect(status().isForbidden());
    }
}
