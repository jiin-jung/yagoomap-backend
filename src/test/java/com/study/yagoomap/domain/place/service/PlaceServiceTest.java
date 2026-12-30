package com.study.yagoomap.domain.place.service;

import com.study.yagoomap.domain.place.dto.ApproveReportRequest;
import com.study.yagoomap.domain.place.dto.BulkCrawlCandidateRequest;
import com.study.yagoomap.domain.place.dto.CrawlCandidate;
import com.study.yagoomap.domain.place.dto.KakaoCollectRequest;
import com.study.yagoomap.domain.place.dto.KakaoSearchRequest;
import com.study.yagoomap.domain.place.dto.Place;
import com.study.yagoomap.domain.place.dto.PlaceSearchCondition;
import com.study.yagoomap.domain.place.dto.PlaceRequest;
import com.study.yagoomap.domain.place.dto.RejectReportRequest;
import com.study.yagoomap.domain.place.dto.ReportRequest;
import com.study.yagoomap.domain.place.dto.Review;
import com.study.yagoomap.domain.place.dto.ReviewRequest;
import com.study.yagoomap.global.error.ApiException;
import com.study.yagoomap.global.error.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:yagoomap-test;MODE=MySQL;DATABASE_TO_LOWER=TRUE",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class PlaceServiceTest {

    @Autowired
    private PlaceService placeService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private KakaoLocalClient kakaoLocalClient;

    @Test
    void findsPlacesByKeyword() {
        var places = placeService.findPlaces(new PlaceSearchCondition("LG 트윈스", null, "강남"));

        assertThat(places)
                .extracting(Place::name)
                .containsExactly("엘지 응원집 강남");
    }

    @Test
    void findsDistrictsForTeam() {
        assertThat(placeService.findDistricts("LG 트윈스"))
                .containsExactly("강남구", "마포구", "송파구", "종로구");
    }

    @Test
    void approvesReportAsPlace() {
        var report = placeService.createReport(new ReportRequest(
                "문학 와이번스펍",
                "인천 미추홀구 매소홀로 618",
                4L,
                "SSG 랜더스",
                "SSG 경기 중계를 틀어줍니다.",
                ""
        ));

        var place = placeService.approveReport(report.id(), new ApproveReportRequest(
                null,
                null,
                37.4350,
                126.6930,
                0,
                null
        ));

        assertThat(place.name()).isEqualTo("문학 와이번스펍");
        assertThat(place.team()).isEqualTo("SSG 랜더스");
        assertThat(place.latitude()).isEqualTo(37.4350);
        assertThat(place.longitude()).isEqualTo(126.6930);
        verifyNoInteractions(kakaoLocalClient);
        assertThat(placeService.findReport(report.id()).status()).isEqualTo("APPROVED");
    }

    @Test
    void resolvesReportCoordinatesOutsideAnActiveTransaction() {
        String address = "인천 미추홀구 매소홀로 618";
        var report = placeService.createReport(new ReportRequest(
                "좌표 검색 제보", address, 4L, "SSG 랜더스", "", ""
        ));
        when(kakaoLocalClient.searchAddress(address)).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return Optional.of(new KakaoLocalClient.KakaoAddressDocument(37.435, 126.693));
        });

        var place = new TransactionTemplate(transactionManager).execute(status -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            return placeService.approveReport(report.id(), new ApproveReportRequest(null, null, 0, 0, 0, null));
        });

        assertThat(place.latitude()).isEqualTo(37.435);
        assertThat(place.longitude()).isEqualTo(126.693);
        assertThat(placeService.findReport(report.id()).status()).isEqualTo("APPROVED");
    }

    @Test
    void rollsBackReportApprovalIfPlaceCreationFails() {
        var report = placeService.createReport(new ReportRequest(
                "잠실 야구포차", "서울 송파구 올림픽로 25", 1L, "LG 트윈스", "", ""
        ));

        assertThatThrownBy(() -> placeService.approveReport(
                report.id(), new ApproveReportRequest(null, null, 37.5122, 127.0719, 0, null)
        )).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.errorCode()).isEqualTo(ErrorCode.PLACE_DUPLICATED));

        assertThat(placeService.findReport(report.id()).status()).isEqualTo("PENDING");
    }

    @Test
    void refusesApprovalIfReportWasRejectedWhileResolvingCoordinates() {
        String address = "대전 중구 중앙로 1";
        var report = placeService.createReport(new ReportRequest(
                "동시 처리 제보", address, 2L, "한화 이글스", "", ""
        ));
        when(kakaoLocalClient.searchAddress(address)).thenAnswer(invocation -> {
            placeService.rejectReport(report.id(), new RejectReportRequest("검수 반려"));
            return Optional.of(new KakaoLocalClient.KakaoAddressDocument(36.32, 127.42));
        });

        assertThatThrownBy(() -> placeService.approveReport(
                report.id(), new ApproveReportRequest(null, null, 0, 0, 0, null)
        )).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.errorCode()).isEqualTo(ErrorCode.REPORT_ALREADY_PROCESSED));

        assertThat(placeService.findReport(report.id()).status()).isEqualTo("REJECTED");
        assertThat(placeService.findPlaces(new PlaceSearchCondition(null, null, "동시 처리 제보"))).isEmpty();
    }

    @Test
    void createsReviewAndSummarizesReviews() {
        var review = placeService.createReview(2L, new ReviewRequest("응원하기 좋은 분위기입니다.", 5));

        assertThat(placeService.findReviews(2L))
                .extracting(Review::id)
                .contains(review.id());
        assertThat(placeService.summarizeReviews(2L).summary())
                .contains("만족도");
    }

    @Test
    void createsCrawlCandidatesInBulk() {
        var candidates = placeService.createCrawlCandidates(List.of(new BulkCrawlCandidateRequest(
                "NAVER_BLOG",
                "엘지포차",
                "서울 마포구 월드컵북로 1",
                37.5,
                126.9,
                "02-123-4567",
                "술집",
                "https://map.naver.com/",
                "PENDING",
                "https://blog.naver.com/example",
                "LG 야구 포차",
                "2026-05-27T09:00:00",
                "UNCHECKED",
                List.of("LG"),
                "exact"
        )));

        assertThat(candidates)
                .extracting(CrawlCandidate::source, CrawlCandidate::sourceUrl, CrawlCandidate::sourceTeams, CrawlCandidate::matchScore)
                .containsExactly(tuple("NAVER_BLOG", "https://blog.naver.com/example", List.of("LG"), "exact"));
    }

    @Test
    void searchesAndCollectsKakaoPlacesOutsideAnActiveTransaction() {
        var document = new KakaoLocalClient.KakaoPlaceDocument(
                "kakao-test", "카카오 수집 테스트펍", "음식점 > 술집", "FD6", "음식점", "",
                "서울 중구 세종대로 1", "", "126.97", "37.56", "https://place.map.kakao.com/1", ""
        );
        var response = new KakaoLocalClient.KakaoPlaceSearchResponse(List.of(document), null);
        when(kakaoLocalClient.searchKeyword(any())).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return response;
        });

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            assertThat(placeService.searchKakaoPlaces(
                    new KakaoSearchRequest("야구펍", null, 0, 0, 0, null, 1, 15, null)
            )).isEqualTo(response);
            assertThat(placeService.collectKakaoPlaces(
                    new KakaoCollectRequest("야구펍", null, 0, 0, 0, null, 1, 15, null)
            )).extracting(CrawlCandidate::name).containsExactly(document.place_name());
        });

        assertThat(placeService.findCrawlCandidates("PENDING"))
                .extracting(CrawlCandidate::name)
                .contains(document.place_name());
    }

    /** 명시적 save() 없이 변경 감지로 저장되는 경로들이 다음 트랜잭션에서도 보이는지 확인 */
    @Test
    void persistsChangesWithoutExplicitSave() {
        var report = placeService.createReport(new ReportRequest("반려 테스트펍", "서울 중구 세종대로 1", 1L, "LG 트윈스", "", ""));
        placeService.rejectReport(report.id(), new RejectReportRequest("중복"));
        assertThat(placeService.findReport(report.id()).status()).isEqualTo("REJECTED");

        var placeId = placeService.createPlace(new PlaceRequest("변경감지 테스트펍", "부산 해운대구 해운대로 1", 35.16, 129.16, 3L, "롯데 자이언츠", "펍", "", "", List.of(), null)).id();
        placeService.updatePlace(placeId, new PlaceRequest(null, null, null, 0, 0, 0, null, null, null, null, null, null, "수정된 메모", null, null));
        assertThat(placeService.findPlace(placeId).note()).isEqualTo("수정된 메모");

        var review = placeService.createReview(placeId, new ReviewRequest("좋아요", 4));
        assertThat(placeService.findPlace(placeId).reviewCount()).isEqualTo(1);
        placeService.deleteReview(placeId, review.id());
        assertThat(placeService.findPlace(placeId).reviewCount()).isZero();

        placeService.deletePlace(placeId);
        assertThat(placeService.findPlaces(new PlaceSearchCondition(null, null, "변경감지"))).isEmpty();
    }
}
