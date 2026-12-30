package com.study.yagoomap.domain.place.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RejectReportRequest(
        @NotBlank(message = "반려 사유는 필수입니다.")
        @Size(max = 255, message = "반려 사유는 255자 이하여야 합니다.")
        String reason
) {
}
