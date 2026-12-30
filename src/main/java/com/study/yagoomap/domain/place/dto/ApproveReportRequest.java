package com.study.yagoomap.domain.place.dto;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import jakarta.validation.constraints.Size;

public record ApproveReportRequest(
        @Size(max = 255, message = "장소명은 255자 이하여야 합니다.")
        String name,
        @Size(max = 255, message = "주소는 255자 이하여야 합니다.")
        String address,
        @JsonSetter(nulls = Nulls.AS_EMPTY) double latitude,
        @JsonSetter(nulls = Nulls.AS_EMPTY) double longitude,
        @JsonSetter(nulls = Nulls.AS_EMPTY) long teamId,
        @Size(max = 255, message = "팀명은 255자 이하여야 합니다.")
        String team
) {
}
