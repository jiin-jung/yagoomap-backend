package com.study.yagoomap.domain.place.dto;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;

public record ApproveReportRequest(
        String name,
        String address,
        @JsonSetter(nulls = Nulls.AS_EMPTY) double latitude,
        @JsonSetter(nulls = Nulls.AS_EMPTY) double longitude,
        @JsonSetter(nulls = Nulls.AS_EMPTY) long teamId,
        String team
) {
}
