package com.study.yagoomap.domain.place.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

public record Report(long id, String placeName, String address, long teamId, String team, String content, String referenceLink, String createdAt, String status, String rejectReason,
                     @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> photos) {
}
