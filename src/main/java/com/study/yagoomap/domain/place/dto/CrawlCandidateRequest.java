package com.study.yagoomap.domain.place.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CrawlCandidateRequest(
        @NotBlank(message = "키워드는 필수입니다.")
        @Size(max = 255, message = "키워드는 255자 이하여야 합니다.")
        String keyword,
        @NotBlank(message = "장소명은 필수입니다.")
        @Size(max = 255, message = "장소명은 255자 이하여야 합니다.")
        String name,
        @NotBlank(message = "주소는 필수입니다.")
        @Size(max = 255, message = "주소는 255자 이하여야 합니다.")
        String address,
        @Size(max = 255, message = "전화번호는 255자 이하여야 합니다.")
        String phone,
        @Size(max = 255, message = "지도 링크는 255자 이하여야 합니다.")
        @Pattern(regexp = "(https?://\\S+)?", flags = Pattern.Flag.CASE_INSENSITIVE, message = "지도 링크는 http:// 또는 https://로 시작해야 합니다.")
        String mapLink
) {
}
