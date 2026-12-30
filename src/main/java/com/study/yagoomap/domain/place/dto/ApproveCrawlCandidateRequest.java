package com.study.yagoomap.domain.place.dto;

import jakarta.validation.constraints.Size;

import java.util.List;

public record ApproveCrawlCandidateRequest(
        @Size(max = 255, message = "장소명은 255자 이하여야 합니다.")
        String name,
        @Size(max = 255, message = "주소는 255자 이하여야 합니다.")
        String address,
        double latitude,
        double longitude,
        long teamId,
        @Size(max = 255, message = "팀명은 255자 이하여야 합니다.")
        String team,
        @Size(max = 255, message = "메모는 255자 이하여야 합니다.")
        String note,
        List<@Size(max = 255, message = "태그는 255자 이하여야 합니다.") String> tags
) {
}
