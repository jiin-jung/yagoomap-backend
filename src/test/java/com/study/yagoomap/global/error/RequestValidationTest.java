package com.study.yagoomap.global.error;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThan;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:yagoomap-request-validation-test;MODE=MySQL;DATABASE_TO_LOWER=TRUE",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class RequestValidationTest {

    private static final String TOO_LONG_256 = "a".repeat(256);
    private static final String EXACT_255 = "b".repeat(255);
    private static final String TOO_LONG_URL_256 = "https://example.com/" + "a".repeat(236);
    private static final String EXACT_URL_255 = "https://example.com/" + "b".repeat(235);
    private static final AtomicInteger IP_SEQ = new AtomicInteger(1);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private GlobalExceptionHandler exceptionHandler;

    /** IP별 호출 제한(분당 5회)에 걸리지 않도록 테스트 요청마다 고유 IP를 부여한다. */
    private static RequestPostProcessor uniqueIp() {
        int seq = IP_SEQ.getAndIncrement();
        String ip = "10.0." + ((seq / 250) % 250) + "." + ((seq % 250) + 1);
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    private static MockHttpServletRequestBuilder admin(MockHttpServletRequestBuilder builder) {
        return builder.with(httpBasic("admin", "test-password")).with(uniqueIp());
    }

    // ── 1. 길이 제한 ─────────────────────────────────────────────────────────────

    @ParameterizedTest
    @ValueSource(strings = {"placeName", "address", "team", "content", "referenceLink"})
    void rejectsReportFieldsOver255Chars(String field) throws Exception {
        String value = "referenceLink".equals(field) ? TOO_LONG_URL_256 : TOO_LONG_256;
        String body = """
                {
                  "placeName": "%s",
                  "address": "%s",
                  "teamId": 1,
                  "team": "%s",
                  "content": "%s",
                  "referenceLink": "%s"
                }
                """.formatted(
                "placeName".equals(field) ? value : "정상 가게",
                "address".equals(field) ? value : "서울 송파구 올림픽로 1",
                "team".equals(field) ? value : "LG 트윈스",
                "content".equals(field) ? value : "내용",
                "referenceLink".equals(field) ? value : "https://example.com"
        );

        mockMvc.perform(post("/api/reports").with(uniqueIp())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_400_001"))
                .andExpect(jsonPath("$.errors.length()").value(greaterThan(0)));
    }

    @Test
    void acceptsReportFieldsAtExact255Chars() throws Exception {
        String body = """
                {
                  "placeName": "%s",
                  "address": "%s",
                  "teamId": 1,
                  "team": "%s",
                  "content": "%s",
                  "referenceLink": "%s"
                }
                """.formatted(EXACT_255, EXACT_255, EXACT_255, EXACT_255, EXACT_URL_255);

        mockMvc.perform(post("/api/reports").with(uniqueIp())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.placeName").value(EXACT_255));
    }

    @ParameterizedTest
    @ValueSource(strings = {"name", "address", "team"})
    void rejectsApproveReportFieldsOver255Chars(String field) throws Exception {
        String body = """
                {
                  "name": "%s",
                  "address": "%s",
                  "latitude": 37.5,
                  "longitude": 127.0,
                  "teamId": 1,
                  "team": "%s"
                }
                """.formatted(
                "name".equals(field) ? TOO_LONG_256 : "승인 가게",
                "address".equals(field) ? TOO_LONG_256 : "서울 송파구 올림픽로 1",
                "team".equals(field) ? TOO_LONG_256 : "LG 트윈스"
        );

        mockMvc.perform(admin(post("/api/admin/reports/1/approve"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_400_001"))
                .andExpect(jsonPath("$.errors.length()").value(greaterThan(0)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/admin/reports/1/reject", "/api/admin/crawl-candidates/1/reject"})
    void rejectsRejectReasonOver255Chars(String path) throws Exception {
        mockMvc.perform(admin(post(path))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "reason": "%s" }
                                """.formatted(TOO_LONG_256)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_400_001"))
                .andExpect(jsonPath("$.errors.length()").value(greaterThan(0)));
    }

    @Test
    void rejectsReviewContentOver255CharsAndAccepts255Chars() throws Exception {
        mockMvc.perform(post("/api/places/1/reviews").with(uniqueIp())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "content": "%s", "rating": 5 }
                                """.formatted(TOO_LONG_256)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_400_001"))
                .andExpect(jsonPath("$.errors.length()").value(greaterThan(0)));

        mockMvc.perform(post("/api/places/1/reviews").with(uniqueIp())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "content": "%s", "rating": 5 }
                                """.formatted(EXACT_255)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.content").value(EXACT_255));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "kakaoPlaceId", "name", "address", "team", "category",
            "categoryName", "categoryGroupCode", "phone", "kakaoPlaceUrl", "note", "status"
    })
    void rejectsPlaceFieldsOver255Chars(String field) throws Exception {
        String value = "kakaoPlaceUrl".equals(field) ? TOO_LONG_URL_256 : TOO_LONG_256;
        String body = """
                {
                  "kakaoPlaceId": "%s",
                  "name": "%s",
                  "address": "%s",
                  "latitude": 37.5,
                  "longitude": 127.0,
                  "teamId": 1,
                  "team": "%s",
                  "category": "%s",
                  "categoryName": "%s",
                  "categoryGroupCode": "%s",
                  "phone": "%s",
                  "kakaoPlaceUrl": "%s",
                  "note": "%s",
                  "tags": ["태그"],
                  "status": "%s"
                }
                """.formatted(
                "kakaoPlaceId".equals(field) ? value : "kakao-1",
                "name".equals(field) ? value : "새 장소",
                "address".equals(field) ? value : "서울 송파구 잠실동 1",
                "team".equals(field) ? value : "LG 트윈스",
                "category".equals(field) ? value : "술집",
                "categoryName".equals(field) ? value : "음식점 > 술집",
                "categoryGroupCode".equals(field) ? value : "FD6",
                "phone".equals(field) ? value : "02-111-2222",
                "kakaoPlaceUrl".equals(field) ? value : "https://place.map.kakao.com/1",
                "note".equals(field) ? value : "메모",
                "status".equals(field) ? value : "ACTIVE"
        );

        mockMvc.perform(admin(post("/api/places"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_400_001"))
                .andExpect(jsonPath("$.errors.length()").value(greaterThan(0)));
    }

    @Test
    void rejectsPlaceTagElementOver255CharsOnCreateAndUpdate() throws Exception {
        String body = """
                {
                  "name": "태그 검증 장소",
                  "address": "서울 송파구 잠실동 10",
                  "latitude": 37.5,
                  "longitude": 127.0,
                  "teamId": 1,
                  "tags": ["정상태그", "%s"]
                }
                """.formatted(TOO_LONG_256);

        mockMvc.perform(admin(post("/api/places"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_400_001"))
                .andExpect(jsonPath("$.errors.length()").value(greaterThan(0)));

        mockMvc.perform(admin(patch("/api/places/1"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_400_001"))
                .andExpect(jsonPath("$.errors.length()").value(greaterThan(0)));
    }

    @Test
    void acceptsPlaceWithExact255CharsAndTag() throws Exception {
        String body = """
                {
                  "kakaoPlaceId": "%s",
                  "name": "%s",
                  "address": "%s",
                  "latitude": 36.1234,
                  "longitude": 128.1234,
                  "teamId": 1,
                  "team": "%s",
                  "category": "%s",
                  "categoryName": "%s",
                  "categoryGroupCode": "%s",
                  "phone": "%s",
                  "kakaoPlaceUrl": "%s",
                  "note": "%s",
                  "tags": ["%s"],
                  "status": "ACTIVE"
                }
                """.formatted(
                EXACT_255, EXACT_255, EXACT_255, EXACT_255, EXACT_255,
                EXACT_255, EXACT_255, EXACT_255, EXACT_URL_255, EXACT_255, EXACT_255
        );

        mockMvc.perform(admin(post("/api/places"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(EXACT_255));
    }

    @ParameterizedTest
    @ValueSource(strings = {"keyword", "name", "address", "phone", "mapLink"})
    void rejectsCrawlCandidateFieldsOver255Chars(String field) throws Exception {
        String value = "mapLink".equals(field) ? TOO_LONG_URL_256 : TOO_LONG_256;
        String body = """
                {
                  "keyword": "%s",
                  "name": "%s",
                  "address": "%s",
                  "phone": "%s",
                  "mapLink": "%s"
                }
                """.formatted(
                "keyword".equals(field) ? value : "잠실 술집",
                "name".equals(field) ? value : "후보 가게",
                "address".equals(field) ? value : "서울 송파구 올림픽로 99",
                "phone".equals(field) ? value : "02-123-4567",
                "mapLink".equals(field) ? value : "https://map.naver.com/"
        );

        mockMvc.perform(admin(post("/api/admin/crawl-candidates"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_400_001"))
                .andExpect(jsonPath("$.errors.length()").value(greaterThan(0)));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "source", "name", "address", "phone", "categoryName", "mapLink",
            "status", "sourceUrl", "keyword", "duplicateCheckResult", "matchScore"
    })
    void rejectsBulkCrawlCandidateFieldsOver255Chars(String field) throws Exception {
        String value = ("mapLink".equals(field) || "sourceUrl".equals(field)) ? TOO_LONG_URL_256 : TOO_LONG_256;
        String body = """
                [{
                  "source": "%s",
                  "name": "%s",
                  "address": "%s",
                  "latitude": 37.5,
                  "longitude": 127.0,
                  "phone": "%s",
                  "categoryName": "%s",
                  "mapLink": "%s",
                  "status": "%s",
                  "sourceUrl": "%s",
                  "keyword": "%s",
                  "duplicateCheckResult": "%s",
                  "sourceTeams": ["LG"],
                  "matchScore": "%s"
                }]
                """.formatted(
                "source".equals(field) ? value : "NAVER_BLOG",
                "name".equals(field) ? value : "벌크 가게",
                "address".equals(field) ? value : "서울 마포구 1",
                "phone".equals(field) ? value : "02-111-1111",
                "categoryName".equals(field) ? value : "술집",
                "mapLink".equals(field) ? value : "https://map.naver.com/",
                "status".equals(field) ? value : "PENDING",
                "sourceUrl".equals(field) ? value : "https://blog.naver.com/post",
                "keyword".equals(field) ? value : "야구",
                "duplicateCheckResult".equals(field) ? value : "UNCHECKED",
                "matchScore".equals(field) ? value : "exact"
        );

        mockMvc.perform(admin(post("/api/crawl-candidates/bulk"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_400_001"))
                .andExpect(jsonPath("$.errors.length()").value(greaterThan(0)));
    }

    @Test
    void rejectsBulkCrawlCandidateSourceTeamElementOver255Chars() throws Exception {
        String body = """
                [{
                  "source": "NAVER_BLOG",
                  "name": "벌크 가게",
                  "address": "서울 마포구 1",
                  "latitude": 37.5,
                  "longitude": 127.0,
                  "sourceTeams": ["LG", "%s"]
                }]
                """.formatted(TOO_LONG_256);

        mockMvc.perform(admin(post("/api/crawl-candidates/bulk"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_400_001"))
                .andExpect(jsonPath("$.errors.length()").value(greaterThan(0)));
    }

    @Test
    void acceptsBulkCrawlCandidateAtExact255CharsAndSourceTeam() throws Exception {
        String body = """
                [{
                  "source": "%s",
                  "name": "%s",
                  "address": "%s",
                  "latitude": 37.5,
                  "longitude": 127.0,
                  "phone": "%s",
                  "categoryName": "%s",
                  "mapLink": "%s",
                  "status": "PENDING",
                  "sourceUrl": "%s",
                  "keyword": "%s",
                  "duplicateCheckResult": "%s",
                  "sourceTeams": ["%s"],
                  "matchScore": "%s"
                }]
                """.formatted(
                EXACT_255, EXACT_255, EXACT_255, EXACT_255, EXACT_255,
                EXACT_URL_255, EXACT_URL_255, EXACT_255, EXACT_255, EXACT_255, EXACT_255
        );

        mockMvc.perform(admin(post("/api/crawl-candidates/bulk"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value(EXACT_255));
    }

    @ParameterizedTest
    @ValueSource(strings = {"name", "address", "team", "note"})
    void rejectsApproveCrawlCandidateFieldsOver255Chars(String field) throws Exception {
        String body = """
                {
                  "name": "%s",
                  "address": "%s",
                  "latitude": 37.5,
                  "longitude": 127.0,
                  "teamId": 1,
                  "team": "%s",
                  "note": "%s",
                  "tags": ["태그"]
                }
                """.formatted(
                "name".equals(field) ? TOO_LONG_256 : "승인 후보",
                "address".equals(field) ? TOO_LONG_256 : "서울 송파구 1",
                "team".equals(field) ? TOO_LONG_256 : "LG 트윈스",
                "note".equals(field) ? TOO_LONG_256 : "메모"
        );

        mockMvc.perform(admin(post("/api/admin/crawl-candidates/1/approve"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_400_001"))
                .andExpect(jsonPath("$.errors.length()").value(greaterThan(0)));
    }

    @Test
    void rejectsApproveCrawlCandidateTagElementOver255Chars() throws Exception {
        String body = """
                {
                  "name": "승인 후보",
                  "address": "서울 송파구 1",
                  "latitude": 37.5,
                  "longitude": 127.0,
                  "teamId": 1,
                  "team": "LG 트윈스",
                  "tags": ["%s"]
                }
                """.formatted(TOO_LONG_256);

        mockMvc.perform(admin(post("/api/admin/crawl-candidates/1/approve"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_400_001"))
                .andExpect(jsonPath("$.errors.length()").value(greaterThan(0)));
    }

    @Test
    void rejectsNoticeContentOver500CharsAndAccepts500Chars() throws Exception {
        mockMvc.perform(admin(put("/api/admin/notice"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "content": "%s", "active": true }
                                """.formatted("a".repeat(501))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_400_001"))
                .andExpect(jsonPath("$.errors.length()").value(greaterThan(0)));

        String content500 = "공".repeat(500);
        mockMvc.perform(admin(put("/api/admin/notice"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "content": "%s", "active": true }
                                """.formatted(content500)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value(content500));

        mockMvc.perform(admin(put("/api/admin/notice"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "content": null, "active": false }
                                """))
                .andExpect(status().isOk());
    }

    // ── 2. 링크 검증 ─────────────────────────────────────────────────────────────

    @ParameterizedTest
    @ValueSource(strings = {
            "javascript:alert(1)",
            "JavaScript:alert(1)",
            "data:text/html,<script>alert(1)</script>",
            "ftp://example.com/file",
            "//evil.example/path",
            "http://",
            "https://",
            "http:// "
    })
    void rejectsNonHttpLinksAcrossAllLinkFields(String badUrl) throws Exception {
        mockMvc.perform(post("/api/reports").with(uniqueIp())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "placeName": "제보 가게",
                                  "address": "서울 송파구 1",
                                  "teamId": 1,
                                  "referenceLink": "%s"
                                }
                                """.formatted(badUrl)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_400_001"));

        mockMvc.perform(admin(post("/api/admin/crawl-candidates"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "keyword": "야구",
                                  "name": "후보 가게",
                                  "address": "서울 송파구 1",
                                  "mapLink": "%s"
                                }
                                """.formatted(badUrl)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_400_001"));

        mockMvc.perform(admin(post("/api/crawl-candidates/bulk"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                [{
                                  "source": "NAVER_BLOG",
                                  "name": "벌크 가게",
                                  "address": "서울 송파구 1",
                                  "latitude": 37.5,
                                  "longitude": 127.0,
                                  "mapLink": "%s"
                                }]
                                """.formatted(badUrl)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_400_001"));

        mockMvc.perform(admin(post("/api/crawl-candidates/bulk"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                [{
                                  "source": "NAVER_BLOG",
                                  "name": "벌크 가게",
                                  "address": "서울 송파구 1",
                                  "latitude": 37.5,
                                  "longitude": 127.0,
                                  "sourceUrl": "%s"
                                }]
                                """.formatted(badUrl)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_400_001"));

        mockMvc.perform(admin(post("/api/places"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "링크 검증 장소",
                                  "address": "서울 송파구 1",
                                  "latitude": 37.5,
                                  "longitude": 127.0,
                                  "teamId": 1,
                                  "kakaoPlaceUrl": "%s"
                                }
                                """.formatted(badUrl)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_400_001"));
    }

    @ParameterizedTest
    @CsvSource(value = {
            "NULL",
            "''",
            "http://example.com/place",
            "https://map.kakao.com/123?q=1",
            "HTTPS://EXAMPLE.COM/UPPER"
    }, nullValues = "NULL")
    void allowsEmptyNullAndHttpHttpsLinks(String link) throws Exception {
        String linkJson = link == null ? "null" : "\"" + link + "\"";

        mockMvc.perform(post("/api/reports").with(uniqueIp())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "placeName": "정상 링크 제보",
                                  "address": "서울 송파구 1",
                                  "teamId": 1,
                                  "referenceLink": %s
                                }
                                """.formatted(linkJson)))
                .andExpect(status().isOk());

        mockMvc.perform(admin(post("/api/admin/crawl-candidates"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "keyword": "야구",
                                  "name": "정상 링크 후보",
                                  "address": "서울 송파구 1",
                                  "mapLink": %s
                                }
                                """.formatted(linkJson)))
                .andExpect(status().isOk());

        mockMvc.perform(admin(post("/api/crawl-candidates/bulk"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                [{
                                  "source": "NAVER_BLOG",
                                  "name": "정상 링크 벌크",
                                  "address": "서울 송파구 1",
                                  "latitude": 37.5,
                                  "longitude": 127.0,
                                  "mapLink": %s,
                                  "sourceUrl": %s
                                }]
                                """.formatted(linkJson, linkJson)))
                .andExpect(status().isOk());

        mockMvc.perform(admin(patch("/api/places/1"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "latitude": 0,
                                  "longitude": 0,
                                  "teamId": 0,
                                  "kakaoPlaceUrl": %s
                                }
                                """.formatted(linkJson)))
                .andExpect(status().isOk());
    }

    // ── 3. Spring 4xx 예외 처리 및 500 로그 유지 ─────────────────────────────────

    @Test
    void returns404ErrorResponseWithoutErrorLogForUnknownPath(CapturedOutput output) throws Exception {
        int before = output.getAll().length();

        mockMvc.perform(get("/api/does-not-exist").with(uniqueIp()))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("COMMON_404_001"))
                .andExpect(jsonPath("$.path").value("/api/does-not-exist"))
                .andExpect(jsonPath("$.errors").isArray());

        String logged = output.getAll().substring(before);
        assertThat(logged).doesNotContain("ERROR");
        assertThat(logged).doesNotContain("NoResourceFoundException");
        assertThat(logged).doesNotContain("Unhandled exception");
    }

    @Test
    void returns405ErrorResponseWithAllowHeaderWithoutErrorLog(CapturedOutput output) throws Exception {
        int before = output.getAll().length();

        mockMvc.perform(admin(delete("/api/places")))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.ALLOW, containsString("GET")))
                .andExpect(jsonPath("$.status").value(405))
                .andExpect(jsonPath("$.code").value("COMMON_405_001"))
                .andExpect(jsonPath("$.path").value("/api/places"));

        String logged = output.getAll().substring(before);
        assertThat(logged).doesNotContain("ERROR");
        assertThat(logged).doesNotContain("HttpRequestMethodNotSupportedException");
    }

    @Test
    void returns415ErrorResponseWithoutErrorLog(CapturedOutput output) throws Exception {
        int before = output.getAll().length();

        mockMvc.perform(post("/api/reports").with(uniqueIp())
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("plain text"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(415))
                .andExpect(jsonPath("$.code").value("COMMON_415_001"))
                .andExpect(jsonPath("$.path").value("/api/reports"));

        String logged = output.getAll().substring(before);
        assertThat(logged).doesNotContain("ERROR");
        assertThat(logged).doesNotContain("HttpMediaTypeNotSupportedException");
    }

    @Test
    void returns406ErrorResponseAsJsonWithoutErrorLog(CapturedOutput output) throws Exception {
        int before = output.getAll().length();

        mockMvc.perform(get("/api/places").with(uniqueIp())
                        .accept(MediaType.TEXT_XML))
                .andExpect(status().isNotAcceptable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(406))
                .andExpect(jsonPath("$.code").value("COMMON_406_001"))
                .andExpect(jsonPath("$.path").value("/api/places"));

        String logged = output.getAll().substring(before);
        assertThat(logged).doesNotContain("ERROR");
        assertThat(logged).doesNotContain("HttpMediaTypeNotAcceptableException");
    }

    @Test
    void keeps500AndErrorLogForUnexpectedException(CapturedOutput output) {
        int before = output.getAll().length();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/boom");

        var response = exceptionHandler.handleException(new RuntimeException("unexpected boom"), request);

        assertThat(response.getStatusCode().value()).isEqualTo(500);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo(500);
        assertThat(response.getBody().code()).isEqualTo("COMMON_500_001");
        assertThat(response.getBody().path()).isEqualTo("/api/boom");

        String logged = output.getAll().substring(before);
        assertThat(logged).contains("ERROR");
        assertThat(logged).contains("Unhandled exception: /api/boom");
        assertThat(logged).contains("RuntimeException: unexpected boom");
    }
}
