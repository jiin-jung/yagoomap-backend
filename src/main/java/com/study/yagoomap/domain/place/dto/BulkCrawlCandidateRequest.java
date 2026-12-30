package com.study.yagoomap.domain.place.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public record BulkCrawlCandidateRequest(
        @NotBlank(message = "수집 출처는 필수입니다.")
        @Size(max = 255, message = "수집 출처는 255자 이하여야 합니다.")
        String source,
        @NotBlank(message = "장소명은 필수입니다.")
        @Size(max = 255, message = "장소명은 255자 이하여야 합니다.")
        String name,
        @NotBlank(message = "주소는 필수입니다.")
        @Size(max = 255, message = "주소는 255자 이하여야 합니다.")
        String address,
        double latitude,
        double longitude,
        @Size(max = 255, message = "전화번호는 255자 이하여야 합니다.")
        String phone,
        @JsonAlias("category_name")
        @Size(max = 255, message = "카테고리명은 255자 이하여야 합니다.")
        String categoryName,
        @JsonAlias("map_link")
        @Size(max = 255, message = "지도 링크는 255자 이하여야 합니다.")
        @Pattern(regexp = "(https?://\\S+)?", flags = Pattern.Flag.CASE_INSENSITIVE, message = "지도 링크는 http:// 또는 https://로 시작해야 합니다.")
        String mapLink,
        @Size(max = 255, message = "상태는 255자 이하여야 합니다.")
        String status,
        @Size(max = 255, message = "출처 URL은 255자 이하여야 합니다.")
        @Pattern(regexp = "(https?://\\S+)?", flags = Pattern.Flag.CASE_INSENSITIVE, message = "출처 URL은 http:// 또는 https://로 시작해야 합니다.")
        String sourceUrl,
        @Size(max = 255, message = "키워드는 255자 이하여야 합니다.")
        String keyword,
        String collectedAt,
        @Size(max = 255, message = "중복 검사 결과는 255자 이하여야 합니다.")
        String duplicateCheckResult,
        @JsonAlias("source_teams")
        List<@Size(max = 255, message = "팀명은 255자 이하여야 합니다.") String> sourceTeams,
        @JsonAlias("match_score")
        @Size(max = 255, message = "매칭 점수는 255자 이하여야 합니다.")
        String matchScore
) {
}
