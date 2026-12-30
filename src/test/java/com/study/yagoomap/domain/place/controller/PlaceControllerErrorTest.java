package com.study.yagoomap.domain.place.controller;

import com.study.yagoomap.domain.place.dto.CrawlCandidateRequest;
import com.study.yagoomap.domain.place.dto.ReportRequest;
import com.study.yagoomap.domain.place.service.KakaoLocalClient;
import com.study.yagoomap.domain.place.service.PlaceService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:yagoomap-controller-error-test;MODE=MySQL;DATABASE_TO_LOWER=TRUE",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class PlaceControllerErrorTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PlaceService placeService;

    @MockitoBean
    private KakaoLocalClient kakaoLocalClient;

    @Test
    void rejectsInjectedIncheonQueryParameter() throws Exception {
        mockMvc.perform(get("/api/busArrival").param("bstopId", "1&numOfRows=99999"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void returnsPlaceNotFoundError() throws Exception {
        mockMvc.perform(get("/api/places/99999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PLACE_404_001"))
                .andExpect(jsonPath("$.message").value("장소를 찾을 수 없습니다."))
                .andExpect(jsonPath("$.path").value("/api/places/99999"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"approve", "reject"})
    void returnsConflictWhenReprocessingAReport(String action) throws Exception {
        var report = placeService.createReport(new ReportRequest(
                "제보 검수 " + action, "서울 중구 세종대로 1", 1L, "LG 트윈스", "", ""
        ));
        String path = "/api/admin/reports/" + report.id();
        String coordinates = """
                {"latitude":37.56,"longitude":126.97,"teamId":1}
                """;
        String reason = """
                {"reason":"검수 반려"}
                """;

        postAdminJson(path + "/" + action, "approve".equals(action) ? coordinates : reason)
                .andExpect(status().isOk());

        postAdminJson(path + "/approve", "{}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REPORT_409_001"));
        postAdminJson(path + "/approve", coordinates)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REPORT_409_001"));
        postAdminJson(path + "/reject", reason)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REPORT_409_001"));
    }

    @ParameterizedTest
    @CsvSource({
            "좌표 생략, '{}'",
            "경도 0, '{\"latitude\":37.56,\"longitude\":0}'",
            "위도 0, '{\"latitude\":0,\"longitude\":126.97}'"
    })
    void keepsAnUnresolvedReportPendingAndAllowsRetryWithCoordinates(String scenario, String approval) throws Exception {
        String address = "서울 중구 찾을수없는길 1";
        var report = placeService.createReport(new ReportRequest(
                "주소 검색 실패 제보 " + scenario, address, 1L, "LG 트윈스", "", ""
        ));
        when(kakaoLocalClient.searchAddress(address)).thenReturn(Optional.empty());
        String path = "/api/admin/reports/" + report.id() + "/approve";

        postAdminJson(path, approval)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("REPORT_422_001"))
                .andExpect(jsonPath("$.message").value("제보 주소에서 좌표를 찾을 수 없습니다."));
        assertThat(placeService.findReport(report.id()).status()).isEqualTo("PENDING");

        postAdminJson(path, """
                {"latitude":37.56,"longitude":126.97}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.latitude").value(37.56))
                .andExpect(jsonPath("$.longitude").value(126.97));
        assertThat(placeService.findReport(report.id()).status()).isEqualTo("APPROVED");
        verify(kakaoLocalClient).searchAddress(address);
        verifyNoMoreInteractions(kakaoLocalClient);
    }

    @ParameterizedTest
    @ValueSource(strings = {"approve", "reject"})
    void returnsConflictWhenReprocessingACrawlCandidate(String action) throws Exception {
        var candidate = placeService.createCrawlCandidate(new CrawlCandidateRequest(
                "제보 검수", "수집 후보 검수 " + action, "대전 중구 중앙로 1", "", "https://map.naver.com/"
        ));
        String path = "/api/admin/crawl-candidates/" + candidate.id();
        String approval = """
                {"latitude":36.32,"longitude":127.42,"teamId":2,"team":"한화 이글스"}
                """;
        String reason = """
                {"reason":"검수 반려"}
                """;

        postAdminJson(path + "/" + action, "approve".equals(action) ? approval : reason)
                .andExpect(status().isOk());

        postAdminJson(path + "/approve", approval)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CRAWL_409_002"));
        postAdminJson(path + "/reject", reason)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CRAWL_409_002"));
    }

    @Test
    void duplicateCrawlCandidatesCanBeRejectedAndCannotBeApproved() throws Exception {
        var candidate = placeService.createCrawlCandidate(new CrawlCandidateRequest(
                "중복 검수", "잠실 야구포차", "서울 송파구 올림픽로 25", "", "https://map.naver.com/"
        ));
        String path = "/api/admin/crawl-candidates/" + candidate.id();

        postAdminJson(path + "/approve", """
                {"latitude":0,"longitude":0,"teamId":0}
                """)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CRAWL_409_001"));
        postAdminJson(path + "/reject", """
                {"reason":"중복 장소"}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));
    }

    private ResultActions postAdminJson(String path, String body) throws Exception {
        return mockMvc.perform(post(path)
                .with(httpBasic("admin", "test-password"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    @Test
    void returnsDuplicatePlaceError() throws Exception {
        mockMvc.perform(post("/api/places")
                        .with(httpBasic("admin", "test-password"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "잠실 야구포차",
                                  "address": "서울 송파구 올림픽로 25",
                                  "latitude": 37.5122,
                                  "longitude": 127.0719,
                                  "teamId": 1,
                                  "team": "LG 트윈스",
                                  "category": "포차",
                                  "phone": "02-9999-0000",
                                  "note": "duplicate",
                                  "tags": [],
                                  "status": "ACTIVE"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLACE_409_001"))
                .andExpect(jsonPath("$.message").value("가게명과 주소가 기존 장소와 같습니다."))
                .andExpect(jsonPath("$.path").value("/api/places"));
    }

    @Test
    void returnsValidationError() throws Exception {
        mockMvc.perform(post("/api/places/1/reviews")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "content": "",
                                  "rating": 6
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_400_001"))
                .andExpect(jsonPath("$.errors.length()").value(2));
    }

    @Test
    void createsReviewWithCreatedStatus() throws Exception {
        mockMvc.perform(post("/api/places/1/reviews")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "content": "화면이 크고 응원 분위기가 좋습니다.",
                                  "rating": 5
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.placeId").value(1))
                .andExpect(jsonPath("$.content").value("화면이 크고 응원 분위기가 좋습니다."))
                .andExpect(jsonPath("$.rating").value(5))
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void deletesReviewWithNoContentStatus() throws Exception {
        String response = mockMvc.perform(post("/api/places/1/reviews")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "content": "삭제할 리뷰입니다.",
                                  "rating": 4
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        String reviewId = response.replaceAll(".*\\\"id\\\":(\\d+).*", "$1");

        mockMvc.perform(delete("/api/places/1/reviews/{reviewId}", reviewId)
                        .with(httpBasic("admin", "test-password")))
                .andExpect(status().isNoContent());
    }
}
