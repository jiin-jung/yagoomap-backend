package com.study.yagoomap.domain.place.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ReportRequest(
        @NotBlank(message = "장소명은 필수입니다.")
        @Size(max = 255, message = "장소명은 255자 이하여야 합니다.")
        String placeName,
        @NotBlank(message = "주소는 필수입니다.")
        @Size(max = 255, message = "주소는 255자 이하여야 합니다.")
        String address,
        long teamId,
        @Size(max = 255, message = "팀명은 255자 이하여야 합니다.")
        String team,
        @Size(max = 255, message = "내용은 255자 이하여야 합니다.")
        String content,
        @Size(max = 255, message = "참고 링크는 255자 이하여야 합니다.")
        @Pattern(regexp = "(https?://\\S+)?", flags = Pattern.Flag.CASE_INSENSITIVE, message = "참고 링크는 http:// 또는 https://로 시작해야 합니다.")
        String referenceLink
) {
}
